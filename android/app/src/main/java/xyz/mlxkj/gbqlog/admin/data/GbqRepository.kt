package xyz.mlxkj.gbqlog.admin.data

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.reflect.TypeToken

object GbqRepository {
    private val gson = Gson()
    private val logbookListType = object : TypeToken<List<Logbook>>() {}.type
    private val qsoPageType = object : TypeToken<PageResult<Qso>>() {}.type
    private val cardPageType = object : TypeToken<PageResult<QslCard>>() {}.type
    private val receivedPageType = object : TypeToken<PageResult<ReceivedItem>>() {}.type
    private val stationListType = object : TypeToken<List<Station>>() {}.type

    suspend fun login(serverInput: String, username: String, password: String): Session {
        val base = UrlUtils.normalizeServerUrl(serverInput)
        val user = username.trim()
        require(user.isNotEmpty()) { "请填写用户名" }
        require(password.isNotEmpty()) { "请填写密码" }
        ApiClient.configure(base, null, null)
        val data = ApiClient.publicPost(
            "/auth/login",
            mapOf("username" to user, "password" to password, "encrypted" to false)
        )
        val token = gson.fromJson(data, TokenResponse::class.java)
        val access = token?.accessToken?.takeIf { it.isNotBlank() }
            ?: throw ApiException(0, "登录响应缺少令牌")
        val session = Session(
            serverUrl = base,
            accessToken = access,
            refreshToken = token.refreshToken.orEmpty(),
            user = token.user ?: UserInfo(username = user)
        )
        ApiClient.configure(session.serverUrl, session.accessToken, session.refreshToken)
        SessionStore.save(session)
        return session
    }

    fun logout() {
        ApiClient.clearAuth()
        SessionStore.clearAuth()
    }

    suspend fun logbooks(): List<Logbook> {
        val data = ApiClient.get("/logbooks")
        return gson.fromJson<List<Logbook>>(data, logbookListType) ?: emptyList()
    }

    suspend fun stations(): List<Station> {
        val data = ApiClient.get("/stations")
        return gson.fromJson<List<Station>>(data, stationListType) ?: emptyList()
    }

    /**
     * 快速 QSO 预校验：一次请求同时拿 DXCC/地区、DUPE 与历史次数。
     * 接口需要登录令牌，后端按日志簿读权限校验，操作员只能统计自己的记录。
     */
    suspend fun precheck(logbookId: Long, callsign: String, band: String?, mode: String?): PrecheckResult {
        val data = ApiClient.get(
            "/logbooks/$logbookId/qso/precheck",
            mapOf(
                "callsign" to callsign,
                "band" to band?.takeIf { it.isNotBlank() },
                "mode" to mode?.takeIf { it.isNotBlank() }
            )
        )
        return gson.fromJson(data, PrecheckResult::class.java) ?: PrecheckResult()
    }

    suspend fun updateLogbookVisibility(logbook: Logbook, makePublic: Boolean): Logbook {
        val body = mapOf(
            "stationId" to logbook.stationId,
            "name" to logbook.name,
            "description" to logbook.description,
            "visibility" to if (makePublic) "PUBLIC" else "PRIVATE"
        )
        val data = ApiClient.put("/logbooks/${logbook.id}", body)
        return gson.fromJson(data, Logbook::class.java)
    }

    suspend fun dashboard(logbookId: Long?): DashboardData {
        val data = ApiClient.get(
            "/stats/dashboard",
            if (logbookId == null) emptyMap() else mapOf("logbookId" to logbookId.toString())
        )
        return gson.fromJson(data, DashboardData::class.java) ?: DashboardData()
    }

    suspend fun qsoPage(
        logbookId: Long,
        keyword: String? = null,
        band: String? = null,
        mode: String? = null,
        page: Int = 1,
        size: Int = 30
    ): PageResult<Qso> {
        val data = ApiClient.get(
            "/logbooks/$logbookId/qso",
            mapOf(
                "keyword" to keyword?.takeIf { it.isNotBlank() },
                "band" to band?.takeIf { it.isNotBlank() },
                "mode" to mode?.takeIf { it.isNotBlank() },
                "page" to page.toString(),
                "size" to size.toString(),
                "sort" to "time_desc"
            )
        )
        return gson.fromJson<PageResult<Qso>>(data, qsoPageType) ?: PageResult()
    }

    suspend fun createQso(logbookId: Long, fields: Map<String, Any?>): Qso {
        val body = fields.toMutableMap().apply {
            put("logbookId", logbookId)
            putIfAbsent("stationId", null)
        }
        val data = ApiClient.post("/logbooks/$logbookId/qso", body)
        return gson.fromJson(data, Qso::class.java)
    }

    suspend fun updateQso(qso: Qso, fields: Map<String, Any?>): Qso {
        val body = qso.toRequestMap().apply { putAll(fields) }
        val data = ApiClient.put("/qso/${qso.id}", body)
        return gson.fromJson(data, Qso::class.java)
    }

    suspend fun deleteQso(id: Long) {
        ApiClient.delete("/qso/$id")
    }

    suspend fun qslPage(
        logbookId: Long,
        keyword: String? = null,
        page: Int = 1,
        size: Int = 30
    ): PageResult<QslCard> {
        val data = ApiClient.get(
            "/logbooks/$logbookId/qsl",
            mapOf(
                "direction" to "OUT",
                "keyword" to keyword?.takeIf { it.isNotBlank() },
                "page" to page.toString(),
                "size" to size.toString()
            )
        )
        return gson.fromJson<PageResult<QslCard>>(data, cardPageType) ?: PageResult()
    }

    suspend fun createOutCard(
        logbookId: Long,
        contactCallsign: String,
        qslVia: String?,
        note: String?
    ): QslCard {
        val body = mapOf(
            "logbookId" to logbookId,
            "direction" to "OUT",
            "contactCallsign" to contactCallsign.trim().uppercase(),
            "qslVia" to qslVia?.takeIf { it.isNotBlank() },
            "note" to note?.takeIf { it.isNotBlank() }
        )
        val data = ApiClient.post("/qsl", body)
        return gson.fromJson(data, QslCard::class.java)
    }

    suspend fun qslAction(cardId: Long, status: String) {
        ApiClient.post("/qsl/$cardId/action", mapOf("status" to status))
    }

    suspend fun deleteQsl(cardId: Long) {
        ApiClient.delete("/qsl/$cardId")
    }

    suspend fun receivedPage(
        logbookId: Long,
        keyword: String? = null,
        page: Int = 1,
        size: Int = 30
    ): PageResult<ReceivedItem> {
        val data = ApiClient.get(
            "/logbooks/$logbookId/qsl-received",
            mapOf(
                "keyword" to keyword?.takeIf { it.isNotBlank() },
                "page" to page.toString(),
                "size" to size.toString()
            )
        )
        return gson.fromJson<PageResult<ReceivedItem>>(data, receivedPageType) ?: PageResult()
    }

    suspend fun updateQsoReceived(qsoId: Long, received: Boolean, via: String?) {
        ApiClient.put(
            "/qso/$qsoId/qsl-received",
            mapOf("received" to received, "via" to (via?.takeIf { it.isNotBlank() } ?: "B"))
        )
    }

    fun parseDashboard(element: JsonElement): DashboardData =
        gson.fromJson(element, DashboardData::class.java) ?: DashboardData()
}
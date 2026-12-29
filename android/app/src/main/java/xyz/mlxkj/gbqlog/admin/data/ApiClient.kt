package xyz.mlxkj.gbqlog.admin.data

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import xyz.mlxkj.gbqlog.admin.BuildConfig
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class ApiException(val code: Int = 0, override val message: String) : Exception(message)

/**
 * GBQlog REST 客户端：所有地址随登录时填写的服务器变化，不绑定任何固定域名。
 * 负责 Token 刷新与 ApiResponse `{code,message,data}` 解包。
 */
object ApiClient {
    private val gson = Gson()
    private val refreshMutex = Mutex()

    @Volatile private var serverUrl: String = ""
    @Volatile private var accessToken: String? = null
    @Volatile private var refreshToken: String? = null

    fun configure(serverUrl: String, accessToken: String?, refreshToken: String?) {
        this.serverUrl = serverUrl.trimEnd('/')
        this.accessToken = accessToken
        this.refreshToken = refreshToken
    }

    fun updateTokens(access: String, refresh: String) {
        accessToken = access
        refreshToken = refresh
        SessionStore.updateTokens(access, refresh)
    }

    fun clearAuth() {
        accessToken = null
        refreshToken = null
    }

    fun currentServerUrl(): String = serverUrl

    suspend fun get(path: String, query: Map<String, String?> = emptyMap()): JsonElement =
        request("GET", path, query, null, auth = true)

    suspend fun post(path: String, body: Any?): JsonElement =
        request("POST", path, emptyMap(), body, auth = true)

    suspend fun put(path: String, body: Any?): JsonElement =
        request("PUT", path, emptyMap(), body, auth = true)

    suspend fun delete(path: String): JsonElement =
        request("DELETE", path, emptyMap(), null, auth = true)

    suspend fun publicPost(path: String, body: Any?): JsonElement =
        request("POST", path, emptyMap(), body, auth = false)

    private suspend fun request(
        method: String,
        path: String,
        query: Map<String, String?>,
        body: Any?,
        auth: Boolean
    ): JsonElement {
        val url = serverUrl.trimEnd('/') + "/api" + path + UrlUtils.queryString(query)
        val bodyText = if (body == null) null else gson.toJson(body)
        var refreshed = false
        while (true) {
            val token = if (auth) accessToken else null
            val result = rawCall(method, url, bodyText, token)
            val http = result.first
            val text = result.second
            if (http == 401 || http == 403 && isTokenExpired(text)) {
                if (auth && !refreshed && !refreshToken.isNullOrBlank()) {
                    refreshTokens(token)
                    refreshed = true
                    continue
                }
                if (auth) throw ApiException(401, "登录已失效，请重新登录")
            }
            if (http !in 200..299) {
                val msg = parseMessage(text) ?: when (http) {
                    401 -> "用户名或密码错误"
                    403 -> "没有权限执行此操作"
                    404 -> "接口不存在：$path"
                    else -> "请求失败（HTTP $http）"
                }
                throw ApiException(http, msg)
            }
            val root: JsonObject = try {
                JsonParser.parseString(text).asJsonObject
            } catch (e: Exception) {
                throw ApiException(0, "服务器返回了非 GBQlog 响应，请检查服务器地址")
            }
            val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
            if (code != 200) {
                val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
                    ?: "请求失败（code $code）"
                if (code == 401 && auth && !refreshed && !refreshToken.isNullOrBlank()) {
                    refreshTokens(token)
                    refreshed = true
                    continue
                }
                throw ApiException(code, msg)
            }
            return root.get("data") ?: JsonNull.INSTANCE
        }
    }

    private fun isTokenExpired(text: String): Boolean {
        return try {
            JsonParser.parseString(text).asJsonObject.get("code")?.asInt == 401
        } catch (e: Exception) {
            false
        }
    }

    private fun parseMessage(text: String): String? {
        return try {
            val obj = JsonParser.parseString(text).asJsonObject
            obj.get("message")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun refreshTokens(failedAccessToken: String?) {
        refreshMutex.withLock {
            // 等锁期间可能已被其他并发请求刷新过
            if (failedAccessToken != null && accessToken != null && accessToken != failedAccessToken) return
            val rt = refreshToken?.takeIf { it.isNotBlank() }
                ?: throw ApiException(401, "登录已失效，请重新登录")
            val url = serverUrl.trimEnd('/') + "/api/auth/refresh"
            val body = gson.toJson(mapOf("refreshToken" to rt))
            val (http, text) = rawCall("POST", url, body, null)
            if (http !in 200..299) throw ApiException(401, "登录已失效，请重新登录")
            val root = try {
                JsonParser.parseString(text).asJsonObject
            } catch (e: Exception) {
                throw ApiException(401, "登录已失效，请重新登录")
            }
            if (root.get("code")?.asInt != 200) {
                throw ApiException(401, "登录已失效，请重新登录")
            }
            val data = root.getAsJsonObject("data")
            val newAccess = data?.get("accessToken")?.asString?.takeIf { it.isNotBlank() }
                ?: throw ApiException(401, "登录已失效，请重新登录")
            val newRefresh = data.get("refreshToken")?.asString?.takeIf { it.isNotBlank() } ?: rt
            updateTokens(newAccess, newRefresh)
        }
    }

    private suspend fun rawCall(
        method: String,
        url: String,
        bodyText: String?,
        bearer: String?
    ): Pair<Int, String> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("X-GBQ-Client", "android")
                setRequestProperty("X-GBQ-Client-Version", BuildConfig.VERSION_NAME)
                setRequestProperty("User-Agent", "GBQlog-Android/${BuildConfig.VERSION_NAME}")
                if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
                if (bodyText != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    outputStream.use { it.write(bodyText.toByteArray(Charsets.UTF_8)) }
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream == null) "" else BufferedReader(
                InputStreamReader(stream, Charsets.UTF_8)
            ).use { it.readText() }
            code to text
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(0, "无法连接服务器，请检查地址和网络")
        } finally {
            conn?.disconnect()
        }
    }
}
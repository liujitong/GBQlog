package xyz.mlxkj.gbqlog.admin.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import java.util.UUID

/** 快速 QSO 窗口的本地草稿（应用被杀或切后台后恢复）。 */
data class QuickDraft(
    val logbookId: Long? = null,
    val stationId: Long? = null,
    val callsign: String = "",
    val band: String = "20m",
    val mode: String = "SSB",
    val freq: String = "14.250",
    val power: String = "100",
    val rstSent: String = "59",
    val rstRecv: String = "59",
    val grid: String = "",
    val potaRef: String = "",
    val sotaRef: String = "",
    val wwffRef: String = "",
    val remark: String = ""
)

/** 离线待同步 QSO：暂存在本机，恢复网络后自动/手动上传。 */
data class PendingQso(
    val id: String = UUID.randomUUID().toString(),
    val logbookId: Long = 0,
    val logbookTitle: String = "",
    val callsign: String = "",
    val band: String? = null,
    val mode: String? = null,
    val flag: String? = null,
    val country: String? = null,
    val countryZh: String? = null,
    val subdivision: String? = null,
    val state: String? = null,
    val fields: Map<String, Any?> = emptyMap(),
    val createdAt: Long = System.currentTimeMillis(),
    val tries: Int = 0,
    val lastError: String? = null
)

object OfflineStore {
    private const val PREFS = "gbqlog_offline_cache"
    private val gson = Gson()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
    }

    private fun accountKey(): String {
        val session = SessionStore.restore()
        val server = session?.serverUrl ?: ApiClient.currentServerUrl()
        val user = session?.user?.id?.toString() ?: session?.user?.username ?: "anonymous"
        return UUID.nameUUIDFromBytes("$server|$user".toByteArray(Charsets.UTF_8)).toString()
    }

    private fun key(name: String): String = "${accountKey()}_$name"

    @Synchronized
    fun loadQueue(): MutableList<PendingQso> {
        val raw = prefs?.getString(key("pending_qso"), null) ?: return mutableListOf()
        return try {
            gson.fromJson(raw, Array<PendingQso>::class.java)?.toMutableList() ?: mutableListOf()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    @Synchronized
    fun saveQueue(items: List<PendingQso>) {
        prefs?.edit()?.putString(key("pending_qso"), gson.toJson(items))?.apply()
    }

    @Synchronized
    fun enqueue(item: PendingQso): List<PendingQso> {
        val list = loadQueue().apply { add(0, item) }
        saveQueue(list)
        return list
    }

    @Synchronized
    fun updatePending(item: PendingQso): List<PendingQso> {
        val list = loadQueue().map { if (it.id == item.id) item else it }
        saveQueue(list)
        return list
    }

    @Synchronized
    fun removePending(id: String): List<PendingQso> {
        val list = loadQueue().filterNot { it.id == id }
        saveQueue(list)
        return list
    }

    @Synchronized
    fun clearQueue() {
        prefs?.edit()?.remove(key("pending_qso"))?.apply()
    }

    @Synchronized
    fun loadDraft(): QuickDraft? {
        val raw = prefs?.getString(key("quick_draft"), null) ?: return null
        return try {
            gson.fromJson(raw, QuickDraft::class.java)
        } catch (e: Exception) {
            null
        }
    }

    fun saveDraft(draft: QuickDraft) {
        prefs?.edit()?.putString(key("quick_draft"), gson.toJson(draft))?.apply()
    }

    fun clearDraft() {
        prefs?.edit()?.remove(key("quick_draft"))?.apply()
    }

    @Synchronized
    fun cacheLogbooks(items: List<Logbook>) {
        prefs?.edit()?.putString(key("logbooks"), gson.toJson(items))?.apply()
    }

    @Synchronized
    fun cachedLogbooks(): List<Logbook> {
        val raw = prefs?.getString(key("logbooks"), null) ?: return emptyList()
        return try {
            gson.fromJson(raw, Array<Logbook>::class.java)?.toList() ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun cacheStations(items: List<Station>) {
        prefs?.edit()?.putString(key("stations"), gson.toJson(items))?.apply()
    }

    @Synchronized
    fun cachedStations(): List<Station> {
        val raw = prefs?.getString(key("stations"), null) ?: return emptyList()
        return try {
            gson.fromJson(raw, Array<Station>::class.java)?.toList() ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun cacheRecentQso(logbookId: Long, items: List<Qso>) {
        val merged = LinkedHashMap<Long, Qso>()
        items.forEach { if (it.id > 0) merged[it.id] = it }
        cachedRecentQso(logbookId).forEach { if (!merged.containsKey(it.id)) merged[it.id] = it }
        val limited = merged.values.sortedByDescending { it.qsoTimeUtc.orEmpty() }.take(60)
        prefs?.edit()?.putString(key("recent_qso_$logbookId"), gson.toJson(limited))?.apply()
    }

    @Synchronized
    fun cachedRecentQso(logbookId: Long): List<Qso> {
        val raw = prefs?.getString(key("recent_qso_$logbookId"), null) ?: return emptyList()
        return try {
            gson.fromJson(raw, Array<Qso>::class.java)?.toList() ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }
}

data class SyncResult(
    val synced: Int,
    val failed: Int,
    val remaining: Int,
    val message: String? = null
)

/** 离线队列同步：逐条上传，网络错误立即停止并保留队列，业务错误标记为失败等待人工处理。 */
object OfflineSync {
    suspend fun sync(onStep: (String) -> Unit = {}): SyncResult {
        val snapshot = OfflineStore.loadQueue()
        if (snapshot.isEmpty()) return SyncResult(0, 0, 0, null)
        var synced = 0
        var failed = 0
        val total = snapshot.size
        for ((index, item) in snapshot.withIndex()) {
            onStep("正在上传 ${index + 1}/$total：${item.callsign}")
            val normalized = normalizeFields(item.fields)
            try {
                val created = GbqRepository.createQso(item.logbookId, normalized)
                OfflineStore.removePending(item.id)
                if (created.id > 0) {
                    if (item.logbookId > 0) OfflineStore.cacheRecentQso(item.logbookId, listOf(created))
                }
                synced++
            } catch (e: ApiException) {
                if (e.code == 0 || e.code >= 500 || e.code == 401) {
                    // 网络故障/服务端异常/登录失效：保留队列，下次恢复后继续
                    return SyncResult(synced, failed, OfflineStore.loadQueue().size, e.message ?: "网络不可用，待同步记录已保留")
                }
                val updated = item.copy(tries = item.tries + 1, lastError = e.message ?: "上传被拒绝")
                OfflineStore.updatePending(updated)
                failed++
            } catch (e: Exception) {
                val updated = item.copy(tries = item.tries + 1, lastError = e.message ?: "上传失败")
                OfflineStore.updatePending(updated)
                failed++
            }
        }
        val remaining = OfflineStore.loadQueue().size
        return SyncResult(
            synced = synced,
            failed = failed,
            remaining = remaining,
            message = if (failed > 0) "仍有 $failed 条上传失败，请检查后重试" else if (synced > 0) "已同步 $synced 条离线通联" else null
        )
    }

    private fun normalizeFields(fields: Map<String, Any?>): MutableMap<String, Any?> {
        val out = mutableMapOf<String, Any?>()
        fields.forEach { (k, v) ->
            out[k] = when (k) {
                "stationId" -> (v as? Number)?.toLong() ?: v?.toString()?.toLongOrNull()
                "freqMhz", "freqRxMhz", "txPower", "rxPower" ->
                    (v as? Number)?.toDouble() ?: v?.toString()?.toDoubleOrNull()
                else -> v
            }
        }
        return out
    }
}
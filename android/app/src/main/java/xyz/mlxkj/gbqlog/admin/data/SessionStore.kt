package xyz.mlxkj.gbqlog.admin.data

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson

data class Session(
    val serverUrl: String,
    val accessToken: String,
    val refreshToken: String,
    val user: UserInfo
)

/** 登录态与最近使用的服务器地址保存在应用私有 SharedPreferences，不写入源码或日志。 */
object SessionStore {
    private const val PREFS = "gbqlog_admin_session"
    private val gson = Gson()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }
    }

    fun restore(): Session? {
        val sp = prefs ?: return null
        val server = sp.getString("server_url", null)?.takeIf { it.isNotBlank() } ?: return null
        val access = sp.getString("access_token", null)?.takeIf { it.isNotBlank() } ?: return null
        val refresh = sp.getString("refresh_token", null).orEmpty()
        val userJson = sp.getString("user_json", null)
        val user = if (userJson.isNullOrBlank()) UserInfo() else try {
            gson.fromJson(userJson, UserInfo::class.java) ?: UserInfo()
        } catch (e: Exception) {
            UserInfo()
        }
        return Session(server, access, refresh, user)
    }

    fun save(session: Session) {
        prefs?.edit()
            ?.putString("server_url", session.serverUrl)
            ?.putString("username", session.user.username)
            ?.putString("access_token", session.accessToken)
            ?.putString("refresh_token", session.refreshToken)
            ?.putString("user_json", gson.toJson(session.user))
            ?.apply()
    }

    fun updateTokens(accessToken: String, refreshToken: String) {
        prefs?.edit()
            ?.putString("access_token", accessToken)
            ?.putString("refresh_token", refreshToken)
            ?.apply()
    }

    fun updateUser(user: UserInfo) {
        prefs?.edit()?.putString("user_json", gson.toJson(user))?.apply()
    }

    /** 退出登录：清令牌与用户信息，保留服务器地址和用户名方便再次登录。 */
    fun clearAuth() {
        prefs?.edit()
            ?.remove("access_token")
            ?.remove("refresh_token")
            ?.remove("user_json")
            ?.apply()
    }

    fun savedServerUrl(): String = prefs?.getString("server_url", null).orEmpty()
    fun savedUsername(): String = prefs?.getString("username", null).orEmpty()
}
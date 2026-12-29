package xyz.mlxkj.gbqlog.admin.data

import java.net.URI
import java.net.URLEncoder

object UrlUtils {

    /**
     * 接受任意 GBQlog 服务器地址：域名、IP、带端口、http/https 均可。
     * 没有协议时默认 http（适合局域网 IP）；末尾 `/` 与 `/api` 自动去掉，便于统一拼 `/api`。
     */
    fun normalizeServerUrl(raw: String): String {
        var text = raw.trim()
        require(text.isNotEmpty()) { "请填写服务器地址" }
        require(!text.any { it.isWhitespace() }) { "服务器地址不能包含空格" }
        val explicitScheme = Regex("^([A-Za-z][A-Za-z0-9+.-]*)://").find(text)
        if (explicitScheme != null) {
            val scheme = explicitScheme.groupValues[1].lowercase()
            require(scheme == "http" || scheme == "https") { "服务器地址只支持 http 或 https" }
        } else {
            text = "http://$text"
        }
        val uri = try {
            URI(text)
        } catch (e: Exception) {
            throw IllegalArgumentException("服务器地址格式不正确")
        }
        val scheme = uri.scheme?.lowercase()
        require(scheme == "http" || scheme == "https") { "服务器地址只支持 http 或 https" }
        val host = uri.host?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("服务器地址格式不正确")
        var path = (uri.rawPath ?: "").trimEnd('/')
        if (path.equals("/api", ignoreCase = true)) path = ""
        else if (path.endsWith("/api", ignoreCase = true)) path = path.dropLast(4).trimEnd('/')
        val port = if (uri.port != -1) ":${uri.port}" else ""
        return "$scheme://$host$port$path"
    }

    fun queryString(params: Map<String, String?>): String {
        val parts = params.entries.mapNotNull { (k, v) ->
            if (v == null) null else "${encode(k)}=${encode(v)}"
        }
        return if (parts.isEmpty()) "" else "?" + parts.joinToString("&")
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
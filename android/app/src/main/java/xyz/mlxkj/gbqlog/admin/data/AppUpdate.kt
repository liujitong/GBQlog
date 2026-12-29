package xyz.mlxkj.gbqlog.admin.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import xyz.mlxkj.gbqlog.admin.BuildConfig

/** 服务端 /api/meta/update 返回的 Git Release 信息（含 Android Git Release 资产）。 */
data class UpdateInfo(
    val ok: Boolean? = null,
    val current: String? = null,
    val latest: String? = null,
    val tag: String? = null,
    val name: String? = null,
    val url: String? = null,
    val notes: String? = null,
    val publishedAt: String? = null,
    val source: String? = null,
    val apkUrl: String? = null,
    val apkName: String? = null,
    val apkSize: Long? = null,
    val updateAvailable: Boolean? = null,
    val message: String? = null
) {
    val hasUpdate: Boolean get() = updateAvailable == true && !latest.isNullOrBlank()
    val hasApk: Boolean get() = !apkUrl.isNullOrBlank()
    val sourceLabel: String
        get() = when (source?.lowercase(Locale.ROOT)) {
            "github" -> "GitHub"
            "gitee" -> "Gitee"
            else -> source?.takeIf { it.isNotBlank() } ?: "Git"
        }
}

data class UpdateDownloadProgress(
    val stage: String,
    val operation: String,
    val percent: Int,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val speedBps: Long = 0,
    val etaSeconds: Long = -1
)

object UpdateFormat {
    fun bytes(bytes: Long): String {
        val n = bytes.coerceAtLeast(0)
        if (n < 1024) return "$n B"
        val kb = n / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    fun speed(bps: Long): String = if (bps > 0) "${bytes(bps)}/s" else ""

    fun eta(seconds: Long): String = when {
        seconds < 0 -> ""
        seconds < 60 -> "${seconds} 秒"
        else -> "${seconds / 60} 分 ${seconds % 60} 秒"
    }
}

/**
 * Android 端更新：从当前服务器获取其 Git Release 信息（服务端检测 GitHub/Gitee），
 * 下载 Release 中的正式签名 APK，校验包名/签名后交给系统安装器。
 */
object AppUpdater {
    private val gson = Gson()

    suspend fun check(): UpdateInfo {
        val data = ApiClient.get("/meta/update", mapOf("force" to "true"))
        return gson.fromJson(data, UpdateInfo::class.java) ?: UpdateInfo()
    }

    suspend fun downloadAndVerify(
        context: Context,
        info: UpdateInfo,
        onProgress: suspend (UpdateDownloadProgress) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val apkUrl = info.apkUrl?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("该版本未提供 Android 发布包")
        val version = info.latest?.takeIf { it.isNotBlank() } ?: "latest"
        val safeVersion = version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles { file -> file.isFile && file.name.endsWith(".apk") && file.name != "gbqlog-android-$safeVersion.apk" }
            ?.forEach { it.delete() }
        val target = File(dir, "gbqlog-android-$safeVersion.apk")
        val assetName = info.apkName?.takeIf { it.isNotBlank() }
            ?: apkUrl.substringBefore('?').substringAfterLast('/')
        emitProgress(onProgress,
            UpdateDownloadProgress("download", "正在连接 Git Release 服务器…", 0)
        )

        val conn = openFollowing(apkUrl, context)
        try {
            val total = conn.contentLengthLong.coerceAtLeast(0L)
            val started = System.nanoTime()
            var lastReport = 0L
            var done = 0L
            var lastProgress = 0
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        output.write(buf, 0, n)
                        done += n
                        val now = System.nanoTime()
                        if (now - lastReport >= 150_000_000L || (total > 0 && done >= total)) {
                            lastReport = now
                            val elapsed = ((now - started) / 1_000_000_000.0).coerceAtLeast(0.001)
                            val speed = (done / elapsed).toLong()
                            val eta = if (total > 0 && speed > 0) ((total - done) / speed).coerceAtLeast(0L) else -1L
                            val pct = if (total > 0) {
                                ((done * 100) / total).toInt().coerceIn(0, 99)
                            } else 0
                            if (pct != lastProgress || total == 0L || now - lastReport < 500_000_000L) {
                                lastProgress = pct
                                emitProgress(onProgress,
                                    UpdateDownloadProgress(
                                        stage = "download",
                                        operation = if (total > 0) "正在下载 $assetName…" else "正在下载 $assetName（大小未知）…",
                                        percent = pct,
                                        downloadedBytes = done,
                                        totalBytes = total,
                                        speedBps = speed,
                                        etaSeconds = eta
                                    )
                                )
                            }
                        }
                    }
                }
            }
            if (total > 0 && done < total) {
                throw IllegalStateException("下载未完成（$done / $total 字节），请重试")
            }
            if (target.length() < 1024 * 1024) {
                throw IllegalStateException("下载的安装包大小异常")
            }
            if (info.apkSize != null && info.apkSize > 0 && target.length() != info.apkSize) {
                throw IllegalStateException("安装包大小与 Release 信息不一致")
            }
            val finalTotal = if (total > 0) total else done
            emitProgress(onProgress,
                UpdateDownloadProgress(
                    stage = "verify",
                    operation = "正在校验安装包与正式签名…",
                    percent = 99,
                    downloadedBytes = done,
                    totalBytes = finalTotal,
                    speedBps = 0,
                    etaSeconds = 0
                )
            )
            verifyApk(context, target)
            emitProgress(onProgress,
                UpdateDownloadProgress(
                    stage = "ready",
                    operation = "校验通过，准备安装…",
                    percent = 100,
                    downloadedBytes = done,
                    totalBytes = finalTotal,
                    speedBps = 0,
                    etaSeconds = 0
                )
            )
            target
        } finally {
            conn.disconnect()
        }
    }

    /** 返回 true 表示已拉起系统安装器；false 表示需要先授权“安装未知应用”。 */
    fun install(context: Context, apk: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return false
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apk
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return true
    }

    private suspend fun emitProgress(
        onProgress: suspend (UpdateDownloadProgress) -> Unit,
        progress: UpdateDownloadProgress
    ) {
        withContext(Dispatchers.Main.immediate) { onProgress(progress) }
    }

    private fun openFollowing(urlText: String, context: Context): HttpURLConnection {
        var current = URL(urlText)
        for (i in 0 until 6) {
            val conn = (current.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "GBQlog-Android/${BuildConfig.VERSION_NAME}")
                setRequestProperty("Accept", "application/octet-stream, */*")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IllegalStateException("下载重定向缺少地址")
                current = URL(current, location)
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw IllegalStateException("下载失败（HTTP $code）")
            }
            return conn
        }
        throw IllegalStateException("下载重定向次数过多")
    }

    private fun verifyApk(context: Context, apk: File) {
        val head = ByteArray(2)
        apk.inputStream().use { it.read(head) }
        if (head[0] != 0x50.toByte() || head[1] != 0x4B.toByte()) {
            throw IllegalStateException("下载文件不是有效的 APK")
        }
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archive = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: throw IllegalStateException("无法解析下载的安装包")
        if (archive.packageName != context.packageName) {
            throw IllegalStateException("安装包包名与当前应用不一致，无法覆盖安装")
        }
        @Suppress("DEPRECATION")
        val installed = pm.getPackageInfo(context.packageName, flags)
        val currentDigests = signatureDigests(installed)
        val archiveDigests = signatureDigests(archive)
        if (currentDigests.isEmpty() || archiveDigests.isEmpty() || currentDigests != archiveDigests) {
            throw IllegalStateException("安装包签名与当前应用不一致，已取消安装")
        }
    }

    private fun signatureDigests(info: PackageInfo): Set<String> {
        val signatures: Array<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return emptySet()
            signing.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures ?: return emptySet()
        }
        return signatures.map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }.toSet()
    }
}
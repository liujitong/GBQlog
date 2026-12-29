package xyz.mlxkj.gbqlog.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import xyz.mlxkj.gbqlog.admin.BuildConfig
import xyz.mlxkj.gbqlog.admin.data.AppUpdater
import xyz.mlxkj.gbqlog.admin.data.Session
import xyz.mlxkj.gbqlog.admin.data.UpdateDownloadProgress
import xyz.mlxkj.gbqlog.admin.data.UpdateFormat
import xyz.mlxkj.gbqlog.admin.data.UpdateInfo

@Composable
fun ProfileScreen(session: Session, onLogout: () -> Unit) {
    var confirmLogout by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var updateChecking by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateError by remember { mutableStateOf("") }
    var updateHint by remember { mutableStateOf("") }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<UpdateDownloadProgress?>(null) }
    var apkFile by remember { mutableStateOf<File?>(null) }

    fun checkForUpdate() {
        if (updateChecking || downloading) return
        updateChecking = true
        updateError = ""
        updateHint = ""
        scope.launch {
            try {
                val info = AppUpdater.check()
                updateInfo = info
                progress = null
                apkFile = null
                if (info.ok == false) {
                    updateError = info.message ?: "暂时无法从 Git Release 获取更新信息"
                } else if (info.hasUpdate && !info.hasApk) {
                    updateError = "该版本的 Git Release 未提供 Android 安装包"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateError = e.message ?: "检查更新失败"
            } finally {
                updateChecking = false
            }
        }
    }

    fun startDownload() {
        val info = updateInfo ?: return
        if (downloading || !info.hasApk) return
        downloading = true
        updateError = ""
        updateHint = ""
        apkFile = null
        progress = UpdateDownloadProgress("download", "正在准备下载…", 0)
        scope.launch {
            try {
                val file = AppUpdater.downloadAndVerify(context, info) { p -> progress = p }
                apkFile = file
                val started = AppUpdater.install(context, file)
                if (started) {
                    progress = progress?.copy(stage = "ready", operation = "已打开系统安装器", percent = 100)
                } else {
                    progress = progress?.copy(stage = "ready", operation = "需要允许安装未知应用", percent = 100)
                    updateHint = "请允许 GBQlog 安装未知应用，返回后点击“安装更新”"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "下载更新失败"
                updateError = msg
                progress = UpdateDownloadProgress(
                    stage = "error",
                    operation = "更新失败：$msg",
                    percent = progress?.percent ?: 0,
                    downloadedBytes = progress?.downloadedBytes ?: 0,
                    totalBytes = progress?.totalBytes ?: 0
                )
            } finally {
                downloading = false
            }
        }
    }

    fun installDownloaded() {
        val file = apkFile ?: return
        try {
            val started = AppUpdater.install(context, file)
            updateHint = if (started) "" else "请允许 GBQlog 安装未知应用，返回后点击“安装更新”"
            if (started) {
                progress = progress?.copy(stage = "ready", operation = "已打开系统安装器", percent = 100)
            }
        } catch (e: Exception) {
            updateError = e.message ?: "无法启动系统安装器"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        ScreenHeader(title = "我的")
        AppCard {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = TealLight,
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = (session.user.displayName.ifBlank { "U" }).take(1).uppercase(),
                                color = Teal,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(Modifier.size(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = session.user.displayName.ifBlank { session.user.username.orEmpty().ifBlank { "未命名" } },
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = listOfNotNull(
                                session.user.username?.takeIf { it.isNotBlank() }?.let { "@$it" },
                                session.user.roleLabel
                            ).joinToString(" · "),
                            color = Muted,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        AppCard {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                InfoLine("服务器", session.serverUrl)
                InfoLine("应用版本", "v${BuildConfig.VERSION_NAME}")
            }
        }
        Spacer(Modifier.height(12.dp))
        AppCard {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("应用更新", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Ink)
                        Text(
                            "v${BuildConfig.VERSION_NAME} · 通过 Git Release 更新",
                            color = Muted,
                            fontSize = 12.sp
                        )
                    }
                    OutlinedButton(
                        onClick = { checkForUpdate() },
                        enabled = !updateChecking && !downloading,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        if (updateChecking) {
                            CircularProgressIndicator(
                                color = Teal,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Text("检查更新", color = Teal, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }

                if (updateError.isNotBlank()) {
                    Text(updateError, color = Danger, fontSize = 12.sp)
                }

                val info = updateInfo
                if (info != null && info.ok != false) {
                    if (info.hasUpdate) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(Line)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "发现新版本 v${info.latest}",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                    color = Ink
                                )
                                Text("更新源：${info.sourceLabel}", color = Muted, fontSize = 12.sp)
                            }
                            StatusChip("有新版本", warn = true)
                        }
                        if (!info.notes.isNullOrBlank()) {
                            Text(
                                info.notes.orEmpty(),
                                color = Muted,
                                fontSize = 12.sp,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val p = progress
                        if (p != null) {
                            UpdateProgressPanel(
                                progress = p,
                                downloading = downloading,
                                apkFile = apkFile,
                                onRetry = { startDownload() },
                                onInstall = { installDownloaded() }
                            )
                        } else if (info.hasApk) {
                            PrimaryButton(
                                text = "下载并安装",
                                onClick = { startDownload() },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = !downloading
                            )
                        }
                    } else {
                        Text("当前已是最新版本", color = Muted, fontSize = 13.sp)
                    }
                }
                if (updateHint.isNotBlank()) {
                    Text(updateHint, color = WarnText, fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        OutlinedButton(
            onClick = { confirmLogout = true },
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger)
        ) {
            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.size(8.dp))
            Text("退出登录", fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(20.dp))
    }

    if (confirmLogout) {
        ConfirmDialog(
            title = "退出登录",
            text = "将清除本机保存的登录令牌。",
            confirmText = "退出",
            danger = true,
            onConfirm = {
                confirmLogout = false
                onLogout()
            },
            onDismiss = { confirmLogout = false }
        )
    }
}

@Composable
private fun UpdateProgressPanel(
    progress: UpdateDownloadProgress,
    downloading: Boolean,
    apkFile: File?,
    onRetry: () -> Unit,
    onInstall: () -> Unit
) {
    val failed = progress.stage == "error"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = progress.operation,
                color = if (failed) Danger else Ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${progress.percent}%",
                color = if (failed) Danger else Teal,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
        }
        if (progress.totalBytes > 0) {
            LinearProgressIndicator(
                progress = { progress.percent.coerceIn(0, 100) / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = if (failed) Danger else Teal,
                trackColor = TealLight
            )
            val parts = buildList {
                add("${UpdateFormat.bytes(progress.downloadedBytes)} / ${UpdateFormat.bytes(progress.totalBytes)}")
                if (progress.speedBps > 0) add(UpdateFormat.speed(progress.speedBps))
                if (progress.stage == "download" && progress.etaSeconds >= 0) {
                    add("剩余 ${UpdateFormat.eta(progress.etaSeconds)}")
                }
            }
            Text(
                text = parts.joinToString(" · "),
                color = Muted,
                fontSize = 12.sp
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = Teal,
                trackColor = TealLight
            )
        }
        if (progress.stage == "ready" && apkFile != null) {
            PrimaryButton(
                text = "安装更新",
                onClick = onInstall,
                modifier = Modifier.fillMaxWidth(),
                enabled = !downloading
            )
        } else if (failed) {
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("重新下载", color = Teal, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Column {
        Text(label, color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(3.dp))
        Text(value, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}
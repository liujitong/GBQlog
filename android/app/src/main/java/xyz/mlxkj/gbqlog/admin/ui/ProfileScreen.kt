package xyz.mlxkj.gbqlog.admin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import xyz.mlxkj.gbqlog.admin.BuildConfig
import xyz.mlxkj.gbqlog.admin.data.AppSettings
import xyz.mlxkj.gbqlog.admin.data.AppUpdater
import xyz.mlxkj.gbqlog.admin.data.Logbook
import xyz.mlxkj.gbqlog.admin.data.OfflineStore
import xyz.mlxkj.gbqlog.admin.data.Session
import xyz.mlxkj.gbqlog.admin.data.UpdateDownloadProgress
import xyz.mlxkj.gbqlog.admin.data.UpdateFormat
import xyz.mlxkj.gbqlog.admin.data.UpdateInfo

private enum class ProfilePage { HOME, LOGBOOKS, SETTINGS }

@Composable
fun ProfileScreen(
    session: Session,
    settings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
    logbooks: List<Logbook>,
    loadingLogbooks: Boolean,
    logbookError: String,
    onRefreshLogbooks: () -> Unit,
    onLogbookUpdated: (Logbook) -> Unit,
    onLogout: () -> Unit
) {
    var page by remember { mutableStateOf(ProfilePage.HOME) }
    when (page) {
        ProfilePage.LOGBOOKS -> {
            LogbooksScreen(
                logbooks = logbooks,
                loading = loadingLogbooks,
                error = logbookError,
                onRefresh = onRefreshLogbooks,
                onLogbookUpdated = onLogbookUpdated,
                onBack = { page = ProfilePage.HOME }
            )
            return
        }
        ProfilePage.SETTINGS -> {
            SettingsPage(
                settings = settings,
                onSettingsChange = onSettingsChange,
                session = session,
                onBack = { page = ProfilePage.HOME }
            )
            return
        }
        ProfilePage.HOME -> Unit
    }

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

        // 日志簿与系统设置入口（底部导航固定为：活动 / 概览 / 日志 / QSL / 我的）
        AppCard {
            Column {
                MenuRow(
                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                    title = "日志簿管理",
                    subtitle = "${logbooks.size} 本日志 · ${logbooks.count { it.isPublic }} 本公开",
                    onClick = { page = ProfilePage.LOGBOOKS }
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(1.dp)
                        .background(Line)
                )
                MenuRow(
                    icon = Icons.Rounded.Palette,
                    title = "系统设置",
                    subtitle = "${settings.themeMode.label} · ${settings.accent.label} · 快速通联默认值",
                    onClick = { page = ProfilePage.SETTINGS }
                )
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

        // 应用更新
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
            text = "将清除本机保存的登录令牌；离线待同步记录按账号保存在本机，重新登录同一账号后仍可同步。",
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
private fun MenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(shape = RoundedCornerShape(12.dp), color = TealLight, modifier = Modifier.size(38.dp)) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = Teal, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.size(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Ink)
            Text(subtitle, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Subtle)
    }
}

@Composable
private fun SettingsPage(
    settings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
    session: Session,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    var powerInput by remember(settings.defaultPower) { mutableStateOf(settings.defaultPower) }
    var pendingCount by remember { mutableIntStateOf(OfflineStore.loadQueue().size) }
    var confirmClear by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Ink)
            }
            Text("系统设置", style = androidx.compose.material3.MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        }

        SectionLabel("外观")
        AppCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("主题模式", color = Muted, fontSize = 12.sp)
                    SegmentedTabs(
                        options = AppThemeMode.entries.map { SegmentOption(it.key, it.label) },
                        selected = settings.themeMode.key,
                        onSelect = { onSettingsChange(settings.copy(themeMode = AppThemeMode.fromKey(it))) }
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("主题色", color = Muted, fontSize = 12.sp)
                    AccentChoice.entries.toList().chunked(3).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { choice ->
                                val selected = settings.accent == choice
                                Surface(
                                    onClick = { onSettingsChange(settings.copy(accent = choice)) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) TealLight else SurfaceAlt,
                                    border = BorderStroke(1.dp, if (selected) Teal else Line)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(16.dp)
                                                .clip(CircleShape)
                                                .background(choice.primary)
                                        )
                                        Spacer(Modifier.size(6.dp))
                                        Text(
                                            choice.label,
                                            color = if (selected) Teal else Ink,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                        )
                                        if (selected) {
                                            Spacer(Modifier.size(2.dp))
                                            Icon(Icons.Rounded.Check, contentDescription = null, tint = Teal, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        SectionLabel("快速通联")
        AppCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppTextField(
                    value = powerInput,
                    onValueChange = { value ->
                        val filtered = value.filter { it.isDigit() || it == '.' }
                        powerInput = filtered
                        val num = filtered.toDoubleOrNull()
                        if (num != null && num > 0) {
                            onSettingsChange(settings.copy(defaultPower = filtered))
                        }
                    },
                    label = "默认发射功率（W）",
                    keyboardType = KeyboardType.Decimal
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("恢复网络后自动同步", fontWeight = FontWeight.Medium, fontSize = 14.sp, color = Ink)
                        Text("离线保存的通联在联网且进入活动页时自动上传", color = Muted, fontSize = 12.sp)
                    }
                    Switch(
                        checked = settings.autoSync,
                        onCheckedChange = { onSettingsChange(settings.copy(autoSync = it)) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccent,
                            checkedTrackColor = Teal,
                            uncheckedTrackColor = Line,
                            uncheckedBorderColor = Line
                        )
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        SectionLabel("离线数据")
        AppCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("待同步 QSO", fontWeight = FontWeight.Medium, fontSize = 14.sp, color = Ink)
                        Text("按服务器与账号隔离保存在本机，退登不会丢失", color = Muted, fontSize = 12.sp)
                    }
                    StatusChip("$pendingCount 条", active = pendingCount == 0, warn = pendingCount > 0)
                }
                if (pendingCount > 0) {
                    OutlinedButton(
                        onClick = { confirmClear = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Danger)
                    ) {
                        Text("清空待同步记录", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        SectionLabel("关于")
        AppCard {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                InfoLine("应用版本", "v${BuildConfig.VERSION_NAME}")
                InfoLine("当前服务器", session.serverUrl)
                Text(
                    "通用自建服务器客户端：不内置任何服务器地址、AppID 或签名凭据。",
                    color = Muted,
                    fontSize = 12.sp
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (confirmClear) {
        ConfirmDialog(
            title = "清空待同步记录",
            text = "将删除本机 $pendingCount 条尚未上传的通联，且无法恢复。",
            confirmText = "清空",
            danger = true,
            onConfirm = {
                OfflineStore.clearQueue()
                pendingCount = 0
                confirmClear = false
            },
            onDismiss = { confirmClear = false }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = Muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 6.dp)
    )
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
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package xyz.mlxkj.gbqlog.admin.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import xyz.mlxkj.gbqlog.admin.data.ApiException
import xyz.mlxkj.gbqlog.admin.data.AppSettings
import xyz.mlxkj.gbqlog.admin.data.GbqRepository
import xyz.mlxkj.gbqlog.admin.data.Logbook
import xyz.mlxkj.gbqlog.admin.data.OfflineStore
import xyz.mlxkj.gbqlog.admin.data.OfflineSync
import xyz.mlxkj.gbqlog.admin.data.PendingQso
import xyz.mlxkj.gbqlog.admin.data.PrecheckResult
import xyz.mlxkj.gbqlog.admin.data.Qso
import xyz.mlxkj.gbqlog.admin.data.QuickDraft
import xyz.mlxkj.gbqlog.admin.data.QuickQsoLogic
import xyz.mlxkj.gbqlog.admin.data.SettingsStore
import xyz.mlxkj.gbqlog.admin.data.Station
import xyz.mlxkj.gbqlog.admin.data.TimeUtils

private val UTC_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    .withZone(ZoneOffset.UTC)
private val LOCAL_TIME_FORMATTER = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

private fun isNetworkAvailable(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

private fun nowUtc(): String = UTC_FORMATTER.format(Instant.now())

@Composable
fun ActivityScreen(
    logbooks: List<Logbook>,
    selectedLogbookId: Long?,
    onSelectLogbook: (Long?) -> Unit,
    settings: AppSettings,
    refreshKey: Int
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }

    val activeLogbookId = selectedLogbookId ?: logbooks.firstOrNull()?.id
    val activeLogbook = logbooks.firstOrNull { it.id == activeLogbookId }

    val draft = remember { OfflineStore.loadDraft() }
    var stationId by remember { mutableStateOf<Long?>(draft?.stationId) }
    var stations by remember { mutableStateOf<List<Station>>(emptyList()) }
    var stationsCached by remember { mutableStateOf(false) }
    var callsign by remember { mutableStateOf(draft?.callsign.orEmpty()) }
    var band by remember { mutableStateOf(draft?.band?.takeIf { it in QuickQsoLogic.BANDS } ?: "20m") }
    var mode by remember { mutableStateOf(draft?.mode?.takeIf { it in QuickQsoLogic.MODES } ?: "SSB") }
    var freq by remember { mutableStateOf(draft?.freq?.takeIf { it.isNotBlank() } ?: QuickQsoLogic.defaultFreq("20m", "SSB")) }
    var power by remember { mutableStateOf(draft?.power?.takeIf { it.isNotBlank() } ?: settings.defaultPower) }
    var rstSent by remember { mutableStateOf(draft?.rstSent?.takeIf { it.isNotBlank() } ?: QuickQsoLogic.defaultRst("SSB")) }
    var rstRecv by remember { mutableStateOf(draft?.rstRecv?.takeIf { it.isNotBlank() } ?: QuickQsoLogic.defaultRst("SSB")) }
    var grid by remember { mutableStateOf(draft?.grid.orEmpty()) }
    var potaRef by remember { mutableStateOf(draft?.potaRef.orEmpty()) }
    var sotaRef by remember { mutableStateOf(draft?.sotaRef.orEmpty()) }
    var wwffRef by remember { mutableStateOf(draft?.wwffRef.orEmpty()) }
    var remark by remember { mutableStateOf(draft?.remark.orEmpty()) }
    var showMore by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }

    var online by remember { mutableStateOf(isNetworkAvailable(context)) }
    var utcText by remember { mutableStateOf(nowUtc()) }
    var localTime by remember { mutableStateOf(LOCAL_TIME_FORMATTER.format(Date())) }

    var recent by remember { mutableStateOf<List<Qso>>(emptyList()) }
    var recentCached by remember { mutableStateOf(false) }
    var recentTick by remember { mutableIntStateOf(0) }
    var pending: List<PendingQso> by remember { mutableStateOf(OfflineStore.loadQueue()) }
    var syncing by remember { mutableStateOf(false) }
    var syncStep by remember { mutableStateOf("") }
    var syncMessage by remember { mutableStateOf("") }

    var precheck by remember { mutableStateOf<PrecheckResult?>(null) }
    var precheckLoading by remember { mutableStateOf(false) }
    var precheckOffline by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            online = isNetworkAvailable(context)
            utcText = nowUtc()
            localTime = LOCAL_TIME_FORMATTER.format(Date())
            delay(1000)
        }
    }

    LaunchedEffect(Unit) {
        delay(350)
        try { focusRequester.requestFocus() } catch (_: Exception) { }
    }

    // 恢复/刷新本账号缓存，离线时仍可继续使用上次的日志簿、台站与最近通联
    LaunchedEffect(refreshKey, activeLogbookId) {
        if (activeLogbookId == null) return@LaunchedEffect
        try {
            val list = GbqRepository.stations()
            stations = list
            OfflineStore.cacheStations(list)
            stationsCached = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            stations = OfflineStore.cachedStations()
            stationsCached = stations.isNotEmpty()
        }
    }

    LaunchedEffect(activeLogbookId, stations, activeLogbook) {
        val valid = stations
        if (valid.isNotEmpty()) {
            val current = stationId
            if (current == null || valid.none { it.id == current }) {
                val preferred = activeLogbook?.stationId?.takeIf { id -> valid.any { it.id == id } }
                    ?: activeLogbook?.stationCallsign?.let { c -> valid.firstOrNull { it.callsign == c }?.id }
                stationId = preferred
            }
        }
    }

    LaunchedEffect(activeLogbookId, recentTick) {
        if (activeLogbookId == null) {
            recent = emptyList()
            return@LaunchedEffect
        }
        try {
            val page = GbqRepository.qsoPage(activeLogbookId, page = 1, size = 30)
            recent = page.records.orEmpty()
            OfflineStore.cacheRecentQso(activeLogbookId, recent)
            recentCached = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            recent = OfflineStore.cachedRecentQso(activeLogbookId)
            recentCached = true
        }
    }

    // 草稿自动保存：架台时误触返回/被系统杀进程也不丢正在输入的通联
    LaunchedEffect(
        activeLogbookId, stationId, callsign, band, mode, freq, power, rstSent, rstRecv,
        grid, potaRef, sotaRef, wwffRef, remark
    ) {
        delay(500)
        OfflineStore.saveDraft(
            QuickDraft(
                logbookId = activeLogbookId,
                stationId = stationId,
                callsign = callsign,
                band = band,
                mode = mode,
                freq = freq,
                power = power,
                rstSent = rstSent,
                rstRecv = rstRecv,
                grid = grid,
                potaRef = potaRef,
                sotaRef = sotaRef,
                wwffRef = wwffRef,
                remark = remark
            )
        )
    }

    val normalizedCall = QuickQsoLogic.normalizeCallsign(callsign)
    LaunchedEffect(normalizedCall, band, mode, activeLogbookId, online) {
        if (activeLogbookId == null || normalizedCall.length < 3) {
            precheck = null
            precheckLoading = false
            precheckOffline = false
            return@LaunchedEffect
        }
        precheck = null
        precheckLoading = true
        precheckOffline = !online
        try {
            delay(350)
            if (online) {
                val result = GbqRepository.precheck(activeLogbookId, normalizedCall, band, mode)
                if (normalizedCall == QuickQsoLogic.normalizeCallsign(callsign)) {
                    precheck = result
                }
            } else {
                precheck = PrecheckResult(
                    callsign = normalizedCall,
                    dupe = QuickQsoLogic.localDupe(recent, pending, normalizedCall, band, mode),
                    workedCount = QuickQsoLogic.localWorkedCount(recent, pending, normalizedCall)
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            precheckOffline = true
            precheck = PrecheckResult(
                callsign = normalizedCall,
                dupe = QuickQsoLogic.localDupe(recent, pending, normalizedCall, band, mode),
                workedCount = QuickQsoLogic.localWorkedCount(recent, pending, normalizedCall)
            )
        } finally {
            precheckLoading = false
        }
    }

    fun startSync(auto: Boolean = false) {
        if (syncing) return
        if (OfflineStore.loadQueue().isEmpty()) {
            if (!auto) syncMessage = "没有待同步的离线记录"
            return
        }
        syncing = true
        syncStep = "正在准备同步…"
        syncMessage = ""
        scope.launch {
            try {
                val result = OfflineSync.sync { step -> syncStep = step }
                pending = OfflineStore.loadQueue()
                syncMessage = result.message ?: if (result.synced > 0) "已同步 ${result.synced} 条离线通联" else ""
                if (result.synced > 0) recentTick++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                syncMessage = e.message ?: "同步失败"
            } finally {
                syncing = false
                syncStep = ""
            }
        }
    }

    LaunchedEffect(online, pending.size, settings.autoSync) {
        if (online && settings.autoSync && pending.isNotEmpty() && !syncing) {
            startSync(auto = true)
        }
    }

    fun selectBand(newBand: String) {
        if (newBand == band) return
        SettingsStore.saveBandFrequency(band, freq)
        band = newBand
        val saved = SettingsStore.bandFrequencies()[newBand]
        freq = saved ?: QuickQsoLogic.defaultFreq(newBand, mode)
    }

    fun selectMode(newMode: String) {
        if (newMode == mode) return
        val oldDefaultFreq = QuickQsoLogic.defaultFreq(band, mode)
        val oldDefaultRst = QuickQsoLogic.defaultRst(mode)
        mode = newMode
        if (freq.isBlank() || freq == oldDefaultFreq) freq = QuickQsoLogic.defaultFreq(band, newMode)
        if (rstSent.isBlank() || rstSent == oldDefaultRst) rstSent = QuickQsoLogic.defaultRst(newMode)
        if (rstRecv.isBlank() || rstRecv == oldDefaultRst) rstRecv = QuickQsoLogic.defaultRst(newMode)
    }

    fun clearAfterLog() {
        callsign = ""
        grid = ""
        potaRef = ""
        sotaRef = ""
        wwffRef = ""
        remark = ""
        precheck = null
        OfflineStore.clearDraft()
    }

    fun enqueueOffline(fields: Map<String, Any?>, call: String, prefix: String) {
        val item = PendingQso(
            logbookId = activeLogbookId ?: 0L,
            logbookTitle = activeLogbook?.title.orEmpty(),
            callsign = call,
            band = band,
            mode = mode,
            flag = precheck?.flag,
            country = precheck?.country,
            countryZh = precheck?.countryZh,
            subdivision = precheck?.subdivision,
            state = precheck?.state,
            fields = fields
        )
        pending = OfflineStore.enqueue(item)
        clearAfterLog()
        message = "$prefix（${pending.size} 条待同步）"
        error = ""
    }

    fun submit() {
        error = ""
        message = ""
        val logbookId = activeLogbookId
        if (logbookId == null) {
            error = "请先选择日志簿"
            return
        }
        val call = QuickQsoLogic.normalizeCallsign(callsign)
        if (!QuickQsoLogic.isValidCallsign(call)) {
            error = "请输入有效呼号（至少包含字母和数字）"
            return
        }
        val freqVal = freq.trim().replace(',', '.').toDoubleOrNull()
        if (freqVal == null || freqVal <= 0) {
            error = "请填写有效频率（MHz）"
            return
        }
        val powerVal = power.trim().replace(',', '.').toDoubleOrNull()
        if (powerVal == null || powerVal <= 0) {
            error = "请填写有效功率（W）"
            return
        }
        if (rstSent.isBlank() || rstRecv.isBlank()) {
            error = "请填写双方 RST"
            return
        }
        val fields = mutableMapOf<String, Any?>(
            "logbookId" to logbookId,
            "stationId" to stationId,
            "callsign" to call,
            "mode" to mode,
            "band" to band,
            "freqMhz" to freqVal,
            "txPower" to powerVal,
            "qsoTimeUtc" to nowUtc().replace(" ", "T"),
            "rstSent" to rstSent.trim().uppercase(Locale.ROOT),
            "rstRecv" to rstRecv.trim().uppercase(Locale.ROOT),
            "grid" to grid.trim().uppercase(Locale.ROOT).ifBlank { null },
            "potaRef" to potaRef.trim().uppercase(Locale.ROOT).ifBlank { null },
            "sotaRef" to sotaRef.trim().uppercase(Locale.ROOT).ifBlank { null },
            "wwffRef" to wwffRef.trim().uppercase(Locale.ROOT).ifBlank { null },
            "remark" to remark.trim().ifBlank { null },
            "qslSent" to "N",
            "qslRcvd" to "N"
        )
        SettingsStore.saveBandFrequency(band, freq)
        if (!online) {
            enqueueOffline(fields, call, "当前离线，已保存到待同步队列")
            return
        }
        saving = true
        scope.launch {
            try {
                val created = GbqRepository.createQso(logbookId, fields)
                OfflineStore.cacheRecentQso(logbookId, listOf(created))
                recent = (listOf(created) + recent.filter { it.id != created.id }).take(60)
                clearAfterLog()
                message = "已记录 ${created.callsign ?: call} · ${created.band ?: band} · ${created.mode ?: mode}"
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                recentTick++
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (e.code == 0 || e.code >= 500 || e.code == 401) {
                    enqueueOffline(fields, call, "网络异常，已保存到待同步队列")
                } else {
                    error = e.message ?: "保存失败"
                }
            } catch (e: Exception) {
                enqueueOffline(fields, call, "网络异常，已保存到待同步队列")
            } finally {
                saving = false
            }
        }
    }

    val stationOptions = remember(stations) {
        listOf("" to "自动（日志簿默认台站）") + stations.map {
            it.id.toString() to "${it.title} · ${it.callsign.orEmpty()}"
        }
    }
    val bandOptions = remember { QuickQsoLogic.BANDS.map { it to it } }
    val modeOptions = remember(mode) { (QuickQsoLogic.MODES + mode).distinct().map { it to it } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("活动", style = androidx.compose.material3.MaterialTheme.typography.titleLarge)
                Text(
                    "快速通联 · UTC $utcText · 本地 $localTime",
                    color = Muted,
                    fontSize = 12.sp
                )
            }
            IconButton(onClick = { recentTick++ }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = Muted)
            }
        }

        // 在线/离线与待同步状态
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusChip(if (online) "在线" else "离线模式", active = online, warn = !online)
            if (pending.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                StatusChip("${pending.size} 条待同步", warn = true)
            }
            if (settings.autoSync) {
                Spacer(Modifier.width(8.dp))
                Text("自动同步已开启", color = Subtle, fontSize = 11.sp)
            }
            Spacer(Modifier.weight(1f))
            if (pending.isNotEmpty()) {
                TextButton(onClick = { startSync() }, enabled = !syncing) {
                    if (syncing) {
                        CircularProgressIndicator(color = Teal, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(if (syncing) "同步中…" else "立即同步", color = Teal, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (syncing && syncStep.isNotBlank()) {
            Text(syncStep, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 4.dp))
        } else if (syncMessage.isNotBlank()) {
            Text(syncMessage, color = if (syncMessage.contains("失败") || syncMessage.contains("保留")) WarnText else SuccessText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 4.dp))
        }
        Spacer(Modifier.height(8.dp))

        // 日志簿 / 台站
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            Column(modifier = Modifier.weight(1f)) {
                Text("日志簿", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 2.dp, bottom = 5.dp))
                LogbookPicker(
                    logbooks = logbooks,
                    selectedId = activeLogbookId,
                    onSelect = { onSelectLogbook(it) }
                )
            }
            FormSelect(
                label = "台站",
                value = stationId?.toString() ?: "",
                options = stationOptions,
                onSelect = { stationId = it.toLongOrNull() },
                modifier = Modifier.weight(1f)
            )
        }
        if (stationsCached) {
            Text("台站列表来自本地缓存", color = Subtle, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(10.dp))

        // 波段 / 模式 / 频率 / 功率 -- Wavelog 风格：按波段记忆频率
        AppCard {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormSelect(
                        label = "波段",
                        value = band,
                        options = bandOptions,
                        onSelect = { selectBand(it) },
                        modifier = Modifier.weight(1f)
                    )
                    FormSelect(
                        label = "模式",
                        value = mode,
                        options = modeOptions,
                        onSelect = { selectMode(it) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QuickQsoLogic.FAVORITE_BANDS.forEach { b ->
                        Surface(
                            onClick = { selectBand(b) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (b == band) Teal else SurfaceAlt,
                            border = BorderStroke(1.dp, if (b == band) Teal else Line)
                        ) {
                            Text(
                                text = b,
                                color = if (b == band) OnAccent else Ink,
                                fontSize = 12.sp,
                                fontWeight = if (b == band) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppTextField(
                        value = freq,
                        onValueChange = { freq = it },
                        label = "频率 MHz",
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.weight(1f),
                        enabled = !saving
                    )
                    AppTextField(
                        value = power,
                        onValueChange = { power = it },
                        label = "功率 W",
                        keyboardType = KeyboardType.Decimal,
                        modifier = Modifier.weight(1f),
                        enabled = !saving
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        // 主呼号输入：N1MM Entry Window 风格，回车/完成即记录并聚焦下一通
        AppCard {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("对方呼号", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 2.dp))
                OutlinedTextField(
                    value = callsign,
                    onValueChange = {
                        callsign = QuickQsoLogic.normalizeCallsign(it)
                        error = ""
                        message = ""
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                    singleLine = true,
                    enabled = !saving,
                    textStyle = TextStyle(fontWeight = FontWeight.Bold, fontSize = 26.sp, color = Ink),
                    placeholder = { Text("例如 BG2GBQ / JA1XYZ", color = Subtle, fontSize = 18.sp) },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Teal,
                        unfocusedBorderColor = Line,
                        cursorColor = Teal,
                        focusedTextColor = Ink,
                        unfocusedTextColor = Ink,
                        focusedContainerColor = CardBg,
                        unfocusedContainerColor = CardBg
                    )
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (normalizedCall.length >= 3) {
                        if (precheckLoading) {
                            CircularProgressIndicator(color = Teal, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("查询 DXCC 与查重…", color = Muted, fontSize = 12.sp)
                        } else {
                            val p = precheck
                            if (p != null) {
                                CallsignWithDxcc(
                                    callsign = null,
                                    flag = p.flag,
                                    country = p.countryLabel.takeIf { it.isNotBlank() },
                                    region = p.regionLabel.takeIf { it.isNotBlank() },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    } else {
                        Text("输入呼号自动显示旗帜、DXCC 与省份/呼号区", color = Subtle, fontSize = 12.sp)
                    }
                }

                val p = precheck
                if (p != null && normalizedCall.length >= 3) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (p.dupe) {
                            StatusChip("重复：同波段同模式已通联", warn = true)
                        } else if (!precheckLoading) {
                            StatusChip("本日志未通联 / 无重复", active = true)
                        }
                        if (p.workedCount > 0) {
                            StatusChip("历史 ${p.workedCount} 次")
                        }
                        if (precheckOffline) {
                            StatusChip("离线：本地查重", warn = true)
                        }
                    }
                    if (p.dupe) {
                        val last = p.lastQso
                        val lastText = if (last != null) {
                            listOfNotNull(
                                last["band"]?.toString(),
                                last["mode"]?.toString(),
                                last["qsoTimeUtc"]?.toString()?.let { TimeUtils.formatLocal(it) }
                            ).joinToString(" · ")
                        } else ""
                        Text(
                            "提示：仍然可以记录（如比赛/补录），记录后按普通通联保存。" + if (lastText.isNotBlank()) " 最近一次：$lastText" else "",
                            color = WarnText,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        // RST + 可展开扩展字段
        AppCard {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppTextField(
                        value = rstSent,
                        onValueChange = { rstSent = it.uppercase(Locale.ROOT) },
                        label = "我方 RST",
                        enabled = !saving,
                        modifier = Modifier.weight(1f)
                    )
                    AppTextField(
                        value = rstRecv,
                        onValueChange = { rstRecv = it.uppercase(Locale.ROOT) },
                        label = "对方 RST",
                        enabled = !saving,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("更多字段（网格 / 公园 / 山峰 / 备注）", color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showMore = !showMore }) {
                        Text(if (showMore) "收起" else "展开", color = Teal, fontSize = 12.sp)
                        Icon(if (showMore) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = Teal)
                    }
                }
                if (showMore) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AppTextField(
                            value = grid,
                            onValueChange = { grid = it.uppercase(Locale.ROOT) },
                            label = "网格（Maidenhead）",
                            enabled = !saving,
                            modifier = Modifier.weight(1f)
                        )
                        AppTextField(
                            value = potaRef,
                            onValueChange = { potaRef = it.uppercase(Locale.ROOT) },
                            label = "POTA 参考",
                            enabled = !saving,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AppTextField(
                            value = sotaRef,
                            onValueChange = { sotaRef = it.uppercase(Locale.ROOT) },
                            label = "SOTA 参考",
                            enabled = !saving,
                            modifier = Modifier.weight(1f)
                        )
                        AppTextField(
                            value = wwffRef,
                            onValueChange = { wwffRef = it.uppercase(Locale.ROOT) },
                            label = "WWFF 参考",
                            enabled = !saving,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    AppTextField(
                        value = remark,
                        onValueChange = { remark = it },
                        label = "备注",
                        enabled = !saving,
                        singleLine = false
                    )
                }
            }
        }

        if (error.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Danger, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(error, color = Danger, fontSize = 13.sp)
            }
        }
        if (message.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = SuccessText, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(message, color = SuccessText, fontSize = 13.sp)
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PrimaryButton(
                text = if (dupeForButton(precheck)) "仍然记录并继续" else "记录并继续",
                onClick = { submit() },
                modifier = Modifier.weight(1f),
                loading = saving,
                enabled = activeLogbookId != null
            )
            TextButton(
                onClick = {
                    callsign = ""
                    grid = ""
                    potaRef = ""
                    sotaRef = ""
                    wwffRef = ""
                    remark = ""
                    error = ""
                    message = ""
                    precheck = null
                    OfflineStore.clearDraft()
                },
                enabled = !saving
            ) {
                Text("清空", color = Muted, fontSize = 13.sp)
            }
        }
        Text(
            "回车/完成直接记录并清空呼号，保留波段、模式与频率；离线时自动保存在本机，恢复网络后自动或手动同步。",
            color = Subtle,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 12.dp)
        )

        if (pending.isNotEmpty()) {
            SectionTitle("待同步离线记录", "${pending.size} 条")
            pending.forEach { item ->
                PendingQsoCard(item = item, onDelete = {
                    pending = OfflineStore.removePending(item.id)
                    syncMessage = "已删除 1 条待同步记录"
                })
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(4.dp))
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("最近通联", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Ink, modifier = Modifier.weight(1f))
            if (recentCached) Text("本地缓存", color = Subtle, fontSize = 11.sp)
        }
        Spacer(Modifier.height(8.dp))
        if (recent.isEmpty()) {
            Text("暂无最近通联记录", color = Subtle, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp))
        } else {
            recent.take(8).forEach { q ->
                AppCard {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CallsignWithDxcc(
                                callsign = q.callsign,
                                flag = q.flag,
                                country = q.countryLabel.takeIf { it != "—" },
                                region = q.regionLabel,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(TimeUtils.formatLocal(q.qsoTimeUtc), color = Muted, fontSize = 11.sp)
                        }
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "${q.band.orEmpty().ifBlank { "—" }} · ${q.mode.orEmpty().ifBlank { "—" }}" +
                                (q.freqMhz?.let { " · ${formatNumber(it)} MHz" } ?: ""),
                            color = Muted,
                            fontSize = 12.sp
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

private fun dupeForButton(precheck: PrecheckResult?): Boolean = precheck?.dupe == true

@Composable
private fun SectionTitle(title: String, trailing: String = "") {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Ink, modifier = Modifier.weight(1f))
        if (trailing.isNotBlank()) Text(trailing, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun PendingQsoCard(item: PendingQso, onDelete: () -> Unit) {
    AppCard {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                CallsignWithDxcc(
                    callsign = item.callsign.ifBlank { "—" },
                    flag = item.flag,
                    country = item.countryZh?.takeIf { it.isNotBlank() } ?: item.country?.takeIf { it.isNotBlank() },
                    region = item.subdivision?.takeIf { it.isNotBlank() } ?: item.state?.takeIf {
                        it.isNotBlank() && !it.equals(item.country, true) && !it.equals(item.countryZh, true)
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    listOfNotNull(
                        item.band,
                        item.mode,
                        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(item.createdAt))
                    ).joinToString(" · "),
                    color = Muted,
                    fontSize = 12.sp
                )
                if (!item.lastError.isNullOrBlank()) {
                    Text("上次失败：${item.lastError}", color = Danger, fontSize = 11.sp)
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除待同步记录", tint = Muted, modifier = Modifier.size(20.dp))
            }
        }
    }
}
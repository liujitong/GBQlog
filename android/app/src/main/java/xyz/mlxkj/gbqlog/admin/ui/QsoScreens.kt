@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package xyz.mlxkj.gbqlog.admin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import xyz.mlxkj.gbqlog.admin.data.GbqRepository
import xyz.mlxkj.gbqlog.admin.data.LocalDateTimeParts
import xyz.mlxkj.gbqlog.admin.data.Logbook
import xyz.mlxkj.gbqlog.admin.data.Qso
import xyz.mlxkj.gbqlog.admin.data.TimeUtils
import xyz.mlxkj.gbqlog.admin.data.qslRcvdText
import xyz.mlxkj.gbqlog.admin.data.qslStatusText
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

private val BANDS = listOf("160m", "80m", "60m", "40m", "30m", "20m", "17m", "15m", "12m", "10m", "6m", "2m", "70cm")
private val MODES = listOf("FT8", "FT4", "SSB", "CW", "FM", "AM", "RTTY", "PSK31", "JS8", "MFSK", "SSTV")
private val QSL_SENT_OPTIONS = listOf("N" to "未寄出", "Y" to "已寄出", "R" to "已请求", "Q" to "已排队", "I" to "无需寄出")
private val QSL_RCVD_OPTIONS = listOf("N" to "未收到", "Y" to "已收到", "R" to "已索卡")

@Composable
fun QsoScreen(
    logbooks: List<Logbook>,
    selectedLogbookId: Long?,
    onSelectLogbook: (Long?) -> Unit,
    refreshKey: Int
) {
    var creating by remember { mutableStateOf(false) }
    var editingQso by remember { mutableStateOf<Qso?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    val activeLogbookId = selectedLogbookId ?: logbooks.firstOrNull()?.id
    if (creating || editingQso != null) {
        val targetId = editingQso?.logbookId ?: activeLogbookId
        if (targetId != null) {
            QsoEditorScreen(
                logbookId = targetId,
                original = editingQso,
                onBack = { creating = false; editingQso = null },
                onSaved = {
                    creating = false
                    editingQso = null
                    reloadKey++
                }
            )
            return
        }
    }

    var keywordInput by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    var band by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(1) }
    var rows by remember { mutableStateOf<List<Qso>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(activeLogbookId, keyword, band, mode, retry, reloadKey) {
        if (activeLogbookId == null) {
            rows = emptyList()
            total = 0
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = ""
        page = 1
        try {
            val result = GbqRepository.qsoPage(activeLogbookId, keyword, band, mode, 1, 30)
            rows = result.records.orEmpty()
            total = result.total.toInt()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "加载失败"
            rows = emptyList()
            total = 0
        } finally {
            loading = false
        }
    }

    fun loadMore() {
        val id = activeLogbookId ?: return
        if (loadingMore || rows.size >= total) return
        loadingMore = true
        scope.launch {
            try {
                val next = page + 1
                val result = GbqRepository.qsoPage(id, keyword, band, mode, next, 30)
                rows = rows + result.records.orEmpty()
                total = result.total.toInt()
                page = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "加载更多失败"
            } finally {
                loadingMore = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        ScreenHeader(
            title = "通联日志",
            onRefresh = { retry++ },
            actions = {
                IconButton(onClick = { if (activeLogbookId != null) creating = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = "新增通联", tint = Teal)
                }
            }
        )
        LogbookPicker(
            logbooks = logbooks,
            selectedId = activeLogbookId,
            onSelect = { onSelectLogbook(it) }
        )
        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            AppTextField(
                value = keywordInput,
                onValueChange = { keywordInput = it },
                label = "搜索呼号",
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = { keyword = keywordInput.trim() }) {
                Text("查询", color = Teal, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterDropdown(
                label = "波段",
                currentLabel = band ?: "全部波段",
                options = listOf<Pair<String?, String>>(null to "全部波段") + BANDS.map { it to it },
                onSelect = { band = it },
                modifier = Modifier.weight(1f)
            )
            FilterDropdown(
                label = "模式",
                currentLabel = mode ?: "全部模式",
                options = listOf<Pair<String?, String>>(null to "全部模式") + MODES.map { it to it },
                onSelect = { mode = it },
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))

        when {
            activeLogbookId == null -> EmptyState("暂无可用日志簿")
            loading -> LoadingBox()
            error.isNotBlank() && rows.isEmpty() -> ErrorCard(error, onRetry = { retry++ })
            rows.isEmpty() -> EmptyState("暂无通联记录")
            else -> {
                Text("共 $total 条", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(rows, key = { _, item -> item.id }) { _, qso ->
                        QsoCard(qso = qso, onClick = { editingQso = qso })
                    }
                    if (error.isNotBlank()) {
                        item { ErrorCard(error, onRetry = { loadMore() }) }
                    }
                    if (rows.size < total) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                TextButton(onClick = { loadMore() }, enabled = !loadingMore) {
                                    Text(if (loadingMore) "加载中..." else "加载更多", color = Teal, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        }
    }
}

@Composable
private fun QsoCard(qso: Qso, onClick: () -> Unit) {
    AppCard(onClick = onClick) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = qso.callsign.orEmpty().ifBlank { "—" },
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = TimeUtils.formatLocal(qso.qsoTimeUtc),
                    color = Muted,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${qso.countryLabel} · ${qso.band.orEmpty().ifBlank { "—" }} · ${qso.mode.orEmpty().ifBlank { "—" }}" +
                    (qso.freqMhz?.let { " · ${formatNumber(it)} MHz" } ?: ""),
                color = Muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusChip("RST ${qso.rstSent.orEmpty().ifBlank { "—" }}/${qso.rstRecv.orEmpty().ifBlank { "—" }}")
                StatusChip("发卡 ${qslStatusText(qso.qslSent)}", active = qso.qslSent == "Y")
                StatusChip("收卡 ${qslRcvdText(qso.qslRcvd)}", active = qso.qslRcvd == "Y")
                if (qso.isConfirmed) StatusChip("已确认", active = true)
            }
        }
    }
}

@Composable
private fun FilterDropdown(
    label: String,
    currentLabel: String,
    options: List<Pair<String?, String>>,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = Color.White,
            border = BorderStroke(1.dp, Line)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(currentLabel, fontSize = 13.sp, color = Ink, modifier = Modifier.weight(1f), maxLines = 1)
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = label, tint = Muted)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text, fontWeight = if (value == null && currentLabel == text) FontWeight.Bold else FontWeight.Normal) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    }
                )
            }
        }
    }
}

@Composable
fun FormSelect(
    label: String,
    value: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    allowEmpty: Boolean = false
) {
    var expanded by remember { mutableStateOf(false) }
    val display = options.firstOrNull { it.first == value }?.second ?: value.ifBlank { "未选择" }
    Column(modifier = modifier) {
        Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 2.dp, bottom = 5.dp))
        Box {
            Surface(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = Color.White,
                border = BorderStroke(1.dp, Line)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(display, fontSize = 14.sp, color = Ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = label, tint = Muted)
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                if (allowEmpty) {
                    DropdownMenuItem(
                        text = { Text("自动") },
                        onClick = { expanded = false; onSelect("") }
                    )
                }
                options.forEach { (v, text) ->
                    DropdownMenuItem(
                        text = { Text(text, fontWeight = if (v == value) FontWeight.Bold else FontWeight.Normal) },
                        onClick = { expanded = false; onSelect(v) }
                    )
                }
            }
        }
    }
}

@Composable
private fun QsoEditorScreen(
    logbookId: Long,
    original: Qso?,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    BackHandler(onBack = onBack)
    val startParts = remember(original) { TimeUtils.utcToLocalParts(original?.qsoTimeUtc) }
    var callsign by remember { mutableStateOf(original?.callsign.orEmpty()) }
    var mode by remember { mutableStateOf(original?.mode?.takeIf { it.isNotBlank() } ?: "SSB") }
    var band by remember { mutableStateOf(original?.band.orEmpty()) }
    var freq by remember { mutableStateOf(original?.freqMhz?.let { formatNumber(it) }.orEmpty()) }
    var power by remember { mutableStateOf(original?.txPower?.let { formatNumber(it) } ?: "100") }
    var rstSent by remember { mutableStateOf(original?.rstSent?.takeIf { it.isNotBlank() } ?: "59") }
    var rstRecv by remember { mutableStateOf(original?.rstRecv?.takeIf { it.isNotBlank() } ?: "59") }
    var grid by remember { mutableStateOf(original?.grid.orEmpty()) }
    var qth by remember { mutableStateOf(original?.qth.orEmpty()) }
    var qsoName by remember { mutableStateOf(original?.name.orEmpty()) }
    var email by remember { mutableStateOf(original?.email.orEmpty()) }
    var notes by remember { mutableStateOf(original?.notes.orEmpty()) }
    var qslSent by remember { mutableStateOf(original?.qslSent?.takeIf { it.isNotBlank() } ?: "N") }
    var qslRcvd by remember { mutableStateOf(original?.qslRcvd?.takeIf { it.isNotBlank() } ?: "N") }
    var parts by remember { mutableStateOf(startParts) }
    var showDate by remember { mutableStateOf(false) }
    var showTime by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val modeOptions = remember(mode) {
        (MODES + mode).filter { it.isNotBlank() }.distinct().map { it to it }
    }
    val bandOptions = remember(band) {
        (BANDS + band).filter { it.isNotBlank() }.distinct().map { it to it }
    }

    fun save() {
        error = ""
        val call = callsign.trim().uppercase()
        if (call.isBlank()) {
            error = "请填写对方呼号"
            return
        }
        val freqVal = freq.trim().toDoubleOrNull()
        if (freqVal == null || freqVal <= 0) {
            error = "请填写有效的频率"
            return
        }
        val powerVal = power.trim().toDoubleOrNull()
        if (powerVal == null || powerVal <= 0) {
            error = "请填写有效的功率"
            return
        }
        if (rstSent.isBlank() || rstRecv.isBlank()) {
            error = "请填写 RST"
            return
        }
        val utc = TimeUtils.pickerToUtc(parts.year, parts.month0, parts.day, parts.hour, parts.minute)
        val fields = mutableMapOf<String, Any?>(
            "logbookId" to logbookId,
            "callsign" to call,
            "mode" to mode,
            "band" to band.trim().ifBlank { null },
            "freqMhz" to freqVal,
            "txPower" to powerVal,
            "qsoTimeUtc" to utc,
            "rstSent" to rstSent.trim(),
            "rstRecv" to rstRecv.trim(),
            "grid" to grid.trim().uppercase().ifBlank { null },
            "qth" to qth.trim().ifBlank { null },
            "name" to qsoName.trim().ifBlank { null },
            "email" to email.trim().ifBlank { null },
            "notes" to notes.trim().ifBlank { null },
            "qslSent" to qslSent,
            "qslRcvd" to qslRcvd
        )
        saving = true
        scope.launch {
            try {
                if (original == null) {
                    GbqRepository.createQso(logbookId, fields)
                } else {
                    GbqRepository.updateQso(original, fields)
                }
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "保存失败"
            } finally {
                saving = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Ink)
            }
            Text(
                text = if (original == null) "新增通联" else "编辑通联",
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                modifier = Modifier.weight(1f)
            )
            if (original != null) {
                IconButton(onClick = { confirmDelete = true }, enabled = !deleting) {
                    Icon(Icons.Rounded.Delete, contentDescription = "删除", tint = Danger)
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AppTextField(
                value = callsign,
                onValueChange = { callsign = it.uppercase(Locale.ROOT) },
                label = "对方呼号",
                enabled = !saving
            )

            Column {
                Text("通联时间（本地）", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 2.dp, bottom = 5.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        onClick = { showDate = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, Line)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%04d-%02d-%02d", parts.year, parts.month0 + 1, parts.day),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                            fontSize = 14.sp
                        )
                    }
                    Surface(
                        onClick = { showTime = true },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, Line)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%02d:%02d", parts.hour, parts.minute),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                            fontSize = 14.sp
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FormSelect(
                    label = "模式",
                    value = mode,
                    options = modeOptions,
                    onSelect = { mode = it },
                    modifier = Modifier.weight(1f)
                )
                FormSelect(
                    label = "波段",
                    value = band,
                    options = bandOptions,
                    onSelect = { band = it },
                    modifier = Modifier.weight(1f),
                    allowEmpty = true
                )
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

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(
                    value = rstSent,
                    onValueChange = { rstSent = it },
                    label = "我方 RST",
                    modifier = Modifier.weight(1f),
                    enabled = !saving
                )
                AppTextField(
                    value = rstRecv,
                    onValueChange = { rstRecv = it },
                    label = "对方 RST",
                    modifier = Modifier.weight(1f),
                    enabled = !saving
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(
                    value = grid,
                    onValueChange = { grid = it.uppercase(Locale.ROOT) },
                    label = "网格",
                    modifier = Modifier.weight(1f),
                    enabled = !saving
                )
                AppTextField(
                    value = qth,
                    onValueChange = { qth = it },
                    label = "QTH",
                    modifier = Modifier.weight(1f),
                    enabled = !saving
                )
            }

            AppTextField(
                value = qsoName,
                onValueChange = { qsoName = it },
                label = "对方姓名",
                enabled = !saving
            )
            AppTextField(
                value = email,
                onValueChange = { email = it },
                label = "邮箱",
                keyboardType = KeyboardType.Email,
                enabled = !saving
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FormSelect(
                    label = "发卡状态",
                    value = qslSent,
                    options = QSL_SENT_OPTIONS,
                    onSelect = { qslSent = it },
                    modifier = Modifier.weight(1f)
                )
                FormSelect(
                    label = "收卡状态",
                    value = qslRcvd,
                    options = QSL_RCVD_OPTIONS,
                    onSelect = { qslRcvd = it },
                    modifier = Modifier.weight(1f)
                )
            }

            AppTextField(
                value = notes,
                onValueChange = { notes = it },
                label = "备注",
                singleLine = false,
                enabled = !saving
            )

            if (error.isNotBlank()) {
                Text(error, color = Danger, fontSize = 13.sp)
            }
            Spacer(Modifier.height(4.dp))
        }

        PrimaryButton(
            text = "保存",
            onClick = { save() },
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            loading = saving
        )
    }

    if (showDate) {
        QsoDatePickerDialog(
            initial = parts,
            onPick = { y, m, d ->
                parts = parts.copy(year = y, month0 = m, day = d)
                showDate = false
            },
            onDismiss = { showDate = false }
        )
    }
    if (showTime) {
        QsoTimePickerDialog(
            initial = parts,
            onPick = { h, min ->
                parts = parts.copy(hour = h, minute = min)
                showTime = false
            },
            onDismiss = { showTime = false }
        )
    }
    if (confirmDelete && original != null) {
        ConfirmDialog(
            title = "删除通联",
            text = "删除 ${original.callsign.orEmpty()} 这条通联记录？",
            confirmText = "删除",
            danger = true,
            onConfirm = {
                confirmDelete = false
                deleting = true
                error = ""
                scope.launch {
                    try {
                        GbqRepository.deleteQso(original.id)
                        onSaved()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: "删除失败"
                    } finally {
                        deleting = false
                    }
                }
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

@Composable
private fun QsoDatePickerDialog(
    initial: LocalDateTimeParts,
    onPick: (Int, Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        set(initial.year, initial.month0, initial.day, 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val state = rememberDatePickerState(initialSelectedDateMillis = utc)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val millis = state.selectedDateMillis ?: utc
                val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = millis }
                onPick(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
            }) { Text("确定", color = Teal, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = Muted) }
        }
    ) {
        DatePicker(state = state)
    }
}

@Composable
private fun QsoTimePickerDialog(
    initial: LocalDateTimeParts,
    onPick: (Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val state = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = true
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择时间", fontWeight = FontWeight.Bold) },
        text = {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(state = state)
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(state.hour, state.minute) }) {
                Text("确定", color = Teal, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = Muted) }
        }
    )
}

fun formatNumber(value: Double): String {
    return if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
}
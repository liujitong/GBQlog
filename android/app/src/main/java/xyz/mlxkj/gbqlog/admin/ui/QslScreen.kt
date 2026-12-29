package xyz.mlxkj.gbqlog.admin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import xyz.mlxkj.gbqlog.admin.data.GbqRepository
import xyz.mlxkj.gbqlog.admin.data.Logbook
import xyz.mlxkj.gbqlog.admin.data.QslCard
import xyz.mlxkj.gbqlog.admin.data.ReceivedItem
import xyz.mlxkj.gbqlog.admin.data.TimeUtils
import xyz.mlxkj.gbqlog.admin.data.cardStatusText
import xyz.mlxkj.gbqlog.admin.data.qslStatusText
import xyz.mlxkj.gbqlog.admin.data.viaText

@Composable
fun QslScreen(
    logbooks: List<Logbook>,
    selectedLogbookId: Long?,
    onSelectLogbook: (Long?) -> Unit,
    refreshKey: Int
) {
    val activeLogbookId = selectedLogbookId ?: logbooks.firstOrNull()?.id
    var tab by remember { mutableStateOf("out") }
    var keywordInput by remember { mutableStateOf("") }
    var keyword by remember { mutableStateOf("") }
    var outRows by remember { mutableStateOf<List<QslCard>>(emptyList()) }
    var inRows by remember { mutableStateOf<List<ReceivedItem>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var updatingId by remember { mutableStateOf<Long?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<QslCard?>(null) }
    var detailOut by remember { mutableStateOf<QslCard?>(null) }
    var detailIn by remember { mutableStateOf<ReceivedItem?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(activeLogbookId, tab, keyword, retry, refreshKey, reloadKey) {
        if (activeLogbookId == null) {
            outRows = emptyList()
            inRows = emptyList()
            total = 0
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = ""
        page = 1
        try {
            if (tab == "out") {
                val res = GbqRepository.qslPage(activeLogbookId, keyword, 1, 30)
                outRows = res.records.orEmpty()
                total = res.total.toInt()
            } else {
                val res = GbqRepository.receivedPage(activeLogbookId, keyword, 1, 30)
                inRows = res.records.orEmpty()
                total = res.total.toInt()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "加载失败"
            outRows = emptyList()
            inRows = emptyList()
            total = 0
        } finally {
            loading = false
        }
    }

    fun loadMore() {
        val id = activeLogbookId ?: return
        val currentSize = if (tab == "out") outRows.size else inRows.size
        if (loadingMore || currentSize >= total) return
        loadingMore = true
        scope.launch {
            try {
                val next = page + 1
                if (tab == "out") {
                    val res = GbqRepository.qslPage(id, keyword, next, 30)
                    outRows = outRows + res.records.orEmpty()
                    total = res.total.toInt()
                } else {
                    val res = GbqRepository.receivedPage(id, keyword, next, 30)
                    inRows = inRows + res.records.orEmpty()
                    total = res.total.toInt()
                }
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

    fun runAction(id: Long, block: suspend () -> Unit) {
        if (updatingId != null) return
        updatingId = id
        scope.launch {
            try {
                block()
                reloadKey++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "操作失败"
            } finally {
                updatingId = null
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        ScreenHeader(
            title = "QSL 收发",
            onRefresh = { retry++ },
            actions = {
                IconButton(onClick = { if (activeLogbookId != null) showCreate = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = "新增寄卡", tint = Teal)
                }
            }
        )
        LogbookPicker(logbooks, activeLogbookId, onSelect = { onSelectLogbook(it) })
        Spacer(Modifier.height(10.dp))
        SegmentedTabs(
            options = listOf(SegmentOption("out", "寄卡"), SegmentOption("in", "收卡")),
            selected = tab,
            onSelect = {
                tab = it
                keyword = ""
                keywordInput = ""
            }
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppTextField(
                value = keywordInput,
                onValueChange = { keywordInput = it },
                label = "搜索呼号 / 卡片号",
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            TextButton(onClick = { keyword = keywordInput.trim() }) {
                Text("查询", color = Teal, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(8.dp))

        val currentEmpty = if (tab == "out") outRows.isEmpty() else inRows.isEmpty()
        when {
            activeLogbookId == null -> EmptyState("暂无可用日志簿")
            loading -> LoadingBox()
            error.isNotBlank() && currentEmpty -> ErrorCard(error, onRetry = { retry++ })
            tab == "out" && outRows.isEmpty() -> EmptyState("暂无寄卡记录")
            tab == "in" && inRows.isEmpty() -> EmptyState("暂无收卡记录")
            else -> {
                Text("共 $total 条", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (tab == "out") {
                        items(outRows, key = { it.id }) { card ->
                            OutCardItem(
                                card = card,
                                busy = updatingId == card.id,
                                onClick = { detailOut = card },
                                onAction = { status -> runAction(card.id) { GbqRepository.qslAction(card.id, status) } },
                                onDelete = { deleteTarget = card }
                            )
                        }
                    } else {
                        items(inRows, key = { "${it.kind}-${it.id}" }) { item ->
                            ReceivedCardItem(
                                item = item,
                                busy = updatingId == item.id,
                                onClick = { detailIn = item },
                                onToggle = {
                                    runAction(item.id) {
                                        GbqRepository.updateQsoReceived(item.id, !item.received, item.qslRcvdVia)
                                    }
                                }
                            )
                        }
                    }
                    if (error.isNotBlank()) {
                        item { ErrorCard(error, onRetry = null) }
                    }
                    val size = if (tab == "out") outRows.size else inRows.size
                    if (size < total) {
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

    if (showCreate && activeLogbookId != null) {
        CreateOutCardDialog(
            logbookId = activeLogbookId,
            onDismiss = { showCreate = false },
            onCreated = {
                showCreate = false
                reloadKey++
            }
        )
    }

    val target = deleteTarget
    if (target != null) {
        ConfirmDialog(
            title = "删除卡片",
            text = "删除卡片 ${target.qslNo.orEmpty()}（${target.contactCallsign.orEmpty()}）？",
            confirmText = "删除",
            danger = true,
            onConfirm = {
                deleteTarget = null
                runAction(target.id) { GbqRepository.deleteQsl(target.id) }
            },
            onDismiss = { deleteTarget = null }
        )
    }

    if (detailOut != null || detailIn != null) {
        QslDetailDialog(
            outCard = detailOut,
            inItem = detailIn,
            onDismiss = {
                detailOut = null
                detailIn = null
            }
        )
    }
}

@Composable
private fun OutCardItem(
    card: QslCard,
    busy: Boolean,
    onClick: () -> Unit,
    onAction: (String) -> Unit,
    onDelete: () -> Unit
) {
    AppCard(onClick = onClick) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CallsignWithDxcc(
                    callsign = card.displayCall,
                    flag = card.displayFlag,
                    country = card.displayCountry,
                    region = card.displayRegion,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                StatusChip(
                    text = cardStatusText(card.status),
                    active = card.status == "SIGNED",
                    warn = card.status == "PENDING" || card.status == "QUEUED"
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = "卡片 ${card.qslNo.orEmpty().ifBlank { "—" }} · ${viaText(card.qslVia)}",
                color = Muted,
                fontSize = 12.sp
            )
            val qso = card.qso
            if (qso != null) {
                Text(
                    text = "${qso.band.orEmpty().ifBlank { "—" }} · ${qso.mode.orEmpty().ifBlank { "—" }} · ${TimeUtils.formatLocal(qso.qsoTimeUtc)}",
                    color = Muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 3.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!card.note.isNullOrBlank()) {
                Text(
                    text = card.note,
                    color = Muted,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (card.status) {
                    "PENDING" -> {
                        ActionText("排期") { onAction("QUEUED") }
                        ActionText("已寄出") { onAction("SENT") }
                        ActionText("忽略") { onAction("IGNORED") }
                    }
                    "QUEUED" -> {
                        ActionText("已寄出") { onAction("SENT") }
                        ActionText("忽略") { onAction("IGNORED") }
                    }
                    "SENT" -> ActionText("标记签收") { onAction("SIGNED") }
                }
                Spacer(Modifier.weight(1f))
                if (busy) {
                    CircularProgressIndicator(
                        color = Teal,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                }
                IconButton(onClick = onDelete, enabled = !busy, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Delete, contentDescription = "删除卡片", tint = Subtle, modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}

@Composable
private fun ActionText(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.padding(end = 2.dp)) {
        Text(text, color = Teal, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ReceivedCardItem(
    item: ReceivedItem,
    busy: Boolean,
    onClick: () -> Unit,
    onToggle: () -> Unit
) {
    AppCard(onClick = onClick) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CallsignWithDxcc(
                    callsign = item.displayCall,
                    flag = item.flag,
                    country = item.countryLabel,
                    region = item.regionLabel,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                StatusChip(
                    text = if (item.received) "已收到" else "未收到",
                    active = item.received
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = listOfNotNull(
                    item.band?.takeIf { it.isNotBlank() },
                    item.mode?.takeIf { it.isNotBlank() },
                    if (item.kind == "CARD") "独立来卡" else null,
                    item.qslRcvdDate?.takeIf { it.isNotBlank() }?.let { "收卡日 $it" },
                    item.qslRcvdVia?.takeIf { it.isNotBlank() }?.let { viaText(it) }
                ).joinToString(" · ").ifBlank { "—" },
                color = Muted,
                fontSize = 12.sp
            )
            Text(
                text = TimeUtils.formatLocal(item.qsoTimeUtc),
                color = Muted,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 3.dp)
            )
            if (item.kind == "QSO") {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ActionText(if (item.received) "撤销收到" else "标记收到") { if (!busy) onToggle() }
                    Spacer(Modifier.weight(1f))
                    if (busy) {
                        CircularProgressIndicator(color = Teal, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun QslDetailDialog(
    outCard: QslCard?,
    inItem: ReceivedItem?,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("QSL 详细概览", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (outCard != null) {
                    CallsignWithDxcc(
                        callsign = outCard.displayCall,
                        flag = outCard.displayFlag,
                        country = outCard.displayCountry,
                        region = outCard.displayRegion,
                        modifier = Modifier.fillMaxWidth()
                    )
                    DetailRow("方向", "寄出卡（OUT）")
                    DetailRow("卡片编号", outCard.qslNo.orEmpty().ifBlank { "—" })
                    DetailRow("状态", cardStatusText(outCard.status))
                    DetailRow("递送方式", viaText(outCard.qslVia))
                    if (!outCard.mailWay.isNullOrBlank()) DetailRow("邮寄方式", outCard.mailWay.orEmpty())
                    if (!outCard.mailNo.isNullOrBlank()) DetailRow("邮件号", outCard.mailNo.orEmpty())
                    if (!outCard.trackingNo.isNullOrBlank()) DetailRow("运单号", outCard.trackingNo.orEmpty())
                    DetailRow("关联 QSO", (outCard.qsoCount ?: outCard.qsoIds?.size ?: if (outCard.qso != null) 1 else 0).toString() + " 条")
                    val q = outCard.qso
                    if (q != null) {
                        DetailRow("波段 / 模式", listOfNotNull(q.band, q.mode, q.freqMhz?.let { "${formatNumber(it)} MHz" }).joinToString(" · ").ifBlank { "—" })
                        DetailRow("通联时间（本地）", TimeUtils.formatLocal(q.qsoTimeUtc))
                        DetailRow("RST", "我方 ${q.rstSent.orEmpty().ifBlank { "—" }} / 对方 ${q.rstRecv.orEmpty().ifBlank { "—" }}")
                        if (!q.stationName.isNullOrBlank()) DetailRow("台站", q.stationName.orEmpty())
                        if (!q.grid.isNullOrBlank()) DetailRow("网格", q.grid.orEmpty())
                        val extra = listOfNotNull(
                            q.potaRef?.takeIf { it.isNotBlank() }?.let { "POTA $it" },
                            q.sotaRef?.takeIf { it.isNotBlank() }?.let { "SOTA $it" },
                            q.wwffRef?.takeIf { it.isNotBlank() }?.let { "WWFF $it" }
                        )
                        if (extra.isNotEmpty()) DetailRow("活动参考", extra.joinToString(" · "))
                        if (!q.remark.isNullOrBlank()) DetailRow("通联备注", q.remark.orEmpty())
                    }
                    DetailRow("发出时间", TimeUtils.formatLocal(outCard.sentAt).ifBlank { "—" })
                    DetailRow("签收时间", TimeUtils.formatLocal(outCard.signedAt).ifBlank { "—" })
                    if (!outCard.signedBy.isNullOrBlank()) DetailRow("签收人", outCard.signedBy.orEmpty())
                    if (!outCard.emailTo.isNullOrBlank()) DetailRow("电子邮箱", outCard.emailTo.orEmpty())
                    if (!outCard.emailSentAt.isNullOrBlank()) DetailRow("邮件发送时间", TimeUtils.formatLocal(outCard.emailSentAt))
                    if (!outCard.note.isNullOrBlank()) DetailRow("备注", outCard.note.orEmpty())
                    DetailRow("卡片图片", if (!outCard.imageUrl.isNullOrBlank() || !outCard.imageCode.isNullOrBlank()) "已关联卡片图片" else "未设置")
                }
                if (inItem != null) {
                    CallsignWithDxcc(
                        callsign = inItem.displayCall,
                        flag = inItem.flag,
                        country = inItem.countryLabel,
                        region = inItem.regionLabel,
                        modifier = Modifier.fillMaxWidth()
                    )
                    DetailRow("方向", "收到卡（IN）")
                    DetailRow("类型", if (inItem.kind == "CARD") "独立来卡（未关联 QSO）" else "QSO 收卡")
                    DetailRow("状态", if (inItem.received) "已收到" else "未收到")
                    if (!inItem.band.isNullOrBlank() || !inItem.mode.isNullOrBlank()) {
                        DetailRow("波段 / 模式", listOfNotNull(inItem.band, inItem.mode).joinToString(" · "))
                    }
                    DetailRow("通联时间（本地）", TimeUtils.formatLocal(inItem.qsoTimeUtc).ifBlank { "—" })
                    if (!inItem.rstSent.isNullOrBlank() || !inItem.rstRecv.isNullOrBlank()) {
                        DetailRow("RST", "我方 ${inItem.rstSent.orEmpty().ifBlank { "—" }} / 对方 ${inItem.rstRecv.orEmpty().ifBlank { "—" }}")
                    }
                    if (!inItem.stationName.isNullOrBlank()) DetailRow("台站", inItem.stationName.orEmpty())
                    if (!inItem.grid.isNullOrBlank()) DetailRow("网格", inItem.grid.orEmpty())
                    DetailRow("收卡日期", inItem.qslRcvdDate?.takeIf { it.isNotBlank() } ?: "—")
                    DetailRow("收卡方式", viaText(inItem.qslRcvdVia))
                    if (!inItem.qslSent.isNullOrBlank()) DetailRow("我方寄卡状态", qslStatusText(inItem.qslSent))
                    if (!inItem.imageUrl.isNullOrBlank()) DetailRow("卡片图片", "已关联卡片图片")
                    val note = inItem.note?.takeIf { it.isNotBlank() } ?: inItem.remark
                    if (!note.isNullOrBlank()) DetailRow("备注", note)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = Teal, fontWeight = FontWeight.SemiBold) }
        }
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(label, color = Muted, fontSize = 12.sp, modifier = Modifier.width(118.dp))
        Text(value.ifBlank { "—" }, color = Ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun CreateOutCardDialog(
    logbookId: Long,
    onDismiss: () -> Unit,
    onCreated: () -> Unit
) {
    var callsign by remember { mutableStateOf("") }
    var via by remember { mutableStateOf("B") }
    var note by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("新增寄卡", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AppTextField(
                    value = callsign,
                    onValueChange = { callsign = it.uppercase() },
                    label = "对方呼号",
                    enabled = !saving
                )
                SegmentedTabs(
                    options = listOf(
                        SegmentOption("B", "卡片局"),
                        SegmentOption("D", "直邮"),
                        SegmentOption("E", "电子"),
                        SegmentOption("M", "管理员")
                    ),
                    selected = via,
                    onSelect = { via = it }
                )
                AppTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = "备注",
                    singleLine = false,
                    enabled = !saving
                )
                if (error.isNotBlank()) {
                    Text(error, color = Danger, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    if (callsign.trim().isBlank()) {
                        error = "请填写对方呼号"
                        return@TextButton
                    }
                    saving = true
                    error = ""
                    scope.launch {
                        try {
                            GbqRepository.createOutCard(logbookId, callsign, via, note)
                            onCreated()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.message ?: "创建失败"
                        } finally {
                            saving = false
                        }
                    }
                }
            ) {
                if (saving) {
                    CircularProgressIndicator(color = Teal, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Text("创建", color = Teal, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("取消", color = Muted) }
        }
    )
}
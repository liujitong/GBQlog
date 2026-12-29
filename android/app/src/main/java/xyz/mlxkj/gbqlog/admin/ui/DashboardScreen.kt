package xyz.mlxkj.gbqlog.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.mlxkj.gbqlog.admin.data.DashboardData
import xyz.mlxkj.gbqlog.admin.data.GbqRepository
import xyz.mlxkj.gbqlog.admin.data.Logbook
import xyz.mlxkj.gbqlog.admin.data.TimeUtils
import kotlinx.coroutines.CancellationException

@Composable
fun DashboardScreen(
    logbooks: List<Logbook>,
    selectedLogbookId: Long?,
    onSelectLogbook: (Long?) -> Unit,
    refreshKey: Int
) {
    var data by remember { mutableStateOf<DashboardData?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }

    LaunchedEffect(selectedLogbookId, refreshKey, retry) {
        loading = true
        error = ""
        try {
            data = GbqRepository.dashboard(selectedLogbookId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "加载失败"
        } finally {
            loading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        ScreenHeader(title = "概览", onRefresh = { retry++ })
        LogbookPicker(
            logbooks = logbooks,
            selectedId = selectedLogbookId,
            onSelect = onSelectLogbook,
            allowAll = true
        )
        Spacer(Modifier.height(12.dp))

        when {
            loading && data == null -> LoadingBox()
            error.isNotBlank() && data == null -> ErrorCard(error, onRetry = { retry++ })
            data == null -> EmptyState("暂无数据")
            else -> DashboardContent(data!!)
        }
    }
}

@Composable
private fun DashboardContent(data: DashboardData) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("通联总数", data.qsoTotal.toString(), Modifier.weight(1f))
                StatTile("本月新增", data.thisMonth.toString(), Modifier.weight(1f))
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("DXCC 实体", data.dxccCount.toString(), Modifier.weight(1f))
                StatTile("日志簿", data.logbookCount.toString(), Modifier.weight(1f))
            }
        }
        item {
            AppCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("QSL 卡片", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(Modifier.height(14.dp))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        MiniStat("待处理", data.qslPending, Modifier.weight(1f))
                        MiniStat("已寄出", data.qslSent, Modifier.weight(1f))
                        MiniStat("已收到", data.qslRcvd, Modifier.weight(1f))
                        MiniStat("未签收", data.cardOutNotSigned, Modifier.weight(1f))
                    }
                }
            }
        }
        item {
            AppCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("波段分布", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(Modifier.height(14.dp))
                    BarList(items = data.byBand)
                }
            }
        }
        item {
            AppCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("模式分布", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(Modifier.height(14.dp))
                    BarList(items = data.byMode)
                }
            }
        }
        item {
            AppCard {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("最近通联", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Spacer(Modifier.height(10.dp))
                    val recent = data.recent.orEmpty().take(5)
                    if (recent.isEmpty()) {
                        Text("暂无数据", color = Subtle, fontSize = 13.sp, modifier = Modifier.padding(vertical = 8.dp))
                    } else {
                        recent.forEachIndexed { index, qso ->
                            if (index > 0) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(1.dp)
                                        .background(Line)
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CallsignWithDxcc(
                                            callsign = qso.callsign,
                                            flag = qso.flag,
                                            country = qso.countryLabel.takeIf { it != "—" },
                                            region = qso.regionLabel,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = TimeUtils.formatLocal(qso.qsoTimeUtc),
                                            color = Subtle,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Text(
                                        text = "${qso.band.orEmpty()} ${qso.mode.orEmpty()}".trim().ifBlank { "—" },
                                        color = Muted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun MiniStat(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value.toString(), fontWeight = FontWeight.Bold, fontSize = 19.sp, color = Ink)
        Spacer(Modifier.height(3.dp))
        Text(label, color = Muted, fontSize = 11.sp)
    }
}
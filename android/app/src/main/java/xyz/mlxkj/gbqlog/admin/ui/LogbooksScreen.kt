package xyz.mlxkj.gbqlog.admin.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import xyz.mlxkj.gbqlog.admin.data.GbqRepository
import xyz.mlxkj.gbqlog.admin.data.Logbook

@Composable
fun LogbooksScreen(
    logbooks: List<Logbook>,
    loading: Boolean,
    error: String,
    onRefresh: () -> Unit,
    onLogbookUpdated: (Logbook) -> Unit,
    onBack: (() -> Unit)? = null
) {
    var savingId by remember { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    if (onBack != null) BackHandler(onBack = onBack)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        if (onBack != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Ink)
                }
                Text(
                    "日志簿",
                    style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = Muted)
                }
            }
        } else {
            ScreenHeader(title = "日志簿", onRefresh = onRefresh)
        }
        when {
            loading && logbooks.isEmpty() -> LoadingBox()
            error.isNotBlank() && logbooks.isEmpty() -> ErrorCard(error, onRetry = onRefresh)
            logbooks.isEmpty() -> EmptyState("暂无日志簿")
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (message.isNotBlank()) {
                    item {
                        Text(message, color = Danger, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                }
                items(logbooks, key = { it.id }) { book ->
                    val busy = savingId == book.id
                    AppCard {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = book.title,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "${book.callsign.orEmpty().ifBlank { "—" }} · ${book.qsoCount ?: 0} 条" +
                                            (book.role?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                        color = Muted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (busy) {
                                    CircularProgressIndicator(
                                        color = Teal,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (book.isPublic) "公开" else "私有",
                                    color = if (book.isPublic) SuccessText else Muted,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = book.isPublic,
                                    enabled = !busy && savingId == null,
                                    onCheckedChange = { makePublic ->
                                        savingId = book.id
                                        message = ""
                                        scope.launch {
                                            try {
                                                val updated = GbqRepository.updateLogbookVisibility(book, makePublic)
                                                onLogbookUpdated(updated.copy(
                                                    name = updated.name ?: book.name,
                                                    callsign = updated.callsign ?: book.callsign,
                                                    stationId = updated.stationId ?: book.stationId,
                                                    qsoCount = updated.qsoCount ?: book.qsoCount
                                                ))
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                message = e.message ?: "保存失败"
                                            } finally {
                                                savingId = null
                                            }
                                        }
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Color.White,
                                        checkedTrackColor = Teal,
                                        uncheckedThumbColor = Color.White,
                                        uncheckedTrackColor = Line,
                                        uncheckedBorderColor = Line
                                    )
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
    }
}
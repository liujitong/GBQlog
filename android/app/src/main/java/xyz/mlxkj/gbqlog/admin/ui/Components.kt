package xyz.mlxkj.gbqlog.admin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.mlxkj.gbqlog.admin.data.Logbook
import xyz.mlxkj.gbqlog.admin.data.PairCount

@Composable
fun AppCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val base = modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(18.dp))
    Surface(
        modifier = if (onClick != null) base.clickable(onClick = onClick) else base,
        shape = RoundedCornerShape(18.dp),
        color = CardBg,
        border = BorderStroke(1.dp, Line),
        shadowElevation = 0.dp,
        content = content
    )
}

/** 呼号右侧统一展示旗帜、DXCC 实体与下一级地区（如「🇨🇳 中国 · 江西省」）。 */
@Composable
fun CallsignWithDxcc(
    callsign: String?,
    flag: String?,
    country: String?,
    region: String?,
    modifier: Modifier = Modifier
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = callsign.orEmpty().ifBlank { "—" },
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val info = listOfNotNull(
            country?.takeIf { it.isNotBlank() },
            region?.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        if (info.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = listOfNotNull(flag?.takeIf { it.isNotBlank() }, info).joinToString(" "),
                color = Muted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ScreenHeader(
    title: String,
    onRefresh: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = androidx.compose.material3.MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f)
        )
        actions()
        if (onRefresh != null) {
            IconButton(onClick = onRefresh) {
                Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = Muted)
            }
        }
    }
}

@Composable
fun LogbookPicker(
    logbooks: List<Logbook>,
    selectedId: Long?,
    onSelect: (Long?) -> Unit,
    allowAll: Boolean = false,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val current = logbooks.firstOrNull { it.id == selectedId }
    val label = when {
        allowAll && selectedId == null -> "全部日志 · ${logbooks.size} 本"
        current != null -> "${current.title} · ${current.callsign.orEmpty()}"
        else -> "选择日志簿"
    }
    Box(modifier = modifier.fillMaxWidth()) {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = CardBg,
            border = BorderStroke(1.dp, Line)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium,
                    fontSize = 14.sp
                )
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = Muted)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (allowAll) {
                DropdownMenuItem(
                    text = { Text("全部日志", fontWeight = if (selectedId == null) FontWeight.Bold else FontWeight.Normal) },
                    onClick = {
                        expanded = false
                        onSelect(null)
                    }
                )
            }
            logbooks.forEach { book ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(book.title, fontWeight = if (book.id == selectedId) FontWeight.Bold else FontWeight.Normal)
                            Text(
                                "${book.callsign.orEmpty()} · ${book.qsoCount ?: 0} 条",
                                fontSize = 12.sp,
                                color = Muted
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(book.id)
                    }
                )
            }
        }
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 56.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(color = Teal, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
    }
}

@Composable
fun ErrorCard(message: String, onRetry: (() -> Unit)? = null) {
    AppCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("加载失败", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Spacer(Modifier.height(6.dp))
            Text(message, color = Muted, fontSize = 13.sp)
            if (onRetry != null) {
                Spacer(Modifier.height(14.dp))
                TextButton(onClick = onRetry) { Text("重试", color = Teal, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
fun EmptyState(text: String) {
    AppCard {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 48.dp, horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(text, color = Subtle, fontSize = 14.sp)
        }
    }
}

@Composable
fun StatusChip(text: String, active: Boolean = false, warn: Boolean = false) {
    val bg = when {
        active -> SuccessBg
        warn -> WarnBg
        else -> Bg
    }
    val fg = when {
        active -> SuccessText
        warn -> WarnText
        else -> Muted
    }
    Surface(shape = RoundedCornerShape(999.dp), color = bg) {
        Text(
            text = text,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            maxLines = 1
        )
    }
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(50.dp),
        enabled = enabled && !loading,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Teal, contentColor = OnAccent)
    ) {
        if (loading) {
            CircularProgressIndicator(
                color = OnAccent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
            )
        } else {
            Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }
}

@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    enabled: Boolean = true,
    placeholder: String? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it, color = Subtle) } },
        singleLine = singleLine,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = visualTransformation,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Teal,
            focusedLabelColor = Teal,
            cursorColor = Teal,
            unfocusedBorderColor = Line,
            focusedTextColor = Ink,
            unfocusedTextColor = Ink,
            disabledTextColor = Subtle,
            focusedContainerColor = CardBg,
            unfocusedContainerColor = CardBg,
            disabledContainerColor = SurfaceAlt
        )
    )
}

data class SegmentOption(val value: String, val label: String)

@Composable
fun SegmentedTabs(
    options: List<SegmentOption>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SegmentBg)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEach { option ->
            val active = option.value == selected
            Surface(
                onClick = { onSelect(option.value) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                color = if (active) CardBg else Color.Transparent,
                shadowElevation = if (active) 1.dp else 0.dp
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = option.label,
                        color = if (active) Teal else Muted,
                        fontSize = 14.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmText: String = "确定",
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(text, color = Muted) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmText, color = if (danger) Danger else Teal, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = Muted) }
        }
    )
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    AppCard(modifier = modifier) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                text = value,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = Ink,
                maxLines = 1
            )
            Spacer(Modifier.height(4.dp))
            Text(label, fontSize = 12.sp, color = Muted, maxLines = 1)
        }
    }
}

@Composable
fun BarList(items: List<PairCount>?, maxBars: Int = 6, modifier: Modifier = Modifier) {
    val data = items.orEmpty()
        .filter { !it.name.isNullOrBlank() && it.value > 0 }
        .sortedByDescending { it.value }
        .take(maxBars)
    if (data.isEmpty()) {
        Text("暂无数据", color = Subtle, fontSize = 13.sp, modifier = modifier.padding(vertical = 8.dp))
        return
    }
    val max = data.maxOf { it.value }.coerceAtLeast(1)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        data.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.name.orEmpty(),
                    fontSize = 13.sp,
                    color = Ink,
                    modifier = Modifier.width(68.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Bg)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((item.value.toFloat() / max).coerceIn(0.02f, 1f))
                            .height(8.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Teal)
                    )
                }
                Text(
                    text = item.value.toString(),
                    fontSize = 12.sp,
                    color = Muted,
                    modifier = Modifier
                        .width(48.dp)
                        .padding(start = 10.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.End
                )
            }
        }
    }
}
package xyz.mlxkj.gbqlog.admin.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import xyz.mlxkj.gbqlog.admin.data.ApiException
import xyz.mlxkj.gbqlog.admin.data.AppSettings
import xyz.mlxkj.gbqlog.admin.data.GbqRepository
import xyz.mlxkj.gbqlog.admin.data.Logbook
import xyz.mlxkj.gbqlog.admin.data.OfflineStore
import xyz.mlxkj.gbqlog.admin.data.Session

private data class MainTab(val key: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    MainTab("activity", "活动", Icons.Rounded.Bolt),
    MainTab("dashboard", "概览", Icons.Rounded.Dashboard),
    MainTab("qso", "日志", Icons.AutoMirrored.Rounded.ListAlt),
    MainTab("qsl", "QSL", Icons.Rounded.Mail),
    MainTab("profile", "我的", Icons.Rounded.Person)
)

@Composable
fun MainScreen(
    session: Session,
    settings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
    onLoggedOut: () -> Unit
) {
    var tab by remember { mutableStateOf("activity") }
    var logbooks by remember { mutableStateOf<List<Logbook>>(emptyList()) }
    var loadingLogbooks by remember { mutableStateOf(true) }
    var logbookError by remember { mutableStateOf("") }
    var selectedLogbookId by remember { mutableStateOf<Long?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshKey) {
        loadingLogbooks = true
        logbookError = ""
        try {
            val list = GbqRepository.logbooks()
            logbooks = list
            OfflineStore.cacheLogbooks(list)
            val current = selectedLogbookId
            if (current == null || list.none { it.id == current }) {
                selectedLogbookId = list.firstOrNull()?.id
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val cached = OfflineStore.cachedLogbooks()
            if (cached.isNotEmpty()) {
                logbooks = cached
                val current = selectedLogbookId
                if (current == null || cached.none { it.id == current }) {
                    selectedLogbookId = cached.firstOrNull()?.id
                }
                logbookError = if (e is ApiException && e.code == 0) {
                    "离线模式：显示上次缓存的日志簿"
                } else {
                    e.message ?: "加载日志簿失败（显示缓存）"
                }
            } else {
                logbookError = e.message ?: "加载日志簿失败"
            }
        } finally {
            loadingLogbooks = false
        }
    }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = CardBg, tonalElevation = 0.dp) {
                TABS.forEach { item ->
                    val selected = tab == item.key
                    NavigationBarItem(
                        selected = selected,
                        onClick = { tab = item.key },
                        icon = { Icon(item.icon, contentDescription = item.label) },
                        label = { Text(item.label, fontSize = 11.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Teal,
                            selectedTextColor = Teal,
                            indicatorColor = TealLight,
                            unselectedIconColor = Muted,
                            unselectedTextColor = Muted
                        )
                    )
                }
            }
        }
    ) { inner ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
        ) {
            when (tab) {
                "activity" -> ActivityScreen(
                    logbooks = logbooks,
                    selectedLogbookId = selectedLogbookId,
                    onSelectLogbook = { selectedLogbookId = it },
                    settings = settings,
                    refreshKey = refreshKey
                )
                "dashboard" -> DashboardScreen(
                    logbooks = logbooks,
                    selectedLogbookId = selectedLogbookId,
                    onSelectLogbook = { selectedLogbookId = it },
                    refreshKey = refreshKey
                )
                "qso" -> QsoScreen(
                    logbooks = logbooks,
                    selectedLogbookId = selectedLogbookId,
                    onSelectLogbook = { selectedLogbookId = it },
                    refreshKey = refreshKey
                )
                "qsl" -> QslScreen(
                    logbooks = logbooks,
                    selectedLogbookId = selectedLogbookId,
                    onSelectLogbook = { selectedLogbookId = it },
                    refreshKey = refreshKey
                )
                "profile" -> ProfileScreen(
                    session = session,
                    settings = settings,
                    onSettingsChange = onSettingsChange,
                    logbooks = logbooks,
                    loadingLogbooks = loadingLogbooks,
                    logbookError = logbookError,
                    onRefreshLogbooks = { refreshKey++ },
                    onLogbookUpdated = { updated ->
                        logbooks = logbooks.map { if (it.id == updated.id) updated else it }
                        OfflineStore.cacheLogbooks(logbooks)
                    },
                    onLogout = {
                        GbqRepository.logout()
                        onLoggedOut()
                    }
                )
            }
        }
    }
}

package xyz.mlxkj.gbqlog.admin.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.automirrored.rounded.MenuBook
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import xyz.mlxkj.gbqlog.admin.data.GbqRepository
import xyz.mlxkj.gbqlog.admin.data.Logbook
import xyz.mlxkj.gbqlog.admin.data.Session

private data class MainTab(val key: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    MainTab("dashboard", "概览", Icons.Rounded.Dashboard),
    MainTab("qso", "日志", Icons.AutoMirrored.Rounded.ListAlt),
    MainTab("qsl", "QSL", Icons.Rounded.Mail),
    MainTab("logbooks", "日志簿", Icons.AutoMirrored.Rounded.MenuBook),
    MainTab("profile", "我的", Icons.Rounded.Person)
)

@Composable
fun MainScreen(session: Session, onLoggedOut: () -> Unit) {
    var tab by remember { mutableStateOf("dashboard") }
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
            val current = selectedLogbookId
            if (current == null || list.none { it.id == current }) {
                selectedLogbookId = list.firstOrNull()?.id
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logbookError = e.message ?: "加载日志簿失败"
        } finally {
            loadingLogbooks = false
        }
    }

    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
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
                "logbooks" -> LogbooksScreen(
                    logbooks = logbooks,
                    loading = loadingLogbooks,
                    error = logbookError,
                    onRefresh = { refreshKey++ },
                    onLogbookUpdated = { updated ->
                        logbooks = logbooks.map { if (it.id == updated.id) updated else it }
                    }
                )
                "profile" -> ProfileScreen(
                    session = session,
                    onLogout = {
                        GbqRepository.logout()
                        onLoggedOut()
                    }
                )
            }
        }
    }
}
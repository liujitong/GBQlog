package xyz.mlxkj.gbqlog.admin

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import xyz.mlxkj.gbqlog.admin.data.ApiClient
import xyz.mlxkj.gbqlog.admin.data.OfflineStore
import xyz.mlxkj.gbqlog.admin.data.SessionStore
import xyz.mlxkj.gbqlog.admin.data.SettingsStore
import xyz.mlxkj.gbqlog.admin.ui.GbqlogTheme
import xyz.mlxkj.gbqlog.admin.ui.LoginScreen
import xyz.mlxkj.gbqlog.admin.ui.MainScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SessionStore.init(applicationContext)
        SettingsStore.init(applicationContext)
        OfflineStore.init(applicationContext)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        setContent {
            var settings by remember { mutableStateOf(SettingsStore.load()) }
            GbqlogTheme(themeMode = settings.themeMode, accent = settings.accent) {
                val restored = remember {
                    SessionStore.restore()?.also {
                        ApiClient.configure(it.serverUrl, it.accessToken, it.refreshToken)
                    }
                }
                var session by remember { mutableStateOf(restored) }
                if (session == null) {
                    LoginScreen(
                        initialServer = SessionStore.savedServerUrl(),
                        initialUsername = SessionStore.savedUsername(),
                        onLoggedIn = { session = it }
                    )
                } else {
                    MainScreen(
                        session = session!!,
                        settings = settings,
                        onSettingsChange = {
                            settings = it
                            SettingsStore.save(it)
                        },
                        onLoggedOut = { session = null }
                    )
                }
            }
        }
    }
}
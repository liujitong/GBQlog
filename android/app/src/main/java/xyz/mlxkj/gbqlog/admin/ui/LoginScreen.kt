package xyz.mlxkj.gbqlog.admin.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import xyz.mlxkj.gbqlog.admin.BuildConfig
import xyz.mlxkj.gbqlog.admin.R
import xyz.mlxkj.gbqlog.admin.data.GbqRepository
import xyz.mlxkj.gbqlog.admin.data.Session

@Composable
fun LoginScreen(
    initialServer: String,
    initialUsername: String,
    onLoggedIn: (Session) -> Unit
) {
    var server by remember { mutableStateOf(initialServer) }
    var username by remember { mutableStateOf(initialUsername) }
    var password by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (loading) return
        loading = true
        error = ""
        scope.launch {
            try {
                val session = GbqRepository.login(server, username, password)
                onLoggedIn(session)
            } catch (e: Exception) {
                error = e.message ?: "登录失败"
            } finally {
                loading = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp),
            verticalArrangement = Arrangement.Center
        ) {
            RowBrandHeader()

            Spacer(Modifier.height(28.dp))

            AppCard {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text("登录服务器", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Spacer(Modifier.height(16.dp))

                    AppTextField(
                        value = server,
                        onValueChange = { server = it; error = "" },
                        label = "服务器地址",
                        placeholder = "https://your-gbqlog.example.com",
                        keyboardType = KeyboardType.Uri,
                        enabled = !loading
                    )
                    Spacer(Modifier.height(12.dp))
                    AppTextField(
                        value = username,
                        onValueChange = { username = it; error = "" },
                        label = "用户名",
                        keyboardType = KeyboardType.Text,
                        enabled = !loading
                    )
                    Spacer(Modifier.height(12.dp))
                    AppTextField(
                        value = password,
                        onValueChange = { password = it; error = "" },
                        label = "密码",
                        keyboardType = KeyboardType.Password,
                        visualTransformation = PasswordVisualTransformation(),
                        enabled = !loading
                    )

                    if (error.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(error, color = Danger, fontSize = 13.sp)
                    }

                    Spacer(Modifier.height(20.dp))
                    PrimaryButton(
                        text = "登录",
                        onClick = { submit() },
                        modifier = Modifier.fillMaxWidth(),
                        loading = loading
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            Text(
                text = "兼容任意自建 GBQlog 服务器 · v${BuildConfig.VERSION_NAME}",
                color = Subtle,
                fontSize = 12.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }
}

@Composable
private fun RowBrandHeader() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFFEAF7FD))
                .padding(6.dp),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.ic_brand),
                contentDescription = "GBQlog",
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(Modifier.size(14.dp))
        Column {
            Text("GBQlog", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
            Text("管理端", fontSize = 14.sp, color = Muted, fontWeight = FontWeight.Medium)
        }
    }
}
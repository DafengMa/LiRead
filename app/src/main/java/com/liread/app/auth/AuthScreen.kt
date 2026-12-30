package com.liread.app.auth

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liread.app.net.ApiClient
import com.liread.app.net.SessionStore
import com.liread.app.ui.LiReadGreen
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 注册 / 登录。账号体系跟着用户自己的服务器走（server/index.js），
 * 所以这里同时允许修改服务器地址。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    onBack: () -> Unit,
    onDone: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var registering by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var password2 by remember { mutableStateOf("") }
    var server by remember { mutableStateOf(SessionStore.server(context)) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun submit() {
        if (busy) return
        error = ""
        val name = username.trim()
        if (name.length < 2) {
            error = "用户名至少 2 个字符"
            return
        }
        if (password.length < 6) {
            error = "密码至少 6 位"
            return
        }
        if (registering && password != password2) {
            error = "两次输入的密码不一致"
            return
        }
        busy = true
        scope.launch {
            try {
                if (server.isBlank()) {
                    error = "请先填写交流服务器地址（可在设置里长期保存）"
                    return@launch
                }
                SessionStore.setServer(context, server)
                val result = if (registering) {
                    ApiClient.register(context, name, password)
                } else {
                    ApiClient.login(context, name, password)
                }
                val token = result.optString("token")
                if (token.isBlank()) {
                    error = "服务器没有返回登录凭证"
                    return@launch
                }
                SessionStore.saveSession(context, token, result.optString("username", name))
                onDone()
            } catch (e: Exception) {
                error = e.message ?: "操作失败"
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (registering) "注册" else "登录", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .background(LiReadGreen.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Person, contentDescription = null, tint = LiReadGreen)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("LiRead 书友账号", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "登录后可以在「交流」里发帖、回复和删除自己的帖子",
                        fontSize = 12.sp,
                        color = Color(0xFF7C887C),
                        lineHeight = 17.sp
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                TabChip("登录", !registering) { registering = false; error = "" }
                Spacer(Modifier.width(8.dp))
                TabChip("注册", registering) { registering = true; error = "" }
            }

            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = username,
                onValueChange = { username = it.take(20) },
                label = { Text("用户名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("密码（至少 6 位）") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
            if (registering) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = password2,
                    onValueChange = { password2 = it },
                    label = { Text("再输入一次密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(15.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("交流服务器", fontSize = 12.sp, color = Color(0xFF8B978B))
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onOpenSettings) { Text("在设置里改", fontSize = 12.sp) }
            }
            OutlinedTextField(
                value = server,
                onValueChange = { server = it },
                placeholder = { Text("例如 http://192.168.1.10:8080", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "这是你自己部署的交流服务地址（工程里的 server 目录），换服务器才需要改。",
                fontSize = 11.sp,
                color = Color(0xFF9AA79A),
                lineHeight = 16.sp
            )

            if (error.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(error, fontSize = 12.sp, color = Color(0xFFC0392B), lineHeight = 18.sp)
            }

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { submit() },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LiReadGreen)
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(if (registering) "注册并登录" else "登录", fontWeight = FontWeight.Medium)
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "账号只保存在你自己的服务器上，LiRead 不会上传你的阅读记录、笔记和书籍文件。",
                fontSize = 11.sp,
                color = Color(0xFF9AA79A),
                lineHeight = 16.sp
            )
        }
    }
}

@Composable
private fun TabChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .background(
                if (selected) LiReadGreen else Color(0xFFF1F3EE),
                RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        Text(
            text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else Color(0xFF4A5544)
        )
    }
}

/** 服务器返回体兜底：有些部署会在最外层再包一层 data */
@Suppress("unused")
private fun JSONObject.payload(): JSONObject = optJSONObject("data") ?: this

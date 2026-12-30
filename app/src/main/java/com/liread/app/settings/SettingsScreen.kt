package com.liread.app.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liread.app.data.DownloadSite
import com.liread.app.data.SitesStore
import com.liread.app.net.SessionStore
import com.liread.app.ui.LiReadGreen

/**
 * 设置页：书籍下载站点管理（用户自行填写）+ 词典说明 + 意见反馈。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenSite: (String) -> Unit
) {
    val context = LocalContext.current
    var sites by remember { mutableStateOf(SitesStore.load(context)) }
    var editing by remember { mutableStateOf<DownloadSite?>(null) }
    var adding by remember { mutableStateOf(false) }
    var feedbackOpen by remember { mutableStateOf(false) }
    var serverUrl by remember { mutableStateOf(SessionStore.server(context)) }
    var serverEditing by remember { mutableStateOf(false) }
    var loginName by remember { mutableStateOf(SessionStore.username(context)) }

    fun persist(next: List<DownloadSite>) {
        sites = next
        SitesStore.save(context, next)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                SectionTitle("书籍下载站点")
                Text(
                    text = "还没有站点。点下方「添加站点」填写你常用的书库网址（例如网站首页或搜索页），之后就能在书库里点进来下载书籍。网页中的 epub / pdf / txt 等文件下载后会自动导入书库。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                )
            }

            itemsIndexed(sites) { index, site ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).clickable { onOpenSite(site.url) }
                        ) {
                            Text(site.name, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                site.url,
                                style = MaterialTheme.typography.bodySmall,
                                color = LiReadGreen
                            )
                        }
                        TextButton(onClick = { editing = site }) { Text("编辑") }
                        IconButton(onClick = {
                            persist(sites.filterIndexed { i, _ -> i != index })
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "删除站点")
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(LiReadGreen.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                        .clickable { adding = true }
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = LiReadGreen)
                    Spacer(Modifier.width(6.dp))
                    Text("添加站点", color = LiReadGreen, fontWeight = FontWeight.Medium)
                }
            }

            item {
                Spacer(Modifier.height(12.dp))
                SectionTitle("书友交流与账号")
                Text(
                    text = "「交流」是书友之间的短帖广场，帖子只保留 24 小时，到点由服务器自动清除。" +
                        "账号和帖子都存放在你自己部署的服务器上（工程里的 server 目录），这里填它的地址。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                )
            }

            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("交流服务器", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                serverUrl.ifBlank { "还没有填写" },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (serverUrl.isBlank()) Color(0xFF9AA79A) else LiReadGreen
                            )
                        }
                        TextButton(onClick = { serverEditing = true }) { Text("编辑") }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("账号", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                if (loginName.isBlank()) "未登录" else "已登录：$loginName",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (loginName.isNotBlank()) {
                            TextButton(onClick = {
                                SessionStore.clearSession(context)
                                loginName = ""
                            }) { Text("退出登录", color = Color(0xFFC0392B)) }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(12.dp))
                SectionTitle("词典")
                InfoCard(
                    title = "在线词典与网页搜索",
                    body = "选词后可用有道词典、海词、剑桥英英词典查词，或用必应 / 百度搜索。查词走网络，需要联网。"
                )
            }

            item {
                Spacer(Modifier.height(12.dp))
                SectionTitle("意见反馈")
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = LiReadGreen.copy(alpha = 0.10f)),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp).clickable { feedbackOpen = true }
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("写下你的建议或遇到的问题", style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "可以直接提交到开发者的 GitHub 仓库，也可以复制后通过微信 / 邮件发给我们；会附带机型和版本信息，方便定位问题。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                SectionTitle("关于")
                InfoCard(title = "LiRead", body = "版本 ${appVersion()} · 支持 TXT / EPUB / PDF / Markdown / HTML，内置 OCR 与语音朗读。")
            }
        }
    }

    if (adding || editing != null) {
        val initial = editing
        SiteEditorDialog(
            initial = initial,
            onDismiss = { adding = false; editing = null },
            onConfirm = { name, url ->
                val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
                val next = if (initial == null) {
                    sites + DownloadSite(name.ifBlank { normalized }, normalized)
                } else {
                    sites.map { if (it == initial) DownloadSite(name.ifBlank { normalized }, normalized) else it }
                }
                persist(next)
                adding = false
                editing = null
            }
        )
    }

    if (feedbackOpen) {
        FeedbackDialog(onDismiss = { feedbackOpen = false })
    }

    if (serverEditing) {
        ServerDialog(
            initial = serverUrl,
            onDismiss = { serverEditing = false },
            onConfirm = { url ->
                SessionStore.setServer(context, url)
                serverUrl = SessionStore.server(context)
                serverEditing = false
            }
        )
    }
}

@Composable
private fun ServerDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var url by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("交流服务器地址") },
        text = {
            Column {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = { Text("http://192.168.1.10:8080", fontSize = 13.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "填你部署 server/index.js 后的访问地址。局域网调试可写 http://内网IP:8080，" +
                        "公网部署要写 https://你的域名。留空表示不使用交流功能。",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(url.trim()) }) { Text("保存", color = LiReadGreen) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

/** 反馈里附带的设备信息，方便定位问题 */
private fun deviceSummary(): String = buildString {
    append("机型：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
    append("系统：Android ").append(Build.VERSION.RELEASE).append("（API ").append(Build.VERSION.SDK_INT).append("）\n")
    append("App：LiRead ").append(APP_VERSION)
}

private const val APP_VERSION = "1.5.0"

private fun appVersion(): String = APP_VERSION

@Composable
private fun FeedbackDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var content by remember { mutableStateOf("") }
    val summary = remember { deviceSummary() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("意见反馈") },
        text = {
            Column {
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp),
                    placeholder = { Text("例如：导入 PDF 后翻页会卡一下……", fontSize = 14.sp) },
                    label = { Text("你的意见或问题") }
                )
                Spacer(Modifier.height(8.dp))
                Text(summary, fontSize = 11.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Row {
                    TextButton(onClick = {
                        val clip = context.getSystemService(android.content.ClipboardManager::class.java)
                        clip?.setPrimaryClip(
                            android.content.ClipData.newPlainText("LiRead 反馈", "$content\n\n---\n$summary")
                        )
                        onDismiss()
                    }) { Text("复制") }
                    TextButton(onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "LiRead 意见反馈")
                            putExtra(Intent.EXTRA_TEXT, "$content\n\n---\n$summary")
                        }
                        runCatching { context.startActivity(Intent.createChooser(intent, "发送反馈")) }
                        onDismiss()
                    }) { Text("发到其它 App") }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = content.isNotBlank(),
                onClick = {
                    val title = Uri.encode("LiRead 反馈：" + content.take(24))
                    val body = Uri.encode("$content\n\n---\n$summary")
                    val url = "https://github.com/DafengMa/LiRead/issues/new?title=$title&body=$body"
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    onDismiss()
                }
            ) { Text("提交到 GitHub", color = LiReadGreen) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = LiReadGreen,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
    )
}

@Composable
private fun InfoCard(title: String, body: String) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SiteEditorDialog(
    initial: DownloadSite?,
    onDismiss: () -> Unit,
    onConfirm: (name: String, url: String) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: "https://") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加下载站点" else "编辑站点") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("网址") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim(), url.trim()) },
                enabled = url.trim().length > 8
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
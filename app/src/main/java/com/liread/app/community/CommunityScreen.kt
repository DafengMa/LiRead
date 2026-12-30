package com.liread.app.community

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liread.app.net.ApiClient
import com.liread.app.net.Post
import com.liread.app.net.SessionStore
import com.liread.app.ui.LiReadGreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 书友交流：所有人可见的短帖广场，帖子按 24 小时自动过期。
 * 过期由服务器清除（服务端每分钟扫一次），客户端只显示剩余时间。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommunityScreen(
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var posts by remember { mutableStateOf<List<Post>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var loggedIn by remember { mutableStateOf(SessionStore.isLoggedIn(context)) }
    var me by remember { mutableStateOf(SessionStore.username(context)) }
    var tick by remember { mutableIntStateOf(0) }

    fun load() {
        if (SessionStore.server(context).isBlank()) {
            loading = false
            error = "还没有设置交流服务器地址。"
            return
        }
        loading = true
        scope.launch {
            try {
                posts = ApiClient.posts(context)
                error = ""
            } catch (e: Exception) {
                error = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { load() }
    // 每分钟刷新剩余时间，过期的帖子从列表里去掉
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            tick++
            val now = System.currentTimeMillis()
            if (posts.any { it.expiresAt <= now }) posts = posts.filter { it.expiresAt > now }
        }
    }
    LaunchedEffect(tick) { loggedIn = SessionStore.isLoggedIn(context); me = SessionStore.username(context) }

    fun send() {
        val text = draft.trim()
        if (text.isEmpty() || sending) return
        sending = true
        scope.launch {
            try {
                val created = ApiClient.createPost(context, text)
                if (created != null) posts = listOf(created) + posts
                draft = ""
                error = ""
            } catch (e: Exception) {
                error = e.message ?: "发布失败"
            } finally {
                sending = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("交流", fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(8.dp))
                        Text("帖子保留 24 小时", fontSize = 11.sp, color = Color(0xFF8B978B))
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { load() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().imePadding()) {

            // 登录状态条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(LiReadGreen.copy(alpha = 0.08f))
                    .clickable { if (!loggedIn) onLogin() }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (loggedIn) "已登录：$me" else "未登录 · 点这里注册或登录后发帖",
                    fontSize = 12.sp,
                    color = Color(0xFF3C4A2F)
                )
                Spacer(Modifier.weight(1f))
                if (!loggedIn) Text("登录", fontSize = 12.sp, color = LiReadGreen, fontWeight = FontWeight.Medium)
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading && posts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = LiReadGreen, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                    }

                    error.isNotBlank() && posts.isEmpty() -> Column(
                        modifier = Modifier.fillMaxSize().padding(28.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.Forum, contentDescription = null, tint = Color(0xFFB9C4B3), modifier = Modifier.size(50.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(error, fontSize = 13.sp, color = Color(0xFF6B776B), lineHeight = 20.sp)
                        Spacer(Modifier.height(10.dp))
                        Row {
                            TextButton(onClick = { load() }) { Text("重试", color = LiReadGreen) }
                            TextButton(onClick = onOpenSettings) { Text("去设置服务器", color = LiReadGreen) }
                        }
                    }

                    posts.isEmpty() -> Column(
                        modifier = Modifier.fillMaxSize().padding(28.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.Forum, contentDescription = null, tint = Color(0xFFB9C4B3), modifier = Modifier.size(50.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("还没有人发言", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "说点什么吧，帖子会在 24 小时后自动消失。",
                            fontSize = 12.sp,
                            color = Color(0xFF8B978B)
                        )
                    }

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Text(
                                "共 ${posts.size} 条 · 到点自动清除",
                                fontSize = 11.sp,
                                color = Color(0xFF9AA79A),
                                modifier = Modifier.padding(start = 2.dp, bottom = 2.dp)
                            )
                        }
                        items(posts, key = { it.id }) { post ->
                            PostCard(
                                post = post,
                                mine = loggedIn && post.author == me,
                                onDelete = {
                                    scope.launch {
                                        try {
                                            ApiClient.deletePost(context, post.id)
                                            posts = posts.filter { it.id != post.id }
                                        } catch (e: Exception) {
                                            error = e.message ?: "删除失败"
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }

            if (error.isNotBlank() && posts.isNotEmpty()) {
                Text(
                    error,
                    fontSize = 11.sp,
                    color = Color(0xFFC0392B),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            // 发布区
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFFBFCF8))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { if (it.length <= 300) draft = it },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp, max = 132.dp),
                    placeholder = {
                        Text(
                            if (loggedIn) "说点什么…（最多 300 字，24 小时后自动删除）" else "登录后才能发帖",
                            fontSize = 13.sp
                        )
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = { if (loggedIn) send() else onLogin() },
                    enabled = !sending,
                    modifier = Modifier
                        .size(48.dp)
                        .background(LiReadGreen, RoundedCornerShape(14.dp))
                ) {
                    if (sending) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "发布", tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun PostCard(post: Post, mine: Boolean, onDelete: () -> Unit) {
    val remain = post.expiresAt - System.currentTimeMillis()
    val hours = (remain / 3_600_000L).toInt()
    val minutes = ((remain % 3_600_000L) / 60_000L).toInt()

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF7F9F4)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .background(LiReadGreen.copy(alpha = 0.16f), RoundedCornerShape(13.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        post.author.take(1).uppercase(),
                        fontSize = 12.sp,
                        color = LiReadGreen,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(post.author, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.weight(1f))
                Text(
                    "剩余 ${hours}h${minutes}m",
                    fontSize = 10.sp,
                    color = if (hours < 1) Color(0xFFC0392B) else Color(0xFF9AA79A)
                )
                if (mine) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "删除我的帖子",
                            tint = Color(0xFFB0BAB0),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(post.content, fontSize = 14.sp, lineHeight = 21.sp, color = Color(0xFF2B3327))
        }
    }
}

package com.liread.app.library

import android.content.Context
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Note
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liread.app.data.Book
import com.liread.app.data.Graph
import com.liread.app.format.CoverExtractor
import com.liread.app.ui.LiReadGreen
import com.liread.app.ui.LiReadGreenLight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenBook: (Long) -> Unit,
    onSearch: () -> Unit,
    onNotes: () -> Unit,
    onSettings: () -> Unit,
    onDownload: () -> Unit,
    onCommunity: () -> Unit = {},
    onAccount: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 登录状态：从「注册/登录」页返回时刷新
    var loggedIn by remember { mutableStateOf(com.liread.app.net.SessionStore.isLoggedIn(context)) }
    var userName by remember { mutableStateOf(com.liread.app.net.SessionStore.username(context)) }
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                loggedIn = com.liread.app.net.SessionStore.isLoggedIn(context)
                userName = com.liread.app.net.SessionStore.username(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val books by Graph.repo.observeBooks().collectAsState(initial = emptyList())
    var importing by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Book?>(null) }
    var coverTick by remember { mutableStateOf(0) }

    // 老版本导入的 PDF 补生成封面（生成完刷新一次列表里的缩略图）
    LaunchedEffect(books) {
        var generated = false
        books.filter { it.format == "pdf" }.forEach { book ->
            if (Graph.repo.ensureCover(book)) generated = true
        }
        if (generated) coverTick++
    }

    // 长按书籍弹出的操作面板 / OCR 转换进度
    var actionBook by remember { mutableStateOf<Book?>(null) }
    var convertJob by remember { mutableStateOf<Job?>(null) }
    var convertingTitle by remember { mutableStateOf("") }
    var convertMode by remember { mutableStateOf("OCR") }
    var donePages by remember { mutableStateOf(0) }
    var totalPages by remember { mutableStateOf(0) }

    // 导入 PDF 时询问：原样导入 还是 OCR 转 EPUB
    var pendingPdf by remember { mutableStateOf<android.net.Uri?>(null) }

    suspend fun importAll(uris: List<android.net.Uri>) {
        importing = true
        var ok = 0
        uris.forEach { uri ->
            val result = runCatching { Graph.repo.importFromUri(uri) }
            val book = result.getOrNull()
            if (book != null) {
                ok++
                // 扫描版 PDF 没有文字层，导入后立刻说清楚，别让人以为坏了
                if (book.format == "pdf" && book.totalLength < 50) {
                    Toast.makeText(
                        context,
                        "《${book.title}》是扫描版 PDF（没有文字层），已按 PDF 原样导入；需要阅读文字时可在书库长按它 → 转为 EPUB（OCR）",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                Toast.makeText(context, "导入失败：${result.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
            }
        }
        importing = false
        if (ok > 0) Toast.makeText(context, "已导入 $ok 本书", Toast.LENGTH_SHORT).show()
    }

    fun startOcr(book: Book) {
        if (convertJob != null) return
        convertingTitle = book.title
        convertMode = "OCR"
        donePages = 0
        totalPages = 0
        convertJob = scope.launch {
            try {
                Graph.repo.ocrPdfToEpub(book) { done, total ->
                    donePages = done
                    totalPages = total
                }
                Toast.makeText(context, "OCR 完成，书库新增一本「（OCR 文字版）」，原 PDF 保留不变", Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                Toast.makeText(context, "已取消转换", Toast.LENGTH_SHORT).show()
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "转换失败：${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                convertJob = null
            }
        }
    }

    fun startExportPdf(book: Book) {
        if (convertJob != null) return
        convertingTitle = book.title
        convertMode = "PDF"
        donePages = 0
        totalPages = 0
        convertJob = scope.launch {
            try {
                Graph.repo.bookToPdf(book) { pages -> donePages = pages }
                Toast.makeText(context, "已生成 PDF 版本，可在书库中查看", Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                Toast.makeText(context, "已取消", Toast.LENGTH_SHORT).show()
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "导出失败：${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                convertJob = null
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        // 只选了一个 PDF：先问清楚要不要走 OCR
        if (uris.size == 1 && Graph.repo.isPdf(uris.first())) {
            pendingPdf = uris.first()
        } else {
            scope.launch { importAll(uris) }
        }
    }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            Column(modifier = Modifier.background(Color.White)) {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("LiRead", color = LiReadGreen, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                            Spacer(Modifier.width(8.dp))
                            Text("书库", fontSize = 15.sp, color = Color(0xFF6B776B))
                        }
                    },
                    actions = {
                        IconButton(onClick = onSearch) {
                            Icon(Icons.Default.Search, contentDescription = "全文搜索")
                        }
                        IconButton(onClick = onNotes) {
                            Icon(Icons.Default.Note, contentDescription = "我的笔记")
                        }
                        IconButton(onClick = onDownload) {
                            Text("下载", fontSize = 13.sp, color = LiReadGreen, fontWeight = FontWeight.Medium)
                        }
                        IconButton(onClick = onSettings) {
                            Icon(Icons.Default.Settings, contentDescription = "设置")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White)
                )

                // 首页常驻入口：交流（24 小时帖子）+ 注册/登录
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(LiReadGreen.copy(alpha = 0.10f))
                            .clickable(onClick = onCommunity)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Forum,
                            contentDescription = null,
                            tint = LiReadGreen,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("交流", fontSize = 13.sp, color = Color(0xFF2F3D26), fontWeight = FontWeight.Medium)
                        Spacer(Modifier.width(6.dp))
                        Text("24 小时", fontSize = 10.sp, color = Color(0xFF8B978B))
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xFFF1F3EE))
                            .clickable(onClick = onAccount)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Person,
                            contentDescription = null,
                            tint = Color(0xFF4A5544),
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (loggedIn) userName.ifBlank { "我的账号" } else "注册/登录",
                            fontSize = 13.sp,
                            color = Color(0xFF2F3D26),
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { picker.launch(arrayOf("*/*")) },
                containerColor = LiReadGreen,
                contentColor = Color.White,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("导入书籍") }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (books.isEmpty() && !importing) {
                EmptyLibrary()
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(books, key = { it.id }) { book ->
                        BookRow(
                            book = book,
                            coverTick = coverTick,
                            onClick = { onOpenBook(book.id) },
                            onLongClick = { actionBook = book }
                        )
                    }
                }
            }

            if (importing) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 96.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xF2FFFFFF))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = LiReadGreen)
                    Spacer(Modifier.width(10.dp))
                    Text("正在解析并导入…", fontSize = 13.sp, color = Color(0xFF4A5544))
                }
            }
        }
    }

    pendingDelete?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这本书？") },
            text = { Text("《${book.title}》的正文、阅读进度与全部笔记都会被删除，此操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    val target = book
                    pendingDelete = null
                    scope.launch { Graph.repo.deleteBook(target) }
                }) { Text("删除", color = Color(0xFFC0392B)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }

    // 长按书籍 → 操作面板（OCR 转 EPUB / 删除）
    actionBook?.let { book ->
        ModalBottomSheet(onDismissRequest = { actionBook = null }) {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Text(
                    book.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "${book.format.uppercase()} · ${formatLength(book.totalLength)}",
                    fontSize = 12.sp,
                    color = Color(0xFF7C887C)
                )
                Spacer(Modifier.height(16.dp))

                if (book.format == "pdf") {
                    ActionRow(
                        title = "转为 EPUB（OCR 识别）",
                        subtitle = "把扫描版 / 图片版 PDF 逐页识别成文字，生成可搜索、可划重点、可朗读的 EPUB"
                    ) {
                        actionBook = null
                        startOcr(book)
                    }
                } else {
                    ActionRow(
                        title = "转为 PDF",
                        subtitle = "把这本书排版导出成 PDF 文件，可在书库中打开，也方便分享或打印"
                    ) {
                        actionBook = null
                        startExportPdf(book)
                    }
                }

                ActionRow(
                    title = "删除这本书",
                    subtitle = "会连同阅读进度和全部笔记一起删除"
                ) {
                    actionBook = null
                    pendingDelete = book
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    // 转换进度（OCR → EPUB，或 EPUB/其他 → PDF）
    if (convertJob != null) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text(if (convertMode == "PDF") "导出为 PDF" else "OCR 转换为 EPUB") },
            text = {
                Column {
                    Text(
                        "《$convertingTitle》",
                        fontSize = 13.sp,
                        color = Color(0xFF6B776B),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = {
                            if (convertMode == "PDF") {
                                if (donePages > 0) 1f else 0f
                            } else if (totalPages > 0) {
                                donePages.toFloat() / totalPages
                            } else {
                                0f
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = LiReadGreen,
                        trackColor = Color(0xFFE2E8DC)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        when {
                            convertMode == "PDF" && donePages > 0 -> "已排版 $donePages 页，正在写出文件…"
                            convertMode == "PDF" -> "正在排版…"
                            totalPages > 0 -> "正在识别第 ${(donePages + 1).coerceAtMost(totalPages)} / $totalPages 页…"
                            else -> "正在准备…"
                        },
                        fontSize = 12.sp,
                        color = Color(0xFF7C887C)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (convertMode == "PDF") {
                            "文字版书籍导出很快；页数多时请稍等。"
                        } else {
                            "页数多时需要几分钟，请保持屏幕亮着。转换期间可以继续用手机，但别切走太久。"
                        },
                        fontSize = 11.sp,
                        color = Color(0xFF9AA79A),
                        lineHeight = 16.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { convertJob?.cancel() }) {
                    Text("取消", color = Color(0xFFC0392B))
                }
            }
        )
    }

    // 导入 PDF：默认原样导入，只有用户主动点 OCR 才转 EPUB
    pendingPdf?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingPdf = null },
            title = { Text("这是一个 PDF 文件") },
            text = {
                Column {
                    Text(
                        "默认按 PDF 原版式导入：翻页看到的就是原书页面，不做任何转换。",
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = Color(0xFF4A5544)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "只有扫描版 / 图片版 PDF 才需要 OCR：它没有文字层，不能搜索、划重点和朗读。",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = Color(0xFF8B978B)
                    )
                    Spacer(Modifier.height(14.dp))
                    ChoiceButton("额外生成 OCR 文字版 EPUB（可选）") {
                        val target = uri
                        pendingPdf = null
                        scope.launch {
                            importing = true
                            val result = runCatching { Graph.repo.importFromUri(target) }
                            importing = false
                            val book = result.getOrNull()
                            if (book == null) {
                                Toast.makeText(
                                    context,
                                    "导入失败：${result.exceptionOrNull()?.message}",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                startOcr(book)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = uri
                    pendingPdf = null
                    scope.launch { importAll(listOf(target)) }
                }) {
                    Text("直接导入 PDF", color = LiReadGreen)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPdf = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ChoiceButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFF1F7EE))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(text, fontSize = 13.sp, color = Color(0xFF2F3D26), fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp)
    ) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFF2B3327))
        Spacer(Modifier.height(3.dp))
        Text(subtitle, fontSize = 12.sp, color = Color(0xFF8B978B), lineHeight = 17.sp)
    }
}

@Composable
private fun EmptyLibrary() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Default.MenuBook,
            contentDescription = null,
            tint = LiReadGreenLight,
            modifier = Modifier.size(72.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text("书库还是空的", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            "点右下角「导入书籍」，从手机里挑一本 TXT / EPUB / PDF / Markdown / HTML 文件。",
            fontSize = 13.sp,
            color = Color(0xFF6B776B),
            lineHeight = 20.sp
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun BookRow(book: Book, coverTick: Int, onClick: () -> Unit, onLongClick: () -> Unit) {
    val context = LocalContext.current
    // PDF 用原书首屏当封面，其它格式用首字渐变块
    val coverBitmap = remember(book.id, book.filePath, coverTick) {
        val file = CoverExtractor.coverFile(context, book.filePath)
        if (file.exists() && file.length() > 0) BitmapFactory.decodeFile(file.absolutePath) else null
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF7F9F4)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(width = 46.dp, height = 62.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Brush.verticalGradient(listOf(LiReadGreen, LiReadGreenLight))),
                contentAlignment = Alignment.Center
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = book.title.take(1),
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    book.title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        if (book.author.isNotBlank()) append(book.author).append(" · ")
                        append(book.format.uppercase())
                        append(" · ")
                        append(formatLength(book.totalLength))
                    },
                    fontSize = 12.sp,
                    color = Color(0xFF7C887C),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { book.lastProgress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = LiReadGreen,
                    trackColor = Color(0xFFE0E7DC)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    if (book.lastOffset > 0) "已读 ${(book.lastProgress * 100).toInt()}%" else "尚未开始",
                    fontSize = 11.sp,
                    color = Color(0xFF9AA79A)
                )
            }
        }
    }
}

fun formatLength(length: Int): String = when {
    length >= 10000 -> "${length / 10000} 万字"
    length >= 1000 -> "${length / 1000} 千字"
    else -> "$length 字"
}

@Suppress("unused")
private fun toast(context: Context, text: String) {
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}
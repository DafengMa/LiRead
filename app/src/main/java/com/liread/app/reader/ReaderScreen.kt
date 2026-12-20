package com.liread.app.reader

import android.app.Application
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.liread.app.data.Note
import com.liread.app.dict.LookupDialog
import com.liread.app.ui.LiReadGreen
import com.liread.app.ui.LiReadGreenSoft
import com.liread.app.util.Lookup
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class SelectionRequest(val start: Int, val end: Int, val quote: String)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReaderScreen(
    app: Application,
    bookId: Long,
    initialOffset: Int,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm: ReaderViewModel = viewModel(
        key = "reader_$bookId",
        factory = ReaderViewModel.factory(app, bookId, initialOffset)
    )
    val settings = vm.settings
    val bg = Color(settings.bgColor)
    val fg = Color(settings.textColor)
    val night = ReaderSettings.isNight(settings.bgColor)
    val barBg = if (night) Color(0xFF1C2024) else Color(0xFFFBFCF8)
    val barFg = if (night) Color(0xFFD3D8DC) else Color(0xFF37402F)

    // PDF 默认走「原书页面」渲染；用户点「文字层」才切到抽取文字重排，用于划词/笔记/朗读
    val loadedBook = vm.book
    val isPdfBook = loadedBook != null && loadedBook.format.equals("pdf", ignoreCase = true)
    var pdfTextMode by remember { mutableStateOf(false) }
    if (loadedBook != null && isPdfBook && !pdfTextMode) {
        PdfReaderView(
            book = loadedBook,
            initialPage = if (initialOffset >= 0) initialOffset else loadedBook.lastOffset,
            onBack = onBack,
            onConverted = onBack,
            onSwitchToText = {
                pdfTextMode = true
                android.widget.Toast.makeText(
                    context,
                    "已切到文字层：可划词、写笔记、朗读；点右上「原版页」看原书版式",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
        )
        return
    }

    var showToc by remember { mutableStateOf(false) }
    var showNotes by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showTts by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var thoughtRequest by remember { mutableStateOf<SelectionRequest?>(null) }
    var lookupWord by remember { mutableStateOf<String?>(null) }
    var speakingRange by remember { mutableStateOf<IntRange?>(null) }
    var speakingPageStart by remember { mutableStateOf(-1) }
    var selectionActive by remember { mutableStateOf(false) }
    val highlightColor = remember { mutableStateOf(Note.HIGHLIGHT_YELLOW) }

    val tts = remember { TtsController(context) }
    DisposableEffect(Unit) {
        onDispose { tts.shutdown() }
    }

    val pagerState = rememberPagerState(pageCount = { vm.pages.size })

    fun speakCurrentPage() {
        val page = vm.pages.getOrNull(vm.pageIndex) ?: return
        val end = (page.last + 1).coerceAtMost(vm.text.length)
        if (page.first >= end) return
        val pageText = vm.text.substring(page.first, end)
        tts.setRate(settings.ttsRate)
        tts.setVolume(settings.ttsVolume)
        speakingPageStart = page.first
        speakingRange = null
        tts.speak(
            text = pageText,
            onRange = { s, e ->
                // 只高亮当前正在朗读的这一页
                if (vm.pages.getOrNull(vm.pageIndex)?.first == page.first) {
                    speakingRange = s until e
                }
            },
            onFinish = {
                speakingRange = null
                scope.launch {
                    delay(400)
                    if (vm.nextPage()) {
                        delay(250)
                        speakCurrentPage()
                    }
                }
            }
        )
    }

    fun stopSpeaking() {
        tts.stop()
        speakingRange = null
        speakingPageStart = -1
    }

    // 用户滑动 → 回写页码并保存进度
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { index -> vm.onPageChange(index) }
    }
    // 目录 / 笔记 / 搜索定位后的跳转
    LaunchedEffect(vm.jumpToken) {
        if (vm.pages.isNotEmpty()) {
            val target = vm.pageIndex.coerceIn(0, vm.pages.lastIndex)
            if (pagerState.currentPage != target) pagerState.scrollToPage(target)
        }
    }
    // 重新分页（改字号 / 字体 / 行距 / 旋转屏幕）后，把 Pager 对齐到同样的阅读位置
    LaunchedEffect(vm.pages) {
        if (vm.pages.isNotEmpty()) {
            val target = vm.pageIndex.coerceIn(0, vm.pages.lastIndex)
            if (pagerState.currentPage != target) pagerState.scrollToPage(target)
        }
    }

    val currentOffset = vm.pages.getOrNull(vm.pageIndex)?.first ?: 0
    val chapterTitle = remember(vm.chapters, currentOffset) {
        vm.chapters.lastOrNull { it.offset <= currentOffset }?.title.orEmpty()
    }
    Column(modifier = Modifier.fillMaxSize().background(bg)) {

        // ---------- 顶栏 ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(barBg)
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = barFg)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    vm.book?.title ?: "加载中…",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = barFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    chapterTitle.ifBlank {
                        if (isPdfBook) "文字层 · 可划词 / 笔记 / 朗读"
                        else vm.book?.format?.uppercase().orEmpty()
                    },
                    fontSize = 11.sp,
                    color = if (night) Color(0xFF98A1A8) else Color(0xFF8B978B),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isPdfBook) {
                TextButton(
                    onClick = { pdfTextMode = false },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("原版页", fontSize = 12.sp, color = barFg)
                }
            }
            IconButton(onClick = { showSearch = true }) {
                Icon(Icons.Default.Search, contentDescription = "书内搜索", tint = barFg)
            }
            IconButton(onClick = { showToc = true }) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = "目录", tint = barFg)
            }
            IconButton(onClick = { showNotes = true }) {
                Text("记", color = barFg, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            IconButton(onClick = { showSettings = true }) {
                Text("Aa", color = barFg, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }

        // ---------- 正文分页 ----------
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 8.dp)
                .onSizeChanged { size -> vm.onContentSizeChanged(size.width, size.height) }
        ) {
            if (vm.pages.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (!vm.loading && vm.text.isBlank()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        ) {
                            Text("这本书没有可显示的文字", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = barFg)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "PDF 原样导入时是按文字层读取的；扫描版（整页图片）没有文字层，就会显示成空页。\n回到书库长按这本书，选「转为 EPUB（OCR 识别）」就能读、能搜索、能朗读。",
                                fontSize = 12.sp,
                                lineHeight = 19.sp,
                                color = if (night) Color(0xFF98A1A8) else Color(0xFF7C887C)
                            )
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = LiReadGreen, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                            Spacer(Modifier.height(10.dp))
                            Text("正在排版分页…", fontSize = 12.sp, color = Color(0xFF8B978B))
                        }
                    }
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondBoundsPageCount = 1,
                    userScrollEnabled = !selectionActive,
                    key = { index -> vm.pages.getOrNull(index)?.first ?: index }
                ) { index ->
                    val page = vm.pages.getOrNull(index)
                    if (page != null) {
                        ReaderPage(
                            page = page,
                            vm = vm,
                            speakingRange = if (speakingPageStart == page.first) speakingRange else null,
                            onSelectionActive = { selectionActive = it },
                            onAction = { action, start, end, quote ->
                                when (action) {
                                    SelectionAction.LOOKUP -> lookupWord = quote.trim().take(60)
                                    SelectionAction.WEB_SEARCH -> Lookup.webSearch(context, quote)
                                    SelectionAction.HIGHLIGHT -> vm.addHighlight(start, end, quote, highlightColor.value)
                                    SelectionAction.THOUGHT -> thoughtRequest = SelectionRequest(start, end, quote)
                                    SelectionAction.SPEAK -> {
                                        speakingPageStart = page.first
                                        speakingRange = (start - page.first) until (end - page.first)
                                        tts.speak(quote, onFinish = { speakingRange = null })
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }

        // ---------- 底部：可拖动进度条 + 页码 ----------
        val totalPages = vm.pages.size.coerceAtLeast(1)
        var seekValue by remember { mutableStateOf<Float?>(null) }
        val shownPage = (seekValue ?: (vm.pageIndex + 1).toFloat()).coerceIn(1f, totalPages.toFloat())
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(barBg)
                .padding(start = 16.dp, end = 12.dp, top = 2.dp, bottom = 6.dp)
        ) {
            if (vm.pages.isNotEmpty()) {
                Slider(
                    value = shownPage,
                    onValueChange = { seekValue = it },
                    onValueChangeFinished = {
                        val target = ((seekValue ?: shownPage).roundToInt() - 1)
                            .coerceIn(0, vm.pages.lastIndex.coerceAtLeast(0))
                        seekValue = null
                        scope.launch { pagerState.scrollToPage(target) }
                    },
                    valueRange = 1f..totalPages.toFloat(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(26.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = LiReadGreen,
                        activeTrackColor = LiReadGreen,
                        inactiveTrackColor = if (night) Color(0xFF333A3F) else Color(0xFFE2E8DC)
                    )
                )
            } else {
                Spacer(Modifier.height(10.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (vm.pages.isEmpty()) "暂无分页" else "第 ${shownPage.roundToInt()} 页 / 共 $totalPages 页",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = barFg
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (vm.pages.isEmpty()) "" else "${(shownPage / totalPages * 100).toInt()}%",
                    fontSize = 12.sp,
                    color = LiReadGreen,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { if (tts.isSpeaking) stopSpeaking() else speakCurrentPage() },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        if (tts.isSpeaking) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = "朗读",
                        tint = LiReadGreen
                    )
                }
                IconButton(onClick = { showTts = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Settings, contentDescription = "朗读设置", tint = barFg)
                }
                IconButton(
                    onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0)) } },
                    enabled = vm.pageIndex > 0,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一页", tint = barFg)
                }
                IconButton(
                    onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(vm.pages.lastIndex)) } },
                    enabled = vm.pageIndex < vm.pages.lastIndex,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下一页", tint = barFg)
                }
            }
        }
    }

    // ---------- 选词查词典（内置离线词典 + 在线补充） ----------
    lookupWord?.let { word ->
        LookupDialog(word = word, onDismiss = { lookupWord = null })
    }

    // ---------- 写感想 ----------
    thoughtRequest?.let { request ->
        var content by remember(request) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { thoughtRequest = null },
            title = { Text("写感想") },
            text = {
                Column {
                    Text(
                        "「${request.quote}」",
                        fontSize = 13.sp,
                        color = Color(0xFF6B776B),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 110.dp),
                        placeholder = { Text("写下你的想法…", fontSize = 14.sp) }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.addThought(request.start, request.end, request.quote, content.trim())
                    thoughtRequest = null
                }) { Text("保存", color = LiReadGreen) }
            },
            dismissButton = {
                TextButton(onClick = { thoughtRequest = null }) { Text("取消") }
            }
        )
    }

    // ---------- 目录 ----------
    if (showToc) {
        ModalBottomSheet(onDismissRequest = { showToc = false }) {
            Text(
                "目录",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 20.dp, bottom = 8.dp)
            )
            if (vm.chapters.isEmpty()) {
                Text(
                    "这本书没有识别到章节，可以用底部进度条或书内搜索定位。",
                    fontSize = 13.sp,
                    color = Color(0xFF7C887C),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(vm.chapters) { chapter ->
                        Text(
                            chapter.title,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.jumpToOffset(chapter.offset)
                                    showToc = false
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp)
                        )
                        HorizontalDivider(color = Color(0xFFF0F3EE))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    // ---------- 本书笔记 ----------
    if (showNotes) {
        ModalBottomSheet(onDismissRequest = { showNotes = false }) {
            Text(
                "本书笔记（${vm.notes.size}）",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 20.dp, bottom = 8.dp)
            )
            if (vm.notes.isEmpty()) {
                Text(
                    "还没有笔记。长按选中句子后，可以「划重点」或「写感想」。",
                    fontSize = 13.sp,
                    color = Color(0xFF7C887C),
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(vm.notes, key = { it.id }) { note ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.jumpToOffset(note.startOffset)
                                    showNotes = false
                                }
                                .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    note.quote.ifBlank { note.content },
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (note.type == Note.TYPE_THOUGHT && note.content.isNotBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "感想：${note.content}",
                                        fontSize = 12.sp,
                                        color = Color(0xFF7C887C),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = { vm.deleteNote(note) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "删除笔记",
                                    tint = Color(0xFFB9C7B2),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = Color(0xFFF0F3EE))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    // ---------- 阅读设置 ----------
    if (showSettings) {
        ModalBottomSheet(onDismissRequest = { showSettings = false }) {
            SettingsPanel(
                settings = settings,
                highlightColor = highlightColor.value,
                onSettings = { vm.updateSettings(it) },
                onHighlightColor = { highlightColor.value = it }
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    // ---------- AI 朗读 ----------
    if (showTts) {
        ModalBottomSheet(onDismissRequest = { showTts = false }) {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Text("AI 朗读", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("使用系统语音引擎，从当前页开始逐页朗读。", fontSize = 12.sp, color = Color(0xFF7C887C))
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { if (tts.isSpeaking) stopSpeaking() else speakCurrentPage() }) {
                        Icon(
                            if (tts.isSpeaking) Icons.Default.Stop else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = LiReadGreen
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (tts.isSpeaking) "停止朗读" else "开始朗读", color = LiReadGreen)
                    }
                }
                Text("语速 ${"%.1f".format(settings.ttsRate)}×", fontSize = 13.sp)
                Slider(
                    value = settings.ttsRate,
                    onValueChange = { vm.updateTts(rate = it) ; tts.setRate(it) },
                    valueRange = 0.5f..2.5f
                )
                Text("音量 ${(settings.ttsVolume * 100).toInt()}%", fontSize = 13.sp)
                Slider(
                    value = settings.ttsVolume,
                    onValueChange = { vm.updateTts(volume = it); tts.setVolume(it) },
                    valueRange = 0f..1f
                )
                Text(
                    "提示：最终音量还会叠加手机媒体音量，可用音量键调节。",
                    fontSize = 11.sp,
                    color = Color(0xFF9AA79A)
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    // ---------- 书内搜索 ----------
    if (showSearch) {
        var keyword by remember { mutableStateOf("") }
        var hits by remember { mutableStateOf<List<Int>>(emptyList()) }
        ModalBottomSheet(onDismissRequest = { showSearch = false }) {
            Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                Text("在本书中搜索", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("输入关键词", fontSize = 14.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        scope.launch { hits = vm.findInBook(keyword) }
                    })
                )
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = { scope.launch { hits = vm.findInBook(keyword) } }) {
                    Text("搜索", color = LiReadGreen)
                }
                if (hits.isNotEmpty()) {
                    Text("${hits.size} 处匹配", fontSize = 12.sp, color = Color(0xFF7C887C))
                }
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(hits) { offset ->
                        Text(
                            vm.snippetAt(offset),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.jumpToOffset(offset)
                                    showSearch = false
                                }
                                .padding(vertical = 10.dp)
                        )
                        HorizontalDivider(color = Color(0xFFF0F3EE))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** 阅读页：一页正文对应一个原生 TextView，保留系统级选中与浮动菜单 */
@Composable
private fun ReaderPage(
    page: IntRange,
    vm: ReaderViewModel,
    speakingRange: IntRange?,
    onSelectionActive: (Boolean) -> Unit,
    onAction: (SelectionAction, Int, Int, String) -> Unit
) {
    val settings = vm.settings
    val highlights = remember(vm.notes, page) {
        vm.notes.filter {
            it.type == Note.TYPE_HIGHLIGHT &&
                it.endOffset > page.first &&
                it.startOffset < page.last + 1
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx -> ReaderPageView(ctx) },
        update = { view ->
            view.onAction = onAction
            view.onSelectionActive = onSelectionActive
            val end = (page.last + 1).coerceAtMost(vm.text.length)
            if (page.first < end) {
                view.bind(vm.text.substring(page.first, end), page.first, settings, highlights, speakingRange)
            }
        }
    )
}

@Composable
private fun SettingsPanel(
    settings: ReaderSettings,
    highlightColor: Int,
    onSettings: (ReaderSettings) -> Unit,
    onHighlightColor: (Int) -> Unit
) {
    var localSize by remember(settings.fontSize) { mutableStateOf(settings.fontSize) }
    var localSpacing by remember(settings.lineSpacing) { mutableStateOf(settings.lineSpacing) }

    Column(modifier = Modifier.padding(horizontal = 20.dp)) {
        Text("字号 ${localSize.toInt()}", fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Slider(
            value = localSize,
            onValueChange = { localSize = it },
            onValueChangeFinished = { onSettings(settings.copy(fontSize = localSize)) },
            valueRange = 12f..32f
        )
        Text("行距 ${"%.1f".format(localSpacing)}", fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Slider(
            value = localSpacing,
            onValueChange = { localSpacing = it },
            onValueChangeFinished = { onSettings(settings.copy(lineSpacing = localSpacing)) },
            valueRange = 1.1f..2.4f
        )
        Spacer(Modifier.height(8.dp))
        Text("字体", fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReaderSettings.FONT_OPTIONS.forEach { (key, label) ->
                ChoicePill(label, settings.fontKey == key) {
                    onSettings(settings.copy(fontKey = key))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("背景", fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReaderSettings.PALETTES.forEach { palette ->
                val selected = settings.bgColor == palette.bg
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(palette.bg))
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) LiReadGreen else Color(0xFFD5DCD0),
                            shape = CircleShape
                        )
                        .clickable {
                            onSettings(settings.copy(bgColor = palette.bg, textColor = palette.text))
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) {
                        Text("✓", fontSize = 14.sp, color = Color(palette.text))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            ReaderSettings.PALETTES.joinToString(" · ") { it.name },
            fontSize = 11.sp,
            color = Color(0xFF9AA79A)
        )
        Spacer(Modifier.height(16.dp))
        Text("重点颜色", fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Note.HIGHLIGHT_COLORS.forEach { color ->
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(color))
                        .border(
                            width = if (highlightColor == color) 2.5.dp else 1.dp,
                            color = if (highlightColor == color) LiReadGreen else Color(0xFFE1E6DC),
                            shape = CircleShape
                        )
                        .clickable { onHighlightColor(color) }
                )
            }
        }
    }
}

@Composable
private fun ChoicePill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) LiReadGreen else LiReadGreenSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp)
    ) {
        Text(label, fontSize = 13.sp, color = if (selected) Color.White else Color(0xFF3C4A2F))
    }
}
package com.liread.app.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Note
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.liread.app.data.Graph
import com.liread.app.data.Note
import com.liread.app.ui.LiReadGreen
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    onBack: () -> Unit,
    onOpenBookAt: (Long, Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    val notes by Graph.repo.observeAllNotes().collectAsState(initial = emptyList())
    val books by Graph.repo.observeBooks().collectAsState(initial = emptyList())
    val titleMap = remember(books) { books.associate { it.id to it.title } }

    Scaffold(
        containerColor = Color.White,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "我的笔记（${notes.size}）",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.White)
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (notes.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Note, null, tint = Color(0xFFB9C7B2), modifier = Modifier.size(64.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("还没有笔记", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "阅读时长按选中句子，就能「划重点」或「写感想」，它们都会汇总到这里。",
                        fontSize = 13.sp,
                        color = Color(0xFF7C887C),
                        lineHeight = 20.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(notes, key = { it.id }) { note ->
                        NoteCard(
                            note = note,
                            bookTitle = titleMap[note.bookId] ?: "",
                            onClick = { onOpenBookAt(note.bookId, note.startOffset) },
                            onDelete = { scope.launch { Graph.repo.deleteNote(note) } }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoteCard(
    note: Note,
    bookTitle: String,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val isThought = note.type == Note.TYPE_THOUGHT
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFF9FAF6)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (isThought) "感想" else "重点",
                    fontSize = 10.sp,
                    color = if (isThought) Color(0xFF8A6D1F) else LiReadGreen,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (isThought) Color(0xFFFFF3D6) else Color(0xFFE7F3DE))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    bookTitle,
                    fontSize = 12.sp,
                    color = Color(0xFF6B776B),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = "删除",
                        tint = Color(0xFFB9C7B2),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (note.quote.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "「${note.quote}」",
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = Color(0xFF56614F),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isThought && note.content.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(note.content, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(note.createdAt)),
                fontSize = 11.sp,
                color = Color(0xFFA6B3A1)
            )
        }
    }
}
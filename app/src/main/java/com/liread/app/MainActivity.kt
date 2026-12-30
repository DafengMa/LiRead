package com.liread.app

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.liread.app.auth.AuthScreen
import com.liread.app.community.CommunityScreen
import com.liread.app.data.Graph
import com.liread.app.data.SitesStore
import com.liread.app.library.LibraryScreen
import com.liread.app.notes.NotesScreen
import com.liread.app.reader.ReaderScreen
import com.liread.app.search.SearchScreen
import com.liread.app.settings.SettingsScreen
import com.liread.app.ui.LiReadTheme
import com.liread.app.ui.SplashOverlay
import com.liread.app.web.BookBrowserScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleViewIntent(intent)

        setContent {
            LiReadTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Color.White) {
                    LiReadRoot()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleViewIntent(intent)
    }

    /** 支持从文件管理器「用 LiRead 打开」直接导入 */
    private fun handleViewIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (intent.action != Intent.ACTION_VIEW) return
        lifecycleScope.launch {
            runCatching { Graph.repo.importFromUri(data) }
        }
    }
}

@Composable
private fun LiReadRoot() {
    val navController = rememberNavController()
    val context = LocalContext.current
    var showSplash by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        delay(1100)
        showSplash = false
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(navController = navController, startDestination = "library") {

            composable("library") {
                LibraryScreen(
                    onOpenBook = { id -> navController.navigate("reader/$id?offset=-1") },
                    onSearch = { navController.navigate("search") },
                    onNotes = { navController.navigate("notes") },
                    onSettings = { navController.navigate("settings") },
                    onCommunity = { navController.navigate("community") },
                    onAccount = { navController.navigate("auth") },
                    onDownload = {
                        val site = SitesStore.load(context).firstOrNull()?.url
                        if (site.isNullOrBlank()) {
                            // 不再预置书源：先让用户去设置里填网址
                            android.widget.Toast.makeText(
                                context,
                                "还没有书源，请先在设置里添加站点网址",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                            navController.navigate("settings")
                        } else {
                            navController.navigate("browser?url=${android.net.Uri.encode(site)}")
                        }
                    }
                )
            }

            composable("settings") {
                SettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenSite = { siteUrl ->
                        navController.navigate("browser?url=${android.net.Uri.encode(siteUrl)}")
                    }
                )
            }

            composable(
                route = "browser?url={url}",
                arguments = listOf(
                    navArgument("url") { type = NavType.StringType; defaultValue = "" }
                )
            ) { entry ->
                val url = entry.arguments?.getString("url").orEmpty()
                if (url.isBlank()) {
                    LaunchedEffect(Unit) {
                        android.widget.Toast.makeText(
                            context,
                            "还没有书源，请先在设置里添加站点网址",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                        navController.popBackStack()
                    }
                } else {
                    BookBrowserScreen(
                        url = url,
                        onBack = { navController.popBackStack() },
                        onImported = { }
                    )
                }
            }

            composable(
                route = "reader/{bookId}?offset={offset}",
                arguments = listOf(
                    navArgument("bookId") { type = NavType.LongType },
                    navArgument("offset") { type = NavType.IntType; defaultValue = -1 }
                )
            ) { entry ->
                val bookId = entry.arguments?.getLong("bookId") ?: 0L
                val offset = entry.arguments?.getInt("offset") ?: -1
                ReaderScreen(
                    app = context.applicationContext as Application,
                    bookId = bookId,
                    initialOffset = offset,
                    onBack = { navController.popBackStack() }
                )
            }

            composable("community") {
                CommunityScreen(
                    onBack = { navController.popBackStack() },
                    onLogin = { navController.navigate("auth") },
                    onOpenSettings = { navController.navigate("settings") }
                )
            }

            composable("auth") {
                AuthScreen(
                    onBack = { navController.popBackStack() },
                    onDone = {
                        android.widget.Toast.makeText(
                            context,
                            "已登录，可以去「交流」发帖了",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                        navController.popBackStack()
                    },
                    onOpenSettings = { navController.navigate("settings") }
                )
            }

            composable("search") {                SearchScreen(
                    onBack = { navController.popBackStack() },
                    onOpenBookAt = { bookId, offset ->
                        navController.navigate("reader/$bookId?offset=$offset")
                    }
                )
            }

            composable("notes") {
                NotesScreen(
                    onBack = { navController.popBackStack() },
                    onOpenBookAt = { bookId, offset ->
                        navController.navigate("reader/$bookId?offset=$offset")
                    }
                )
            }
        }

        if (showSplash) {
            SplashOverlay()
        }
    }
}
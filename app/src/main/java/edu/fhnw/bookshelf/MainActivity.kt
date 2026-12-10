package edu.fhnw.bookshelf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import java.io.File

enum class Tab(val label: String, val icon: ImageVector) {
    DISCOVER("Discover", Icons.Rounded.Explore),
    SHELF("My Shelf", Icons.Rounded.CollectionsBookmark),
    ABOUT("About", Icons.Rounded.Info),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        OpenLibrary.init(this)
        CoverCache.dir = File(cacheDir, "covers").apply { mkdirs() }
        val store = Store(this)
        val search = SearchState()
        setContent { ShelfieTheme { ShelfieApp(store, search) } }
    }
}

@Composable
fun ShelfieApp(store: Store, search: SearchState) {
    var tab by remember { mutableStateOf(Tab.DISCOVER) }
    var open by remember { mutableStateOf<Book?>(null) }
    var confetti by remember { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }

    BackHandler(open != null) { open = null }

    AuroraBackground {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 600.dp
            Row(Modifier.fillMaxSize()) {
                if (wide) {
                    NavigationRail(containerColor = Color(0x66100B2E), modifier = Modifier.fillMaxHeight()) {
                        Spacer(Modifier.height(24.dp))
                        Tab.entries.forEach { t ->
                            NavigationRailItem(
                                selected = tab == t && open == null,
                                onClick = { tab = t; open = null },
                                icon = { BadgedIcon(t, store) }, label = { Text(t.label) },
                            )
                        }
                    }
                }
                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = { SnackbarHost(snackbar) },
                    bottomBar = {
                        if (!wide) NavigationBar(containerColor = Color(0xCC100B2E)) {
                            Tab.entries.forEach { t ->
                                NavigationBarItem(
                                    selected = tab == t && open == null,
                                    onClick = { tab = t; open = null },
                                    icon = { BadgedIcon(t, store) }, label = { Text(t.label) },
                                )
                            }
                        }
                    },
                ) { pad ->
                    Box(Modifier.fillMaxSize().padding(pad)) {
                        AnimatedContent(
                            targetState = open?.let { "d" + it.key } ?: tab.name,
                            transitionSpec = {
                                (fadeIn() + scaleIn(initialScale = 0.94f)) togetherWith (fadeOut() + scaleOut(targetScale = 1.04f))
                            }, label = "screens",
                        ) { target ->
                            val book = open
                            when {
                                target.startsWith("d") && book != null -> DetailScreen(
                                    book, store, wide, onBack = { open = null },
                                    onFinished = { confetti++ }, snackbar = snackbar,
                                )
                                target == Tab.DISCOVER.name -> DiscoverScreen(search, store, onOpen = { open = it })
                                target == Tab.SHELF.name -> ShelfScreen(store, onOpen = { open = it }, onDiscover = { tab = Tab.DISCOVER }, snackbar = snackbar)
                                else -> AboutScreen()
                            }
                        }
                    }
                }
            }
            Confetti(confetti)
        }
    }
}

@Composable
private fun BadgedIcon(t: Tab, store: Store) {
    val n = store.shelf.count { it.status == ReadStatus.READING }
    if (t == Tab.SHELF && n > 0) {
        BadgedBox(badge = { Badge(containerColor = Pal.Amber, contentColor = Color.Black) { Text("$n") } }) { Icon(t.icon, t.label) }
    } else Icon(t.icon, t.label)
}

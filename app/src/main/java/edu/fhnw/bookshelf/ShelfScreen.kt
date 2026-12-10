package edu.fhnw.bookshelf

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.Calendar

enum class SortBy(val label: String) { RECENT("Recently added"), TITLE("Title"), RATING("My rating") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShelfScreen(store: Store, onOpen: (Book) -> Unit, onDiscover: () -> Unit, snackbar: SnackbarHostState) {
    var filter by remember { mutableStateOf<ReadStatus?>(null) }
    var sort by remember { mutableStateOf(SortBy.RECENT) }
    val scope = rememberCoroutineScope()
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

    val year = Calendar.getInstance().get(Calendar.YEAR)
    val finishedThisYear = store.shelf.count { e ->
        e.status == ReadStatus.FINISHED && e.finishedAt != null && Calendar.getInstance().apply { timeInMillis = e.finishedAt }.get(Calendar.YEAR) == year
    }
    val pagesRead = store.shelf.sumOf { if (it.status == ReadStatus.FINISHED) (it.book.pages ?: 0) else it.pagesRead }

    val list = store.shelf.filter { filter == null || it.status == filter }.let { l ->
        when (sort) {
            SortBy.RECENT -> l.sortedByDescending { it.addedAt }
            SortBy.TITLE -> l.sortedBy { it.book.title.lowercase() }
            SortBy.RATING -> l.sortedByDescending { it.myRating }
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(320.dp),
        contentPadding = PaddingValues(18.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        item(span = full) { GradientTitle("My Shelf", MaterialTheme.typography.displaySmall) }
        item(span = full) {
            // Reading goal dashboard
            Row(Modifier.glassCard().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                ProgressRing(finishedThisYear.toFloat() / store.yearlyGoal, Modifier.size(112.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$finishedThisYear", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                        Text("of ${store.yearlyGoal}", color = Pal.Muted, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f)) {
                    Text("$year reading goal", style = MaterialTheme.typography.titleLarge)
                    Text(goalMessage(finishedThisYear, store.yearlyGoal), color = Pal.Muted, style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { store.updateGoal(store.yearlyGoal - 1) }) { Icon(Icons.Rounded.RemoveCircleOutline, "Lower goal") }
                        Text("${store.yearlyGoal} books", fontWeight = FontWeight.Bold)
                        IconButton(onClick = { store.updateGoal(store.yearlyGoal + 1) }) { Icon(Icons.Rounded.AddCircleOutline, "Raise goal") }
                    }
                }
            }
        }
        item(span = full) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MiniStat("📚", "${store.shelf.size}", "on shelf", Modifier.weight(1f))
                MiniStat("📖", "${store.shelf.count { it.status == ReadStatus.READING }}", "reading", Modifier.weight(1f))
                MiniStat("📄", nf.format(pagesRead), "pages read", Modifier.weight(1f))
            }
        }
        item(span = full) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(filter == null, { filter = null }, { Text("All · ${store.shelf.size}") })
                    ReadStatus.entries.forEach { st ->
                        FilterChip(filter == st, { filter = if (filter == st) null else st },
                            { Text("${st.label} · ${store.shelf.count { it.status == st }}") },
                            leadingIcon = { Icon(st.icon, null, Modifier.size(18.dp), tint = st.color) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = st.color.copy(alpha = 0.35f)))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Sort:", color = Pal.Muted)
                    SortBy.entries.forEach { s ->
                        TextButton(onClick = { sort = s }) { Text(s.label, color = if (sort == s) Pal.Amber else Pal.Muted, fontWeight = if (sort == s) FontWeight.Bold else FontWeight.Normal) }
                    }
                }
            }
        }

        if (list.isEmpty()) item(span = full) {
            if (store.shelf.isEmpty()) StateMessage("🪐", "Your shelf is empty", "Search for a book you love, then tap “Want to Read”, “Reading” or “Finished” to save it here. Your shelf stays on this device.", "Discover books", onDiscover)
            else StateMessage("🫙", "Nothing here yet", "No books with this status. Pick another filter.")
        }
        items(list, key = { it.book.key }) { e ->
            ShelfRow(e, Modifier.animateItem(), onOpen = { onOpen(e.book) }, onRemove = {
                store.remove(e.book.key)
                scope.launch { if (snackbar.showSnackbar("Removed “${e.book.title}”", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) store.upsert(e) }
            })
        }
    }
}

private fun goalMessage(done: Int, goal: Int) = when {
    done == 0 -> "Every great streak starts with one book."
    done >= goal -> "Goal smashed! You're a legend. 🏆"
    done * 2 >= goal -> "Over halfway — keep turning those pages!"
    else -> "${goal - done} to go. You've got this."
}

@Composable
private fun Modifier.horizontalScrollCompat() = this.then(Modifier.horizontalScroll(rememberScrollState()))

@Composable
private fun MiniStat(emoji: String, value: String, label: String, modifier: Modifier) {
    Column(modifier.glassCard().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(emoji, style = MaterialTheme.typography.titleLarge)
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, maxLines = 1)
        Text(label, color = Pal.Muted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ShelfRow(e: ShelfEntry, modifier: Modifier, onOpen: () -> Unit, onRemove: () -> Unit) {
    Row(modifier.glassCard().clickable(onClick = onOpen).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        BookCover(e.book, Modifier.width(64.dp).aspectRatio(0.67f), 'S')
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(e.book.title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(e.book.authorLine, color = Pal.Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(color = e.status.color.copy(alpha = 0.2f), shape = RoundedCornerShape(50)) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(e.status.icon, null, tint = e.status.color, modifier = Modifier.size(14.dp))
                        Text(" " + e.status.label, color = e.status.color, style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (e.myRating > 0) Text("  " + "★".repeat(e.myRating), color = Pal.Amber, style = MaterialTheme.typography.labelLarge)
            }
            if (e.status == ReadStatus.READING) {
                Spacer(Modifier.height(8.dp))
                val p by animateFloatAsState(e.progress, tween(900), label = "p")
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Pal.Glass)) {
                    Box(Modifier.fillMaxWidth(p).fillMaxHeight().background(Brush.horizontalGradient(listOf(Pal.Magenta, Pal.Amber))))
                }
                Text(if (e.book.pages != null) "${(e.progress * 100).toInt()}% · ${e.pagesRead}/${e.book.pages} pages" else "Progress not tracked",
                    color = Pal.Muted, style = MaterialTheme.typography.labelSmall)
            }
        }
        IconButton(onClick = onRemove) { Icon(Icons.Rounded.DeleteOutline, "Remove", tint = Pal.Muted) }
    }
}

@Composable
fun AboutScreen() {
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(20.dp).widthIn(max = 720.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        GradientTitle("About Shelfie", MaterialTheme.typography.displaySmall)
        AboutCard("🎯", "Who it's for", "Readers — students, book clubs and anyone with a growing to-read pile — who want one calm place to find books and remember what they're reading, what they want to read next, and what they've finished.")
        AboutCard("🧭", "What it does", "Search millions of books by title, author or subject. Open any book for its description, subjects, page count and community rating. Save it as Want to Read, Reading or Finished, rate it, track page progress, and chase a yearly reading goal.")
        AboutCard("💾", "Your data stays here", "Your shelf, ratings, progress, goal and recent searches are saved on this device and are still there after you close and reopen the app. No account needed.")
        Column(Modifier.glassCard().padding(18.dp)) {
            Text("📚  Data source", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text("All book information and covers come from Open Library (openlibrary.org), an open project of the Internet Archive. Book data is contributed by the Open Library community.", color = Pal.Muted)
            Spacer(Modifier.height(6.dp))
            Text("Following Open Library's API guidance, Shelfie identifies itself with a custom User-Agent and caches responses and cover images on the device (6 hours for search data) to keep requests light.", color = Pal.Muted)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { uri.openUri("https://openlibrary.org") }) { Text("Visit Open Library") }
                OutlinedButton(onClick = { uri.openUri("https://openlibrary.org/developers/api") }) { Text("API docs") }
            }
        }
        Text("Shelfie 1.0 · Made with Kotlin & Jetpack Compose", color = Pal.Muted.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun AboutCard(emoji: String, title: String, body: String) {
    Column(Modifier.fillMaxWidth().glassCard().padding(18.dp)) {
        Text("$emoji  $title", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(body, color = Pal.Muted)
    }
}

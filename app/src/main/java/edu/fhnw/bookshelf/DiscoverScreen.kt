package edu.fhnw.bookshelf

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import java.text.NumberFormat

sealed interface SearchUi {
    data object Idle : SearchUi
    data object Loading : SearchUi
    data object Results : SearchUi
    data object Empty : SearchUi
    data class Error(val message: String, val offline: Boolean) : SearchUi
}

/** Holds search state outside of composition so it survives tab switches. */
class SearchState {
    var query by mutableStateOf("")
    var mode by mutableStateOf(SearchMode.ALL)
    var inputError by mutableStateOf<String?>(null)
    var ui by mutableStateOf<SearchUi>(SearchUi.Idle)
    val books = mutableStateListOf<Book>()
    var total by mutableIntStateOf(0)
    var lastQuery by mutableStateOf("")
    private var page = 1
    var loadingMore by mutableStateOf(false)
    var hasMore by mutableStateOf(false)
    private val scope = MainScope()
    private var job: Job? = null

    fun validate(q: String): String? {
        val t = q.trim()
        return when {
            t.isEmpty() -> "Type a title, author or topic to search."
            t.length < 2 -> "Use at least 2 characters."
            t.length > 100 -> "That's a bit long — keep it under 100 characters."
            t.none { it.isLetterOrDigit() } -> "Include at least one letter or number."
            mode == SearchMode.AUTHOR && t.all { it.isDigit() || it.isWhitespace() } -> "Author names should contain letters."
            else -> null
        }
    }

    fun submit(store: Store, q: String = query, m: SearchMode = mode) {
        query = q; mode = m
        inputError = validate(q)
        if (inputError != null) return
        store.addRecent(q.trim())
        lastQuery = q.trim(); page = 1
        job?.cancel()
        ui = SearchUi.Loading
        job = scope.launch {
            try {
                val r = OpenLibrary.search(lastQuery, mode, 1)
                books.clear(); books.addAll(r.books); total = r.total; hasMore = r.hasMore
                ui = if (r.books.isEmpty()) SearchUi.Empty else SearchUi.Results
            } catch (e: ApiException) {
                ui = SearchUi.Error(e.friendly, e.offline)
            }
        }
    }

    fun retry(store: Store) = submit(store, lastQuery.ifBlank { query })

    fun loadMore() {
        if (loadingMore || !hasMore) return
        loadingMore = true
        scope.launch {
            try {
                val r = OpenLibrary.search(lastQuery, mode, page + 1)
                page = r.page
                val known = books.map { it.key }.toSet()
                books.addAll(r.books.filter { it.key !in known }); hasMore = r.hasMore
            } catch (_: ApiException) { hasMore = true } finally { loadingMore = false }
        }
    }
}

private val TRENDING = listOf(
    "Fantasy" to "🐉", "Science fiction" to "🚀", "Mystery" to "🕵️", "Romance" to "💘",
    "Horror" to "👻", "History" to "🏛️", "Poetry" to "🪶", "Philosophy" to "🦉",
)

val nf: NumberFormat = NumberFormat.getIntegerInstance()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscoverScreen(s: SearchState, store: Store, onOpen: (Book) -> Unit) {
    val focus = LocalFocusManager.current
    val gridState = rememberLazyGridState()
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

    // Infinite scroll
    val nearEnd by remember { derivedStateOf { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 } }
    LaunchedEffect(nearEnd) { if (s.ui == SearchUi.Results && nearEnd >= gridState.layoutInfo.totalItemsCount - 4) s.loadMore() }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp), state = gridState,
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        item(span = full) { Hero() }
        item(span = full) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = s.query,
                    onValueChange = { s.query = it; if (s.inputError != null) s.inputError = s.validate(it) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Search ${if (s.mode == SearchMode.ALL) "books, authors, topics" else s.mode.label.lowercase()}…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = {
                        if (s.query.isNotEmpty()) IconButton(onClick = { s.query = ""; s.inputError = null }) { Icon(Icons.Rounded.Close, "Clear") }
                    },
                    isError = s.inputError != null,
                    supportingText = s.inputError?.let { { Text(it) } },
                    singleLine = true, shape = RoundedCornerShape(20.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); s.submit(store) }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color(0x33000000), unfocusedContainerColor = Color(0x22FFFFFF),
                        focusedBorderColor = Pal.Magenta, unfocusedBorderColor = Pal.GlassEdge,
                    ),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchMode.entries.forEach { m ->
                            FilterChip(selected = s.mode == m, onClick = { s.mode = m; s.inputError = null }, label = { Text(m.label) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Pal.Violet, selectedLabelColor = Color.White))
                        }
                    }
                }
                GlowButton("Search the library", Icons.Rounded.AutoAwesome, Modifier.fillMaxWidth()) { focus.clearFocus(); s.submit(store) }
            }
        }

        if (s.ui == SearchUi.Idle) {
            if (store.recent.isNotEmpty()) item(span = full) {
                Section("Recent searches", action = "Clear", onAction = { store.clearRecent() }) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        store.recent.forEach { r ->
                            AssistChip(onClick = { s.submit(store, r) }, label = { Text(r) }, leadingIcon = { Icon(Icons.Rounded.History, null, Modifier.size(18.dp)) })
                        }
                    }
                }
            }
            item(span = full) {
                Section("Explore by genre") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TRENDING.forEach { (name, emoji) ->
                            GenreTile(name, emoji) { focus.clearFocus(); s.submit(store, name.lowercase(), SearchMode.SUBJECT) }
                        }
                    }
                }
            }
        }

        when (val ui = s.ui) {
            SearchUi.Loading -> items(8) { SkeletonCard() }
            SearchUi.Empty -> item(span = full) {
                StateMessage("🔭", "No books found", "Nothing matched “${s.lastQuery}”. Check the spelling, try fewer words, or switch the search type to “Anything”.")
            }
            is SearchUi.Error -> item(span = full) {
                StateMessage(if (ui.offline) "📡" else "⚠️", if (ui.offline) "You're offline" else "Something went wrong", ui.message, "Try again") { s.retry(store) }
            }
            SearchUi.Results -> {
                item(span = full) {
                    Text("${nf.format(s.total)} results for “${s.lastQuery}”", color = Pal.Muted, style = MaterialTheme.typography.labelLarge)
                }
                itemsIndexed(s.books, key = { _, b -> b.key }) { i, b -> BookCard(b, store.entry(b.key)?.status, i, onOpen) }
                if (s.loadingMore) item(span = full) { Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { CircularProgressIndicator(color = Pal.Magenta) } }
                else if (!s.hasMore && s.books.isNotEmpty()) item(span = full) {
                    Text("✨ That's every result ✨", Modifier.fillMaxWidth(), color = Pal.Muted, textAlign = TextAlign.Center)
                }
            }
            SearchUi.Idle -> {}
        }
    }
}

@Composable
private fun Hero() {
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Text("Good reading starts here", color = Pal.Muted, style = MaterialTheme.typography.labelLarge)
        GradientTitle("Shelfie", MaterialTheme.typography.displaySmall)
        Text("Find your next favourite book and track every page of the journey.", color = Pal.Text.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun GlowButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val pulse by rememberInfiniteTransition(label = "p").animateFloat(0.6f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "a")
    Box(
        modifier.clip(RoundedCornerShape(20.dp))
            .background(Brush.horizontalGradient(listOf(Pal.Violet, Pal.Magenta, Pal.Amber)))
            .border(1.dp, Color.White.copy(alpha = 0.35f * pulse), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.graphicsLayer { alpha = pulse })
            Spacer(Modifier.width(8.dp))
            Text(text, color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun Section(title: String, action: String? = null, onAction: () -> Unit = {}, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (action != null) TextButton(onClick = onAction) { Text(action, color = Pal.Magenta) }
        }
        content()
    }
}

@Composable
private fun GenreTile(name: String, emoji: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(18.dp), color = Pal.Glass, border = BorderStroke(1.dp, Pal.GlassEdge)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(8.dp))
            Text(name, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun BookCard(b: Book, status: ReadStatus?, index: Int, onOpen: (Book) -> Unit) {
    // staggered entrance
    val anim = remember { Animatable(0f) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay((index % 12) * 45L); anim.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 220f)) }
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsStateCompat()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, label = "press")
    Column(
        Modifier.graphicsLayer { alpha = anim.value; translationY = (1 - anim.value) * 80f }
            .scale(scale)
            .clip(RoundedCornerShape(20.dp))
            .clickable(interactionSource = interaction, indication = androidx.compose.material3.ripple()) { onOpen(b) }
    ) {
        Box {
            BookCover(b, Modifier.fillMaxWidth().aspectRatio(0.67f))
            if (status != null) Surface(color = status.color, shape = CircleShape, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                Icon(status.icon, status.label, tint = Color.Black, modifier = Modifier.padding(6.dp).size(16.dp))
            }
            b.rating?.let {
                Surface(color = Color(0xCC0B0820), shape = RoundedCornerShape(10.dp), modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)) {
                    Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Star, null, tint = Pal.Amber, modifier = Modifier.size(14.dp))
                        Text(" %.1f".format(it), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(b.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(b.authorLine, color = Pal.Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        b.year?.let { Text("First published $it", color = Pal.Muted.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall) }
    }
}

@Composable
private fun androidx.compose.foundation.interaction.InteractionSource.collectIsPressedAsStateCompat(): State<Boolean> {
    val pressed = remember { mutableStateOf(false) }
    LaunchedEffect(this) {
        interactions.collect {
            when (it) {
                is androidx.compose.foundation.interaction.PressInteraction.Press -> pressed.value = true
                is androidx.compose.foundation.interaction.PressInteraction.Release,
                is androidx.compose.foundation.interaction.PressInteraction.Cancel -> pressed.value = false
            }
        }
    }
    return pressed
}

@Composable
private fun SkeletonCard() {
    Column {
        Box(Modifier.fillMaxWidth().aspectRatio(0.67f).clip(RoundedCornerShape(16.dp)).shimmer())
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth(0.9f).height(14.dp).clip(RoundedCornerShape(6.dp)).shimmer())
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth(0.6f).height(12.dp).clip(RoundedCornerShape(6.dp)).shimmer())
    }
}

@Composable
fun StateMessage(emoji: String, title: String, body: String, button: String? = null, onClick: () -> Unit = {}) {
    val bob by rememberInfiniteTransition(label = "bob").animateFloat(-8f, 8f, infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "y")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Pal.Glass).border(1.dp, Pal.GlassEdge, RoundedCornerShape(28.dp)).padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(emoji, style = MaterialTheme.typography.displaySmall, modifier = Modifier.graphicsLayer { translationY = bob })
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, color = Pal.Muted, textAlign = TextAlign.Center)
        if (button != null) { Spacer(Modifier.height(16.dp)); GlowButton(button, Icons.Rounded.Refresh, onClick = onClick) }
    }
}

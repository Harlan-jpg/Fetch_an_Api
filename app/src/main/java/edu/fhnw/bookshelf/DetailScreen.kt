package edu.fhnw.bookshelf

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private sealed interface WorkUi {
    data object Loading : WorkUi
    data class Ok(val w: WorkDetails) : WorkUi
    data class Err(val msg: String) : WorkUi
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(book: Book, store: Store, wide: Boolean, onBack: () -> Unit, onFinished: () -> Unit, snackbar: SnackbarHostState) {
    val entry = store.entry(book.key)
    val scope = rememberCoroutineScope()
    var work by remember(book.key) { mutableStateOf<WorkUi>(WorkUi.Loading) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(book.key, reload) {
        work = WorkUi.Loading
        work = try { WorkUi.Ok(OpenLibrary.work(book.key)) } catch (e: ApiException) { WorkUi.Err(e.friendly) }
    }

    // entrance: cover floats in with a little tilt
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 120f)) }
    val float by rememberInfiniteTransition(label = "f").animateFloat(-6f, 6f, infiniteRepeatable(tween(3000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "y")

    Box(Modifier.fillMaxSize()) {
        // blurred cover backdrop
        BookCover(book, Modifier.fillMaxWidth().height(420.dp).blur(40.dp).graphicsLayer { alpha = 0.55f }, 'M')
        Box(Modifier.fillMaxWidth().height(421.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Pal.Ink.copy(alpha = 0.6f), Pal.Ink))))

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Spacer(Modifier.weight(1f))
                if (entry != null) FilledTonalIconButton(onClick = {
                    val removed = entry
                    store.remove(book.key)
                    scope.launch {
                        if (snackbar.showSnackbar("Removed from your shelf", "Undo", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) store.upsert(removed)
                    }
                }) { Icon(Icons.Rounded.DeleteOutline, "Remove from shelf") }
            }

            val header: @Composable () -> Unit = {
                BookCover(book, Modifier.width(180.dp).aspectRatio(0.67f)
                    .graphicsLayer { translationY = float; rotationZ = (1 - enter.value) * -12f; scaleX = 0.7f + 0.3f * enter.value; scaleY = scaleX; alpha = enter.value }
                    .shadow(30.dp, RoundedCornerShape(12.dp), ambientColor = Pal.Magenta, spotColor = Pal.Violet), 'L')
            }
            val titleBlock: @Composable ColumnScope.() -> Unit = {
                Text(book.title, style = MaterialTheme.typography.headlineMedium, textAlign = if (wide) TextAlign.Start else TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                Text("by " + (if (book.authors.isEmpty()) "Unknown author" else book.authors.joinToString(", ")),
                    color = Pal.Amber, fontWeight = FontWeight.SemiBold, textAlign = if (wide) TextAlign.Start else TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            if (wide) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    header(); Spacer(Modifier.width(28.dp)); Column(Modifier.weight(1f), content = titleBlock)
                }
            } else {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { header(); Spacer(Modifier.height(20.dp)); titleBlock() }
            }

            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("First published", book.year?.toString() ?: "—", Modifier.weight(1f))
                Stat("Pages", book.pages?.let { nf.format(it) } ?: "—", Modifier.weight(1f))
                Stat("Editions", nf.format(book.editions), Modifier.weight(1f))
                Stat("Rating", book.rating?.let { "★ %.1f".format(it) } ?: "—", Modifier.weight(1f),
                    sub = if (book.ratingCount > 0) "${nf.format(book.ratingCount)} votes" else null)
            }

            Spacer(Modifier.height(24.dp))
            Text("Add to your shelf", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ReadStatus.entries.forEach { st ->
                    StatusButton(st, entry?.status == st, Modifier.weight(1f)) {
                        val wasFinished = entry?.status == ReadStatus.FINISHED
                        store.setStatus(book, st)
                        if (st == ReadStatus.FINISHED && !wasFinished) {
                            onFinished()
                            scope.launch { snackbar.showSnackbar("🎉 Another one finished! Nicely done.") }
                        }
                    }
                }
            }

            AnimatedVisibility(entry != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                val e = store.entry(book.key)
                if (e != null) Column(Modifier.padding(top = 18.dp).glassCard().padding(18.dp)) {
                    Text("Your rating", fontWeight = FontWeight.Bold)
                    StarPicker(e.myRating) { store.upsert(e.copy(myRating = if (it == e.myRating) 0 else it)) }
                    if (e.status == ReadStatus.READING) {
                        Spacer(Modifier.height(12.dp))
                        val total = book.pages
                        if (total != null && total > 0) {
                            var pages by remember(e.pagesRead) { mutableFloatStateOf(e.pagesRead.toFloat()) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Progress", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                Text("${pages.toInt()} / ${nf.format(total)} pages · ${(pages / total * 100).toInt()}%", color = Pal.Muted)
                            }
                            Slider(pages, { pages = it }, valueRange = 0f..total.toFloat(),
                                onValueChangeFinished = { store.upsert(e.copy(pagesRead = pages.toInt())) },
                                colors = SliderDefaults.colors(thumbColor = Pal.Amber, activeTrackColor = Pal.Magenta))
                        } else Text("Page count isn't available for this book, so progress can't be tracked.", color = Pal.Muted)
                    }
                    if (e.status == ReadStatus.FINISHED && e.finishedAt != null) {
                        Spacer(Modifier.height(8.dp))
                        Text("🏆 Finished on ${formatDate(e.finishedAt)}", color = Pal.Mint)
                    }
                    Text("Added ${formatDate(e.addedAt)}", color = Pal.Muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 8.dp))
                }
            }

            Spacer(Modifier.height(24.dp))
            Text("About this book", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(10.dp))
            when (val w = work) {
                WorkUi.Loading -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(4) { i -> Box(Modifier.fillMaxWidth(if (i == 3) 0.6f else 1f).height(14.dp).clip(RoundedCornerShape(6.dp)).shimmer()) }
                }
                is WorkUi.Err -> Column(Modifier.glassCard().padding(16.dp)) {
                    Text("Couldn't load the description. ${w.msg}", color = Pal.Muted)
                    TextButton(onClick = { reload++ }) { Text("Retry", color = Pal.Magenta) }
                }
                is WorkUi.Ok -> {
                    var expanded by remember { mutableStateOf(false) }
                    val text = w.w.description ?: "No description has been added to Open Library for this book yet."
                    Text(text, color = Pal.Text.copy(alpha = 0.88f), maxLines = if (expanded) Int.MAX_VALUE else 7,
                        style = MaterialTheme.typography.bodyLarge, modifier = Modifier.animateContentSize())
                    if (text.length > 350) TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Show less" else "Read more", color = Pal.Magenta) }
                    val subjects = (w.w.subjects.ifEmpty { book.subjects })
                    if (subjects.isNotEmpty()) TagGroup("Subjects", subjects)
                    if (w.w.places.isNotEmpty()) TagGroup("Places", w.w.places)
                    if (w.w.people.isNotEmpty()) TagGroup("Characters", w.w.people)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Data from Open Library · openlibrary.org${book.key}", color = Pal.Muted.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(40.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagGroup(title: String, tags: List<String>) {
    Spacer(Modifier.height(14.dp))
    Text(title, fontWeight = FontWeight.Bold, color = Pal.Muted)
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tags.forEach { Surface(shape = RoundedCornerShape(50), color = Pal.Glass, border = BorderStroke(1.dp, Pal.GlassEdge)) {
            Text(it, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
        } }
    }
}

fun Modifier.glassCard() = this.clip(RoundedCornerShape(22.dp)).background(Pal.Glass).border(1.dp, Pal.GlassEdge, RoundedCornerShape(22.dp))

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, sub: String? = null) {
    Column(modifier.glassCard().padding(vertical = 12.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, maxLines = 1)
        Text(label, color = Pal.Muted, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2)
        if (sub != null) Text(sub, color = Pal.Muted.copy(alpha = 0.6f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun StatusButton(st: ReadStatus, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (selected) 1.05f else 1f, spring(dampingRatio = 0.4f), label = "s")
    val bg by animateColorAsState(if (selected) st.color else Pal.Glass, label = "bg")
    Column(
        modifier.scale(scale).clip(RoundedCornerShape(18.dp)).background(bg)
            .border(1.dp, if (selected) Color.White.copy(alpha = 0.6f) else Pal.GlassEdge, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick).padding(vertical = 14.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(st.icon, null, tint = if (selected) Color.Black else st.color)
        Spacer(Modifier.height(4.dp))
        Text(st.label, color = if (selected) Color.Black else Pal.Text, fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
fun StarPicker(value: Int, onPick: (Int) -> Unit) {
    Row {
        (1..5).forEach { i ->
            val on = i <= value
            val s by animateFloatAsState(if (on) 1.15f else 1f, spring(dampingRatio = 0.3f), label = "star")
            Icon(if (on) Icons.Rounded.Star else Icons.Rounded.StarOutline, "$i stars",
                tint = if (on) Pal.Amber else Pal.Muted,
                modifier = Modifier.size(40.dp).scale(s).rotate(if (on) 0f else -8f).clip(RoundedCornerShape(50)).clickable { onPick(i) }.padding(4.dp))
        }
    }
}

fun formatDate(ms: Long): String = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))

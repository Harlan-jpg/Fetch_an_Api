package edu.fhnw.bookshelf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

// ---------- Palette & theme ----------
object Pal {
    val Ink = Color(0xFF0B0820)
    val Night = Color(0xFF151036)
    val Glass = Color(0x22FFFFFF)
    val GlassEdge = Color(0x33FFFFFF)
    val Violet = Color(0xFF8B5CF6)
    val Magenta = Color(0xFFEC4899)
    val Amber = Color(0xFFFFB347)
    val Cyan = Color(0xFF22D3EE)
    val Mint = Color(0xFF4CE0A0)
    val Text = Color(0xFFF4F1FF)
    val Muted = Color(0xFFB7AFD9)
    val Hero = Brush.linearGradient(listOf(Amber, Magenta, Violet, Cyan))
}

@Composable
fun ShelfieTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Pal.Violet, onPrimary = Color.White, secondary = Pal.Magenta, tertiary = Pal.Amber,
        background = Pal.Ink, surface = Pal.Night, onSurface = Pal.Text, onBackground = Pal.Text,
        surfaceVariant = Color(0xFF241B52), onSurfaceVariant = Pal.Muted, error = Color(0xFFFF6B8B),
        surfaceContainer = Color(0xFF1A1442), surfaceContainerHigh = Color(0xFF221A4E),
    )
    val base = Typography()
    val serif = FontFamily.Serif
    val type = base.copy(
        displaySmall = base.displaySmall.copy(fontFamily = serif, fontWeight = FontWeight.Black),
        headlineMedium = base.headlineMedium.copy(fontFamily = serif, fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontFamily = serif, fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontFamily = serif, fontWeight = FontWeight.Bold),
    )
    MaterialTheme(colorScheme = scheme, typography = type, content = content)
}

// ---------- Animated aurora background ----------
@Composable
fun AuroraBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val t by rememberInfiniteTransition(label = "aurora").animateFloat(
        0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(18000, easing = LinearEasing)), label = "t"
    )
    val stars = remember { List(70) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat()) } }
    Box(modifier.fillMaxSize().background(Pal.Ink)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            fun blob(c: Color, cx: Float, cy: Float, r: Float) =
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.45f), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
            blob(Pal.Violet, w * (0.2f + 0.15f * sin(t)), h * (0.15f + 0.08f * cos(t)), w * 0.9f)
            blob(Pal.Magenta, w * (0.85f + 0.1f * cos(t * 1.3f)), h * (0.35f + 0.1f * sin(t)), w * 0.7f)
            blob(Pal.Cyan, w * (0.3f + 0.2f * cos(t)), h * (0.85f + 0.05f * sin(t * 2)), w * 0.8f)
            stars.forEach { (x, y, s) ->
                val twinkle = 0.3f + 0.7f * abs(sin(t * 3 + s * 20))
                drawCircle(Color.White.copy(alpha = 0.5f * twinkle), 1f + s * 2.2f, Offset(x * w, y * h))
            }
        }
        content()
    }
}

// ---------- Shimmer for loading skeletons ----------
fun Modifier.shimmer(): Modifier = composed {
    val x by rememberInfiniteTransition(label = "shimmer").animateFloat(
        -600f, 1600f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "x"
    )
    background(Brush.linearGradient(listOf(Pal.Glass, Color(0x55FFFFFF), Pal.Glass), Offset(x, 0f), Offset(x + 500f, 300f)))
}

// ---------- Gradient text ----------
@Composable
fun GradientTitle(text: String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier) {
    val shift by rememberInfiniteTransition(label = "g").animateFloat(
        0f, 1000f, infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Reverse), label = "s"
    )
    Text(
        text, modifier,
        style = style.copy(brush = Brush.linearGradient(listOf(Pal.Amber, Pal.Magenta, Pal.Violet, Pal.Cyan), Offset(shift, 0f), Offset(shift + 900f, 200f)))
    )
}

// ---------- Cover images with memory + disk cache ----------
object CoverCache {
    private val mem = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    lateinit var dir: File
    fun peek(url: String): Bitmap? = mem.get(url)

    suspend fun load(url: String): Bitmap? = mem.get(url) ?: withContext(Dispatchers.IO) {
        runCatching {
            val f = File(dir, url.hashCode().toUInt().toString())
            val bytes = if (f.exists()) f.readBytes() else {
                val c = URL(url).openConnection() as HttpURLConnection
                c.setRequestProperty("User-Agent", OpenLibrary.USER_AGENT)
                c.connectTimeout = 10000; c.readTimeout = 15000; c.instanceFollowRedirects = true
                try { c.inputStream.readBytes().also { f.writeBytes(it) } } finally { c.disconnect() }
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.takeIf { it.width > 2 }?.also { mem.put(url, it) }
        }.getOrNull()
    }
}

/** Book cover; falls back to a generated, colourful "cloth" cover with the title on it. */
@Composable
fun BookCover(book: Book, modifier: Modifier = Modifier, size: Char = 'M') {
    val url = book.coverUrl(size)
    var bmp by remember(url) { mutableStateOf(url?.let { CoverCache.peek(it) }) }
    var failed by remember(url) { mutableStateOf(url == null) }
    LaunchedEffect(url) {
        if (url != null && bmp == null) { bmp = CoverCache.load(url); failed = bmp == null }
    }
    Box(modifier.clip(MaterialTheme.shapes.medium)) {
        val b = bmp
        when {
            b != null -> Image(b.asImageBitmap(), book.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            failed -> FallbackCover(book)
            else -> Box(Modifier.fillMaxSize().shimmer())
        }
        // glossy spine highlight
        Box(Modifier.fillMaxHeight().width(6.dp).background(Brush.horizontalGradient(listOf(Color(0x55FFFFFF), Color.Transparent))))
    }
}

@Composable
private fun FallbackCover(book: Book) {
    val hue = (abs(book.key.hashCode()) % 360).toFloat()
    val c1 = Color.hsv(hue, 0.65f, 0.55f); val c2 = Color.hsv((hue + 50) % 360, 0.75f, 0.30f)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c1, c2))).padding(10.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.MenuBook, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(6.dp))
            Text(book.title, color = Color.White, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center, fontSize = 13.sp, maxLines = 4, lineHeight = 15.sp)
        }
    }
}

// ---------- Progress ring ----------
@Composable
fun ProgressRing(progress: Float, modifier: Modifier = Modifier, stroke: Float = 16f, content: @Composable BoxScope.() -> Unit = {}) {
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), tween(1400, easing = FastOutSlowInEasing), label = "ring")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val inset = stroke / 2
            val s = Size(size.width - stroke, size.height - stroke)
            drawArc(Color(0x22FFFFFF), 0f, 360f, false, Offset(inset, inset), s, style = Stroke(stroke, cap = StrokeCap.Round))
            rotate(-90f) {
                drawArc(Brush.sweepGradient(listOf(Pal.Cyan, Pal.Violet, Pal.Magenta, Pal.Amber, Pal.Cyan)),
                    0f, 360f * animated, false, Offset(inset, inset), s, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        content()
    }
}

// ---------- Confetti burst ----------
private class Particle(val angle: Float, val speed: Float, val color: Color, val spin: Float, val w: Float)

@Composable
fun Confetti(trigger: Int, modifier: Modifier = Modifier) {
    if (trigger == 0) return
    val particles = remember(trigger) {
        val colors = listOf(Pal.Amber, Pal.Magenta, Pal.Violet, Pal.Cyan, Pal.Mint, Color.White)
        List(140) { Particle(Random.nextFloat() * 6.283f, 0.4f + Random.nextFloat(), colors.random(), Random.nextFloat() * 720 - 360, 6f + Random.nextFloat() * 10) }
    }
    val p = remember(trigger) { Animatable(0f) }
    LaunchedEffect(trigger) { p.snapTo(0f); p.animateTo(1f, tween(2200, easing = LinearOutSlowInEasing)) }
    if (p.value >= 1f) return
    Canvas(modifier.fillMaxSize()) {
        val origin = Offset(size.width / 2, size.height * 0.35f)
        val t = p.value
        particles.forEach { pt ->
            val d = pt.speed * size.minDimension * 0.9f * t
            val pos = Offset(origin.x + cos(pt.angle) * d, origin.y + sin(pt.angle) * d + 900f * t * t)
            rotate(pt.spin * t, pos) {
                drawRect(pt.color.copy(alpha = 1f - t), Offset(pos.x - pt.w / 2, pos.y - pt.w / 4), Size(pt.w, pt.w / 2))
            }
        }
    }
}

package edu.fhnw.bookshelf

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.EmojiEvents
import org.json.JSONArray
import org.json.JSONObject

enum class ReadStatus(val label: String, val icon: ImageVector, val color: Color) {
    WANT("Want to Read", Icons.Rounded.BookmarkAdd, Color(0xFF7C9CFF)),
    READING("Reading", Icons.Rounded.AutoStories, Color(0xFFFFB347)),
    FINISHED("Finished", Icons.Rounded.EmojiEvents, Color(0xFF4CE0A0)),
}

data class ShelfEntry(
    val book: Book,
    val status: ReadStatus,
    val myRating: Int = 0,          // 0..5
    val pagesRead: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
) {
    val progress: Float get() = when {
        status == ReadStatus.FINISHED -> 1f
        book.pages == null || book.pages <= 0 -> 0f
        else -> (pagesRead.toFloat() / book.pages).coerceIn(0f, 1f)
    }

    fun toJson() = JSONObject().apply {
        put("book", book.toJson()); put("status", status.name); put("myRating", myRating)
        put("pagesRead", pagesRead); put("addedAt", addedAt); put("finishedAt", finishedAt ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(o: JSONObject) = ShelfEntry(
            Book.fromJson(o.getJSONObject("book")),
            runCatching { ReadStatus.valueOf(o.getString("status")) }.getOrDefault(ReadStatus.WANT),
            o.optInt("myRating", 0), o.optInt("pagesRead", 0),
            o.optLong("addedAt", System.currentTimeMillis()), o.optLongOrNull("finishedAt"),
        )
    }
}

/** Everything saved on the device. Backed by SharedPreferences (JSON), so it survives restarts. */
class Store(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("shelfie", Context.MODE_PRIVATE)

    val shelf = mutableStateListOf<ShelfEntry>()
    val recent = mutableStateListOf<String>()
    var yearlyGoal by mutableIntStateOf(prefs.getInt("goal", 12))
        private set

    init {
        runCatching {
            val a = JSONArray(prefs.getString("shelf", "[]"))
            for (i in 0 until a.length()) shelf += ShelfEntry.fromJson(a.getJSONObject(i))
        }
        runCatching { recent += JSONArray(prefs.getString("recent", "[]")).strings() }
    }

    fun entry(key: String) = shelf.firstOrNull { it.book.key == key }

    fun upsert(e: ShelfEntry) {
        val i = shelf.indexOfFirst { it.book.key == e.book.key }
        if (i >= 0) shelf[i] = e else shelf.add(0, e)
        saveShelf()
    }

    fun setStatus(book: Book, status: ReadStatus) {
        val old = entry(book.key)
        upsert(
            (old ?: ShelfEntry(book, status)).copy(
                status = status,
                finishedAt = if (status == ReadStatus.FINISHED) (old?.finishedAt ?: System.currentTimeMillis()) else null,
                pagesRead = if (status == ReadStatus.FINISHED) (book.pages ?: old?.pagesRead ?: 0) else old?.pagesRead ?: 0,
            )
        )
    }

    fun remove(key: String) { shelf.removeAll { it.book.key == key }; saveShelf() }

    fun addRecent(q: String) {
        val t = q.trim()
        recent.removeAll { it.equals(t, ignoreCase = true) }
        recent.add(0, t)
        while (recent.size > 8) recent.removeAt(recent.lastIndex)
        prefs.edit().putString("recent", JSONArray(recent.toList()).toString()).apply()
    }

    fun clearRecent() { recent.clear(); prefs.edit().remove("recent").apply() }

    fun updateGoal(g: Int) { yearlyGoal = g.coerceIn(1, 365); prefs.edit().putInt("goal", yearlyGoal).apply() }

    private fun saveShelf() {
        prefs.edit().putString("shelf", JSONArray(shelf.map { it.toJson() }).toString()).apply()
    }
}

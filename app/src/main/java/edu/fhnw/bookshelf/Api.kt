package edu.fhnw.bookshelf

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException

/** One book (an Open Library "work") as shown in search results. */
data class Book(
    val key: String,              // e.g. /works/OL45804W
    val title: String,
    val authors: List<String>,
    val year: Int?,
    val coverId: Long?,
    val editions: Int,
    val rating: Double?,
    val ratingCount: Int,
    val pages: Int?,
    val subjects: List<String>,
) {
    val authorLine get() = if (authors.isEmpty()) "Unknown author" else authors.take(2).joinToString(", ")
    fun coverUrl(size: Char = 'M') = coverId?.let { "https://covers.openlibrary.org/b/id/$it-$size.jpg" }

    fun toJson(): JSONObject = JSONObject().apply {
        put("key", key); put("title", title); put("authors", JSONArray(authors))
        put("year", year ?: JSONObject.NULL); put("coverId", coverId ?: JSONObject.NULL)
        put("editions", editions); put("rating", rating ?: JSONObject.NULL)
        put("ratingCount", ratingCount); put("pages", pages ?: JSONObject.NULL)
        put("subjects", JSONArray(subjects))
    }

    companion object {
        fun fromJson(o: JSONObject) = Book(
            key = o.getString("key"),
            title = o.optString("title", "Untitled"),
            authors = o.optJSONArray("authors").strings(),
            year = o.optIntOrNull("year"),
            coverId = o.optLongOrNull("coverId"),
            editions = o.optInt("editions", 0),
            rating = o.optDoubleOrNull("rating"),
            ratingCount = o.optInt("ratingCount", 0),
            pages = o.optIntOrNull("pages"),
            subjects = o.optJSONArray("subjects").strings(),
        )

        /** Parse one "doc" from search.json. */
        fun fromSearchDoc(o: JSONObject) = Book(
            key = o.getString("key"),
            title = o.optString("title", "Untitled"),
            authors = o.optJSONArray("author_name").strings(),
            year = o.optIntOrNull("first_publish_year"),
            coverId = o.optLongOrNull("cover_i"),
            editions = o.optInt("edition_count", 0),
            rating = o.optDoubleOrNull("ratings_average"),
            ratingCount = o.optInt("ratings_count", 0),
            pages = o.optIntOrNull("number_of_pages_median"),
            subjects = o.optJSONArray("subject").strings().take(12),
        )
    }
}

data class SearchPage(val books: List<Book>, val total: Int, val page: Int) {
    val hasMore get() = page * OpenLibrary.PAGE_SIZE < total
}

data class WorkDetails(val description: String?, val subjects: List<String>, val places: List<String>, val people: List<String>)

enum class SearchMode(val label: String, val param: String) {
    ALL("Anything", "q"), TITLE("Title", "title"), AUTHOR("Author", "author"), SUBJECT("Subject", "subject")
}

/** Friendly, user-facing failure. */
class ApiException(val friendly: String, val offline: Boolean = false) : Exception(friendly)

object OpenLibrary {
    const val PAGE_SIZE = 24
    private const val BASE = "https://openlibrary.org"
    // Open Library asks apps to identify themselves in the User-Agent header.
    const val USER_AGENT = "Shelfie/1.0 (Android student reading tracker; educational use)"
    private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L // 6 hours
    private const val FIELDS = "key,title,author_name,first_publish_year,cover_i,edition_count,ratings_average,ratings_count,number_of_pages_median,subject"

    private lateinit var cacheDir: File
    fun init(ctx: Context) { cacheDir = File(ctx.cacheDir, "ol_json").apply { mkdirs() } }

    suspend fun search(query: String, mode: SearchMode, page: Int): SearchPage {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "$BASE/search.json?${mode.param}=$q&page=$page&limit=$PAGE_SIZE&fields=$FIELDS"
        val json = JSONObject(getCached(url))
        val docs = json.optJSONArray("docs") ?: JSONArray()
        val books = (0 until docs.length()).mapNotNull { runCatching { Book.fromSearchDoc(docs.getJSONObject(it)) }.getOrNull() }
        return SearchPage(books, json.optInt("numFound", books.size), page)
    }

    suspend fun work(key: String): WorkDetails {
        val json = JSONObject(getCached("$BASE$key.json"))
        val desc = when (val d = json.opt("description")) {
            is String -> d
            is JSONObject -> d.optString("value")
            else -> null
        }?.substringBefore("\n----------")?.replace(Regex("\\[(.+?)]\\(.+?\\)"), "$1")?.trim()
        return WorkDetails(
            desc?.ifBlank { null },
            json.optJSONArray("subjects").strings().take(16),
            json.optJSONArray("subject_places").strings().take(8),
            json.optJSONArray("subject_people").strings().take(8),
        )
    }

    /** GET with a small on-disk cache, as Open Library recommends caching responses. */
    private suspend fun getCached(url: String): String = withContext(Dispatchers.IO) {
        val file = File(cacheDir, url.hashCode().toUInt().toString() + ".json")
        if (file.exists() && System.currentTimeMillis() - file.lastModified() < CACHE_TTL_MS) {
            return@withContext file.readText()
        }
        try {
            val body = get(url)
            file.writeText(body)
            body
        } catch (e: ApiException) {
            if (file.exists()) file.readText() else throw e // stale cache beats nothing when offline
        }
    }

    fun get(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection)
        try {
            conn.connectTimeout = 12000; conn.readTimeout = 15000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code == 404) throw ApiException("We couldn't find that on Open Library.")
            if (code == 429) throw ApiException("Open Library is busy right now. Wait a moment and try again.")
            if (code !in 200..299) throw ApiException("Open Library returned an error ($code). Please try again.")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: ApiException) {
            throw e
        } catch (e: UnknownHostException) {
            throw ApiException("You appear to be offline. Check your connection and try again.", offline = true)
        } catch (e: SocketTimeoutException) {
            throw ApiException("The request timed out. Open Library may be slow — try again.", offline = true)
        } catch (e: IOException) {
            throw ApiException("Network problem: couldn't reach Open Library.", offline = true)
        } catch (e: Exception) {
            throw ApiException("Something unexpected happened reading the response.")
        } finally {
            conn.disconnect()
        }
    }
}

// --- tiny JSON helpers ---
fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }

fun JSONObject.optIntOrNull(k: String): Int? = if (has(k) && !isNull(k)) optInt(k) else null
fun JSONObject.optLongOrNull(k: String): Long? = if (has(k) && !isNull(k)) optLong(k) else null
fun JSONObject.optDoubleOrNull(k: String): Double? = if (has(k) && !isNull(k)) optDouble(k) else null

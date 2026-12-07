package com.kerim.infoiptv.data

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.PriorityQueue
import java.util.concurrent.TimeUnit

/** One movie or series in the "new" lists */
data class Item(
    val series: Boolean,
    val id: Int,
    val name: String,
    val cover: String,
    /** Unix seconds when added (movies) or last changed (series); 0 = unknown */
    val added: Long,
    val rating: String,
    val category: String,
    /** "tr" or "de" */
    val lang: String = "",
    /** an episode that the provider put among the films → shown with the series */
    val ep: Boolean = false
) {
    fun toJson() = JSONObject().put("s", series).put("id", id).put("n", name).put("c", cover)
        .put("a", added).put("r", rating).put("g", category).put("l", lang).put("e", ep)

    companion object {
        fun fromJson(o: JSONObject) = Item(o.optBoolean("s"), o.optInt("id"), o.optString("n"),
            o.optString("c"), o.optLong("a"), o.optString("r"), o.optString("g"), o.optString("l"), o.optBoolean("e"))
    }
}

/** Details loaded when a title is opened */
data class Details(
    val plot: String,
    val genre: String,
    val year: String,
    val duration: String,
    val cast: String,
    val director: String,
    val rating: String,
    val backdrop: String,
    val trailer: String,      // YouTube video id or ""
    val extra: String,        // series: "3 Staffeln · 24 Folgen"
    val title: String = "",   // title from the details (often the German one), "" = unknown
    val tmdbId: String = ""   // TMDB number from the provider, "" = unknown
)

class NotXtream : Exception("Kein Xtream-Zugang")

/** TMDB key without a Context (set by the app at start) */
object InfoAppKey {
    @Volatile var key: String = ""
    fun get() = key
}

object Xtream {
    const val LIMIT = 120

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun api(a: Account, action: String?, extra: String = ""): String =
        "${a.base()}/player_api.php?username=${enc(a.user)}&password=${enc(a.pass)}" +
            (if (action != null) "&action=$action" else "") + extra

    private fun get(url: String): Response {
        val r = http.newCall(Request.Builder().url(url).header("User-Agent", Store.UA).build()).execute()
        if (!r.isSuccessful) { val c = r.code; r.close(); throw Exception("Server antwortet mit Fehler $c") }
        return r
    }

    /** Checks the login. Returns the expiry date (unix seconds, 0 = unlimited/unknown). */
    suspend fun login(a: Account): Long = withContext(Dispatchers.IO) {
        get(api(a, null)).use { r ->
            val body = r.body!!.string()
            val o = try { JSONObject(body) } catch (e: Exception) { throw NotXtream() }
            val ui = o.optJSONObject("user_info") ?: throw NotXtream()
            if (ui.optInt("auth", 1) == 0) throw Exception("Benutzername oder Passwort falsch")
            ui.optString("exp_date").toLongOrNull() ?: 0L
        }
    }

    // ------------------------------------------------------------ lists

    class Lists(val movies: List<Item>, val series: List<Item>) {
        fun of(series: Boolean, lang: String): List<Item> =
            if (!series) movies.filter { it.lang == lang && !it.ep }
            else {
                // real series + episodes from the film categories, newest first, each show once
                val seen = HashSet<String>()
                (this.series + movies.filter { it.ep }).filter { it.lang == lang }
                    .sortedByDescending { it.added }
                    .filter { seen.add(Titles.norm(Titles.show(it.name))) }
            }
    }

    suspend fun loadNew(ctx: Context, a: Account, hideAdult: Boolean, st: Store): Lists = coroutineScope {
        val m = async(Dispatchers.IO) { newest(a, false, hideAdult, st.trCats(false)) }
        val s = async(Dispatchers.IO) { newest(a, true, hideAdult, st.trCats(true)) }
        val movies = m.await()
        val series = s.await()
        // the same title also among the German films → a foreign film, not a Turkish one
        val deKeys = movies.filter { it.lang == "de" && !it.ep }.map { Titles.key(it.name) }.toHashSet()
        // same for series (German series + German episodes from the film categories)
        val deShows = (series + movies.filter { it.ep }).filter { it.lang == "de" }.map { Titles.norm(Titles.show(it.name)) }.toHashSet()
        fun foreign(it: Item) = it.lang == "tr" &&
            (if (it.series || it.ep) Titles.norm(Titles.show(it.name)) in deShows else Titles.key(it.name) in deKeys)
        Lists(onlyTurkish(ctx, a, movies.filterNot { foreign(it) }),
              onlyTurkish(ctx, a, series.filterNot { foreign(it) }))
    }

    // ------------------------------------------------------------ country check (no dubbed foreign films)

    private val trCountry = Regex("t[üu]rk|turkey|t[üu]rkiye|\\btr\\b", RegexOption.IGNORE_CASE)

    /**
     * Turkish films: keep only those made in Turkey (country from the film details).
     * Films without country information stay. Countries are remembered, so only new films are checked.
     */
    private suspend fun onlyTurkish(ctx: Context, a: Account, items: List<Item>): List<Item> = withContext(Dispatchers.IO) {
        val f = File(ctx.filesDir, "countries.json")
        val known = synchronized(this@Xtream) { try { JSONObject(f.readText()) } catch (e: Exception) { JSONObject() } }
        fun k(it: Item) = (if (it.series) "s" else "v") + it.id
        val tr = items.filter { it.lang == "tr" }
        val todo = tr.filter { !known.has(k(it)) }
        // 6 at a time, so the server is not flooded
        todo.chunked(6).forEach { chunk ->
            coroutineScope {
                chunk.map { it ->
                    async {
                        val c = try {
                            val url = if (it.series) api(a, "get_series_info", "&series_id=${it.id}") else api(a, "get_vod_info", "&vod_id=${it.id}")
                            get(url).use { r ->
                                val info = JSONObject(r.body!!.string()).optJSONObject("info")
                                (info?.optString("country") ?: "").trim().let { s -> if (s == "null") "" else s }
                            }
                        } catch (e: Exception) { null }
                        if (c != null) synchronized(known) { known.put(k(it), c) }
                    }
                }.forEach { it.await() }
            }
        }
        // TMDB (if a key is set): the most reliable check, by title
        val tmdb = InfoAppKey.get()
        fun tk(it: Item) = "t" + (if (it.series || it.ep) "s:" + Titles.norm(Titles.show(it.name)) else "m:" + Titles.key(it.name))
        if (tmdb.isNotEmpty()) {
            val todoT = tr.filter { !known.has(tk(it)) }.distinctBy { tk(it) }
            todoT.chunked(6).forEach { chunk ->
                coroutineScope {
                    chunk.map { it ->
                        async {
                            val title = if (it.series || it.ep) Titles.show(it.name) else Titles.searchTitle(it.name)
                            val r = Tmdb.isTurkish(tmdb, title, Titles.year(it.name), it.series || it.ep)
                            synchronized(known) { known.put(tk(it), when (r) { true -> "tr"; false -> "x"; null -> "?" }) }
                        }
                    }.forEach { it.await() }
                }
            }
        }
        synchronized(this@Xtream) {
            // merge with what the other list (films/series) saved in the meantime
            val disk = try { JSONObject(f.readText()) } catch (e: Exception) { JSONObject() }
            known.keys().forEach { key -> disk.put(key, known.get(key)) }
            try { f.writeText(disk.toString()) } catch (_: Exception) {}
        }
        val kept = HashMap<String, Int>()
        items.filter { m ->
            if (m.lang != "tr") true
            else {
                val c = known.optString(k(m), "")
                val group = if (m.series || m.ep) "s" else "m"
                val t = if (tmdb.isNotEmpty()) known.optString(tk(m), "?") else "?"
                val turkish = when (t) {
                    "tr" -> true
                    "x" -> false
                    else -> c.isBlank() || trCountry.containsMatchIn(c)   // TMDB does not know it: provider country
                }
                turkish && kept.merge(group, 1, Int::plus)!! <= LIMIT
            }
        }
    }

    private val adultRx = Regex("(xxx|adult|18\\+|\\+18|porn|erotik|for adults)", RegexOption.IGNORE_CASE)

    /** All categories of the provider (id → name) in provider order */
    suspend fun categoryList(a: Account, series: Boolean): Map<String, String> = withContext(Dispatchers.IO) { categories(a, series) }


    /** Turkish categories of the provider */
    fun trCategories(cats: Map<String, String>): Map<String, String> = cats.filter { lang(it.value, "") == "tr" }

    /** Turkish categories that are shown: the user's choice, or all TR categories */
    fun trAllowed(cats: Map<String, String>, chosen: Set<String>?): Set<String> =
        chosen ?: trCategories(cats).filterValues { !dubRx.containsMatchIn(it.uppercase(java.util.Locale.ROOT)) }.keys

    /** Turkish-dubbed / subtitled foreign films */
    private val dubRx = Regex("DUBLAJ|YABANCI|ALTYAZI|HOLLYWOOD|\\bDUB\\b|DUBBED")

    private val seriesCat = Regex("D[İI]Z[İI]|SER[İI]E|SERIEN|STAFFEL|SEZON|7/24")

    private fun categories(a: Account, series: Boolean): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        try {
            get(api(a, if (series) "get_series_categories" else "get_vod_categories")).use { r ->
                val arr = JSONArray(r.body!!.string())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    map[o.optString("category_id")] = o.optString("category_name")
                }
            }
        } catch (e: Exception) { }
        return map
    }

    private val trRx = Regex("^[^A-ZÄÖÜÇĞİŞ0-9]*(TR|TÜRK|TURK|TURKISH|TÜRKİYE|TURKIYE|TÜRKIYE|YERLİ|YERLI)\\b|\\b(TÜRK|TURK|TURKISH|TÜRKÇE|TURKCE|YERLİ|YERLI)")
    private val deRx = Regex("^[^A-ZÄÖÜÇĞİŞ0-9]*(DE|GER|GERMAN|DEU|DEUTSCH|DEUTSCHLAND)\\b|\\b(GERMAN|DEUTSCH)")

    /** Language from the provider's category ("TR ➾ NETFLIX", "DE ➾ HEVC"), else from the title prefix ("DE: …") */
    fun lang(category: String, name: String): String? {
        for (t in listOf(category, name)) {
            val u = t.uppercase(java.util.Locale.ROOT).trim()
            if (u.isEmpty()) continue
            val tr = trRx.containsMatchIn(u); val de = deRx.containsMatchIn(u)
            if (tr && !de) return "tr"
            if (de && !tr) return "de"
            if (tr && de) return if (trRx.find(u)!!.range.first <= deRx.find(u)!!.range.first) "tr" else "de"
        }
        return null
    }

    /**
     * Streams the (often huge) list with a JsonReader and keeps only the newest entries per language
     * (Turkish and German, everything else is skipped), so even lists with 50 000 films fit easily
     * into the 2 GB of the TV stick. Afterwards the same title (4K/HD/HEVC …) is kept only once.
     */
    private fun newest(a: Account, series: Boolean, hideAdult: Boolean, trChosen: Set<String>?): List<Item> {
        val cats = categories(a, series)
        val trOk = trAllowed(cats, trChosen)
        val idKey = if (series) "series_id" else "stream_id"
        val imgKey = if (series) "cover" else "stream_icon"
        val dateKey = if (series) "last_modified" else "added"
        val keep = LIMIT * 4
        // min-heap on (added, id): the oldest of the kept items is on top
        val cmp = compareBy<Item>({ it.added }, { it.id })
        val heaps = listOf("tr", "de", "tr-ep", "de-ep").associateWith { PriorityQueue(keep + 1, cmp) }
        var anyDate = false

        get(api(a, if (series) "get_series" else "get_vod_streams")).use { r ->
            val rd = JsonReader(r.body!!.charStream().buffered(65536))
            rd.isLenient = true
            if (rd.peek() != JsonToken.BEGIN_ARRAY) return emptyList()
            rd.beginArray()
            while (rd.hasNext()) {
                if (rd.peek() != JsonToken.BEGIN_OBJECT) { rd.skipValue(); continue }
                var name = ""; var id = 0; var img = ""; var date = 0L; var rating = ""; var cat = ""
                rd.beginObject()
                while (rd.hasNext()) {
                    when (rd.nextName()) {
                        "name" -> name = str(rd)
                        idKey -> id = str(rd).toIntOrNull() ?: 0
                        imgKey -> img = str(rd)
                        dateKey -> date = str(rd).toLongOrNull() ?: 0L
                        "rating" -> rating = str(rd)
                        "category_id" -> cat = str(rd)
                        else -> rd.skipValue()
                    }
                }
                rd.endObject()
                if (id == 0 || name.isBlank()) continue
                val catName = cats[cat] ?: ""
                if (hideAdult && (adultRx.containsMatchIn(catName) || adultRx.containsMatchIn(name))) continue
                val lang = lang(catName, name) ?: continue
                // Turkish row: only the chosen (domestic) categories
                if (lang == "tr" && cat !in trOk) continue
                if (date > 0) anyDate = true
                // episodes in film categories ("Susuz Yaz 1. Bölüm", "S01E03", category "DİZİLER") go to the series
                val ep = !series && (Titles.isEpisode(name) || seriesCat.containsMatchIn(catName.uppercase(java.util.Locale.ROOT)))
                val heap = heaps.getValue(if (ep) "$lang-ep" else lang)
                heap.add(Item(series, id, name.trim(), img, date, rating, catName, lang, ep))
                if (heap.size > keep) heap.poll()
            }
        }
        val out = ArrayList<Item>()
        for ((key, heap) in heaps) {
            // Provider without dates: the highest IDs are the newest
            val sorted = if (anyDate) heap.sortedWith(cmp).reversed() else heap.sortedByDescending { it.id }
            val seen = HashSet<String>()
            sorted.filter { seen.add(if (it.ep || it.series) Titles.norm(Titles.show(it.name)) else Titles.key(it.name)) }
                // Turkish films: more candidates, the country check removes dubbed foreign ones afterwards
                .take(if (key.startsWith("tr")) LIMIT * 2 else LIMIT).let { out.addAll(it) }
        }
        return out
    }

    private fun str(rd: JsonReader): String = when (rd.peek()) {
        JsonToken.NULL -> { rd.nextNull(); "" }
        JsonToken.STRING, JsonToken.NUMBER -> rd.nextString()
        JsonToken.BOOLEAN -> rd.nextBoolean().toString()
        else -> { rd.skipValue(); "" }
    }

    // ------------------------------------------------------------ details

    suspend fun details(a: Account, it: Item): Details = withContext(Dispatchers.IO) {
        val url = if (it.series) api(a, "get_series_info", "&series_id=${it.id}")
                  else api(a, "get_vod_info", "&vod_id=${it.id}")
        get(url).use { r ->
            val o = JSONObject(r.body!!.string())
            val info = o.optJSONObject("info") ?: JSONObject()
            var extra = ""
            if (it.series) {
                val eps = o.optJSONObject("episodes")
                if (eps != null) {
                    var seasons = 0; var count = 0
                    eps.keys().forEach { k -> seasons++; count += eps.optJSONArray(k)?.length() ?: 0 }
                    if (seasons > 0) extra = "$seasons ${if (seasons == 1) "Staffel" else "Staffeln"} · $count Folgen"
                } else {
                    // some servers send episodes as an array of arrays
                    val arr = o.optJSONArray("episodes")
                    if (arr != null && arr.length() > 0) {
                        var count = 0
                        for (i in 0 until arr.length()) count += arr.optJSONArray(i)?.length() ?: 0
                        extra = "${arr.length()} ${if (arr.length() == 1) "Staffel" else "Staffeln"} · $count Folgen"
                    }
                }
            }
            val backdrop = when (val b = info.opt("backdrop_path")) {
                is JSONArray -> b.optString(0)
                is String -> b
                else -> ""
            }.ifBlank { info.optString("cover_big") }
            Details(
                plot = info.optString("plot").ifBlank { info.optString("description") }.clean(),
                genre = info.optString("genre").clean(),
                year = Regex("(19|20)\\d\\d").find(
                    info.optString("releasedate") + " " + info.optString("releaseDate") + " " + info.optString("release_date")
                )?.value ?: "",
                duration = info.optString("duration").clean().let { d ->
                    // "01:52:00" → "1 Std. 52 Min."
                    val p = d.split(":")
                    if (p.size == 3 && p.all { s -> s.toIntOrNull() != null }) {
                        val h = p[0].toInt(); val m = p[1].toInt()
                        if (h > 0) "$h Std. $m Min." else "$m Min."
                    } else d
                },
                cast = info.optString("cast").ifBlank { info.optString("actors") }.clean(),
                director = info.optString("director").clean(),
                rating = info.optString("rating").ifBlank { it.rating }.clean(),
                backdrop = backdrop,
                trailer = youtubeId(info.optString("youtube_trailer")),
                extra = extra,
                title = (o.optJSONObject("movie_data")?.optString("name")?.takeIf { t -> t.isNotBlank() && t != "null" }
                    ?: info.optString("name")).clean().let { t -> if (t == "null") "" else t },
                tmdbId = (info.optString("tmdb_id").ifBlank { info.optString("tmdb") }).clean().takeIf { t -> t.toLongOrNull() != null } ?: ""
            )
        }
    }

    private fun String.clean(): String = trim().let { if (it == "null" || it == "0" || it == "N/A") "" else it }

    /** "dQw4w9WgXcQ", "https://www.youtube.com/watch?v=dQw4w9WgXcQ", "youtu.be/…" → id */
    fun youtubeId(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty() || s == "null") return ""
        Regex("(?:v=|youtu\\.be/|embed/|shorts/)([A-Za-z0-9_-]{11})").find(s)?.let { return it.groupValues[1] }
        return if (Regex("[A-Za-z0-9_-]{11}").matches(s)) s else ""
    }

    // ------------------------------------------------------------ cache

    private fun cacheFile(ctx: Context) = File(ctx.filesDir, "lists.json")

    fun saveCache(ctx: Context, l: Lists) {
        try {
            val o = JSONObject()
                .put("m", JSONArray().apply { l.movies.forEach { put(it.toJson()) } })
                .put("s", JSONArray().apply { l.series.forEach { put(it.toJson()) } })
                .put("t", System.currentTimeMillis())
            val tmp = File(ctx.filesDir, "lists.tmp")
            tmp.writeText(o.toString())
            tmp.renameTo(cacheFile(ctx))
        } catch (e: Exception) { }
    }

    fun loadCache(ctx: Context): Lists? = try {
        val f = cacheFile(ctx)
        if (!f.exists()) null else {
            val o = JSONObject(f.readText())
            fun arr(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { Item.fromJson(a.getJSONObject(it)) } } ?: emptyList()
            Lists(arr("m"), arr("s"))
        }
    } catch (e: Exception) { null }

    fun clearCache(ctx: Context) { cacheFile(ctx).delete() }
}

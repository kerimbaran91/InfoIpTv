package com.kerim.infoiptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

/** The Movie Database: is a title really a Turkish production? */
object Tmdb {
    private const val BASE = "https://api.themoviedb.org/3"

    private fun req(key: String, path: String): Request {
        val v4 = key.startsWith("eyJ") // read access token
        val url = BASE + path + if (v4) "" else (if ('?' in path) "&" else "?") + "api_key=" + URLEncoder.encode(key, "UTF-8")
        return Request.Builder().url(url).header("Accept", "application/json").apply {
            if (v4) header("Authorization", "Bearer $key")
        }.build()
    }

    /** true = key works */
    suspend fun check(key: String): Boolean = withContext(Dispatchers.IO) {
        try { Xtream.http.newCall(req(key, "/configuration")).execute().use { it.isSuccessful } } catch (e: Exception) { false }
    }

    /**
     * true = Turkish production, false = foreign, null = not found / no answer.
     * Searches with the Turkish title (language tr-TR), so "Pis Maymun" finds "Bad Monkey" (US).
     */
    fun isTurkish(key: String, title: String, year: String, series: Boolean): Boolean? {
        if (title.length < 2) return null
        val q = URLEncoder.encode(title, "UTF-8")
        val type = if (series) "tv" else "movie"
        fun search(withYear: Boolean): JSONObject? {
            val y = if (withYear && year.isNotEmpty()) (if (series) "&first_air_date_year=$year" else "&year=$year") else ""
            return try {
                Xtream.http.newCall(req(key, "/search/$type?query=$q&language=tr-TR&include_adult=false$y")).execute().use { r ->
                    if (!r.isSuccessful) null else JSONObject(r.body!!.string()).optJSONArray("results")?.optJSONObject(0)
                }
            } catch (e: Exception) { null }
        }
        val hit = search(true) ?: (if (year.isNotEmpty()) search(false) else null) ?: return null
        val lang = hit.optString("original_language")
        val countries = hit.optJSONArray("origin_country")
        var trCountry = false
        if (countries != null) for (i in 0 until countries.length()) if (countries.optString(i) == "TR") trCountry = true
        return lang == "tr" || trCountry
    }
}

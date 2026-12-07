package com.kerim.infoiptv.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import coil.load
import com.kerim.infoiptv.InfoApp
import com.kerim.infoiptv.data.Details
import com.kerim.infoiptv.data.Item
import com.kerim.infoiptv.data.Titles
import com.kerim.infoiptv.data.Tmdb
import com.kerim.infoiptv.data.Xtream
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

class DetailActivity : AppCompatActivity() {
    private lateinit var item: Item
    private var details: Details? = null
    private lateinit var meta: TextView
    private lateinit var extra: TextView
    private lateinit var plot: TextView
    private lateinit var people: TextView
    private lateinit var backdrop: ImageView
    private lateinit var trailerBtn: TextView
    /** Official German/Turkish trailer from TMDB, when the provider has none */
    private var tmdbHit: Deferred<Tmdb.TrailerHit?>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        item = Item.fromJson(JSONObject(intent.getStringExtra("item") ?: "{}"))

        val root = FrameLayout(this).apply { setBackgroundColor(C.bg) }
        backdrop = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.35f }
        root.addView(backdrop, FrameLayout.LayoutParams(MATCH, MATCH))
        // dark gradient from the left so the text stays readable
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(C.bg, Color.argb(220, 19, 22, 25), Color.argb(90, 19, 22, 25)))
        }, FrameLayout.LayoutParams(MATCH, MATCH))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(48), dp(40), dp(48), dp(32))
        }
        val poster = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = round(this@DetailActivity, C.panel, 6)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        if (item.cover.isNotBlank()) poster.load(item.cover) { crossfade(true) }
        row.addView(poster, lp(dp(200), dp(300)))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(32), 0, 0, 0) }
        col.addView(tv(Titles.display(item.name), 30f, C.txt, true, 2))
        meta = tv(baseMeta(), 15f, C.mut, lines = 2).apply { setPadding(0, dp(8), 0, 0) }
        col.addView(meta)
        extra = tv("", 15f, C.acc, true).apply { setPadding(0, dp(4), 0, 0); visibility = View.GONE }
        col.addView(extra)

        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(20), 0, dp(4)) }
        val openBtn = button("In TiviMate öffnen") { Access.openInTiviMate(this, item) }
        btns.addView(openBtn, lp(WRAP, WRAP).apply { rightMargin = dp(12) })
        trailerBtn = button("Trailer") { onTrailer() }
        btns.addView(trailerBtn, lp(WRAP, WRAP))
        col.addView(btns)

        plot = tv("Beschreibung wird geladen…", 16f, C.txt, lines = 7).apply {
            setPadding(0, dp(18), 0, 0); setLineSpacing(0f, 1.15f)
        }
        col.addView(plot)
        people = tv("", 14f, C.mut, lines = 3).apply { setPadding(0, dp(14), 0, 0) }
        col.addView(people)
        row.addView(col, lp(0, WRAP, 1f))

        root.addView(row, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
        openBtn.requestFocus()

        load()
    }

    /** No trailer from the provider: look for the official one on TMDB (German, or Turkish for Turkish titles) */
    private suspend fun findTmdbTrailer(d: Details) {
        val key = InfoApp.store.tmdbKey
        if (key.isBlank()) return
        val title = Titles.searchTitle(if (item.lang == "tr") item.name else d.title.ifBlank { item.name })
        val year = d.year.ifBlank { Titles.year(item.name) }
        val job = lifecycleScope.async(Dispatchers.IO) {
            try { Tmdb.trailer(key, if (item.ep) "" else d.tmdbId, title, year, item.series || item.ep, item.lang) } catch (e: Exception) { null }
        }
        tmdbHit = job
        val hit = job.await()
        if (hit != null && hit.videoId.isNotEmpty()) trailerBtn.text = "Trailer"
    }

    private fun onTrailer() {
        val d = details
        val provider = d?.trailer ?: ""
        if (provider.isNotEmpty()) { Access.trailer(this, provider, item, d?.title ?: ""); return }
        lifecycleScope.launch {
            val hit = tmdbHit?.let { withTimeoutOrNull(5_000) { it.await() } }
            // German search with the German title from TMDB (the provider often has the English one)
            val title = hit?.title?.takeIf { it.isNotBlank() } ?: d?.title ?: ""
            Access.trailer(this@DetailActivity, hit?.videoId ?: "", item, title)
        }
    }

    private fun baseMeta(): String = listOf(
        if (item.series) "Serie" else "Film",
        Titles.year(item.name),
        if (item.added > 0) (if (item.series) "aktualisiert " else "hinzugefügt ") + ago(item.added).replaceFirstChar { it.lowercase() } else "",
        item.category
    ).filter { it.isNotBlank() }.joinToString("  ·  ")

    private fun load() {
        val acc = InfoApp.store.account ?: return
        lifecycleScope.launch {
            try {
                val d = Xtream.details(acc, item)
                details = d
                meta.text = listOf(
                    if (item.series) "Serie" else "Film",
                    d.year.ifBlank { Titles.year(item.name) },
                    d.duration,
                    d.genre,
                    d.rating.takeIf { it.isNotBlank() }?.let { "★ $it" } ?: ""
                ).filter { it.isNotBlank() }.joinToString("  ·  ") +
                    if (item.added > 0) "\n" + (if (item.series) "Aktualisiert: " else "Hinzugefügt: ") + ago(item.added) else ""
                if (d.extra.isNotBlank()) { extra.text = d.extra; extra.visibility = View.VISIBLE }
                plot.text = d.plot.ifBlank { "Keine Beschreibung vorhanden." }
                people.text = listOf(
                    d.director.takeIf { it.isNotBlank() }?.let { "Regie: $it" },
                    d.cast.takeIf { it.isNotBlank() }?.let { "Mit: $it" }
                ).filterNotNull().joinToString("\n")
                if (d.backdrop.isNotBlank()) backdrop.load(d.backdrop) { crossfade(true) }
                else if (item.cover.isNotBlank()) backdrop.load(item.cover) { crossfade(true) }
                trailerBtn.text = if (d.trailer.isNotEmpty()) "Trailer" else "Trailer suchen"
                if (d.trailer.isEmpty()) findTmdbTrailer(d)
            } catch (e: Exception) {
                plot.text = "Details konnten nicht geladen werden."
                trailerBtn.text = "Trailer suchen"
                if (item.cover.isNotBlank()) backdrop.load(item.cover)
            }
        }
    }
}

package com.kerim.infoiptv.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.kerim.infoiptv.InfoApp
import com.kerim.infoiptv.access.TiviMateService
import com.kerim.infoiptv.data.Item
import com.kerim.infoiptv.data.Xtream
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var abo: TextView
    private lateinit var hint: TextView
    private lateinit var movieHead: TextView
    private lateinit var seriesHead: TextView
    private lateinit var movies: RecyclerView
    private lateinit var series: RecyclerView
    private val movieAd = PosterAdapter { open(it) }
    private val seriesAd = PosterAdapter { open(it) }
    private var loadJob: Job? = null
    private var firstFocus = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (InfoApp.store.account == null) {
            startActivity(Intent(this, SetupActivity::class.java))
        }

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(40), dp(22), dp(40), dp(24))
            clipChildren = false; clipToPadding = false
        }

        // Header: title left, buttons right
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(tv("Info IpTv", 26f, C.txt, true))
        abo = tv("", 14f, C.mut)
        titleCol.addView(abo)
        head.addView(titleCol, lp(0, WRAP, 1f))
        head.addView(button("Aktualisieren") { load(true) }, lp(WRAP, WRAP).apply { rightMargin = dp(10) })
        head.addView(button("Einstellungen") { startActivity(Intent(this, SettingsActivity::class.java)) }, lp(WRAP, WRAP))
        body.addView(head)

        hint = tv("", 15f, C.warn, true, 2).apply {
            isFocusable = true; isClickable = true
            background = focusBg(this@MainActivity, C.panel, 6)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            visibility = View.GONE
            setOnClickListener { Access.ensure(this@MainActivity, true) { runOnUiThread { refreshHint() } } }
        }
        body.addView(hint, lp(MATCH, WRAP).apply { topMargin = dp(14) })

        status = tv("", 16f, C.mut, lines = 3).apply { setPadding(0, dp(18), 0, 0) }
        body.addView(status)

        movieHead = tv("Neue Filme", 20f, C.txt, true).apply { setPadding(0, dp(16), 0, 0) }
        body.addView(movieHead)
        movies = row(movieAd)
        body.addView(movies, lp(MATCH, WRAP))

        seriesHead = tv("Neue Serien", 20f, C.txt, true).apply { setPadding(0, dp(12), 0, 0) }
        body.addView(seriesHead)
        series = row(seriesAd)
        body.addView(series, lp(MATCH, WRAP))

        val scroll = ScrollView(this).apply {
            setBackgroundColor(C.bg); isFillViewport = true
            clipChildren = false
            addView(body)
        }
        setContentView(scroll)

        Xtream.loadCache(this)?.let { show(it) }
        if (InfoApp.store.account != null) {
            load(false)
            UpdateUi.run(this, false)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshHeader()
        if (changed) {
            changed = false
            val c = Xtream.loadCache(this)
            if (c != null) show(c) else show(Xtream.Lists(emptyList(), emptyList()))
            load(false)
            UpdateUi.run(this, false)
        }
    }

    private fun refreshHeader() {
        if (TiviMateService.isInstalled(this) && InfoApp.store.account != null)
            Access.ensure(this, false) { runOnUiThread { refreshHint() } }
        val st = InfoApp.store
        abo.text = buildString {
            if (st.expDate > 0) append("Abo gültig bis ${date(st.expDate)}")
            else if (st.account != null) append("Abo ohne Ablaufdatum")
        }
        refreshHint()
    }

    private fun refreshHint() {
        hint.visibility = when {
            !TiviMateService.isInstalled(this) -> { hint.text = "TiviMate ist auf diesem Gerät nicht installiert."; View.VISIBLE }
            !TiviMateService.isEnabled(this) -> { hint.text = "TiviMate-Suche ist noch nicht eingeschaltet – hier drücken zum Einrichten"; View.VISIBLE }
            else -> View.GONE
        }
    }

    private fun row(ad: PosterAdapter) = RecyclerView(this).apply {
        layoutManager = LinearLayoutManager(this@MainActivity, LinearLayoutManager.HORIZONTAL, false)
        adapter = ad
        clipChildren = false; clipToPadding = false
        setPadding(0, 0, dp(40), 0)
        itemAnimator = null
        isFocusable = false
        descendantFocusability = RecyclerView.FOCUS_AFTER_DESCENDANTS
    }

    private fun show(l: Xtream.Lists) {
        movieAd.items = l.movies; movieAd.notifyDataSetChanged()
        seriesAd.items = l.series; seriesAd.notifyDataSetChanged()
        movieHead.text = "Neue Filme"
        seriesHead.text = "Neue Serien"
        movieHead.visibility = if (l.movies.isEmpty()) View.GONE else View.VISIBLE
        seriesHead.visibility = if (l.series.isEmpty()) View.GONE else View.VISIBLE
        if (firstFocus && l.movies.isNotEmpty()) {
            firstFocus = false
            movies.post { movies.layoutManager?.findViewByPosition(0)?.requestFocus() }
        }
    }

    private fun load(manual: Boolean) {
        val acc = InfoApp.store.account ?: return
        if (loadJob?.isActive == true) return
        status.visibility = View.VISIBLE
        status.setTextColor(C.mut)
        status.text = if (movieAd.items.isEmpty()) "Neuheiten werden geladen…" else "Wird aktualisiert…"
        loadJob = lifecycleScope.launch {
            try {
                try { InfoApp.store.expDate = Xtream.login(acc) } catch (e: Exception) { if (e.message?.contains("falsch") == true) throw e }
                val l = Xtream.loadNew(acc, InfoApp.store.hideAdult)
                Xtream.saveCache(this@MainActivity, l)
                show(l)
                if (l.movies.isEmpty() && l.series.isEmpty()) status.text = "Der Anbieter liefert keine Filme oder Serien."
                else {
                    status.text = "Stand: " + SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date()) + " Uhr"
                }
                refreshHeader()
            } catch (e: Exception) {
                status.setTextColor(C.bad)
                status.text = "Laden fehlgeschlagen: ${e.message ?: "keine Verbindung"}" +
                    if (movieAd.items.isNotEmpty()) "\nEs werden die zuletzt geladenen Neuheiten angezeigt." else ""
            }
        }
    }

    private fun open(it: Item) {
        startActivity(Intent(this, DetailActivity::class.java).putExtra("item", it.toJson().toString()))
    }

    companion object {
        /** Set when the playlist or a filter changed in another screen */
        var changed = false
    }
}

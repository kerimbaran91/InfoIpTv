package com.kerim.infoiptv.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.kerim.infoiptv.InfoApp
import com.kerim.infoiptv.access.TiviMateService
import com.kerim.infoiptv.data.Xtream
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Start screen: two tiles "Filme" and "Serien" */
class MainActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var abo: TextView
    private lateinit var hint: TextView
    private lateinit var movieSub: TextView
    private lateinit var seriesSub: TextView
    private lateinit var movieTile: View
    private var loadJob: Job? = null
    private val listener = { runOnUiThread { showCounts() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (InfoApp.store.account == null) startActivity(Intent(this, SetupActivity::class.java))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(26), dp(48), dp(24))
            setBackgroundColor(C.bg)
        }

        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(tv("Info IpTv", 26f, C.txt, true))
        abo = tv("", 14f, C.mut)
        titleCol.addView(abo)
        head.addView(titleCol, lp(0, WRAP, 1f))
        head.addView(button("Aktualisieren") { load() }, lp(WRAP, WRAP).apply { rightMargin = dp(10) })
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

        // the two big tiles
        val tiles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        movieSub = tv("", 15f, C.mut, lines = 2).apply { gravity = Gravity.CENTER }
        seriesSub = tv("", 15f, C.mut, lines = 2).apply { gravity = Gravity.CENTER }
        movieTile = tile("🎬", "Filme", movieSub) { openCat(false) }
        val seriesTile = tile("📺", "Serien", seriesSub) { openCat(true) }
        tiles.addView(movieTile, lp(dp(360), dp(220)).apply { rightMargin = dp(28) })
        tiles.addView(seriesTile, lp(dp(360), dp(220)))
        body.addView(tiles, lp(MATCH, 0, 1f))

        status = tv("", 15f, C.mut, lines = 3).apply { gravity = Gravity.CENTER }
        body.addView(status, lp(MATCH, WRAP))

        setContentView(body)
        movieTile.requestFocus()

        Data.lists = Data.lists ?: Xtream.loadCache(this)
        if (InfoApp.store.account != null) {
            load()
            UpdateUi.run(this, false)
        }
    }

    override fun onStart() { super.onStart(); Data.listeners.add(listener); showCounts() }
    override fun onStop() { Data.listeners.remove(listener); super.onStop() }

    override fun onResume() {
        super.onResume()
        refreshHeader()
        if (changed) {
            changed = false
            Data.lists = Xtream.loadCache(this)
            load()
            UpdateUi.run(this, false)
        }
    }

    private fun tile(icon: String, title: String, sub: TextView, onClick: () -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isFocusable = true; isClickable = true
            background = round(this@MainActivity, C.panel, 10)
            foreground = GradientDrawable().apply { cornerRadius = dpf(10f); setColor(Color.TRANSPARENT); setStroke(dp(3), Color.TRANSPARENT) }
            setOnClickListener { onClick() }
        }
        box.addView(tv(icon, 44f).apply { gravity = Gravity.CENTER })
        box.addView(tv(title, 30f, C.txt, true).apply { gravity = Gravity.CENTER }, lp(WRAP, WRAP).apply { topMargin = dp(6) })
        box.addView(sub, lp(MATCH, WRAP).apply { topMargin = dp(6); leftMargin = dp(12); rightMargin = dp(12) })
        box.setOnFocusChangeListener { v, f ->
            val s = if (f) 1.05f else 1f
            v.animate().scaleX(s).scaleY(s).setDuration(120).start()
            (box.foreground as GradientDrawable).setStroke(dp(3), if (f) Color.WHITE else Color.TRANSPARENT)
        }
        return box
    }

    private fun openCat(series: Boolean) {
        startActivity(Intent(this, CategoryActivity::class.java).putExtra("series", series))
    }

    private fun showCounts() {
        val l = Data.lists
        fun line(series: Boolean): String {
            if (l == null) return if (Data.loading) "Wird geladen…" else ""
            val tr = l.of(series, "tr"); val de = l.of(series, "de")
            val parts = listOfNotNull(
                if (tr.isNotEmpty()) "Türkisch" + (tr.first().added.takeIf { it > 0 }?.let { ": ${ago(it)}" } ?: "") else null,
                if (de.isNotEmpty()) "Deutsch" + (de.first().added.takeIf { it > 0 }?.let { ": ${ago(it)}" } ?: "") else null
            )
            return if (parts.isEmpty()) "Keine Neuheiten" else "Neueste – " + parts.joinToString(" · ")
        }
        movieSub.text = line(false)
        seriesSub.text = line(true)
    }

    private fun refreshHeader() {
        if (TiviMateService.isInstalled(this) && InfoApp.store.account != null)
            Access.ensure(this, false) { runOnUiThread { refreshHint() } }
        val st = InfoApp.store
        abo.text = when {
            st.expDate > 0 -> "Abo gültig bis ${date(st.expDate)}"
            st.account != null -> "Abo ohne Ablaufdatum"
            else -> ""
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

    private fun load() {
        val acc = InfoApp.store.account ?: return
        if (loadJob?.isActive == true) return
        status.setTextColor(C.mut)
        status.text = if (Data.lists == null) "Neuheiten werden geladen…" else "Wird aktualisiert…"
        Data.error = null
        Data.loading = true
        loadJob = lifecycleScope.launch {
            try {
                try { InfoApp.store.expDate = Xtream.login(acc) } catch (e: Exception) { if (e.message?.contains("falsch") == true) throw e }
                com.kerim.infoiptv.data.InfoAppKey.key = InfoApp.store.tmdbKey
                val l = Xtream.loadNew(this@MainActivity, acc, InfoApp.store.hideAdult, InfoApp.store)
                Xtream.saveCache(this@MainActivity, l)
                Data.loading = false
                Data.lists = l
                status.text = "Stand: " + SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date()) + " Uhr"
                refreshHeader()
            } catch (e: Exception) {
                Data.error = "Laden fehlgeschlagen: ${e.message ?: "keine Verbindung"}"
                Data.loading = false
                status.setTextColor(C.bad)
                status.text = Data.error + if (Data.lists != null) "\nEs werden die zuletzt geladenen Neuheiten angezeigt." else ""
            }
        }
    }

    companion object {
        /** Set when the playlist or a filter changed in another screen */
        var changed = false
    }
}

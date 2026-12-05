package com.kerim.infoiptv.ui

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.kerim.infoiptv.BuildConfig
import com.kerim.infoiptv.InfoApp
import com.kerim.infoiptv.access.TiviMateService

class SettingsActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private var focusIndex = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(32), dp(48), dp(32))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(C.bg); addView(list) })
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val focused = (0 until list.childCount).indexOfFirst { list.getChildAt(it).hasFocus() }
        if (focused >= 0) focusIndex = focused
        list.removeAllViews()
        val st = InfoApp.store
        list.addView(tv("Einstellungen", 28f, C.txt, true).apply { setPadding(0, 0, 0, dp(16)) })

        val on = TiviMateService.isEnabled(this)
        entry("TiviMate-Suche (Bedienungshilfe)", (if (on) "Eingeschaltet" else "Aus – zum Einschalten drücken") + (if (TiviMateService.canSelfEnable(this)) " · schaltet sich selbst ein" else ""), if (on) C.good else C.warn) {
            if (on) Toast.makeText(this, "Ist schon eingeschaltet.", Toast.LENGTH_SHORT).show()
            else Access.ensure(this, true) { ok -> runOnUiThread { if (!ok) Access.guide(this) else build() } }
        }
        entry("Gefundenen Titel direkt öffnen", if (st.autoOpen) "An – TiviMate öffnet den Treffer" else "Aus – Treffer wird nur markiert") {
            st.autoOpen = !st.autoOpen; build()
        }
        entry("TMDB-Schlüssel", if (st.tmdbKey.isNotEmpty()) "Eingerichtet – erkennt ausländische Titel bei Türkisch" else "Nicht eingerichtet – hier drücken",
            if (st.tmdbKey.isNotEmpty()) C.good else C.warn) {
            startActivity(Intent(this, TmdbActivity::class.java))
        }
        entry("Türkische Film-Kategorien", if (st.trCats(false) == null) "Alle TR-Kategorien" else "${st.trCats(false)!!.size} ausgewählt") {
            startActivity(Intent(this, TrCategoriesActivity::class.java).putExtra("series", false))
        }
        entry("Türkische Serien-Kategorien", if (st.trCats(true) == null) "Alle TR-Kategorien" else "${st.trCats(true)!!.size} ausgewählt") {
            startActivity(Intent(this, TrCategoriesActivity::class.java).putExtra("series", true))
        }
        entry("Erwachsenen-Kategorien ausblenden", if (st.hideAdult) "An" else "Aus") {
            st.hideAdult = !st.hideAdult; MainActivity.changed = true; build()
        }
        entry("Playlist ändern", st.account?.let { "Server: ${it.base().substringAfter("://")}" } ?: "Keine Playlist") {
            startActivity(Intent(this, SetupActivity::class.java))
        }
        entry("Nach Updates suchen", "Version ${BuildConfig.VERSION_NAME}") { UpdateUi.run(this, true) }
        entry("Protokoll anzeigen", "Was bei der letzten TiviMate-Suche passiert ist (zum Abfotografieren)") {
            startActivity(Intent(this, ProtocolActivity::class.java))
        }
        entry("Diagnose speichern", "Protokoll der letzten TiviMate-Suche in den Download-Ordner") {
            val f = TiviMateService.saveDiagnose(this)
            Toast.makeText(this, if (f != null) "Gespeichert: $f" else "Speichern fehlgeschlagen", Toast.LENGTH_LONG).show()
        }
        list.addView(tv("Geräte-ID ${st.deviceIdPretty}", 13f, C.mut).apply { setPadding(dp(4), dp(18), 0, 0) })

        val target = list.getChildAt((focusIndex).coerceIn(1, list.childCount - 2))
        target?.post { target.requestFocus() }
    }

    private fun entry(title: String, sub: String, subColor: Int = C.mut, onClick: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = true; isClickable = true
            background = focusBg(this@SettingsActivity, C.panel, 6)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setOnClickListener { onClick() }
        }
        val t = tv(title, 18f, C.txt, true)
        val s = tv(sub, 14f, subColor)
        row.addView(t); row.addView(s)
        row.setOnFocusChangeListener { _, f ->
            t.setTextColor(if (f) C.focusTxt else C.txt)
            s.setTextColor(if (f) C.focusTxt else subColor)
        }
        list.addView(row, lp(MATCH, WRAP).apply { bottomMargin = dp(6) })
    }

}

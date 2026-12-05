package com.kerim.infoiptv.ui

import android.os.Bundle
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.kerim.infoiptv.InfoApp
import com.kerim.infoiptv.data.Tmdb
import com.kerim.infoiptv.data.Xtream
import com.kerim.infoiptv.remote.Remote
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** Receive the TMDB key from the phone (same encrypted way as the playlist) */
class TmdbActivity : AppCompatActivity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val st = InfoApp.store
        st.ntfySince = (System.currentTimeMillis() / 1000).toString()

        val body = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(48), dp(36), dp(48), dp(28)) }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(tv("TMDB-Schlüssel", 28f, C.txt, true))
        left.addView(tv(if (st.tmdbKey.isNotEmpty()) "✓ Ein Schlüssel ist eingerichtet. Du kannst hier einen neuen senden." else "Noch kein Schlüssel eingerichtet.",
            16f, if (st.tmdbKey.isNotEmpty()) C.good else C.mut, lines = 0).apply { setPadding(0, dp(8), 0, dp(14)) })
        left.addView(tv("1. QR-Code mit dem Handy scannen\n2. Geräte-ID und Schlüssel von hier eingeben\n3. TMDB-Schlüssel einfügen\n4. „Vorbereiten“ und „An Fernseher senden“",
            17f, C.txt, lines = 0).apply { setLineSpacing(0f, 1.3f) })
        left.addView(tv("Geräte-ID", 14f, C.mut).apply { setPadding(0, dp(20), 0, 0) })
        left.addView(tv(st.deviceIdPretty, 30f, C.txt, true))
        left.addView(tv("Geräte-Schlüssel", 14f, C.mut).apply { setPadding(0, dp(8), 0, 0) })
        left.addView(tv(st.deviceKey.chunked(3).joinToString(" "), 30f, C.acc, true))
        status = tv("Warte auf den TMDB-Schlüssel…", 17f, C.acc, true, 3).apply { setPadding(0, dp(20), 0, dp(12)) }
        left.addView(status)
        left.addView(button("Zurück") { finish() }, lp(WRAP, WRAP))

        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        right.addView(ImageView(this).apply { setImageBitmap(Remote.qr(PAGE)) }, lp(dp(230), dp(230)))
        right.addView(tv(PAGE.removePrefix("https://"), 13f, C.mut).apply { setPadding(0, dp(10), 0, 0) })
        body.addView(left, lp(0, WRAP, 1f))
        body.addView(right, lp(WRAP, WRAP).apply { leftMargin = dp(32) })
        setContentView(ScrollView(this).apply { setBackgroundColor(C.bg); addView(body) })
        poll()
    }

    private fun poll() = lifecycleScope.launch {
        Remote.receivedTmdb = null
        while (isActive) {
            Remote.poll()
            val k = Remote.receivedTmdb
            if (k != null) {
                Remote.receivedTmdb = null
                status.setTextColor(C.acc); status.text = "Schlüssel angekommen – wird geprüft…"
                if (Tmdb.check(k)) {
                    InfoApp.store.tmdbKey = k
                    // recheck all Turkish titles with TMDB
                    try { File(filesDir, "countries.json").delete() } catch (_: Exception) {}
                    Xtream.clearCache(this@TmdbActivity)
                    Data.lists = null
                    MainActivity.changed = true
                    status.setTextColor(C.good); status.text = "✓ TMDB-Schlüssel funktioniert und ist gespeichert."
                    delay(1800); finish(); return@launch
                } else {
                    status.setTextColor(C.bad); status.text = "TMDB lehnt den Schlüssel ab. Bitte prüfen und erneut senden."
                }
            }
            delay(4000)
        }
    }

    companion object {
        const val PAGE = "https://claude.ai/artifact/QfXJc2sMXU6RxM6KBWe5ie"
    }
}

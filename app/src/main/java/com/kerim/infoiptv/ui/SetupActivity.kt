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
import com.kerim.infoiptv.data.NotXtream
import com.kerim.infoiptv.data.Xtream
import com.kerim.infoiptv.remote.Remote
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Playlist from the phone via the encrypted upload page (same page as TiviTV) */
class SetupActivity : AppCompatActivity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val st = InfoApp.store
        // start from "now": an old upload for TiviTV must not count
        if (st.ntfySince == null) st.ntfySince = (System.currentTimeMillis() / 1000).toString()

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(48), dp(36), dp(48), dp(28))
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(tv("Playlist eintragen", 28f, C.txt, true))
        left.addView(tv("So wie bei TiviMate – nur bequem vom Handy aus:", 16f, C.mut, lines = 0).apply { setPadding(0, dp(8), 0, dp(14)) })
        left.addView(tv(
            "1. QR-Code mit dem Handy scannen\n" +
            "2. Geräte-ID und Schlüssel von hier eingeben\n" +
            "3. „M3U-Link“ wählen und deine URL einfügen\n" +
            "4. „Vorbereiten“ und dann „An Fernseher senden“", 17f, C.txt, lines = 0).apply { setLineSpacing(0f, 1.3f) })
        left.addView(tv("Geräte-ID", 14f, C.mut).apply { setPadding(0, dp(22), 0, 0) })
        left.addView(tv(st.deviceIdPretty, 32f, C.txt, true))
        left.addView(tv("Schlüssel", 14f, C.mut).apply { setPadding(0, dp(10), 0, 0) })
        left.addView(tv(st.deviceKey.chunked(3).joinToString(" "), 32f, C.acc, true))
        status = tv("Warte auf deine Playlist…", 17f, C.acc, true, 4).apply { setPadding(0, dp(22), 0, dp(14)) }
        left.addView(status)
        if (st.account != null) left.addView(button("Zurück") { finish() }, lp(WRAP, WRAP))

        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        right.addView(ImageView(this).apply { setImageBitmap(Remote.qr(Remote.UPLOAD_PAGE)) }, lp(dp(230), dp(230)))
        right.addView(tv(Remote.UPLOAD_PAGE.removePrefix("https://"), 13f, C.mut).apply { setPadding(0, dp(10), 0, 0) })

        body.addView(left, lp(0, WRAP, 1f))
        body.addView(right, lp(WRAP, WRAP).apply { leftMargin = dp(32) })
        setContentView(ScrollView(this).apply { setBackgroundColor(C.bg); addView(body) })

        poll()
    }

    private fun poll() = lifecycleScope.launch {
        while (isActive) {
            val acc = Remote.poll()
            Remote.lastError?.let { status.setTextColor(C.bad); status.text = it; Remote.lastError = null }
            if (acc != null) {
                status.setTextColor(C.acc)
                status.text = "Playlist angekommen – wird geprüft…"
                try {
                    val exp = Xtream.login(acc)
                    val st = InfoApp.store
                    st.account = acc
                    st.expDate = exp
                    Xtream.clearCache(this@SetupActivity)
                    MainActivity.changed = true
                    status.setTextColor(C.good)
                    status.text = "✓ Verbunden" + (if (exp > 0) " – Abo gültig bis ${date(exp)}" else "")
                    delay(1500)
                    finish()
                    return@launch
                } catch (e: NotXtream) {
                    status.setTextColor(C.bad)
                    status.text = "Der Server antwortet nicht wie ein Xtream-Server. Bitte den Link prüfen und erneut senden."
                } catch (e: Exception) {
                    status.setTextColor(C.bad)
                    status.text = "Anmeldung fehlgeschlagen: ${e.message ?: "keine Verbindung"}. Bitte erneut senden."
                }
            }
            delay(4000)
        }
    }
}

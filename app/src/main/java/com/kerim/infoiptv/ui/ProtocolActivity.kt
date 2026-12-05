package com.kerim.infoiptv.ui

import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import com.kerim.infoiptv.BuildConfig
import com.kerim.infoiptv.access.TiviMateService

/** Protocol of the last TiviMate search, readable on a photo. Up/down scrolls one page. */
class ProtocolActivity : AppCompatActivity() {
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tm = try { packageManager.getPackageInfo(TiviMateService.PKG, 0).versionName } catch (e: Exception) { "nicht installiert" }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(40), dp(24), dp(40), dp(24))
        }
        body.addView(tv("Protokoll der letzten Suche", 22f, C.txt, true))
        body.addView(tv("Info IpTv ${BuildConfig.VERSION_NAME} · TiviMate $tm · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · " +
            "Bedienungshilfe ${if (TiviMateService.isEnabled(this)) "an" else "AUS"}", 13f, C.mut, lines = 0).apply { setPadding(0, dp(4), 0, dp(12)) })
        fun mono(text: String) = tv(text, 12f, C.txt, lines = 0).apply { typeface = Typeface.MONOSPACE; setLineSpacing(0f, 1.1f) }
        body.addView(mono(TiviMateService.protocol().ifBlank { "Noch keine Suche – in einem Film auf „In TiviMate öffnen“ drücken und danach hierher kommen." }))
        body.addView(tv("TiviMate-Bildschirm, wo es hängen blieb", 16f, C.acc, true).apply { setPadding(0, dp(18), 0, dp(6)) })
        body.addView(mono(TiviMateService.snapshot.ifBlank { "(nichts aufgezeichnet)" }).apply { textSize = 11f })
        scroll = ScrollView(this).apply { setBackgroundColor(C.bg); isFocusable = true; addView(body) }
        setContentView(scroll)
        scroll.requestFocus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val page = (scroll.height * 0.85f).toInt()
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> { scroll.smoothScrollBy(0, page); return true }
            KeyEvent.KEYCODE_DPAD_UP -> { scroll.smoothScrollBy(0, -page); return true }
        }
        return super.onKeyDown(keyCode, event)
    }
}

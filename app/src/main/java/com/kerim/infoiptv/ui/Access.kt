package com.kerim.infoiptv.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.kerim.infoiptv.access.AdbFix
import com.kerim.infoiptv.access.TiviMateService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.kerim.infoiptv.data.Item
import com.kerim.infoiptv.data.Titles
import java.net.URLEncoder

object Access {
    private var autoTried = false
    private var running = false

    /**
     * Makes sure the TiviMate search is switched on – without Termux:
     * 1. switch on by itself (WRITE_SECURE_SETTINGS), 2. if Android removes it again (lock after updates),
     * lift the lock through the stick's own ADB, then switch on again.
     */
    fun ensure(act: Activity, manual: Boolean, onDone: ((Boolean) -> Unit)? = null) {
        if (TiviMateService.isEnabled(act)) { onDone?.invoke(true); return }
        if (running || (!manual && autoTried)) { onDone?.invoke(false); return }
        autoTried = true; running = true
        val app = act.applicationContext
        com.kerim.infoiptv.InfoApp.appScope.launch {
            try {
                TiviMateService.selfEnable(app)
                delay(1500)
                if (TiviMateService.isEnabled(app)) { onDone?.invoke(true); return@launch }
                val front = ActivityTracker.visible() ?: act
                val dlg = AlertDialog.Builder(front)
                    .setTitle("TiviMate-Suche wird eingerichtet…")
                    .setMessage("Falls am Fernseher „USB-Debugging zulassen?“ erscheint:\nHaken bei „Immer zulassen“ setzen und OK drücken.\n\nDas ist nur einmal nötig.")
                    .setCancelable(false)
                    .show()
                val r = AdbFix.run(app)
                TiviMateService.selfEnable(app)
                delay(1500)
                try { dlg.dismiss() } catch (_: Exception) {}
                val ok = TiviMateService.isEnabled(app)
                if (!ok) {
                    val why = (r as? AdbFix.Result.Failed)?.why ?: "Android hat die Bedienungshilfe wieder ausgeschaltet"
                    AlertDialog.Builder(ActivityTracker.visible() ?: act)
                        .setTitle("TiviMate-Suche ist noch aus")
                        .setMessage("Automatisches Einschalten hat nicht geklappt ($why).\n\n" +
                            "Bitte prüfen: Einstellungen → System → Entwickleroptionen → „USB-Debugging“ muss an sein. " +
                            "Danach in Info IpTv unter Einstellungen auf „TiviMate-Suche“ drücken.")
                        .setPositiveButton("OK", null)
                        .show()
                } else Toast.makeText(app, "TiviMate-Suche ist eingeschaltet.", Toast.LENGTH_SHORT).show()
                onDone?.invoke(ok)
            } finally { running = false }
        }
    }

    /** One-time guide for switching on the accessibility service */
    fun guide(act: Activity) {
        AlertDialog.Builder(act)
            .setTitle("TiviMate-Suche einschalten")
            .setMessage(
                "Damit Info IpTv den Titel in TiviMate suchen kann, muss die Bedienungshilfe einmalig eingeschaltet werden:\n\n" +
                "1. Gleich öffnen sich die Bedienungshilfen.\n" +
                "2. „Info IpTv – TiviMate-Suche“ auswählen.\n" +
                "3. Einschalten und mit „OK“ bzw. „Zulassen“ bestätigen.\n" +
                "4. Zweimal Zurück drücken.\n\n" +
                "Springt der Schalter sofort wieder auf aus? Dann „USB-Debugging“ in den Entwickleroptionen einschalten und in Info IpTv unter Einstellungen auf „TiviMate-Suche“ drücken – die App richtet es dann selbst ein."
            )
            .setPositiveButton("Bedienungshilfen öffnen") { _, _ -> openSettings(act) }
            .setNeutralButton("App-Info") { _, _ ->
                try {
                    act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${act.packageName}")))
                } catch (e: Exception) { }
            }
            .setNegativeButton("Abbrechen", null)
            .show()
    }

    private fun openSettings(act: Activity) {
        for (a in listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS, Settings.ACTION_SETTINGS)) {
            try { act.startActivity(Intent(a)); return } catch (e: Exception) { }
        }
        Toast.makeText(act, "Bitte die Einstellungen von Hand öffnen: System → Bedienungshilfen.", Toast.LENGTH_LONG).show()
    }

    /** Opens TiviMate and lets the service search the title */
    fun openInTiviMate(act: Activity, item: Item) {
        if (!TiviMateService.isInstalled(act)) {
            Toast.makeText(act, "TiviMate ist nicht installiert.", Toast.LENGTH_LONG).show(); return
        }
        ensure(act, true) { ok ->
            if (!ok) return@ensure
            if (!TiviMateService.open(act, item))
                Toast.makeText(act, "TiviMate konnte nicht geöffnet werden.", Toast.LENGTH_LONG).show()
        }
    }

    private val players = listOf(
        "com.teamsmart.videomanager.tv", "com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv",
        "com.google.android.youtube.tv", "com.google.android.youtube"
    )

    private fun installed(act: Activity, pkg: String) = try { act.packageManager.getPackageInfo(pkg, 0); true } catch (e: Exception) { false }

    /** Trailer in SmartTube (if installed), otherwise in the YouTube app */
    fun trailer(act: Activity, videoId: String, item: Item) {
        if (videoId.isNotEmpty()) {
            val uri = Uri.parse("https://www.youtube.com/watch?v=$videoId")
            for (p in players) if (installed(act, p)) {
                try { act.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(p)); return } catch (e: Exception) { }
            }
            try { act.startActivity(Intent(Intent.ACTION_VIEW, uri)); return } catch (e: Exception) { }
        } else {
            // the provider has no trailer: search YouTube for it
            val word = if (item.lang == "tr") "fragman" else "Trailer Deutsch"
            val q = "${Titles.display(item.name)} ${Titles.year(item.name)} $word".replace(Regex("\\s+"), " ").trim()
            val uri = Uri.parse("https://www.youtube.com/results?search_query=" + URLEncoder.encode(q, "UTF-8"))
            for (p in players) if (installed(act, p)) {
                if (p.startsWith("com.google")) {
                    try { act.startActivity(Intent(Intent.ACTION_SEARCH).setPackage(p).putExtra("query", q)); return } catch (e: Exception) { }
                }
                try { act.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(p)); return } catch (e: Exception) { }
            }
            try { act.startActivity(Intent(Intent.ACTION_VIEW, uri)); return } catch (e: Exception) { }
        }
        Toast.makeText(act, "Keine App für YouTube gefunden (SmartTube oder YouTube).", Toast.LENGTH_LONG).show()
    }
}

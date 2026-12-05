package com.kerim.infoiptv.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.kerim.infoiptv.access.TiviMateService
import com.kerim.infoiptv.data.Item
import com.kerim.infoiptv.data.Titles
import java.net.URLEncoder

object Access {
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
                "Springt der Schalter sofort wieder auf aus? Dann einmalig per ADB:\n" +
                "adb shell appops set com.kerim.infoiptv ACCESS_RESTRICTED_SETTINGS allow\n" +
                "adb shell pm grant com.kerim.infoiptv android.permission.WRITE_SECURE_SETTINGS\n" +
                "Danach schaltet Info IpTv die Suche selbst ein – auch nach Updates."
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
        TiviMateService.selfEnable(act)
        if (!TiviMateService.isEnabled(act)) { guide(act); return }
        if (!TiviMateService.open(act, item))
            Toast.makeText(act, "TiviMate konnte nicht geöffnet werden.", Toast.LENGTH_LONG).show()
    }

    private val players = listOf(
        "com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv",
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
            val q = "${Titles.display(item.name)} ${Titles.year(item.name)} Trailer Deutsch".replace(Regex("\\s+"), " ").trim()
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

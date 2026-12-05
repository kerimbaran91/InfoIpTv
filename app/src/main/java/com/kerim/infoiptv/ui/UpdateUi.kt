package com.kerim.infoiptv.ui

import android.app.Activity
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.kerim.infoiptv.InfoApp
import com.kerim.infoiptv.update.Updater
import kotlinx.coroutines.launch

/** Update message at app start, download with progress bar, then self-install */
object UpdateUi {
    private var running = false

    fun run(act: Activity, manual: Boolean) {
        if (running) return
        running = true
        val app = act.applicationContext
        InfoApp.appScope.launch {
            try {
                if (manual) Toast.makeText(app, "Suche nach Updates…", Toast.LENGTH_SHORT).show()
                val rel = Updater.check()
                InfoApp.store.lastUpdateCheck = System.currentTimeMillis()
                if (rel == null) {
                    if (manual) Toast.makeText(app, "Du hast die neueste Version.", Toast.LENGTH_LONG).show()
                    return@launch
                }
                val front = ActivityTracker.visible() ?: return@launch
                ask(front, rel)
            } finally {
                running = false
            }
        }
    }

    private fun ask(act: Activity, rel: Updater.Release) {
        AlertDialog.Builder(act)
            .setTitle("Update verfügbar")
            .setMessage("${rel.name} ist da. Jetzt aktualisieren?")
            .setPositiveButton("Aktualisieren") { _, _ -> download(act, rel) }
            .setNegativeButton("Später", null)
            .show()
    }

    private fun download(act: Activity, rel: Updater.Release) {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(act.dp(24), act.dp(8), act.dp(24), act.dp(8))
        }
        val pct = act.tv("0 %", 16f, C.txt, true).apply { gravity = Gravity.END }
        val bar = act.progressBar()
        box.addView(bar, lp(MATCH, act.dp(8)).apply { topMargin = act.dp(8) })
        box.addView(pct, lp(MATCH, WRAP).apply { topMargin = act.dp(8) })
        val dlg = AlertDialog.Builder(act)
            .setTitle("Update wird geladen…")
            .setView(box)
            .setCancelable(false)
            .show()
        InfoApp.appScope.launch {
            val f = Updater.download(act.applicationContext, rel) { p ->
                bar.progress = p; pct.text = "${p / 10} %"
            }
            try { dlg.dismiss() } catch (_: Exception) {}
            val front = ActivityTracker.visible() ?: act
            if (f == null) {
                Toast.makeText(front, "Download fehlgeschlagen. Bitte nochmal versuchen.", Toast.LENGTH_LONG).show()
                return@launch
            }
            if (!Updater.install(front, f)) {
                Toast.makeText(front, "Bitte erlaube Info IpTv das Installieren von Apps und starte das Update dann erneut.", Toast.LENGTH_LONG).show()
            }
        }
    }
}

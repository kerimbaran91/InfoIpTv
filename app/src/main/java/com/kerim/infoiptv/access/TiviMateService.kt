package com.kerim.infoiptv.access

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.kerim.infoiptv.InfoApp
import com.kerim.infoiptv.data.Item
import com.kerim.infoiptv.data.Titles
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * TiviMate has no interface for other apps (checked in the APK: only the launcher entry is exported).
 * So this accessibility service does what you would do with the remote:
 * open the search, type the title, select the matching result.
 */
class TiviMateService : AccessibilityService() {

    class Request(val item: Item) {
        val query = Titles.query(item.name)
        val title = Titles.norm(Titles.display(item.name))
        val year = Titles.year(item.name)
        val started = SystemClock.elapsedRealtime()
        var phase = 0              // 0 = find search field, 1 = wait for results
        var typedAt = 0L
        var typeCount = 0
        var lastAction = 0L
        var backs = 0
        var relaunched = false
        var enterSent = false
        var seenTivi = false
    }

    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (request == null) return
            try { step() } catch (e: Exception) { log("Fehler: ${e.message}") }
            if (request != null) h.postDelayed(this, 450)
        }
    }

    override fun onServiceConnected() {
        instance = this
        if (request != null) start()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        h.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        // the ticker does the work; events only make it react faster
        if (request != null && e?.packageName == PKG) {
            h.removeCallbacks(tick); h.postDelayed(tick, 200)
        }
    }

    fun start() {
        log("Start: \"${request?.query}\"")
        h.removeCallbacks(tick); h.postDelayed(tick, 700)
    }

    // ------------------------------------------------------------------ steps

    private fun step() {
        val r = request ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - r.started > 25_000) { finish(false, "Zeit abgelaufen"); return }

        val root = tiviRoot()
        if (root == null) {
            // TiviMate not (yet) in front
            if (r.seenTivi && !r.relaunched && now - r.lastAction > 2500) {
                r.relaunched = true; r.lastAction = now
                log("TiviMate nicht mehr vorne → neu öffnen")
                launchTiviMate(this)
            } else if (!r.seenTivi && now - r.started > 8000) {
                finish(false, "TiviMate ist nicht aufgegangen")
            }
            return
        }
        r.seenTivi = true

        when (r.phase) {
            0 -> {
                val edit = findEdit(root)
                if (edit != null) {
                    typeInto(edit, r.query)
                    r.phase = 1; r.typedAt = now; r.typeCount++
                    log("Suchfeld gefunden, Text eingegeben")
                    return
                }
                if (now - r.lastAction < 1300) return
                val entry = findSearchEntry(root)
                if (entry != null) {
                    r.lastAction = now
                    entry.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    val ok = entry.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    log("Suche angeklickt (${describe(entry)}) ok=$ok")
                    return
                }
                if (r.backs < 3 && now - r.started > 1200) {
                    r.backs++; r.lastAction = now
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    log("Keine Suche sichtbar → Zurück (${r.backs})")
                }
            }
            1 -> {
                if (now - r.typedAt < 1200) return
                val edit = findEdit(root)
                // TiviMate cleared the field (e.g. screen rebuilt): type again
                if (edit != null && Titles.norm(edit.text?.toString() ?: "") != Titles.norm(r.query) && r.typeCount < 3) {
                    typeInto(edit, r.query); r.typedAt = now; r.typeCount++
                    log("Text erneut eingegeben")
                    return
                }
                val hit = bestResult(root, r)
                if (hit != null) {
                    val target = clickable(hit) ?: hit
                    target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    if (InfoApp.store.autoOpen) {
                        val ok = target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        log("Treffer geöffnet: \"${hit.text ?: hit.contentDescription}\" ok=$ok")
                    } else log("Treffer markiert: \"${hit.text ?: hit.contentDescription}\"")
                    finish(true, null)
                    return
                }
                if (!r.enterSent && now - r.typedAt > 2500 && edit != null && Build.VERSION.SDK_INT >= 30) {
                    r.enterSent = true
                    edit.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                    log("Enter gesendet")
                }
                if (now - r.typedAt > 9000) finish(false, "Kein passender Treffer – die Suchergebnisse bleiben offen")
            }
        }
    }

    private fun finish(ok: Boolean, why: String?) {
        val r = request
        request = null
        h.removeCallbacks(tick)
        if (!ok) {
            log("Abbruch: $why")
            lastDump = dumpTree()
            val msg = when {
                why?.startsWith("Kein passender") == true -> "Titel in TiviMate eingegeben – bitte den richtigen Treffer auswählen."
                else -> "TiviMate-Suche hat nicht geklappt ($why)."
            }
            Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
        } else {
            log("Fertig in ${(SystemClock.elapsedRealtime() - (r?.started ?: 0)) / 100 / 10.0} s")
        }
    }

    // ------------------------------------------------------------------ nodes

    private fun tiviRoot(): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { if (it.packageName == PKG) return it }
        try {
            for (w in windows) {
                val rt = w.root ?: continue
                if (rt.packageName == PKG && w.isActive) return rt
            }
        } catch (_: Exception) {}
        return null
    }

    private fun all(root: AccessibilityNodeInfo, max: Int = 1500): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        val q = ArrayDeque<AccessibilityNodeInfo>()
        q.add(root)
        while (q.isNotEmpty() && out.size < max) {
            val n = q.removeFirst()
            out.add(n)
            for (i in 0 until n.childCount) n.getChild(i)?.let { q.add(it) }
        }
        return out
    }

    private fun findEdit(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findAccessibilityNodeInfosByViewId("$PKG:id/lb_search_text_editor")?.firstOrNull { it.isVisibleToUser }?.let { return it }
        return all(root).firstOrNull { it.isVisibleToUser && (it.isEditable || it.className?.contains("EditText") == true) }
    }

    private val searchWords = setOf("suchen", "suche", "search", "suchen…", "suche…")

    private fun findSearchEntry(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val nodes = all(root)
        // 1. a visible menu entry called "Suchen"
        nodes.firstOrNull { n ->
            !n.isEditable && n.isVisibleToUser &&
                (n.text?.toString()?.trim()?.lowercase() in searchWords ||
                    n.contentDescription?.toString()?.trim()?.lowercase() in searchWords)
        }?.let { return clickable(it) ?: it }
        // 2. a collapsed menu (icon only) or a search orb
        nodes.firstOrNull { n ->
            !n.isEditable && (n.contentDescription?.toString()?.trim()?.lowercase() in searchWords ||
                n.text?.toString()?.trim()?.lowercase() in searchWords ||
                n.viewIdResourceName?.contains("search", true) == true)
        }?.let { return clickable(it) ?: it }
        return null
    }

    private fun clickable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var c: AccessibilityNodeInfo? = n
        var depth = 0
        while (c != null && depth < 8) {
            if (c.isClickable) return c
            c = c.parent; depth++
        }
        return null
    }

    private val movieHeads = setOf("filme", "movies", "vod", "filme & serien")
    private val seriesHeads = setOf("serien", "series", "tv-serien", "tv shows")

    /** The search result that best matches the title, preferring the "Filme"/"Serien" section */
    private fun bestResult(root: AccessibilityNodeInfo, r: Request): AccessibilityNodeInfo? {
        if (r.title.length < 2) return null
        val nodes = all(root).filter { it.isVisibleToUser && !it.isEditable }
        val heads = (if (r.item.series) seriesHeads else movieHeads)
        val head = nodes.firstOrNull { n -> n.text?.toString()?.trim()?.lowercase()?.let { t -> t in heads || heads.any { h -> t.startsWith("$h ") } } == true }
        val headRect = head?.let { Rect().also { rc -> it.getBoundsInScreen(rc) } }
        var best: AccessibilityNodeInfo? = null
        var bestScore = 0
        for (n in nodes) {
            val raw = (n.text ?: n.contentDescription)?.toString() ?: continue
            if (raw.length > 200) continue
            val t = Titles.norm(Titles.display(raw))
            if (t.isEmpty()) continue
            var s = when {
                t == r.title -> 100
                t.startsWith(r.title) -> 80
                r.title.startsWith(t) && t.length >= 4 && t.length >= r.title.length / 2 -> 50
                t.contains(r.title) -> 60
                else -> 0
            }
            if (s == 0) continue
            if (r.year.isNotEmpty() && raw.contains(r.year)) s += 5
            if (headRect != null) {
                val rc = Rect(); n.getBoundsInScreen(rc)
                if (rc.top >= headRect.bottom - 4) s += 30
            }
            if (s > bestScore) { bestScore = s; best = n }
        }
        return best
    }

    private fun typeInto(edit: AccessibilityNodeInfo, text: String) {
        edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun describe(n: AccessibilityNodeInfo) =
        "${n.className?.toString()?.substringAfterLast('.')} ${n.viewIdResourceName ?: ""} \"${n.text ?: n.contentDescription ?: ""}\""

    /** Screen structure of TiviMate for the diagnosis file */
    private fun dumpTree(): String {
        val root = tiviRoot() ?: rootInActiveWindow ?: return "(kein Fenster)"
        val sb = StringBuilder("Fenster: ${root.packageName}\n")
        fun walk(n: AccessibilityNodeInfo, d: Int) {
            if (sb.length > 60_000 || d > 25) return
            val rc = Rect(); n.getBoundsInScreen(rc)
            sb.append("  ".repeat(d)).append(describe(n))
                .append(if (n.isClickable) " [klickbar]" else "")
                .append(if (n.isFocused) " [fokus]" else "")
                .append(if (!n.isVisibleToUser) " [unsichtbar]" else "")
                .append(" ").append(rc.toShortString()).append('\n')
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, d + 1) }
        }
        walk(root, 0)
        return sb.toString()
    }

    companion object {
        const val PKG = "ar.tvplayer.tv"

        @Volatile var request: Request? = null
        @Volatile var instance: TiviMateService? = null
        private val logBuf = StringBuilder()
        @Volatile var lastDump: String = ""
        private val tf = SimpleDateFormat("HH:mm:ss", Locale.GERMANY)

        fun log(s: String) {
            synchronized(logBuf) {
                logBuf.append(tf.format(Date())).append("  ").append(s).append('\n')
                if (logBuf.length > 20_000) logBuf.delete(0, logBuf.length - 15_000)
            }
        }

        fun isInstalled(ctx: Context) = try {
            ctx.packageManager.getPackageInfo(PKG, 0); true
        } catch (e: Exception) { false }

        fun isEnabled(ctx: Context): Boolean {
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(ctx, TiviMateService::class.java)
            return list.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        fun launchTiviMate(ctx: Context): Boolean {
            val pm = ctx.packageManager
            val i = pm.getLeanbackLaunchIntentForPackage(PKG) ?: pm.getLaunchIntentForPackage(PKG) ?: return false
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return try { ctx.startActivity(i); true } catch (e: Exception) { false }
        }

        /** Opens TiviMate and lets the service search [item] */
        fun open(ctx: Context, item: Item): Boolean {
            request = Request(item)
            if (!launchTiviMate(ctx)) { request = null; return false }
            instance?.start()
            return true
        }

        /** Writes protocol + last screen structure to the Download folder. Returns the file name or null. */
        fun saveDiagnose(ctx: Context): String? {
            val text = buildString {
                append("Info IpTv Diagnose ${SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(Date())}\n")
                append("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}\n")
                append("TiviMate: ").append(try { ctx.packageManager.getPackageInfo(PKG, 0).versionName } catch (e: Exception) { "nicht installiert" }).append('\n')
                append("Bedienungshilfe an: ${isEnabled(ctx)}\n\n--- Protokoll ---\n")
                synchronized(logBuf) { append(logBuf) }
                append("\n--- TiviMate-Bildschirm beim letzten Fehler ---\n").append(lastDump.ifBlank { "(kein Fehler aufgezeichnet)" })
            }
            val name = "InfoIpTv_Diagnose.txt"
            return try {
                if (Build.VERSION.SDK_INT >= 29) {
                    val cr = ctx.contentResolver
                    cr.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, "${MediaStore.Downloads.DISPLAY_NAME}=?", arrayOf(name))
                    val v = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v) ?: return null
                    cr.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    File(dir, name).writeText(text)
                }
                "Download/$name"
            } catch (e: Exception) { null }
        }
    }
}

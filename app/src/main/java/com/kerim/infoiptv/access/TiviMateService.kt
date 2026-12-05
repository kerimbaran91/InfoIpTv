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
        var firstSeen = 0L
        var lefts = 0
        var rights = 0
        val tried = HashSet<String>()     // search entries that were clicked without effect
        var lastClickSig: String? = null
        var lastClickAt = 0L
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
        if (now - r.started > 35_000) { finish(false, "Zeit abgelaufen"); return }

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
        if (!r.seenTivi) { r.firstSeen = now; log("TiviMate vorne  |  ${summary(root)}") }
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
                // give TiviMate time to start / react before the next step
                if (now - r.firstSeen < 1800 || now - r.lastAction < 1300) return

                // Search screen is open, but the microphone is selected: one step right to the keyboard field
                if (onSearchScreen(root)) {
                    if (Build.VERSION.SDK_INT >= 33 && r.rights < 2) {
                        r.rights++; r.lastAction = now
                        performGlobalAction(GLOBAL_ACTION_DPAD_RIGHT)
                        log("Suche offen (Mikrofon) → Rechts (${r.rights})")
                        return
                    }
                    // older Android or field still hidden: write into the field directly
                    val hidden = anyEdit(root)
                    if (hidden != null) {
                        typeInto(hidden, r.query)
                        r.phase = 1; r.typedAt = now; r.typeCount++
                        log("Text direkt ins Suchfeld geschrieben")
                        return
                    }
                    snapshot = compact(root)
                    finish(false, "Tastatur-Feld der Suche nicht erreicht")
                    return
                }

                // Way in TiviMate (from the full-screen picture):
                // Back → guide, Back → categories, Back → side menu opens with "Suchen" (focus on "TV"),
                // then up to "Suchen" and OK.
                val menu = menuSearch(root)
                if (menu != null) {
                    if (r.lastClickSig == null) {
                        r.lastAction = now
                        menu.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                        val ok = menu.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        r.lastClickSig = sig(menu); r.lastClickAt = now
                        log("Menü offen → „Suchen“ angeklickt ok=$ok")
                        return
                    }
                    // the click did not open the search: like the remote, up + OK
                    if (Build.VERSION.SDK_INT >= 33 && r.lefts < 2) {
                        r.lefts++; r.lastAction = now
                        performGlobalAction(GLOBAL_ACTION_DPAD_UP)
                        h.postDelayed({ performGlobalAction(GLOBAL_ACTION_DPAD_CENTER) }, 500)
                        log("Klick ohne Wirkung → hoch + OK")
                        return
                    }
                    snapshot = compact(root)
                    finish(false, "„Suchen“ ließ sich nicht öffnen")
                    return
                }
                if (r.backs < 4) {
                    r.backs++; r.lastAction = now
                    if (r.backs == 1) snapshot = compact(root)
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    log("Zurück (${r.backs})  |  vorher: ${summary(root)}")
                    return
                }
                snapshot = compact(root)
                finish(false, "Menü mit „Suchen“ nicht gefunden")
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
                    val target = (clickable(hit) ?: hit).let { t -> val rc = Rect(); t.getBoundsInScreen(rc); if (tooBig(rc)) hit else t }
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
            (tiviRoot() ?: rootInActiveWindow)?.let { snapshot = compact(it) }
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

    private val searchWords = setOf("suchen", "suche", "search", "suchen…", "suche…", "suchen...")

    private fun isSearchWord(n: AccessibilityNodeInfo) =
        n.text?.toString()?.trim()?.lowercase() in searchWords ||
            n.contentDescription?.toString()?.trim()?.lowercase() in searchWords

    private fun sig(n: AccessibilityNodeInfo): String {
        val rc = Rect(); n.getBoundsInScreen(rc)
        return "${n.className}|${n.viewIdResourceName}|${n.text}|${n.contentDescription}|${rc.toShortString()}"
    }

    /** TiviMate search screen (leanback search bar with microphone) */
    private fun onSearchScreen(root: AccessibilityNodeInfo): Boolean = all(root).any { n ->
        n.viewIdResourceName?.contains("lb_search") == true ||
            n.text?.toString()?.contains("Zum Suchen sprechen") == true ||
            n.contentDescription?.toString()?.let { d -> d.contains("Sprachsuche") || d.contains("Zum Suchen sprechen") || d.contains("Voice", true) } == true
    }

    /** Search field, also when not visible yet */
    private fun anyEdit(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findAccessibilityNodeInfosByViewId("$PKG:id/lb_search_text_editor")?.firstOrNull()?.let { return it }
        return all(root).firstOrNull { it.isEditable || it.className?.contains("EditText") == true }
    }

    /** "Suchen" in the opened TiviMate side menu (only when "Filme"/"Einstellungen" are also shown as text) */
    private fun menuSearch(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val vis = all(root).filter { it.isVisibleToUser && !it.isEditable }
        val texts = vis.mapNotNull { it.text?.toString()?.trim()?.lowercase() }.toSet()
        val menuOpen = listOf("filme", "serien", "einstellungen", "movies", "settings").count { it in texts } >= 2
        if (!menuOpen) return null
        val n = vis.firstOrNull { it.text?.toString()?.trim()?.lowercase() in searchWords } ?: return null
        val t = clickable(n) ?: n
        val rc = Rect(); t.getBoundsInScreen(rc)
        return if (tooBig(rc)) n else t
    }

    /** A visible "Suchen" entry (menu item, button) that was not already clicked without effect */
    private fun findSearchEntry(root: AccessibilityNodeInfo, tried: Set<String>): AccessibilityNodeInfo? {
        for (n in all(root)) {
            if (n.isEditable || !n.isVisibleToUser || !isSearchWord(n)) continue
            val target = clickable(n) ?: n
            if (!target.isVisibleToUser || !target.isEnabled) continue
            val rc = Rect(); target.getBoundsInScreen(rc)
            if (rc.width() <= 1 || rc.height() <= 1) continue
            // never "click" the whole picture (that is the same as pressing OK in the live picture)
            if (tooBig(rc)) continue
            if (sig(target) in tried) continue
            return target
        }
        return null
    }

    private fun tooBig(rc: Rect): Boolean {
        val dm = resources.displayMetrics
        return rc.width().toLong() * rc.height() > dm.widthPixels.toLong() * dm.heightPixels / 4
    }

    /** One line: what is on the TiviMate screen right now (for the protocol) */
    private fun summary(root: AccessibilityNodeInfo): String {
        val texts = all(root).filter { it.isVisibleToUser }
            .mapNotNull { (it.text ?: it.contentDescription)?.toString()?.trim()?.takeIf { t -> t.isNotEmpty() && t.length < 40 } }
            .distinct().take(10)
        return texts.joinToString(" · ").ifEmpty { "(keine Texte)" }
    }

    /** Short screen structure for the protocol window: only visible texts and clickable elements */
    private fun compact(root: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        var lines = 0
        fun walk(n: AccessibilityNodeInfo, d: Int) {
            if (lines >= 70 || d > 30) return
            val t = (n.text ?: n.contentDescription)?.toString()?.trim()?.take(40) ?: ""
            if (n.isVisibleToUser && (t.isNotEmpty() || n.isClickable || n.isEditable)) {
                val rc = Rect(); n.getBoundsInScreen(rc)
                sb.append("· ".repeat(minOf(d, 8)))
                    .append(n.className?.toString()?.substringAfterLast('.')?.take(14) ?: "?")
                    .append(n.viewIdResourceName?.substringAfter(":id/")?.let { " #$it" } ?: "")
                    .append(if (t.isNotEmpty()) " \"$t\"" else "")
                    .append(if (n.isClickable) " [K]" else "")
                    .append(if (n.isFocused) " [F]" else "")
                    .append(if (n.isEditable) " [EDIT]" else "")
                    .append(" ${rc.left},${rc.top}").append('\n')
                lines++
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it, d + 1) }
        }
        walk(root, 0)
        return sb.toString()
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
        /** Compact TiviMate screen at the last stop/abort */
        @Volatile var snapshot: String = ""

        fun protocol(): String = synchronized(logBuf) { logBuf.toString() }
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

        /**
         * Switches the service on by itself (also after every update) – works once the app got
         * WRITE_SECURE_SETTINGS via: adb shell pm grant com.kerim.infoiptv android.permission.WRITE_SECURE_SETTINGS
         */
        fun canSelfEnable(ctx: Context) =
            ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == android.content.pm.PackageManager.PERMISSION_GRANTED

        fun selfEnable(ctx: Context): Boolean {
            if (isEnabled(ctx) || !canSelfEnable(ctx)) return isEnabled(ctx)
            return try {
                val me = ComponentName(ctx, TiviMateService::class.java).flattenToString()
                val cur = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                    ?.split(':')?.filter { it.isNotBlank() && it != "null" && ComponentName.unflattenFromString(it)?.packageName != ctx.packageName }
                    ?: emptyList()
                Settings.Secure.putString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (cur + me).joinToString(":"))
                Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                log("Bedienungshilfe selbst eingeschaltet")
                true
            } catch (e: Exception) { log("Selbst einschalten fehlgeschlagen: ${e.message}"); false }
        }

        fun launchTiviMate(ctx: Context): Boolean {
            val pm = ctx.packageManager
            val i = pm.getLeanbackLaunchIntentForPackage(PKG) ?: pm.getLaunchIntentForPackage(PKG) ?: return false
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return try { ctx.startActivity(i); true } catch (e: Exception) { false }
        }

        /** Opens TiviMate and lets the service search [item] */
        fun open(ctx: Context, item: Item): Boolean {
            synchronized(logBuf) { logBuf.setLength(0) }
            snapshot = ""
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

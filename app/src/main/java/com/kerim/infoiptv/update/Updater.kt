package com.kerim.infoiptv.update

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.kerim.infoiptv.BuildConfig
import com.kerim.infoiptv.data.Xtream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/** Updates from the GitHub repo kerimbaran91/InfoIpTv (releases tagged v<versionCode>) */
object Updater {
    private const val REPO = "kerimbaran91/InfoIpTv"

    class Release(val code: Int, val name: String, val assetUrl: String, val size: Long)

    /** null = no update (or no internet) */
    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("https://api.github.com/repos/$REPO/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "InfoIpTv").build()
            Xtream.http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@withContext null
                val o = JSONObject(r.body!!.string())
                val code = o.optString("tag_name").removePrefix("v").toIntOrNull() ?: return@withContext null
                if (code <= BuildConfig.VERSION_CODE) return@withContext null
                val assets = o.optJSONArray("assets") ?: return@withContext null
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk"))
                        return@withContext Release(code, o.optString("name"),
                            a.optString("browser_download_url"), a.optLong("size"))
                }
                null
            }
        } catch (e: Exception) { null }
    }

    /** Downloads the APK; [progress] gets 0..1000 */
    suspend fun download(ctx: Context, rel: Release, progress: (Int) -> Unit): File? = withContext(Dispatchers.IO) {
        try {
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val tmp = File(dir, "download.tmp")
            val req = Request.Builder().url(rel.assetUrl).header("User-Agent", "InfoIpTv").build()
            Xtream.http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@withContext null
                val body = r.body!!
                val total = body.contentLength().takeIf { it > 0 } ?: rel.size
                var done = 0L; var last = -1
                body.byteStream().use { inp ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val n = inp.read(buf); if (n < 0) break
                            out.write(buf, 0, n); done += n
                            if (total > 0) {
                                val p = (done * 1000 / total).toInt()
                                if (p != last) { last = p; withContext(Dispatchers.Main) { progress(p) } }
                            }
                        }
                    }
                }
                // connection dropped: never offer half a file for installing
                if (total > 0 && done != total) { tmp.delete(); return@withContext null }
            }
            val f = File(dir, "InfoIpTv_${rel.code}.apk")
            if (!tmp.renameTo(f)) return@withContext null
            f
        } catch (e: Exception) { null }
    }

    /** false = the user first has to allow installing apps (settings screen was opened) */
    fun install(act: Activity, f: File): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !act.packageManager.canRequestPackageInstalls()) {
            try {
                act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${act.packageName}")))
            } catch (e: Exception) {
                try { act.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) } catch (_: Exception) {}
            }
            return false
        }
        val uri = FileProvider.getUriForFile(act, "${act.packageName}.files", f)
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try { act.startActivity(i); true } catch (e: Exception) { false }
    }
}

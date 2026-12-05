package com.kerim.infoiptv.remote

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.kerim.infoiptv.InfoApp
import com.kerim.infoiptv.data.Account
import com.kerim.infoiptv.data.Store
import com.kerim.infoiptv.data.Xtream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/**
 * Playlist upload from the phone: the same encrypted upload page as TiviTV
 * (topic "tivitv_" + own device id), so nothing new has to be set up.
 */
object Remote {
    const val UPLOAD_PAGE = "https://claude.ai/artifact/B4PyCaHJmXsDhDZaHNkqWM"

    /** Set when a received playlist could not be used */
    @Volatile var lastError: String? = null

    private fun topic(st: Store) = "tivitv_" + st.deviceHex

    /** Returns the newest account found on ntfy, or null */
    suspend fun poll(): Account? = withContext(Dispatchers.IO) {
        val st = InfoApp.store
        val since = st.ntfySince ?: "12h"
        try {
            var found: Account? = null
            val req = Request.Builder().url("https://ntfy.sh/${topic(st)}/json?poll=1&since=$since").build()
            Xtream.http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@withContext null
                r.body!!.charStream().buffered().lineSequence().forEach { line ->
                    if (line.isBlank()) return@forEach
                    val o = JSONObject(line)
                    if (o.optString("event") != "message") return@forEach
                    st.ntfySince = o.optString("id")
                    val plain = Crypto.decrypt(o.optString("message"), st.deviceHex, st.deviceKey) ?: return@forEach
                    fromPayload(JSONObject(plain))?.let { found = it }
                }
            }
            found
        } catch (e: Exception) { null }
    }

    /** TMDB key received from the TMDB page (picked up by the TMDB screen) */
    @Volatile var receivedTmdb: String? = null

    fun fromPayload(o: JSONObject): Account? = when (o.optString("t")) {
        "tmdb" -> { receivedTmdb = o.optString("key").trim().takeIf { it.isNotEmpty() }; null }
        "m3u" -> Account.fromM3u(o.optString("url")).also {
            lastError = if (it == null) "Der gesendete Link ist kein Xtream-Link (…/get.php?username=…&password=…). Für die Neuheiten braucht Info IpTv diese Form." else null
        }
        "xtream" -> {
            val s = o.optString("server").trim(); val u = o.optString("user").trim()
            if (s.isEmpty() || u.isEmpty()) null else Account(s, u, o.optString("pass").trim())
        }
        else -> null
    }

    fun qr(text: String, size: Int = 512): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val px = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) px[y * size + x] = if (m[x, y]) Color.BLACK else Color.WHITE
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }
}

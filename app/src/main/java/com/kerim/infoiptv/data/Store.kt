package com.kerim.infoiptv.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import java.security.SecureRandom

/** Xtream access data. M3U links of the form …/get.php?username=…&password=… are converted. */
data class Account(val server: String, val user: String, val pass: String) {
    fun base(): String {
        var s = server.trim().trimEnd('/')
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://$s"
        return s
    }

    companion object {
        fun fromM3u(url: String): Account? = try {
            val u = Uri.parse(url.trim())
            val user = u.getQueryParameter("username")
            val pass = u.getQueryParameter("password")
            if (user.isNullOrBlank() || pass == null || u.host.isNullOrBlank()) null
            else {
                val port = if (u.port > 0) ":${u.port}" else ""
                Account("${u.scheme ?: "http"}://${u.host}$port", user, pass)
            }
        } catch (e: Exception) { null }
    }
}

class Store(ctx: Context) {
    private val p: SharedPreferences = ctx.getSharedPreferences("info", Context.MODE_PRIVATE)

    val deviceHex: String
        get() {
            var v = p.getString("dev_id", null)
            if (v == null) {
                val b = ByteArray(6); SecureRandom().nextBytes(b)
                v = b.joinToString("") { "%02x".format(it) }
                p.edit().putString("dev_id", v).apply()
            }
            return v
        }

    val deviceKey: String
        get() {
            var v = p.getString("dev_key", null)
            if (v == null) {
                v = "%06d".format(SecureRandom().nextInt(1_000_000))
                p.edit().putString("dev_key", v).apply()
            }
            return v
        }

    val deviceIdPretty: String get() = deviceHex.uppercase().chunked(2).joinToString(":")

    var account: Account?
        get() {
            val s = p.getString("srv", null) ?: return null
            return Account(s, p.getString("usr", "") ?: "", p.getString("pwd", "") ?: "")
        }
        set(a) {
            p.edit().apply {
                if (a == null) { remove("srv"); remove("usr"); remove("pwd") }
                else { putString("srv", a.server); putString("usr", a.user); putString("pwd", a.pass) }
            }.apply()
        }

    var ntfySince: String?
        get() = p.getString("ntfy_since", null)
        set(v) { p.edit().putString("ntfy_since", v).apply() }

    var lastUpdateCheck: Long
        get() = p.getLong("upd_check", 0)
        set(v) { p.edit().putLong("upd_check", v).apply() }

    var hideAdult: Boolean
        get() = p.getBoolean("hide_adult", true)
        set(v) { p.edit().putBoolean("hide_adult", v).apply() }

    /** Open the found title in TiviMate (true) or only select it (false) */
    var autoOpen: Boolean
        get() = p.getBoolean("auto_open", true)
        set(v) { p.edit().putBoolean("auto_open", v).apply() }

    /** Turkish categories chosen by the user (null = not chosen yet → automatic) */
    fun trCats(series: Boolean): Set<String>? =
        if (!p.getBoolean("trcats_set_$series", false)) null else p.getStringSet("trcats_$series", emptySet())!!.toSet()

    fun setTrCats(series: Boolean, ids: Set<String>?) {
        p.edit().apply {
            if (ids == null) { remove("trcats_$series"); putBoolean("trcats_set_$series", false) }
            else { putStringSet("trcats_$series", HashSet(ids)); putBoolean("trcats_set_$series", true) }
        }.apply()
    }

    /** TMDB API key (v3) or read access token (v4); "" = not set */
    var tmdbKey: String
        get() = p.getString("tmdb", "") ?: ""
        set(v) { p.edit().putString("tmdb", v).apply() }

    var expDate: Long
        get() = p.getLong("exp", 0)
        set(v) { p.edit().putLong("exp", v).apply() }

    companion object {
        const val UA = "VLC/3.0.20 LibVLC/3.0.20"
    }
}

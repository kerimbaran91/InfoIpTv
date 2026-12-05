package com.kerim.infoiptv.access

import android.content.Context
import dadb.AdbKeyPair
import dadb.Dadb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Does on the stick itself what used to be typed in Termux:
 * connects to the stick's own ADB (network debugging, port 5555) and lifts the
 * "restricted setting" lock + grants WRITE_SECURE_SETTINGS.
 * The very first time the TV asks "USB-Debugging zulassen?" → "Immer zulassen".
 */
object AdbFix {
    sealed class Result {
        object Ok : Result()
        class Failed(val why: String) : Result()
    }

    private fun keys(ctx: Context): AdbKeyPair {
        val dir = File(ctx.filesDir, "adb").apply { mkdirs() }
        val priv = File(dir, "adbkey"); val pub = File(dir, "adbkey.pub")
        if (!priv.exists() || !pub.exists()) AdbKeyPair.generate(priv, pub)
        return AdbKeyPair.read(priv, pub)
    }

    suspend fun run(ctx: Context): Result = withContext(Dispatchers.IO) {
        val pkg = ctx.packageName
        val r = withTimeoutOrNull(70_000) {
            try {
                val kp = keys(ctx)
                var lastError = "keine Verbindung"
                for (host in listOf("127.0.0.1", "localhost")) {
                    try {
                        Dadb.create(host, 5555, kp, 3000, 65_000).use { d ->
                            val out = d.shell(
                                "appops set $pkg ACCESS_RESTRICTED_SETTINGS allow; " +
                                "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS; echo fertig"
                            ).allOutput
                            TiviMateService.log("ADB-Selbstreparatur: ${out.trim().takeLast(120)}")
                            return@withTimeoutOrNull Result.Ok
                        }
                    } catch (e: Exception) {
                        lastError = e.message ?: e.javaClass.simpleName
                    }
                }
                Result.Failed(lastError)
            } catch (e: Throwable) {
                Result.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
        (r ?: Result.Failed("Zeit abgelaufen – am Fernseher nicht bestätigt")).also {
            if (it is Result.Failed) TiviMateService.log("ADB-Selbstreparatur fehlgeschlagen: ${it.why}")
        }
    }
}

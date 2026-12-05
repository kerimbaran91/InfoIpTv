package com.kerim.infoiptv.remote

import android.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Same scheme as the upload web page: PBKDF2-SHA256(key, "tivitv:"+deviceHex, 10000) + AES-GCM */
object Crypto {
    private fun pbkdf2(password: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))
        mac.update(salt)
        mac.update(byteArrayOf(0, 0, 0, 1))
        var u = mac.doFinal()
        val t = u.copyOf()
        for (i in 1 until iterations) {
            u = mac.doFinal(u)
            for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
        }
        return t
    }

    fun decrypt(message: String, deviceHex: String, key: String): String? = try {
        val raw = Base64.decode(message.trim(), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val k = pbkdf2(key.toByteArray(), "tivitv:$deviceHex".toByteArray(), 10000)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), GCMParameterSpec(128, raw, 0, 12))
        String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
    } catch (e: Exception) { null }
}

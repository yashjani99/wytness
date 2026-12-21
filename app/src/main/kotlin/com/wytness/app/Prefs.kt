package com.wytness.app

import android.content.Context
import com.wytness.seal.CanonicalJson
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class Contact(val name: String, val phone: String)

/** Everything the user has chosen. Stays on this phone. */
class Prefs(c: Context) {
    private val p = c.applicationContext.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    var setupDone get() = p.getBoolean("setup", false); set(v) = p.edit().putBoolean("setup", v).apply()
    var country get() = p.getString("country", "CA")!!; set(v) = p.edit().putString("country", v).apply()
    var driveOn get() = p.getBoolean("drive", false); set(v) = p.edit().putBoolean("drive", v).apply()
    var mobileData get() = p.getBoolean("mobile", true); set(v) = p.edit().putBoolean("mobile", v).apply()
    var volumeAgreed get() = p.getBoolean("volume", false); set(v) = p.edit().putBoolean("volume", v).apply()

    @Suppress("UNCHECKED_CAST")
    var contacts: List<Contact>
        get() = runCatching { (CanonicalJson.parse(p.getString("contacts", "[]")!!) as List<Map<String, String>>).map { Contact(it.getValue("n"), it.getValue("p")) } }.getOrDefault(emptyList())
        set(v) = p.edit().putString("contacts", CanonicalJson.write(v.map { mapOf("n" to it.name, "p" to it.phone) })).apply()

    fun clear() = p.edit().clear().commit()
    val hasPin get() = p.contains("pin")
    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }; val b = Base64.getEncoder()
        p.edit().putString("salt", b.encodeToString(salt)).putString("pin", b.encodeToString(derive(pin, salt))).putInt("wrong", 0).apply()
    }
    /** Null when right; otherwise what to tell the user. Slows down after repeated wrong tries. */
    fun checkPin(pin: String): String? {
        val wait = p.getLong("until", 0) - System.currentTimeMillis()
        if (wait in 1..3_600_000) return "Too many tries. Wait ${wait / 1000 + 1} seconds."
        val d = Base64.getDecoder()
        if (MessageDigest.isEqual(derive(pin, d.decode(p.getString("salt", ""))), d.decode(p.getString("pin", "")))) { p.edit().putInt("wrong", 0).apply(); return null }
        val n = p.getInt("wrong", 0) + 1
        p.edit().putInt("wrong", n).putLong("until", if (n >= 5) System.currentTimeMillis() + minOf(3_600_000L, 30_000L shl minOf(n - 5, 7)) else 0).commit()
        return "That PIN isn’t right."
    }
    private fun derive(pin: String, salt: ByteArray) = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)).encoded
}

package com.wytness.app.capture

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.wytness.seal.HardwareSigner
import com.wytness.seal.MlDsa
import com.wytness.seal.attestationChallenge
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One fresh key pair per recording, made ahead of time and destroyed when the recording ends. */
object KeyVault {
    private const val WRAP = "wytness-wrap"
    private const val PREFIX = "wytness-rec-"
    private val store: KeyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    class Keys(private val alias: String, val hardware: HardwareSigner, val pqPublic: ByteArray, private val pqPrivate: ByteArray) {
        fun pqSign(d: ByteArray) = MlDsa.sign(pqPrivate, d)
        /** After this nobody, including the phone's owner, can seal anything under this recording's key. */
        fun destroy() { pqPrivate.fill(0); runCatching { store.deleteEntry(alias) }; released(alias) }
    }

    private var inUse: String? = null
    private fun file(c: Context) = File(c.filesDir, "next-key")

    @Synchronized fun prepare(c: Context) {
        if (file(c).exists()) return
        val t = System.nanoTime()
        runCatching { create(c) }.onSuccess { Log.i("Wytness", "key ready in ${(System.nanoTime() - t) / 1_000_000} ms") }.onFailure { Log.w("Wytness", "key preparation failed", it) }
    }

    private fun create(c: Context) {
        val pq = MlDsa.generate(); val alias = PREFIX + UUID.randomUUID()
        makeHardwareKey(alias, attestationChallenge(pq.publicKey))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapKey()) }
        val sealed = cipher.doFinal(pq.privateKey); pq.privateKey.fill(0)
        val b = Base64.getEncoder(); val tmp = File(c.filesDir, "next-key.tmp")
        tmp.writeText(listOf(alias, b.encodeToString(pq.publicKey), b.encodeToString(cipher.iv), b.encodeToString(sealed)).joinToString("\n"))
        check(tmp.renameTo(file(c)))
    }

    /** Takes the prepared key, or makes one now. Each key is handed out once only. */
    @Synchronized fun take(c: Context): Keys {
        repeat(2) {
            prepare(c)
            val lines = runCatching { file(c).readLines() }.getOrDefault(emptyList()); file(c).delete()
            runCatching {
                val d = Base64.getDecoder(); val alias = lines[0]
                val key = store.getKey(alias, null) as PrivateKey
                val certs = store.getCertificateChain(alias)
                val pq = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, d.decode(lines[2]))); doFinal(d.decode(lines[3])) }
                val hw = object : HardwareSigner {
                    override val publicKeySpki = certs[0].publicKey.encoded
                    override val attestationChain = certs.map { x -> x.encoded }
                    override fun sign(data: ByteArray) = Signature.getInstance("SHA256withECDSA").run { initSign(key); update(data); sign() }
                }
                inUse = alias
                return Keys(alias, hw, d.decode(lines[1]), pq)
            }.onFailure { Log.w("Wytness", "prepared key unusable", it) }
        }
        error("The phone could not make a signing key.")
    }

    /** Removes keys left by a recording that was cut short, so it can never be extended. */
    @Synchronized fun destroyLeftovers(c: Context) {
        val keep = runCatching { file(c).readLines()[0] }.getOrNull()
        for (a in store.aliases().toList()) if (a.startsWith(PREFIX) && a != keep && a != inUse) runCatching { store.deleteEntry(a) }
    }

    @Synchronized private fun released(alias: String) { if (inUse == alias) inUse = null }

    private fun makeHardwareKey(alias: String, challenge: ByteArray) {
        fun make(strongBox: Boolean, attest: Boolean) {
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN).setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256)
            if (attest) spec.setAttestationChallenge(challenge)
            if (strongBox && Build.VERSION.SDK_INT >= 28) spec.setIsStrongBoxBacked(true)
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run { initialize(spec.build()); generateKeyPair() }
        }
        val tries = buildList { if (Build.VERSION.SDK_INT >= 28) add(true to true); add(false to true); add(false to false) }
        for ((i, t) in tries.withIndex()) try { make(t.first, t.second); return } catch (e: Exception) { Log.w("Wytness", "key attempt $t failed", e); if (i == tries.lastIndex) throw e }
    }

    private fun wrapKey(): SecretKey = store.getKey(WRAP, null) as SecretKey? ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(WRAP, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()); generateKey()
    }
}

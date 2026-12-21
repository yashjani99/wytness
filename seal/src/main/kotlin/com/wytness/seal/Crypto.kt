package com.wytness.seal

import org.bouncycastle.crypto.params.ParametersWithRandom
import org.bouncycastle.crypto.signers.MLDSASigner
import org.bouncycastle.crypto.generators.MLDSAKeyPairGenerator
import org.bouncycastle.crypto.params.MLDSAKeyGenerationParameters
import org.bouncycastle.crypto.params.MLDSAParameters
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters
import java.io.File
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

object Hash {
    fun sha256(b: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(b)
    fun sha256(f: File): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s -> val buf = ByteArray(1 shl 16); while (true) { val n = s.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest()
    }
}

/** Signs with a key that never leaves the phone's secure chip. */
interface HardwareSigner {
    val publicKeySpki: ByteArray
    /** DER certificates, leaf first; proves where the key lives. */
    val attestationChain: List<ByteArray>
    fun sign(data: ByteArray): ByteArray
}

object Ecdsa {
    fun verify(spki: ByteArray, data: ByteArray, sig: ByteArray): Boolean = runCatching {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(spki))
        Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(data); verify(sig) }
    }.getOrDefault(false)
}

/** ML-DSA-65 (FIPS 204), the post-quantum signature. */
object MlDsa {
    class Keys(val privateKey: ByteArray, val publicKey: ByteArray)
    private val P = MLDSAParameters.ml_dsa_65

    fun generate(): Keys {
        val g = MLDSAKeyPairGenerator().apply { init(MLDSAKeyGenerationParameters(SecureRandom(), P)) }.generateKeyPair()
        return Keys((g.private as MLDSAPrivateKeyParameters).encoded, (g.public as MLDSAPublicKeyParameters).encoded)
    }
    fun sign(privateKey: ByteArray, data: ByteArray): ByteArray = MLDSASigner().run {
        init(true, ParametersWithRandom(MLDSAPrivateKeyParameters(P, privateKey), SecureRandom()))
        update(data, 0, data.size); generateSignature()
    }
    fun verify(publicKey: ByteArray, data: ByteArray, sig: ByteArray): Boolean = runCatching {
        MLDSASigner().run { init(false, MLDSAPublicKeyParameters(P, publicKey)); update(data, 0, data.size); verifySignature(sig) }
    }.getOrDefault(false)
}

/** Ties the post-quantum key to the hardware key: this goes in the hardware key's attestation. */
fun attestationChallenge(pqPublicKey: ByteArray): ByteArray = Hash.sha256("wytness-key-v1".toByteArray() + pqPublicKey)

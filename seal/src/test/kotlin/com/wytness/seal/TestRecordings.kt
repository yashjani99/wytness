package com.wytness.seal

import java.io.File
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

object TestRecordings {
    fun sealer(dir: File): RecordingSealer {
        dir.mkdirs()
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val pq = MlDsa.generate()
        val hw = object : HardwareSigner {
            override val publicKeySpki = kp.public.encoded
            override val attestationChain = listOf<ByteArray>()
            override fun sign(data: ByteArray) = Signature.getInstance("SHA256withECDSA").run { initSign(kp.private); update(data); sign() }
        }
        return RecordingSealer(dir, "0f8fad5b-d9cb-469f-a165-70867728950e", hw, pq.publicKey) { MlDsa.sign(pq.privateKey, it) }
    }
    fun make(dir: File, chunks: Int, end: Boolean): File {
        val s = sealer(dir)
        s.start("2026-12-21T18:09:00.000Z", "quick", "Test \"Phone\" é", "1.0.0")
        repeat(chunks) { i ->
            val v = File(dir, RecordNames.video(i)).apply { writeBytes(ByteArray(5000 + i) { (it * 31 + i).toByte() }) }
            val sen = File(dir, RecordNames.sensors(i)).apply { writeText("{\"t\":$i}\n") }
            s.chunk(i, v, sen, "2026-12-21T18:09:0$i.000Z", 1000L, GpsFix("43.450000", "-80.490000", 6), true, emptyList())
        }
        if (end) s.end("2026-12-21T18:09:09.000Z", "user")
        return dir
    }
}

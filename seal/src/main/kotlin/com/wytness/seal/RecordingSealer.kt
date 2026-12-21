package com.wytness.seal

import java.io.File
import java.io.FileOutputStream
import java.util.Base64

object RecordNames {
    const val START = "start.json"
    const val END = "end.json"
    private fun base(i: Int) = "chunk-%05d".format(java.util.Locale.ROOT, i)
    fun video(i: Int) = base(i) + ".mp4"
    fun sensors(i: Int) = base(i) + ".sensors.jsonl"
    fun manifest(i: Int) = base(i) + ".json"
}

data class GpsFix(val lat: String, val lon: String, val accuracyM: Int, val simulated: Boolean = false)
data class Mark(val atMs: Long, val kind: String)

internal const val FORMAT = 1
internal val SIGN_PREFIX = "wytness-manifest-v1\n".toByteArray()
internal fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)

/** Seals one recording, in order: start, chunks 0..n, end. Not thread safe; use from one thread. */
class RecordingSealer(
    private val dir: File,
    private val recordingId: String,
    private val hardware: HardwareSigner,
    private val pqPublicKey: ByteArray,
    private val pqSign: (ByteArray) -> ByteArray,
) {
    private var prev: String? = null
    private var next = 0
    private var ended = false

    fun start(startedAt: String, mode: String, device: String, appVersion: String): File {
        check(prev == null) { "already started" }
        return seal(RecordNames.START, mapOf(
            "type" to "start", "started_at" to startedAt, "mode" to mode, "device" to device, "app_version" to appVersion,
            "keys" to mapOf(
                "ecdsa_p256_spki" to b64(hardware.publicKeySpki),
                "ml_dsa_65" to b64(pqPublicKey),
                "attestation" to hardware.attestationChain.map(::b64),
            ),
        ))
    }

    fun chunk(index: Int, video: File, sensors: File?, startedAt: String, durationMs: Long, gps: GpsFix?, audio: Boolean, marks: List<Mark>): File {
        check(prev != null && !ended && index == next) { "chunk out of order" }
        val f = seal(RecordNames.manifest(index), buildMap {
            put("type", "chunk"); put("chunk", index); put("started_at", startedAt); put("duration_ms", durationMs)
            put("sha256", Hash.sha256(video).hex()); put("bytes", video.length()); put("audio", audio)
            if (sensors != null) put("sensors_sha256", Hash.sha256(sensors).hex())
            if (gps != null) put("gps", mapOf("lat" to gps.lat, "lon" to gps.lon, "accuracy_m" to gps.accuracyM) + if (gps.simulated) mapOf("simulated" to true) else emptyMap())
            if (marks.isNotEmpty()) put("marks", marks.map { mapOf("at_ms" to it.atMs, "kind" to it.kind) })
        })
        next++
        return f
    }

    fun end(endedAt: String, reason: String): File {
        check(!ended) { "already ended" }
        if (prev == null) prev = ZERO
        ended = true
        return seal(RecordNames.END, mapOf("type" to "end", "ended_at" to endedAt, "chunks" to next, "reason" to reason))
    }

    private fun seal(name: String, fields: Map<String, Any?>): File {
        val body = fields + mapOf("v" to FORMAT, "recording_id" to recordingId, "prev" to (prev ?: ZERO))
        val bytes = CanonicalJson.write(body).toByteArray()
        val input = SIGN_PREFIX + bytes
        val full = body + ("signatures" to mapOf("ecdsa_p256" to b64(hardware.sign(input)), "ml_dsa_65" to b64(pqSign(input))))
        val out = File(dir, name)
        val tmp = File(dir, "$name.tmp")
        FileOutputStream(tmp).use { it.write(CanonicalJson.write(full).toByteArray()); it.fd.sync() }
        check(tmp.renameTo(out)) { "could not save $name" }
        prev = Hash.sha256(bytes).hex()
        return out
    }

    companion object { val ZERO = "0".repeat(64) }
}

/** The bytes that were signed, and whose hash the next record (and the public timestamp) commits to. */
@Suppress("UNCHECKED_CAST")
fun signedBytes(manifest: File): ByteArray =
    CanonicalJson.write((CanonicalJson.parse(manifest.readText()) as Map<String, Any?>) - "signatures").toByteArray()

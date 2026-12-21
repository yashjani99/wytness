package com.wytness.seal

import java.io.File
import java.util.Base64

/** INTACT covers the files only. Whether the key came from a real phone is a separate check. */
enum class Verdict { INTACT, UNFINISHED, MISSING, TAMPERED, INVALID }

data class VerifyResult(val verdict: Verdict, val chunks: Int, val badChunks: Set<Int>, val missingChunks: Set<Int>, val problems: List<String>)

/** Mirrors checker/src/verify.js. Change both together; shared test files keep them honest. */
object Verifier {
    private val NAME = Regex("chunk-(\\d{5})\\.json")

    @Suppress("UNCHECKED_CAST")
    private class Rec(val m: Map<String, Any?>) {
        val signed = CanonicalJson.write(m - "signatures").toByteArray()
        val hash = Hash.sha256(signed).hex()
        fun str(k: String) = m[k] as? String
        fun int(k: String) = (m[k] as? Long)?.toInt()
        fun signedBy(ec: ByteArray, pq: ByteArray): Boolean = runCatching {
            val s = m["signatures"] as Map<String, String>
            val d = SIGN_PREFIX + signed
            Ecdsa.verify(ec, d, unb64(s.getValue("ecdsa_p256"))) && MlDsa.verify(pq, d, unb64(s.getValue("ml_dsa_65")))
        }.getOrDefault(false)
    }
    private fun unb64(s: String) = Base64.getDecoder().decode(s)
    @Suppress("UNCHECKED_CAST")
    private fun read(f: File): Rec? = runCatching { Rec(CanonicalJson.parse(f.readText()) as Map<String, Any?>) }.getOrNull()

    @Suppress("UNCHECKED_CAST")
    fun verify(dir: File): VerifyResult {
        val problems = mutableListOf<String>()
        val bad = sortedSetOf<Int>()
        val missing = sortedSetOf<Int>()
        fun invalid(why: String) = VerifyResult(Verdict.INVALID, 0, emptySet(), emptySet(), listOf(why))

        val start = read(File(dir, RecordNames.START)) ?: return invalid("No readable start record.")
        val keys = start.m["keys"] as? Map<String, Any?> ?: return invalid("The start record has no keys.")
        val (ec, pq) = runCatching { unb64(keys["ecdsa_p256_spki"] as String) to unb64(keys["ml_dsa_65"] as String) }
            .getOrElse { return invalid("The start record's keys are unreadable.") }
        val id = start.str("recording_id")
        var tampered = false
        fun check(r: Rec, type: String, what: String): Boolean {
            val why = when {
                r.int("v") != FORMAT -> "$what uses an unknown format."
                !r.signedBy(ec, pq) -> "$what was changed: its signature does not match."
                r.str("type") != type -> "$what is the wrong kind of record."
                r.str("recording_id") != id -> "$what belongs to another recording."
                else -> null
            } ?: return true
            problems += why; tampered = true; return false
        }
        check(start, "start", "The start record")
        if (start.str("prev") != RecordingSealer.ZERO) { problems += "The start record is linked wrongly."; tampered = true }

        val endFile = File(dir, RecordNames.END)
        val end = if (endFile.exists()) read(endFile) else null
        if (endFile.exists() && end == null) { problems += "The end record is unreadable."; tampered = true }
        val endOk = end != null && check(end, "end", "The end record")

        val found = dir.list().orEmpty().mapNotNull { NAME.matchEntire(it)?.groupValues?.get(1)?.toInt() }.toSet()
        val count = if (endOk) end.int("chunks") ?: 0 else (found.maxOrNull() ?: -1) + 1
        if (count > 100_000) return invalid("Unreasonable piece count.")

        var prev: String? = start.hash
        for (i in 0 until count) {
            val f = File(dir, RecordNames.manifest(i))
            if (!f.exists()) { missing += i; prev = null; continue }
            val r = read(f)
            if (r == null) { problems += "Piece ${i + 1}'s record is unreadable."; bad += i; prev = null; continue }
            if (!check(r, "chunk", "Piece ${i + 1}'s record")) bad += i
            if (r.int("chunk") != i) { problems += "Piece ${i + 1} is out of order."; bad += i }
            if (prev != null && r.str("prev") != prev) { problems += "Piece ${i + 1} does not follow the one before it."; bad += i }
            val video = File(dir, RecordNames.video(i))
            if (!video.exists()) missing += i
            else if (Hash.sha256(video).hex() != r.str("sha256")) { problems += "Piece ${i + 1}'s video was changed."; bad += i }
            val want = r.str("sensors_sha256")
            if (want != null) {
                val s = File(dir, RecordNames.sensors(i))
                if (!s.exists()) { problems += "Piece ${i + 1}'s sensor log is missing."; missing += i }
                else if (Hash.sha256(s).hex() != want) { problems += "Piece ${i + 1}'s sensor log was changed."; bad += i }
            }
            prev = r.hash
        }
        for (i in found.filter { it >= count }) { problems += "Piece ${i + 1} was added after the end."; bad += i }
        if (endOk && prev != null && end.str("prev") != prev) { problems += "The end record does not follow the last piece."; tampered = true }

        val verdict = when {
            tampered || bad.isNotEmpty() -> Verdict.TAMPERED
            missing.isNotEmpty() -> Verdict.MISSING
            !endOk -> Verdict.UNFINISHED
            else -> Verdict.INTACT
        }
        return VerifyResult(verdict, count, bad, missing, problems)
    }
}

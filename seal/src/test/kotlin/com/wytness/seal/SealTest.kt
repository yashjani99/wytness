package com.wytness.seal

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SealTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun rec(chunks: Int = 3, end: Boolean = true, name: String = "r") =
        TestRecordings.make(File(tmp.root, name), chunks, end)

    private fun edit(f: File, from: String, to: String) {
        val t = f.readText(); assertTrue(from in t); f.writeText(t.replace(from, to))
    }

    @Test fun `good recording is intact`() {
        val r = Verifier.verify(rec())
        assertEquals(r.problems.toString(), Verdict.INTACT, r.verdict); assertEquals(3, r.chunks)
    }
    @Test fun `changed video names the piece`() {
        val d = rec(); File(d, "chunk-00001.mp4").appendBytes(byteArrayOf(1))
        val r = Verifier.verify(d); assertEquals(Verdict.TAMPERED, r.verdict); assertEquals(setOf(1), r.badChunks)
    }
    @Test fun `changed sensor log is tampering`() {
        val d = rec(); File(d, "chunk-00002.sensors.jsonl").appendText("x")
        assertEquals(setOf(2), Verifier.verify(d).badChunks)
    }
    @Test fun `changing the time in a manifest is tampering`() {
        val d = rec(); edit(File(d, "chunk-00001.json"), "2026-12-21", "2025-12-21")
        val r = Verifier.verify(d); assertEquals(Verdict.TAMPERED, r.verdict); assertTrue(1 in r.badChunks)
    }
    @Test fun `changing the mode in start is tampering`() {
        val d = rec(); edit(File(d, "start.json"), "\"quick\"", "\"safety\"")
        assertEquals(Verdict.TAMPERED, Verifier.verify(d).verdict)
    }
    @Test fun `missing middle piece`() {
        val d = rec(); File(d, "chunk-00001.mp4").delete(); File(d, "chunk-00001.json").delete()
        val r = Verifier.verify(d); assertEquals(Verdict.MISSING, r.verdict); assertEquals(setOf(1), r.missingChunks)
    }
    @Test fun `missing video only`() {
        val d = rec(); File(d, "chunk-00001.mp4").delete()
        assertEquals(setOf(1), Verifier.verify(d).missingChunks)
    }
    @Test fun `tail cut off but end present`() {
        val d = rec(); File(d, "chunk-00002.mp4").delete(); File(d, "chunk-00002.json").delete()
        assertEquals(setOf(2), Verifier.verify(d).missingChunks)
    }
    @Test fun `no end record`() = assertEquals(Verdict.UNFINISHED, Verifier.verify(rec(end = false)).verdict)
    @Test fun `swapped pieces`() {
        val d = rec(); val a = File(d, "chunk-00000.json"); val b = File(d, "chunk-00001.json")
        val t = a.readText(); a.writeText(b.readText()); b.writeText(t)
        assertEquals(Verdict.TAMPERED, Verifier.verify(d).verdict)
    }
    @Test fun `piece from another recording`() {
        val d = rec(); val o = rec(name = "o")
        for (n in listOf("chunk-00001.mp4", "chunk-00001.json", "chunk-00001.sensors.jsonl")) File(o, n).copyTo(File(d, n), true)
        assertEquals(Verdict.TAMPERED, Verifier.verify(d).verdict)
    }
    @Test fun `removing one signature is tampering`() {
        val d = rec(); val f = File(d, "chunk-00000.json")
        @Suppress("UNCHECKED_CAST") val m = (CanonicalJson.parse(f.readText()) as Map<String, Any?>).toMutableMap()
        @Suppress("UNCHECKED_CAST") val s = m["signatures"] as Map<String, Any?>
        m["signatures"] = s - "ml_dsa_65"; f.writeText(CanonicalJson.write(m))
        assertEquals(Verdict.TAMPERED, Verifier.verify(d).verdict)
    }
    @Test fun `no start record or junk is invalid`() {
        val d = rec(); File(d, "start.json").delete()
        assertEquals(Verdict.INVALID, Verifier.verify(d).verdict)
        File(d, "start.json").writeText("nonsense"); assertEquals(Verdict.INVALID, Verifier.verify(d).verdict)
    }
    @Test fun `extra piece after the end is tampering`() {
        val d = rec(); File(d, "chunk-00002.json").copyTo(File(d, "chunk-00003.json")); File(d, "chunk-00002.mp4").copyTo(File(d, "chunk-00003.mp4"))
        assertEquals(Verdict.TAMPERED, Verifier.verify(d).verdict)
    }
    @Test fun `sealer refuses use after end`() {
        val s = TestRecordings.sealer(File(tmp.root, "z")); s.end("t", "user")
        assertThrows(IllegalStateException::class.java) { s.end("t", "user") }
    }
}

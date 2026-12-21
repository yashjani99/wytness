package com.wytness.app.capture

import org.junit.Assert.*
import org.junit.Test

class ChunkCutterTest {
    private val out = mutableListOf<Piece>()
    private fun s(ms: Long, key: Boolean = false) = Sample(ms * 1000, key, ByteArray(1))
    private fun ms(l: List<Sample>) = l.map { it.ptsUs / 1000 }

    @Test fun `nothing lost, repeated or misplaced`() {
        val c = ChunkCutter(1_000_000, 4_000_000, true) { out += it }
        val v = (0L until 20_000 step 33).map { s(it, it % 990 == 0L) }; val a = (5L until 20_000 step 21).map { s(it) }
        // audio arrives in bursts, up to 200 ms behind
        var ai = 0; for (x in v) { c.video(x); while (ai < a.size && a[ai].ptsUs < x.ptsUs - 200_000) c.audio(a[ai++]) }
        while (ai < a.size) c.audio(a[ai++]); c.finish()
        assertEquals(ms(v), out.flatMap { ms(it.video) }); assertEquals(ms(a), out.flatMap { ms(it.audio) })
        assertTrue(out.all { it.video.first().key }); assertTrue(out.size in 5..6)
        for ((p, q) in out.zipWithNext()) { assertTrue(p.audio.last().ptsUs < q.video.first().ptsUs); assertTrue(q.audio.first().ptsUs >= q.video.first().ptsUs) }
        assertEquals(990_000 * 2, out[1].video.first().ptsUs)
    }
    @Test fun `video only`() { val c = ChunkCutter(1000_000, 1000_000, false) { out += it }; for (t in 0L..3000 step 500) c.video(s(t, true)); c.finish(); assertEquals(listOf(2, 2, 2, 1), out.map { it.video.size }) }
    @Test fun `silent microphone does not hold up sealing`() { val c = ChunkCutter(1000_000, 1000_000, true) { out += it }; for (t in 0L..5000 step 500) c.video(s(t, true)); assertTrue(out.size >= 3) }
    @Test fun `failed microphone releases at once`() { val c = ChunkCutter(60_000, 4000_000, true) { out += it }; c.video(s(0, true)); c.video(s(33)); c.video(s(99, true)); assertTrue(out.isEmpty()); c.noAudio(); assertEquals(2, out.single().video.size) }
    @Test fun `waits for a keyframe`() { val c = ChunkCutter(1000_000, 1000_000, false) { out += it }; c.video(s(0, true)); c.video(s(1500)); c.video(s(2000)); assertTrue(out.isEmpty()); c.video(s(2500, true)); assertEquals(3, out.single().video.size) }
    @Test fun `empty recording`() { ChunkCutter(1, 1, true) { out += it }.finish(); assertTrue(out.isEmpty()) }
}

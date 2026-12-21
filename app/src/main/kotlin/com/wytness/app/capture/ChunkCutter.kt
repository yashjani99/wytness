package com.wytness.app.capture

class Sample(val ptsUs: Long, val key: Boolean, val data: ByteArray)
class Piece(val video: List<Sample>, val audio: List<Sample>, val endUs: Long) {
    val startUs = minOf(video.first().ptsUs, audio.firstOrNull()?.ptsUs ?: Long.MAX_VALUE)
}

/**
 * Splits one continuous stream into pieces without losing a sample. Pieces start at keyframes, so
 * each plays alone. A piece is released once audio has caught up to its end.
 */
class ChunkCutter(private val firstUs: Long, private val everyUs: Long, private var hasAudio: Boolean, private val emit: (Piece) -> Unit) {
    private var video = mutableListOf<Sample>()
    private val audio = ArrayDeque<Sample>()
    private val waiting = ArrayDeque<Pair<List<Sample>, Long>>()
    private var cuts = 0

    fun video(s: Sample) {
        if (video.isEmpty() && !s.key) return // cannot be decoded without a keyframe first
        if (s.key && video.isNotEmpty() && s.ptsUs - video.first().ptsUs >= if (cuts == 0) firstUs else everyUs) {
            waiting.addLast(video to s.ptsUs); video = mutableListOf(); cuts++
        }
        video += s
        release(s.ptsUs - MAX_AUDIO_LAG_US)
    }

    fun audio(s: Sample) { audio.addLast(s); release(Long.MIN_VALUE) }

    /** The microphone could not start: stop waiting for it. */
    fun noAudio() { hasAudio = false; release(Long.MIN_VALUE) }

    private fun release(giveUpBefore: Long) {
        while (waiting.isNotEmpty()) {
            val (v, end) = waiting.first()
            if (hasAudio && (audio.lastOrNull()?.ptsUs ?: Long.MIN_VALUE) < end && end > giveUpBefore) return
            waiting.removeFirst(); emit(Piece(v, takeAudio(end), end))
        }
    }

    private fun takeAudio(end: Long): List<Sample> = buildList { while (audio.isNotEmpty() && audio.first().ptsUs < end) add(audio.removeFirst()) }

    fun finish() {
        release(Long.MAX_VALUE)
        if (video.isNotEmpty()) { val end = video.last().ptsUs + 33_000; emit(Piece(video, takeAudio(Long.MAX_VALUE), end)); video = mutableListOf() }
    }

    private companion object { const val MAX_AUDIO_LAG_US = 1_500_000L }
}

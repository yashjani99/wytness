package com.wytness.app.capture

import android.annotation.SuppressLint
import android.media.*
import android.os.Bundle
import android.view.Surface
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlin.concurrent.thread

private fun drain(codec: MediaCodec, onSample: (Sample) -> Unit, onFormat: (MediaFormat) -> Unit) {
    val info = MediaCodec.BufferInfo()
    while (true) {
        val i = codec.dequeueOutputBuffer(info, 100_000)
        if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) onFormat(codec.outputFormat)
        if (i < 0) continue
        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
            val b = codec.getOutputBuffer(i)!!; b.position(info.offset); b.limit(info.offset + info.size)
            onSample(Sample(info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0, ByteArray(info.size).also(b::get)))
        }
        codec.releaseOutputBuffer(i, false)
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
    }
}

/** H.264 from a surface. Calls back on its own thread. */
class VideoEncoder(width: Int, height: Int, onSample: (Sample) -> Unit, onFormat: (MediaFormat) -> Unit, onError: (Throwable) -> Unit) {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    val surface: Surface
    private val worker: Thread
    @Volatile private var finishing = false

    init {
        codec.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1); setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = codec.createInputSurface()
        codec.start()
        worker = thread(name = "video-out") { runCatching { drain(codec, onSample, onFormat) }.onFailure { if (!finishing) onError(it) } }
    }
    /** Asks for a frame that a new piece can start on. */
    fun keyframeNow() { runCatching { codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) } }
    /** Returns after the last frame has been handed over. */
    fun finish() { runCatching { codec.signalEndOfInputStream() }; worker.join(3000); finishing = true; runCatching { codec.stop() }; codec.release(); surface.release() }
}

/** Microphone to AAC, timed by the same clock as the video. */
@SuppressLint("MissingPermission")
class AudioEncoder(onSample: (Sample) -> Unit, onFormat: (MediaFormat) -> Unit, onError: (Throwable) -> Unit) {
    @Volatile private var running = true
    private val mic = AudioRecord(MediaRecorder.AudioSource.CAMCORDER, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        maxOf(RATE, AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)))
    private val codec: MediaCodec
    private val reader: Thread; private val writer: Thread

    init {
        try { check(mic.state == AudioRecord.STATE_INITIALIZED) { "microphone unavailable" }; mic.startRecording(); check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "microphone busy" } }
        catch (e: Exception) { mic.release(); throw e }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply {
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000); setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC); setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 8192)
        }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        writer = thread(name = "audio-out") { runCatching { drain(codec, onSample, onFormat) }.onFailure { if (running) onError(it) } }
        reader = thread(name = "audio-in") { runCatching { read() }.onFailure { if (running) onError(it) } }
    }

    private fun read() {
        val buf = ByteArray(2048); val ts = AudioTimestamp()
        var frames = 0L; var lastUs = Long.MIN_VALUE
        while (true) {
            val stop = !running
            val n = if (stop) 0 else mic.read(buf, 0, buf.size)
            if (RecorderService.muted) buf.fill(0)
            check(n >= 0) { "microphone error $n" }
            val ns = if (mic.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS && ts.nanoTime > 0) ts.nanoTime + (frames - ts.framePosition) * 1_000_000_000L / RATE
                else System.nanoTime() - n / 2 * 1_000_000_000L / RATE
            val us = maxOf(ns / 1000, lastUs + 1); lastUs = us
            var i: Int; do { i = codec.dequeueInputBuffer(100_000) } while (i < 0)
            codec.getInputBuffer(i)!!.apply { clear(); put(buf, 0, n) }
            codec.queueInputBuffer(i, 0, n, us, if (stop) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
            if (stop) return
            frames += n / 2
        }
    }
    fun finish() { running = false; reader.join(2000); writer.join(2000); runCatching { mic.stop() }; mic.release(); runCatching { codec.stop() }; codec.release() }
    private companion object { const val RATE = 48_000 }
}

/** Writes one self-playing MP4. */
fun writeMp4(out: File, p: Piece, video: MediaFormat, audio: MediaFormat?, rotation: Int) {
    val m = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    try {
        m.setOrientationHint(rotation)
        val v = m.addTrack(video); val a = if (audio != null && p.audio.isNotEmpty()) m.addTrack(audio) else -1
        m.start()
        val info = MediaCodec.BufferInfo()
        fun put(t: Int, s: Sample) { info.set(0, s.data.size, s.ptsUs - p.startUs, if (s.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0); m.writeSampleData(t, ByteBuffer.wrap(s.data), info) }
        var j = 0
        for (s in p.video) { while (a >= 0 && j < p.audio.size && p.audio[j].ptsUs <= s.ptsUs) put(a, p.audio[j++]); put(v, s) }
        while (a >= 0 && j < p.audio.size) put(a, p.audio[j++])
        m.stop()
    } finally { m.release() }
    RandomAccessFile(out, "rw").use { it.fd.sync() }
}

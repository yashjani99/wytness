package com.wytness.app.capture

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.MediaFormat
import android.os.*
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.wytness.app.BuildConfig
import com.wytness.app.R
import com.wytness.app.RecordActivity
import com.wytness.app.alerts.Alerts
import com.wytness.app.modes.Modes
import com.wytness.seal.Mark
import com.wytness.seal.RecordNames
import com.wytness.seal.RecordingSealer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

data class RecState(
    val active: Boolean = false, val stopping: Boolean = false, val mode: String = "quick", val startedAt: Long = 0, val firstFrameMs: Long? = null,
    val sealed: Int = 0, val gps: Boolean = false, val audio: Boolean = false, val muted: Boolean = false, val problem: String? = null, val folder: String? = null, val finished: String? = null,
)

fun has(c: Context, p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

/** Records and seals. Everything that touches files or keys happens on the one "seal" thread, in order. */
class RecorderService : LifecycleService() {
    private var session: Session? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            START -> if (session == null) begin(intent.getStringExtra(MODE) ?: "quick", intent.getLongExtra(TAPPED, SystemClock.elapsedRealtime()))
            STOP -> session?.stop("user") ?: stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin(mode: String, tapped: Long) {
        val audio = has(this, Manifest.permission.RECORD_AUDIO)
        val place = has(this, Manifest.permission.ACCESS_FINE_LOCATION) || has(this, Manifest.permission.ACCESS_COARSE_LOCATION)
        try {
            var type = 0
            if (Build.VERSION.SDK_INT >= 29 && place) type = ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            if (Build.VERSION.SDK_INT >= 30) { type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA; if (audio) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE }
            ServiceCompat.startForeground(this, 1, notification(), type)
            session = Session(mode, tapped, audio, place).also { current = it }
        } catch (e: Exception) {
            Log.e(TAG, "could not start", e)
            state.value = RecState(problem = "Recording could not start: ${e.message}")
            session = null; stopSelf()
        }
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("rec", "Recording", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, RecordActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "rec").setSmallIcon(R.drawable.ic_notify).setContentTitle("Wytness is recording").setContentText("Tap to open").setContentIntent(open)
            .setOngoing(true).setUsesChronometer(true).setVisibility(Notification.VISIBILITY_PUBLIC)
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }.build()
    }

    override fun onDestroy() { session?.stop("system"); super.onDestroy() }

    inner class Session(mode: String, private val tapped: Long, wantAudio: Boolean, place: Boolean) {
        private val thread = HandlerThread("seal").apply { start() }
        private val seal = Handler(thread.looper)
        private val main = Handler(Looper.getMainLooper())
        private val id = UUID.randomUUID().toString()
        private val dir = File(recordings(this@RecorderService), DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).withZone(ZoneId.systemDefault()).format(Instant.now()) + "_" + id.take(8)).apply { check(mkdirs()) { "no storage" } }
        private val wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wytness:rec").apply { acquire(24 * 3600_000L) }
        private val log = SensorLog(this@RecorderService, seal, place)
        private var keys: KeyVault.Keys? = null
        private lateinit var sealer: RecordingSealer
        private var videoFormat: MediaFormat? = null
        private var audioFormat: MediaFormat? = null
        private var index = 0
        private val marks = mutableListOf<Pair<Long, String>>()
        @Volatile private var lastFrame = 0L
        private var firstSampleUs = -1L; private var cutAsked = false // video thread only
        private var stopped = false
        @Volatile private var failed = false
        /** Sample clock to wall clock, fixed at the start so a clock change cannot shuffle pieces. */
        private val wallOffsetMs = System.currentTimeMillis() - System.nanoTime() / 1_000_000
        private lateinit var cutter: ChunkCutter
        private val video: VideoEncoder
        private val audio: AudioEncoder?
        private val gl: GlPipe
        private var camera: ProcessCameraProvider? = null
        private val mainRunner = ContextCompat.getMainExecutor(this@RecorderService)

        init {
            state.value = RecState(active = true, mode = mode, startedAt = SystemClock.elapsedRealtime(), folder = dir.name, audio = wantAudio)
            seal.post { guard {
                KeyVault.destroyLeftovers(this@RecorderService)
                val k = KeyVault.take(this@RecorderService); keys = k
                sealer = RecordingSealer(dir, id, k.hardware, k.pqPublic, k::pqSign)
                sealer.start(iso(System.nanoTime() / 1000), mode, "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}", BuildConfig.VERSION_NAME)
                onSealed?.invoke(dir)
            } }
            // Samples wait in the seal thread's queue until the start record is written, so none are lost.
            // The first piece is only a few frames long, so something is sealed almost at once.
            cutter = ChunkCutter(FIRST_PIECE_US, 4_000_000, wantAudio, ::sealPiece)
            video = VideoEncoder(1080, 1920, { s -> if (firstSampleUs < 0) firstSampleUs = s.ptsUs else if (!cutAsked && s.ptsUs - firstSampleUs >= FIRST_PIECE_US) { cutAsked = true; keyframeNow() }; seal.post { guard { cutter.video(s) } } }, { f -> seal.post { videoFormat = f } }, ::fail)
            gl = GlPipe(video.surface, 1080, 1920, ::fail) {
                val now = SystemClock.elapsedRealtime()
                if (lastFrame == 0L) { state.update { it.copy(firstFrameMs = now - tapped) }; Log.i(TAG, "first frame after ${now - tapped} ms") }
                else if (now - lastFrame > 2000) addMark("camera_back")
                lastFrame = now
            }
            pipe = gl; preview?.let { (s, w, h) -> gl.setPreview(s, w, h) }
            openCamera() // first, because it is the slowest part
            audio = if (!wantAudio) null else runCatching { AudioEncoder({ s -> seal.post { guard { cutter.audio(s) } } }, { f -> seal.post { audioFormat = f } }, { Log.w(TAG, "audio", it); addMark("audio_lost") }) }
                .onFailure { Log.w(TAG, "no audio", it); seal.post { guard { cutter.noAudio() } }; state.update { s -> s.copy(audio = false, problem = "No sound: the microphone is in use by another app.") } }.getOrNull()
            log.start()
            muted = false
            if (Modes.get(this@RecorderService, mode).alerts) Alerts.recordingStarted(applicationContext, dir) else Alerts.status.value = null
            main.postDelayed(::watch, 1000)
        }

        private fun keyframeNow() = video.keyframeNow()
        private fun iso(us: Long) = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).withZone(ZoneId.of("UTC")).format(Instant.ofEpochMilli(us / 1000 + wallOffsetMs))

        private fun openCamera() {
            val f = ProcessCameraProvider.getInstance(this@RecorderService)
            val open = Runnable {
                if (!stopped) runCatching {
                    val p = f.get(); camera = p
                    val size = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
                    val frames = Preview.Builder().setResolutionSelector(size).setTargetRotation(Surface.ROTATION_0).build()
                    frames.setSurfaceProvider(mainRunner) { req -> gl.cameraSurface(req.resolution.width, req.resolution.height) { s, done -> req.provideSurface(s, mainRunner) { done() } } }
                    p.unbindAll(); p.bindToLifecycle(this@RecorderService, CameraSelector.DEFAULT_BACK_CAMERA, frames)
                }.onFailure(::fail)
            }
            if (f.isDone) open.run() else f.addListener(open, mainRunner)
        }

        private fun watch() {
            if (stopped) return
            val quiet = SystemClock.elapsedRealtime() - maxOf(lastFrame, state.value.startedAt)
            state.update { it.copy(gps = log.fix() != null, problem = if (quiet > 3000) CAMERA_BUSY else it.problem.takeIf { p -> p != CAMERA_BUSY }) }
            if (dir.usableSpace < 150_000_000) { state.update { it.copy(problem = "Stopped: the phone is out of space.") }; stop("storage_full"); return }
            main.postDelayed(::watch, 1000)
        }

        fun fix() = log.fix()
        fun addMark(kind: String) { val now = System.nanoTime() / 1000; seal.post { marks += now to kind } }

        private fun sealPiece(p: Piece) {
            val i = index; val v = File(dir, RecordNames.video(i)); val s = File(dir, RecordNames.sensors(i))
            writeMp4(v, p, checkNotNull(videoFormat), audioFormat, log.rotation)
            s.writeText(log.take())
            val mine = marks.filter { it.first < p.endUs }; marks.removeAll(mine)
            sealer.chunk(i, v, s, iso(p.startUs), (p.endUs - p.startUs) / 1000, log.fix(), p.audio.isNotEmpty(), mine.map { Mark(((it.first - p.startUs) / 1000).coerceAtLeast(0), it.second) })
            index++
            if (i == 0) Log.i(TAG, "first piece sealed after ${SystemClock.elapsedRealtime() - tapped} ms")
            state.update { it.copy(sealed = index) }
            onSealed?.invoke(dir)
        }

        /** Runs on the seal thread. After a failure nothing more is sealed, but what was sealed stays good. */
        private inline fun guard(block: () -> Unit) { if (failed) return; try { block() } catch (e: Throwable) { failed = true; fail(e) } }
        private fun fail(e: Throwable) { Log.e(TAG, "recording failed", e); main.post { if (!stopped) { state.update { it.copy(problem = "Recording stopped: ${e.message}") }; stop("error") } } }

        fun stop(reason: String) {
            if (stopped) return
            stopped = true
            state.update { it.copy(stopping = true) }
            runCatching { camera?.unbindAll() }; log.stop()
            pipe = null; current = null
            Thread {
                // Encoders hand over their last samples before finish() returns, so the end record comes last.
                runCatching { video.finish() }; runCatching { audio?.finish() }; runCatching { gl.release() }
                seal.post {
                    guard { cutter.finish(); sealer.end(iso(System.nanoTime() / 1000), reason) }
                    keys?.destroy()
                    onSealed?.invoke(dir)
                    KeyVault.prepare(applicationContext)
                    main.post {
                        if (wake.isHeld) wake.release()
                        session = null; state.update { RecState(problem = it.problem, finished = dir.name, sealed = it.sealed, firstFrameMs = it.firstFrameMs) }
                        ServiceCompat.stopForeground(this@RecorderService, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf()
                    }
                    thread.quitSafely()
                }
            }.start()
        }
    }

    companion object {
        private const val TAG = "Wytness"; private const val START = "start"; private const val STOP = "stop"; private const val MODE = "mode"; private const val TAPPED = "tapped"
        private const val FIRST_PIECE_US = 60_000L
        private const val CAMERA_BUSY = "The camera is being used by another app. Still trying."
        val state = MutableStateFlow(RecState())
        /** Called after each sealed file, on the seal thread. Must return quickly. */
        @Volatile var onSealed: ((File) -> Unit)? = null
        @Volatile private var pipe: GlPipe? = null
        @Volatile private var current: Session? = null
        @Volatile private var preview: Triple<Surface, Int, Int>? = null

        fun recordings(c: Context) = File(c.filesDir, "recordings").apply { mkdirs() }
        fun start(c: Context, mode: String, tapped: Long) { c.startForegroundService(Intent(c, RecorderService::class.java).setAction(START).putExtra(MODE, mode).putExtra(TAPPED, tapped)) }
        fun stop(c: Context) { c.startService(Intent(c, RecorderService::class.java).setAction(STOP)) }
        fun lastFix() = current?.fix()
        /** Video only: sound is replaced with silence, and the switch is noted in the sealed record. */
        @Volatile var muted = false; private set
        fun setMuted(on: Boolean) { muted = on; mark(if (on) "sound_off" else "sound_on"); state.update { it.copy(muted = on) } }
        fun mark(kind: String) { current?.addMark(kind) }
        fun setPreview(s: Surface?, w: Int, h: Int) { preview = s?.let { Triple(it, w, h) }; pipe?.setPreview(s, w, h) }
    }
}

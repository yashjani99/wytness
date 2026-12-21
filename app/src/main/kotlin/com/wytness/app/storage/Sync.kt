package com.wytness.app.storage

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.work.*
import com.wytness.app.Prefs
import com.wytness.app.capture.RecorderService
import com.wytness.seal.CanonicalJson
import com.wytness.seal.Hash
import com.wytness.seal.RecordNames
import com.wytness.seal.signedBytes
import com.wytness.timestamp.Calendars
import com.wytness.timestamp.Receipt
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What has reached Drive, kept outside the recording so the recording folder holds only evidence. */
class UploadState(private val file: File) {
    @Suppress("UNCHECKED_CAST") private val m: MutableMap<String, Any?> = runCatching { (CanonicalJson.parse(file.readText()) as Map<String, Any?>).toMutableMap() }.getOrDefault(mutableMapOf())
    var folder: String? get() = m["folder"] as String?; set(v) { m["folder"] = v; save() }
    var folderReady: Boolean get() = m["ready"] == true; set(v) { m["ready"] = v; save() }
    var shared: Boolean get() = m["shared"] == true; set(v) { m["shared"] = v; save() }
    @Suppress("UNCHECKED_CAST") private val files get() = m.getOrPut("files") { mutableMapOf<String, Any?>() } as Map<String, String>
    @Suppress("UNCHECKED_CAST") private val ids get() = m["ids"] as? Map<String, String> ?: emptyMap()
    fun id(name: String) = ids[name]
    fun setIds(more: Map<String, String>) { m["ids"] = ids + more; save() }
    fun isUploaded(f: File) = files[f.name] == stamp(f)
    fun wasUploaded(f: File) = f.name in files
    fun setUploaded(f: File) { m["files"] = files + (f.name to stamp(f)); save() }
    private fun stamp(f: File) = "${f.length()}-${f.lastModified()}"
    private fun save() { file.parentFile!!.mkdirs(); val t = File(file.path + ".tmp"); t.writeText(CanonicalJson.write(m)); t.renameTo(file) }
}

/** Timestamps and uploads. Runs live while recording, and in the background until everything is safe. */
object Sync {
    data class Live(val folder: String? = null, val uploaded: Int = 0, val total: Int = 0, val problem: String? = null)
    val live = MutableStateFlow(Live())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wake = Channel<File>(Channel.CONFLATED)
    private val lock = Mutex()
    private val calendars = Calendars()
    private var lastStamp = 0L

    fun init(c: Context) {
        val app = c.applicationContext
        RecorderService.onSealed = { wake.trySend(it) }
        scope.launch { for (dir in wake) { if (!pass(app, dir, true) || File(dir, RecordNames.END).exists()) enqueue(app) } }
        WorkManager.getInstance(app).enqueueUniquePeriodicWork("tidy", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS).setConstraints(net(app)).build())
    }
    private fun net(c: Context) = Constraints.Builder().setRequiredNetworkType(if (Prefs(c).mobileData) NetworkType.CONNECTED else NetworkType.UNMETERED).build()
    fun enqueue(c: Context) = WorkManager.getInstance(c).enqueueUniqueWork("sync", ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(net(c)).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build())

    fun state(c: Context, dir: File) = UploadState(File(c.filesDir, "uploads/${dir.name}.json"))

    /** Only files a signed record vouches for, in recording order. */
    fun sealedFiles(dir: File): List<File> = buildList {
        fun add(n: String) = File(dir, n).takeIf { it.exists() }?.let(::add)
        add(RecordNames.START); add("start.ots")
        var i = 0
        while (File(dir, RecordNames.manifest(i)).exists()) { add(RecordNames.manifest(i)); add(RecordNames.video(i)); add(RecordNames.sensors(i)); add(RecordNames.manifest(i).replace(".json", ".ots")); i++ }
        add(RecordNames.END); add("end.ots")
    }

    /** True when there is nothing left to do right now. */
    suspend fun pass(c: Context, dir: File, live: Boolean): Boolean = lock.withLock {
        if (!dir.exists()) return@withLock true
        val stamped = runCatching { stamp(dir, live) }.onFailure { Log.w("Wytness", "timestamp", it) }.getOrDefault(false)
        val up = if (!Prefs(c).driveOn || (live && !allowedNow(c))) true else runCatching { upload(c, dir); true }.onFailure { Log.w("Wytness", "upload", it); this.live.value = this.live.value.copy(problem = "Waiting to upload") }.getOrDefault(false)
        stamped && up
    }
    private fun allowedNow(c: Context) = Prefs(c).mobileData || !c.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered

    /** Each record vouches for all before it, so stamping the newest one covers everything so far. */
    private fun stamp(dir: File, live: Boolean): Boolean {
        val newest = sealedFiles(dir).lastOrNull { it.name.endsWith(".json") } ?: return true
        val ots = File(dir, newest.name.replace(".json", ".ots"))
        if (!ots.exists()) {
            val ending = newest.name == RecordNames.END || newest.name == RecordNames.START
            if (live && !ending && SystemClock.elapsedRealtime() - lastStamp < 30_000) return true
            val r = calendars.submit(Hash.sha256(signedBytes(newest))) ?: return false
            write(ots, r); lastStamp = SystemClock.elapsedRealtime()
        }
        if (!live) for (f in dir.listFiles().orEmpty().filter { it.name.endsWith(".ots") }) runCatching { calendars.upgrade(f.readBytes())?.let { write(f, it) } }
        return true
    }
    private fun write(f: File, b: ByteArray) { val t = File(f.path + ".tmp"); t.writeBytes(b); t.renameTo(f) }

    private fun upload(c: Context, dir: File) {
        val token = DriveAuth.token(c) ?: throw IOException("Drive needs to be connected again")
        val drive = Drive(token); val s = state(c, dir)
        ensureFolder(drive, s, dir)
        val all = sealedFiles(dir)
        val need = all.filter { s.id(it.name) == null }
        if (need.isNotEmpty()) s.setIds(need.chunked(500).flatMap { part -> part.map { it.name }.zip(drive.newIds(part.size)) }.toMap())
        for (f in all) {
            if (!s.isUploaded(f)) { drive.upload(f, s.folder!!, s.id(f.name)!!, s.wasUploaded(f)); s.setUploaded(f) }
            live.value = Live(dir.name, all.count { it.name.endsWith(".mp4") && s.isUploaded(it) }, all.count { it.name.endsWith(".mp4") })
        }
    }
    private fun ensureFolder(d: Drive, s: UploadState, dir: File) {
        if (s.folderReady) return
        if (s.folder == null) s.folder = d.newIds(1)[0]
        d.createFolder(dir.name, d.appFolder(), s.folder!!); s.folderReady = true
    }

    /** Makes this one recording viewable by anyone with the link. Only used when alerting contacts, or on request. */
    suspend fun shareLink(c: Context, dir: File): String? = withContext(Dispatchers.IO) { lock.withLock {
        runCatching {
            val d = Drive(DriveAuth.token(c) ?: return@withLock null); val s = state(c, dir)
            ensureFolder(d, s, dir)
            if (!s.shared) { d.shareByLink(s.folder!!); s.shared = true }
            "https://drive.google.com/drive/folders/${s.folder}"
        }.onFailure { Log.w("Wytness", "share", it) }.getOrNull()
    } }

    suspend fun confirmed(dir: File): Boolean = withContext(Dispatchers.IO) { dir.listFiles().orEmpty().any { it.name.endsWith(".ots") && runCatching { Receipt.isConfirmed(Receipt.read(it.readBytes())) }.getOrDefault(false) } }
}

class SyncWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val dirs = RecorderService.recordings(applicationContext).listFiles().orEmpty().filter { it.isDirectory }.sortedDescending()
        if (dirs.map { Sync.pass(applicationContext, it, false) }.all { it }) Result.success() else Result.retry()
    }
}

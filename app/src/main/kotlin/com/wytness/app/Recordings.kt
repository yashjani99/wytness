package com.wytness.app

import android.content.Context
import com.wytness.app.capture.RecorderService
import com.wytness.app.storage.Sync
import com.wytness.seal.CanonicalJson
import com.wytness.seal.RecordNames
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class Recording(val dir: File, val id: String, val startedAt: String, val mode: String, val device: String, val chunks: List<Map<String, Any?>>, val end: Map<String, Any?>?) {
    val seconds get() = chunks.sumOf { it["duration_ms"] as? Long ?: 0L } / 1000
    val videos get() = chunks.indices.map { File(dir, RecordNames.video(it)) }
    val whenText: String get() = runCatching { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(Instant.parse(startedAt)) }.getOrDefault(startedAt)
    @Suppress("UNCHECKED_CAST") val place get() = chunks.firstNotNullOfOrNull { it["gps"] as? Map<String, Any?> }
}

object Recordings {
    @Suppress("UNCHECKED_CAST") private fun read(f: File) = runCatching { CanonicalJson.parse(f.readText()) as Map<String, Any?> }.getOrNull()

    fun load(dir: File): Recording? {
        val s = read(File(dir, RecordNames.START)) ?: return null
        val chunks = buildList { var i = 0; while (true) { add(read(File(dir, RecordNames.manifest(i++))) ?: break) } }
        return Recording(dir, s["recording_id"] as? String ?: "", s["started_at"] as? String ?: "", s["mode"] as? String ?: "quick", s["device"] as? String ?: "", chunks, read(File(dir, RecordNames.END)))
    }
    fun all(c: Context) = RecorderService.recordings(c).listFiles().orEmpty().filter { it.isDirectory && it.name != RecorderService.state.value.folder }.sortedByDescending { it.name }.mapNotNull(::load)

    /** Deletes this phone's copy only. Whatever reached Drive stays there. */
    fun delete(c: Context, r: Recording) { r.dir.deleteRecursively(); File(c.filesDir, "uploads/${r.dir.name}.json").delete() }

    fun zip(r: Recording, out: OutputStream) = ZipOutputStream(out).use { z ->
        z.setLevel(0) // video does not shrink
        for (f in Sync.sealedFiles(r.dir)) { z.putNextEntry(ZipEntry("${r.dir.name}/${f.name}")); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
    }
}

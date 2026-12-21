package com.wytness.app.reports

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.wytness.app.BuildConfig
import com.wytness.app.R
import com.wytness.app.Recording
import com.wytness.app.modes.Modes
import com.wytness.seal.RecordNames
import com.wytness.seal.Verdict
import com.wytness.seal.Verifier
import com.wytness.timestamp.Bitcoin
import com.wytness.timestamp.Receipt
import java.io.File

/** A printable summary with every fingerprint and plain steps to check them. It is a guide to the evidence, not a ruling on it. */
object Certificate {
    private const val W = 612; private const val H = 792; private const val M = 54

    fun make(c: Context, r: Recording): File {
        val check = Verifier.verify(r.dir)
        val out = File(c.cacheDir, "share").apply { mkdirs() }.let { File(it, "Wytness-${r.dir.name}.pdf") }
        val doc = PdfDocument(); var page: PdfDocument.Page? = null; var y = 0f; var n = 0
        val head = c.resources.getFont(R.font.space_grotesk); val body = c.resources.getFont(R.font.inter)
        fun paint(size: Float, f: Typeface = body, col: Int = 0xFF0A1628.toInt(), bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = f; color = col; isFakeBoldText = bold }
        val small = paint(8.5f, col = 0xFF44526A.toInt())
        fun close() { page?.let { it.canvas.drawText("Wytness certificate · ${r.id} · page $n", M.toFloat(), H - 30f, small); doc.finishPage(it) } }
        fun fresh() { close(); page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, ++n).create()); y = M.toFloat() }
        fun text(s: String, p: TextPaint, gap: Float = 6f) {
            val l = StaticLayout.Builder.obtain(s, 0, s.length, p, W - 2 * M).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, 1.2f).build()
            if (y + l.height > H - 60) fresh()
            page!!.canvas.run { save(); translate(M.toFloat(), y); l.draw(this); restore() }
            y += l.height + gap
        }
        val h1 = paint(26f, head, bold = true); val h2 = paint(15f, head, bold = true); val p = paint(10.5f); val b = paint(10.5f, bold = true); val mono = paint(7.8f, Typeface.MONOSPACE)
        fun section(s: String) { y += 10; if (y > H - 140) fresh(); text(s, h2, 5f) }
        fun row(k: String, v: String) = text("$k: $v", p, 3f)

        fresh()
        text("Tamper-evident recording", h1, 4f)
        text("This certificate lists the fingerprints of a recording made with Wytness and explains how anyone can check them.", p, 10f)
        section("Result when this was made")
        text(when (check.verdict) {
            Verdict.INTACT -> "All ${check.chunks} pieces match their seals, in order, from start to end."
            Verdict.UNFINISHED -> "All ${check.chunks} pieces here match, but the recording has no end record. The phone may have died, or later pieces may be missing."
            Verdict.MISSING -> "Pieces missing: ${check.missingChunks.joinToString { "${it + 1}" }} of ${check.chunks}. The rest match."
            else -> "DOES NOT MATCH. " + check.problems.joinToString(" ")
        }, b)
        text("Made on the phone that holds the recording. Check the files yourself before relying on this.", small)
        if (BuildConfig.DEBUG) text("Made with a test version of Wytness. Test versions can be altered, so this is not proof.", b)
        section("Recording")
        row("Recording ID", r.id); row("Started (phone clock, UTC)", r.startedAt); r.end?.let { row("Ended (phone clock, UTC)", it["ended_at"].toString()) }
        row("Length", "${r.seconds} seconds in ${r.chunks.size} pieces"); row("Mode", Modes.get(c, r.mode).name); row("Phone", r.device)
        r.place?.let { row("First location", "${it["lat"]}, ${it["lon"]} (within ${it["accuracy_m"]} m)" + if (it["simulated"] == true) ", reported as SIMULATED" else "") } ?: row("Location", "not available")
        section("Public timestamp")
        val confirmed = r.dir.listFiles().orEmpty().filter { it.name.endsWith(".ots") }.sortedBy { it.name }.mapNotNull { f -> runCatching { Receipt.attestations(Receipt.read(f.readBytes())).mapNotNull { (it.second as? Bitcoin)?.height }.minOrNull()?.let { f.name to it } }.getOrNull() }
        if (confirmed.isEmpty()) text("Not confirmed yet when this was made. Confirmation usually takes a few hours; make a new certificate afterwards to include it.", p)
        else for ((name, height) in confirmed.takeLast(3)) row(name, "recorded in Bitcoin block $height")
        section("How to check it")
        text("1. Get every file from the recording’s folder.\n2. Open the Wytness checker in any web browser: https://yashjani99.github.io/wytness/check/ It runs on your own computer and uploads nothing.\n3. Add all the files. It recalculates each fingerprint, checks both signatures and the order of the pieces, checks the proof that the signing key was made in phone hardware, and looks up the public timestamp.\n4. Compare the fingerprints with the list below.", p)
        section("What this does and doesn’t show")
        text("It shows whether the files have changed since the phone sealed them. It does not show that the scene in front of the camera was genuine, and it is not legal advice. Whether a recording can be used as evidence is for the court to decide.", p)
        section("Fingerprints (SHA-256 of each video file)")
        r.chunks.forEachIndexed { i, m -> text("${i + 1}  ${RecordNames.video(i)}  ${m["started_at"]}\n    ${m["sha256"]}", mono, 3f) }
        close(); out.outputStream().use(doc::writeTo); doc.close()
        return out
    }
}

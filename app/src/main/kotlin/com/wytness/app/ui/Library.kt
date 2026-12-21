package com.wytness.app.ui

import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.wytness.app.Prefs
import com.wytness.app.Recording
import com.wytness.app.Recordings
import com.wytness.app.capture.RecorderService
import com.wytness.app.modes.Modes
import com.wytness.app.reports.Certificate
import com.wytness.app.storage.Sync
import com.wytness.seal.Verdict
import com.wytness.seal.Verifier
import com.wytness.seal.VerifyResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun length(s: Long) = if (s < 60) "$s s" else "${s / 60} min ${s % 60} s"

@Composable fun Library(prefs: Prefs, open: (Recording) -> Unit) {
    val c = LocalContext.current; val rec by RecorderService.state.collectAsState(); val sync by Sync.live.collectAsState()
    val list by produceState<List<Recording>?>(null, rec.active) { value = withContext(Dispatchers.IO) { Recordings.all(c) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { H("Library") }
        if (list?.isEmpty() == true) item { P("Your sealed recordings appear here.") }
        items(list.orEmpty(), { it.dir.name }) { r ->
            Column(Modifier.fillMaxWidth().clip(Round).background(Panel).clickable(role = Role.Button) { open(r) }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(r.whenText, style = MaterialTheme.typography.labelLarge)
                val up = remember(r, sync) { val s = Sync.state(c, r.dir); r.videos.count(s::isUploaded) }
                Small("${Modes.get(c, r.mode).name} · ${length(r.seconds)} · " + (if (!prefs.driveOn) "on this phone" else if (up == r.videos.size) "in Drive" else "$up of ${r.videos.size} in Drive") + if (r.end == null) " · ended unexpectedly" else "")
            }
        }
    }
}

@Composable fun Detail(r: Recording, prefs: Prefs, back: () -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<VerifyResult?>(null) }; var busy by remember { mutableStateOf<String?>(null) }; var note by remember { mutableStateOf<String?>(null) }
    var pin by remember { mutableStateOf(false) }; var share by remember { mutableStateOf(false) }; var play by remember { mutableStateOf(false) }
    val confirmed by produceState(false) { value = Sync.confirmed(r.dir) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { u -> if (u != null) scope.launch {
        busy = "zip"; note = withContext(Dispatchers.IO) { runCatching { c.contentResolver.openOutputStream(u)!!.use { Recordings.zip(r, it) }; "Exported. The ZIP can go straight into the web checker." }.getOrElse { "Export failed: ${it.message}" } }; busy = null } }
    fun send(i: Intent) = c.startActivity(Intent.createChooser(i, null))

    Page(back) {
        H(r.whenText); P("${Modes.get(c, r.mode).name} · ${length(r.seconds)} · ${r.chunks.size} pieces")
        if (play) AndroidView({ VideoView(it).apply { setMediaController(MediaController(it)); fun next(i: Int) { val f = r.videos.getOrNull(i) ?: return; setVideoURI(Uri.fromFile(f)); start(); setOnCompletionListener { next(i + 1) } }; next(0) } }, Modifier.fillMaxWidth().aspectRatio(9f / 16f))
        else if (r.chunks.isNotEmpty()) Main("Play") { play = true }
        Box2 {
            H2("Seal")
            val v = result
            Text(when (v?.verdict) {
                null -> "Check that every piece still matches its seal."
                Verdict.INTACT -> "✓ All ${v.chunks} pieces match."
                Verdict.UNFINISHED -> "All ${v.chunks} pieces match, but the recording ended unexpectedly."
                Verdict.MISSING -> "Missing pieces: ${v.missingChunks.joinToString { "${it + 1}" }}."
                else -> "✕ Doesn’t match. ${v.problems.firstOrNull() ?: ""}"
            }, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = when (v?.verdict) { null -> Mute; Verdict.INTACT -> Teal; Verdict.TAMPERED, Verdict.INVALID -> SoftRed; else -> Amber })
            Second(if (busy == "check") "Checking…" else "Check now", enabled = busy == null) { scope.launch { busy = "check"; result = withContext(Dispatchers.Default) { Verifier.verify(r.dir) }; busy = null } }
            Small(if (confirmed) "Public timestamp confirmed." else if (r.dir.list().orEmpty().any { it.endsWith(".ots") }) "Public timestamp sent. Confirmation takes a few hours." else "Public timestamp waiting for internet.")
        }
        Second("PDF certificate", enabled = busy == null) { scope.launch {
            busy = "pdf"
            runCatching { withContext(Dispatchers.IO) { Certificate.make(c, r) } }
                .onSuccess { f -> send(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(c, "com.wytness.app.files", f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                .onFailure { note = "Couldn’t make the certificate: ${it.message}" }
            busy = null } }
        Second("Export everything as ZIP", enabled = busy == null) { save.launch("Wytness-${r.dir.name}.zip") }
        if (prefs.driveOn) Second("Share a Drive link", enabled = busy == null) { share = true }
        Second("Delete from this phone", danger = true, enabled = busy == null) { pin = true }
        if (busy != null) LinearProgressIndicator(Modifier.fillMaxWidth())
        note?.let { Small(it, Ink) }
    }
    if (pin) PinDialog(prefs, "This deletes the copy on this phone. Anything already in Drive stays there.", { pin = false }) { pin = false; Recordings.delete(c, r); back() }
    if (share) AlertDialog({ share = false }, containerColor = Panel, title = { Text("Share by link?") }, text = { Text("Anyone with the link will be able to watch this recording and see its location. You can stop sharing in Google Drive.") },
        confirmButton = { TextButton({ share = false; scope.launch { busy = "share"; val l = Sync.shareLink(c, r.dir); busy = null; if (l == null) note = "Couldn’t reach Drive. Try again when you’re online." else send(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, l)) } }) { Text("Share") } },
        dismissButton = { TextButton({ share = false }) { Text("Cancel") } })
}

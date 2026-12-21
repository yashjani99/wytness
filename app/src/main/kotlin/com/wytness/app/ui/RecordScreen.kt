package com.wytness.app.ui

import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.wytness.app.Prefs
import com.wytness.app.alerts.Alerts
import com.wytness.app.capture.RecorderService
import com.wytness.app.modes.Modes
import com.wytness.app.rights.Rights
import com.wytness.app.storage.Sync
import kotlinx.coroutines.delay

@Composable fun RecordScreen(onClose: () -> Unit) {
    val c = LocalContext.current
    val s by RecorderService.state.collectAsState()
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { now = SystemClock.elapsedRealtime(); delay(250) } }
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(4000); val x = RecorderService.state.value; if (!x.active && x.problem == null) onClose() }
    LaunchedEffect(s.active) { if (s.active) seen = true else if (seen && s.problem == null) onClose() }

    val mode = remember(s.mode) { Modes.get(c, s.mode) }
    val up by Sync.live.collectAsState(); val alert by Alerts.status.collectAsState()
    var step by rememberSaveable(s.folder) { mutableIntStateOf(0) }; var marked by rememberSaveable(s.folder) { mutableIntStateOf(0) }; var rights by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ SurfaceView(it).apply { holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {}
            override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, ht: Int) = RecorderService.setPreview(h.surface, w, ht)
            override fun surfaceDestroyed(h: SurfaceHolder) = RecorderService.setPreview(null, 0, 0)
        }) } }, Modifier.fillMaxSize())

        Column(Modifier.statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val secs = if (s.active) (now - s.startedAt).coerceAtLeast(0) / 1000 else 0
            Text("● REC %02d:%02d".format(secs / 60, secs % 60), Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFFC62F35)).padding(14.dp, 7.dp), color = Color.White, style = MaterialTheme.typography.labelLarge)
            Chip(if (s.sealed == 0) "Sealing first piece" else "✓ ${s.sealed} sealed")
            Chip(if (s.gps) "Location locked in" else "No location yet")
            if (s.active && up.folder == s.folder && up.total > 0) Chip("${up.uploaded} in Drive")
            if (s.active && (!s.audio || s.muted)) Chip("Sound is off") else if (mode.soundNotice) Chip("Sound is recording. Rules vary, so consider saying so out loud.")
            alert?.let { Chip(it) }
            s.problem?.let { Text(it, Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF3A1720)).padding(12.dp).semantics { liveRegion = LiveRegionMode.Assertive }, color = Color.White, style = MaterialTheme.typography.bodyLarge) }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(Navy).navigationBarsPadding().padding(20.dp, 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!s.active && s.problem != null) Button(onClose, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Close") }
            else {
                if (step < mode.steps.size) {
                    Text("${step + 1} of ${mode.steps.size}: ${mode.steps[step]}", Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button({ RecorderService.mark("step_${step + 1}_done"); step++ }, Modifier.weight(1f).heightIn(min = 52.dp)) { Text(if (step == mode.steps.lastIndex) "Done" else "Done, next step") }
                        TextButton({ RecorderService.mark("step_${step + 1}_skipped"); step++ }, Modifier.heightIn(min = 52.dp)) { Text("Skip") }
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    OutlinedButton({ RecorderService.mark("mark"); marked++ }, Modifier.widthIn(min = 92.dp).heightIn(min = 56.dp)) { Text(if (marked == 0) "Mark" else "Mark ($marked)") }
                    HoldToStop(s.stopping) { RecorderService.stop(c) }
                    OutlinedButton({ RecorderService.setMuted(!s.muted) }, Modifier.widthIn(min = 92.dp).heightIn(min = 56.dp), enabled = s.audio) { Text(if (s.muted) "Sound on" else "Sound off") }
                }
                Button({ rights = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp), colors = ButtonDefaults.buttonColors(Ink, Navy)) { Text("Show my right to record") }
                Text(if (s.stopping) "Sealing the last piece…" else "Hold 2 seconds to stop. You can lock the screen; recording continues.", color = Mute, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
        if (rights) RightsCard { rights = false }
    }
}

/** Large, light and plain, so it can be held up and read by someone else. Recording carries on underneath. */
@Composable private fun RightsCard(close: () -> Unit) {
    val c = LocalContext.current; val card = remember { Rights.get(c, Prefs(c).country) }; val grey = Color(0xFF44526A)
    BackHandler(onBack = close)
    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { detectTapGestures { } }.systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text(Rights.CONDUCT, color = Navy, style = MaterialTheme.typography.headlineMedium)
        if (card.code == "CA" || card.code == "FR") Text(Rights.CONDUCT_FR, color = Navy, style = MaterialTheme.typography.titleLarge)
        if (card.reviewed) {
            Text(card.title!!, color = Navy, style = MaterialTheme.typography.titleLarge); for (b in card.basis) Text(b, color = Navy, style = MaterialTheme.typography.bodyLarge)
            card.limits?.let { Text(it, color = Navy, style = MaterialTheme.typography.bodyLarge) }
            Text("${card.name}. General legal information, not legal advice. Reviewed by ${card.reviewedBy}, ${card.reviewedOn}.", color = grey, style = MaterialTheme.typography.bodyMedium)
        } else Text("Wytness has no lawyer-reviewed information for ${card.name} yet, so it makes no claim about the law here.", color = grey, style = MaterialTheme.typography.bodyLarge)
        Button(close, Modifier.fillMaxWidth().heightIn(min = 56.dp), colors = ButtonDefaults.buttonColors(Navy, Ink)) { Text("Back to recording") }
    }
}

@Composable fun Chip(t: String) = Text(t, Modifier.clip(RoundedCornerShape(10.dp)).background(Navy).padding(10.dp, 5.dp), color = Ink, style = MaterialTheme.typography.bodySmall)

@Composable private fun HoldToStop(busy: Boolean, stop: () -> Unit) {
    var held by remember { mutableFloatStateOf(0f) }
    var down by remember { mutableStateOf(false) }
    LaunchedEffect(down) { val t = SystemClock.elapsedRealtime(); while (down) { held = (SystemClock.elapsedRealtime() - t) / 2000f; if (held >= 1f) { down = false; stop() }; delay(16) }; held = 0f }
    Box(Modifier.size(104.dp).clip(CircleShape).background(Panel)
        // TalkBack users get a plain "stop" action instead of a timed hold.
        .clearAndSetSemantics { contentDescription = "Stop recording"; role = Role.Button; onClick("Stop recording") { stop(); true } }
        .pointerInput(busy) { if (!busy) detectTapGestures(onPress = { down = true; tryAwaitRelease(); down = false }) }, Alignment.Center) {
        CircularProgressIndicator({ if (busy) 1f else held }, Modifier.fillMaxSize(), color = Red, trackColor = Ink, strokeWidth = 6.dp)
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).background(Red))
    }
}

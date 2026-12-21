package com.wytness.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wytness.app.Prefs
import com.wytness.app.RecordActivity
import com.wytness.app.capture.RecorderService
import com.wytness.app.modes.Modes
import com.wytness.app.triggers.VolumeService

@Composable fun Home(prefs: Prefs, open: (Screen) -> Unit) {
    val c = LocalContext.current; val rec by RecorderService.state.collectAsState()
    fun go(mode: String) = c.startActivity(RecordActivity.intent(c, mode))
    Page {
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Wytness", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge); TextButton({ open(Screen.Settings) }, Modifier.heightIn(min = 48.dp)) { Text("Settings") } }
        Small(listOf(if (prefs.driveOn) "Drive connected" else "Saving on this phone only", prefs.contacts.size.let { if (it == 0) "No trusted contacts" else "$it trusted contact${if (it == 1) "" else "s"}" }).joinToString(" · "))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val label = if (rec.active) "Return to recording" else "Start recording"
            Column(Modifier.padding(top = 8.dp).size(190.dp).clip(CircleShape).background(Color(0xFFC62F35)).border(8.dp, Color(0xFF3A1720), CircleShape).clickable(role = Role.Button) { go("quick") }.semantics { contentDescription = label },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(Color.White)); Spacer(Modifier.height(6.dp))
                Text(if (rec.active) "Recording" else "Record", Modifier.clearAndSetSemantics { }, color = Color.White, style = MaterialTheme.typography.titleLarge)
            }
            Text(if (prefs.volumeAgreed && VolumeService.isOn(c)) "Or press volume down 3 times, even when locked." else "Records and seals everything.", color = Mute, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
        H2("Guided modes")
        for (m in Modes.all(c).filter { it.id != "quick" }) Column(Modifier.fillMaxWidth().clip(Round).background(if (m.id == "safety") Color(0xFF2A1922) else Panel).clickable(role = Role.Button) { go(m.id) }.heightIn(min = 56.dp).padding(16.dp, 10.dp), verticalArrangement = Arrangement.Center) {
            Text(m.name, style = MaterialTheme.typography.labelLarge); Small(m.about)
        }
    }
}

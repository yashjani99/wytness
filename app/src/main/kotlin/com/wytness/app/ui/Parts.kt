package com.wytness.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.wytness.app.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val Round = RoundedCornerShape(14.dp)
@Composable fun H(t: String) = Text(t, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
@Composable fun H2(t: String) = Text(t, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
@Composable fun P(t: String, color: Color = Mute) = Text(t, color = color, style = MaterialTheme.typography.bodyLarge)
@Composable fun Small(t: String, color: Color = Mute) = Text(t, color = color, style = MaterialTheme.typography.bodySmall)
@Composable fun Main(t: String, enabled: Boolean = true, go: () -> Unit) = Button(go, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled, Round) { Text(t) }
@Composable fun Second(t: String, danger: Boolean = false, enabled: Boolean = true, go: () -> Unit) = OutlinedButton(go, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled, Round,
    colors = ButtonDefaults.outlinedButtonColors(contentColor = if (danger) SoftRed else Ink), border = BorderStroke(1.dp, if (danger) SoftRed else Mute)) { Text(t) }
@Composable fun Box2(content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(Round).background(Panel).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
@Composable fun Toggle(t: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clip(Round).background(Panel).toggleable(on, role = Role.Switch, onValueChange = set).padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) { Text(t, Modifier.weight(1f)); Switch(on, null) }
@Composable fun Page(onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    if (onBack != null) TextButton(onBack, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) { Text("‹ Back") }
    content()
}

/** Asks for the PIN, or sets one the first time. */
@Composable fun PinDialog(prefs: Prefs, why: String, onClose: () -> Unit, onOk: () -> Unit) {
    val making = remember { !prefs.hasPin }; var pin by remember { mutableStateOf("") }; var again by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    @Composable fun field(v: String, label: String, set: (String) -> Unit) = OutlinedTextField(v, { s -> set(s.filter { it in '0'..'9' }.take(12)) }, label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
    AlertDialog(onClose, title = { Text(if (making) "Choose a PIN" else "Enter your PIN") }, containerColor = Panel,
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (making) "$why Wytness asks for this PIN before deleting anything. It can’t be recovered, so pick one you’ll remember." else why)
            field(pin, "PIN") { pin = it }; if (making) field(again, "PIN again") { again = it }; msg?.let { Small(it, SoftRed) }
        } },
        confirmButton = { TextButton({
            if (making && pin.length < 4) msg = "Use at least 4 digits." else if (making && pin != again) msg = "The two PINs don’t match."
            else { busy = true; scope.launch { val e = withContext(Dispatchers.Default) { if (making) { prefs.setPin(pin); null } else prefs.checkPin(pin) }; busy = false; if (e == null) onOk() else msg = e } }
        }, enabled = !busy) { Text("Continue") } }, dismissButton = { TextButton(onClose) { Text("Cancel") } })
}

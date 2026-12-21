package com.wytness.app.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wytness.app.Contact
import com.wytness.app.Prefs
import com.wytness.app.capture.RecorderService
import com.wytness.app.capture.has
import com.wytness.app.rights.Rights
import com.wytness.app.storage.DriveAuth
import com.wytness.app.storage.Sync
import com.wytness.app.triggers.VolumeService
import java.io.File

@Composable fun Setup(prefs: Prefs, done: () -> Unit) {
    var step by remember { mutableIntStateOf(1) }
    fun next() { if (step == 5) { prefs.setupDone = true; done() } else step++ }
    BackHandler(step > 1) { step-- }
    key(step) { Column(Modifier.fillMaxSize()) { Box(Modifier.weight(1f)) { Page {
        Small("Step $step of 5")
        when (step) {
            1 -> { Text("Evidence nobody can quietly change.", style = MaterialTheme.typography.displaySmall); P("Wytness seals every few seconds of video the moment it’s filmed, so anyone can later check it’s untouched.")
                P("✓ Sealed on your phone, in its secure chip", Ink); P("✓ Stored on your phone and in your own Google Drive, never ours", Ink); P("✓ Free safety features, forever", Ink) }
            2 -> { H("Where do you live?"); P("This picks your right-to-record card. Where no lawyer has checked a card yet, Wytness says so instead of guessing."); CountryPicker(prefs) }
            3 -> { H("What Wytness needs, and why"); Permissions() }
            4 -> { H("Keep a copy off your phone"); P("If your phone is taken or smashed, footage already uploaded is safe. Wytness only sees the folder it creates."); DrivePart(prefs) }
            5 -> { H("Who should know, and how to start fast"); ContactsPart(prefs); VolumePart(prefs); Small("Tip: add the Wytness widget to your home screen for one-tap recording.") }
        }
    } }
    Column(Modifier.padding(20.dp, 8.dp)) {
        Main(if (step == 1) "Set up in 2 minutes" else if (step == 5) "Finish setup" else "Continue") { next() }
        if (step in 2..4) TextButton({ next() }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Skip for now") }
    } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun CountryPicker(prefs: Prefs) {
    val c = LocalContext.current; var open by remember { mutableStateOf(false) }; var code by remember { mutableStateOf(prefs.country) }; val card = Rights.get(c, code)
    ExposedDropdownMenuBox(open, { open = it }) {
        OutlinedTextField(card.name, {}, Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(), readOnly = true, label = { Text("Country") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
        ExposedDropdownMenu(open, { open = false }) { for (x in Rights.all(c)) DropdownMenuItem({ Text(x.name) }, { code = x.code; prefs.country = x.code; open = false }) }
    }
    Small(if (card.reviewed) "Reviewed by ${card.reviewedBy}, ${card.reviewedOn}" else "No lawyer has reviewed a card for ${card.name} yet, so the app shows a short, calm statement only.")
}

@Composable fun Permissions() {
    val c = LocalContext.current; var tick by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    val main = buildList { add(Manifest.permission.CAMERA); add(Manifest.permission.RECORD_AUDIO); add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION); if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS) }
    @Composable fun one(t: String, why: String, vararg p: String) = Box2 { Text((if (p.all { has(c, it) }) "✓ " else "") + t, style = MaterialTheme.typography.labelLarge); Small(why) }
    key(tick) {
        one("Camera and microphone", "To record. Only when you choose to.", Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        one("Precise location", "Sealed into each recording.", Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) one("Notifications", "Shows that recording is running.", Manifest.permission.POST_NOTIFICATIONS)
        if (!main.all { has(c, it) }) Second("Allow access") { ask.launch(main.toTypedArray()) }
        one("Text messages (optional)", "Lets Safety mode text your trusted contacts from your own number. Without it, you press send yourself.", Manifest.permission.SEND_SMS)
        if (!has(c, Manifest.permission.SEND_SMS)) Second("Allow texts") { ask.launch(arrayOf(Manifest.permission.SEND_SMS)) }
    }
}

@Composable fun DrivePart(prefs: Prefs) {
    val a = LocalActivity.current!!; var on by remember { mutableStateOf(prefs.driveOn) }; var msg by remember { mutableStateOf<String?>(null) }; var mobile by remember { mutableStateOf(prefs.mobileData) }
    fun set(ok: Boolean, why: String?) { on = ok; prefs.driveOn = ok; msg = if (ok) "Connected." else "Couldn’t connect. ${why ?: "Please try again."}"; if (ok) Sync.enqueue(a) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { set(it.resultCode == Activity.RESULT_OK && DriveAuth.finished(a, it.data), null) }
    if (on) Second("Turn off Drive uploads") { on = false; prefs.driveOn = false; msg = null }
    else Second("Connect Google Drive") { DriveAuth.connect(a, { ask.launch(IntentSenderRequest.Builder(it.intentSender).build()) }, ::set) }
    msg?.let { Small(it, Ink) }
    Toggle("Upload on mobile data", mobile) { mobile = it; prefs.mobileData = it; Sync.enqueue(a) }
    Small("A copy always stays on this phone until you delete it.")
}

@Composable fun ContactsPart(prefs: Prefs) {
    val c = LocalContext.current; var list by remember { mutableStateOf(prefs.contacts) }
    fun save(l: List<Contact>) { list = l; prefs.contacts = l }
    // The system picker hands over only the one number chosen, so no access to the address book is needed.
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.data?.let { u -> c.contentResolver.query(u, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use {
            if (it.moveToFirst()) { val n = Contact(it.getString(0) ?: "Contact", it.getString(1)); if (list.none { o -> o.phone == n.phone }) save(list + n) } } }
    }
    Box2 {
        H2("Trusted contacts"); Small("When you start Safety mode, they get a text with your location. If Drive is connected, it includes a link, and anyone who has that link can watch the video.")
        for (p in list) Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(p.name); Small(p.phone) }; TextButton({ save(list - p) }, Modifier.heightIn(min = 48.dp)) { Text("Remove") } }
        Second("Add trusted contact") { runCatching { pick.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) } }
    }
}

@Composable fun VolumePart(prefs: Prefs) {
    val c = LocalContext.current; var on by remember { mutableStateOf(false) }; var agreed by remember { mutableStateOf(prefs.volumeAgreed) }; val n by VolumeService.practice.collectAsState()
    LifecycleResumeEffect(Unit) { on = VolumeService.isOn(c); VolumeService.practice.value = 0; VolumeService.practising = true; onPauseOrDispose { VolumeService.practising = false } }
    Box2 {
        H2("Volume shortcut"); Text("Quickly press volume down 3 times to start recording, even when the phone is locked.")
        Small("This uses Android’s accessibility service. Wytness uses it only to notice the volume-down button. It can’t see your screen or what you type, and nothing about it is stored or sent.")
        if (!agreed || !on) {
            Second(if (agreed) "Open accessibility settings" else "I agree, turn it on") { prefs.volumeAgreed = true; agreed = true; if (!on) c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            if (agreed) { Small("Choose Installed apps, then Wytness volume shortcut. If it’s greyed out, open App info, tap ⋮ and choose “Allow restricted settings”."); Second("App info") { c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))) } }
        } else { Text(if (n >= 3) "✓ That’s it. You’re ready." else "Try it now: $n of 3. Nothing is recorded.", color = Teal); TextButton({ prefs.volumeAgreed = false; agreed = false }, Modifier.heightIn(min = 48.dp)) { Text("Turn off") } }
    }
}

@Composable fun SettingsScreen(prefs: Prefs, back: () -> Unit) {
    val c = LocalActivity.current!!; var wipe by remember { mutableStateOf(false) }; var note by remember { mutableStateOf<String?>(null) }
    Page(back) {
        H("Settings"); ContactsPart(prefs); VolumePart(prefs); H2("Google Drive"); DrivePart(prefs); H2("Region"); CountryPicker(prefs); H2("Access"); Permissions()
        H2("Your data"); Second("Delete everything on this phone", danger = true) { wipe = true }; note?.let { Small(it, Ink) }
        Small("Wytness has no servers. It never receives your footage, location or contacts.")
    }
    if (wipe) PinDialog(prefs, "This deletes every recording, contact and setting Wytness holds on this phone. Copies in Drive stay.", { wipe = false }) {
        wipe = false
        if (RecorderService.state.value.active) note = "Stop recording first."
        else { for (r in RecorderService.recordings(c).listFiles().orEmpty()) r.deleteRecursively(); File(c.filesDir, "uploads").deleteRecursively(); File(c.cacheDir, "share").deleteRecursively(); prefs.clear(); c.recreate() }
    }
}

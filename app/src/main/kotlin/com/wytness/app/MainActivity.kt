package com.wytness.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.wytness.app.ui.*

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge()
        ProcessCameraProvider.getInstance(this) // warms the camera up, so recording starts sooner
        val prefs = Prefs(this)
        setContent { WytnessTheme { App(prefs) } }
    }
}

@Composable private fun App(prefs: Prefs) {
    var setup by remember { mutableStateOf(!prefs.setupDone) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    BackHandler(!setup && screen != Screen.Home) { screen = if (screen is Screen.Detail) Screen.Library else Screen.Home }
    Scaffold(bottomBar = {
        if (!setup) NavigationBar(containerColor = Panel) {
            for ((s, t, i) in listOf(Triple(Screen.Home, "Record", "●"), Triple(Screen.Library, "Library", "▤")))
                NavigationBarItem(screen == s || (s == Screen.Library && screen is Screen.Detail), { screen = s }, { Text(i, Modifier.clearAndSetSemantics { }) }, label = { Text(t) })
        }
    }) { pad ->
        Box(Modifier.padding(pad).consumeWindowInsets(pad)) {
            if (setup) Setup(prefs) { setup = false }
            else when (val s = screen) {
                Screen.Home -> Home(prefs) { screen = it }
                Screen.Library -> Library(prefs) { screen = Screen.Detail(it) }
                Screen.Settings -> SettingsScreen(prefs) { screen = Screen.Home }
                is Screen.Detail -> Detail(s.recording, prefs) { screen = Screen.Library }
            }
        }
    }
}

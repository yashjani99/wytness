package com.wytness.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.camera.lifecycle.ProcessCameraProvider
import com.wytness.app.capture.RecorderService
import com.wytness.app.capture.has
import com.wytness.app.ui.RecordScreen
import com.wytness.app.ui.WytnessTheme

/** The recorder. Works over the lock screen and never shows anything else from the app there. */
class RecordActivity : ComponentActivity() {
    private var asked = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge()
        ProcessCameraProvider.getInstance(this) // warms the camera up, so recording starts sooner
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT < 27) window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        asked = b != null
        setContent { WytnessTheme { RecordScreen(onClose = ::finishAndRemoveTask) } }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); if (i.hasExtra(MODE)) { setIntent(i); asked = false } }

    // Android only lets the camera start while this screen is showing. It can resume twice when the
    // phone wakes, so start once per request.
    override fun onResume() {
        super.onResume()
        if (asked || !intent.hasExtra(MODE)) return
        asked = true
        if (!has(this, Manifest.permission.CAMERA)) { startActivity(Intent(this, MainActivity::class.java)); finish(); return }
        if (!RecorderService.state.value.active) RecorderService.start(this, intent.getStringExtra(MODE)!!, intent.getLongExtra(TAPPED, SystemClock.elapsedRealtime()))
    }

    companion object {
        const val MODE = "mode"; private const val TAPPED = "tapped"
        fun intent(c: Context, mode: String = "quick", stamp: Boolean = true) = Intent(c, RecordActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MODE, mode).apply { if (stamp) putExtra(TAPPED, SystemClock.elapsedRealtime()) }
    }
}

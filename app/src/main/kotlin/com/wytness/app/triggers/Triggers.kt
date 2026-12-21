package com.wytness.app.triggers

import android.accessibilityservice.AccessibilityService
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.widget.RemoteViews
import com.wytness.app.Prefs
import com.wytness.app.R
import com.wytness.app.RecordActivity
import com.wytness.app.capture.RecorderService
import kotlinx.coroutines.flow.MutableStateFlow

/** Counts quick presses. Three within the window is the signal. */
class TriplePress(private val windowMs: Long = 1500) {
    private val downs = ArrayDeque<Long>()
    /** Returns how many presses are in the current run; 3 means go, and starts a new run. */
    fun press(at: Long): Int { while (downs.isNotEmpty() && at - downs.first() > windowMs) downs.removeFirst(); downs.addLast(at); return downs.size.also { if (it >= 3) downs.clear() } }
}

/** Watches only the volume-down button. It cannot read the screen: that ability is never requested. */
class VolumeService : AccessibilityService() {
    private val presses = TriplePress()
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN || e.action != KeyEvent.ACTION_DOWN || e.repeatCount > 0 || !Prefs(this).volumeAgreed) return false
        val n = presses.press(e.eventTime)
        if (practising) { practice.value = n; return false }
        if (n >= 3 && !RecorderService.state.value.active) startActivity(RecordActivity.intent(this))
        return false
    }
    companion object {
        @Volatile var practising = false
        val practice = MutableStateFlow(0)
        fun isOn(c: Context) = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty().split(':').any { ComponentName.unflattenFromString(it) == ComponentName(c, VolumeService::class.java) }
    }
}

class RecordWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        val tap = PendingIntent.getActivity(c, 1, RecordActivity.intent(c, stamp = false), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        for (id in ids) m.updateAppWidget(id, RemoteViews(c.packageName, R.layout.widget).apply { setOnClickPendingIntent(R.id.record, tap) })
    }
}

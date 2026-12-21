package com.wytness.app.alerts

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.wytness.app.Contact
import com.wytness.app.Prefs
import com.wytness.app.R
import com.wytness.app.capture.RecorderService
import com.wytness.app.capture.has
import com.wytness.app.storage.Sync
import com.wytness.seal.GpsFix
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.UUID

/** Tells trusted contacts that a Safety recording has started. Texts come from the user's own phone. */
object Alerts {
    val status = MutableStateFlow<String?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun message(place: GpsFix?, link: String?) = buildString {
        append("I’ve started a safety recording with Wytness.")
        if (place != null) append(" I’m here: https://maps.google.com/?q=${place.lat},${place.lon}")
        if (link != null) append(" Video as it uploads: $link")
    }

    fun recordingStarted(c: Context, dir: File) {
        val people = Prefs(c).contacts
        status.value = null
        if (people.isEmpty()) { status.value = "No trusted contacts set"; return }
        scope.launch {
            // Give location and Drive a few seconds, but never hold the alert back for them.
            val link = async { if (Prefs(c).driveOn) withTimeoutOrNull(8000) { Sync.shareLink(c, dir) } else null }
            var place = RecorderService.lastFix(); val end = System.currentTimeMillis() + 6000
            while (place == null && System.currentTimeMillis() < end) { delay(500); place = RecorderService.lastFix() }
            deliver(c, people, message(place, link.await()))
        }
    }

    /** Says "sent" only once the phone network has taken every text. Anyone not reached is offered by notification. */
    private suspend fun deliver(c: Context, people: List<Contact>, text: String) = coroutineScope {
        status.value = "Sending text…"
        val missed = people.map { p -> async { p to (has(c, Manifest.permission.SEND_SMS) && runCatching { send(c, p.phone, text) }.onFailure { Log.w("Wytness", "sms", it) }.getOrDefault(false)) } }.awaitAll().filter { !it.second }.map { it.first }
        status.value = when {
            missed.isEmpty() -> "Text sent to ${people.size} contact${if (people.size == 1) "" else "s"}"
            missed.size == people.size -> "Text NOT sent. Tap the notification to send it"
            else -> "Text NOT sent to ${missed.joinToString { it.name }}. Tap the notification"
        }
        if (missed.isNotEmpty()) offer(c, missed, text)
    }

    /** True when the network accepted every part. No answer within 30 seconds counts as not sent. */
    private suspend fun send(c: Context, phone: String, text: String): Boolean {
        @Suppress("DEPRECATION") val sms = if (Build.VERSION.SDK_INT >= 31) c.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
        val parts = sms.divideMessage(text); val action = "com.wytness.app.SMS_SENT." + UUID.randomUUID()
        val done = CompletableDeferred<Boolean>(); var left = parts.size
        val answer = object : BroadcastReceiver() {
            override fun onReceive(x: Context, i: Intent) { if (resultCode != Activity.RESULT_OK) done.complete(false) else if (--left == 0) done.complete(true) }
        }
        ContextCompat.registerReceiver(c, answer, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            sms.sendMultipartTextMessage(phone, null, parts, ArrayList(parts.indices.map { PendingIntent.getBroadcast(c, it, Intent(action).setPackage(c.packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT) }), null)
            return withTimeoutOrNull(30_000) { done.await() } ?: false
        } finally { c.unregisterReceiver(answer) }
    }

    fun compose(people: List<Contact>, text: String) = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + people.joinToString(";") { Uri.encode(it.phone) })).putExtra("sms_body", text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun offer(c: Context, people: List<Contact>, text: String) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("alert", "Contact alerts", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(2, Notification.Builder(c, "alert").setSmallIcon(R.drawable.ic_notify).setContentTitle("Text your trusted contacts").setContentText("Tap, then press send").setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(c, 2, compose(people, text), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
    }
}

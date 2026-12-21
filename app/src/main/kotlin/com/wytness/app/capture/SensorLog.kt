package com.wytness.app.capture

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.*
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import com.wytness.seal.GpsFix
import java.util.Locale
import kotlin.math.abs

/** Motion and location notes kept beside the video. Lines are handed over piece by piece. */
class SensorLog(context: Context, private val handler: Handler, private val location: Boolean) : SensorEventListener, LocationListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val places = context.getSystemService(LocationManager::class.java)
    private val lines = StringBuilder()
    private val began = SystemClock.elapsedRealtime()
    @Volatile private var last: Location? = null
    /** How the phone is held, for the video's rotation flag. */
    @Volatile var rotation = 0; private set

    @SuppressLint("MissingPermission")
    fun start() {
        for (t in intArrayOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE)) sensors.getDefaultSensor(t)?.let { sensors.registerListener(this, it, 50_000, handler) }
        if (!location) return
        val wanted = buildList { add(LocationManager.GPS_PROVIDER); add(LocationManager.NETWORK_PROVIDER); if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER) }
        for (p in wanted) runCatching { if (p in places.allProviders) places.requestLocationUpdates(p, 1000L, 0f, this, handler.looper) }
    }
    fun stop() { sensors.unregisterListener(this); runCatching { places.removeUpdates(this) } }

    private fun add(s: String) = synchronized(lines) { lines.append("{\"t\":").append(SystemClock.elapsedRealtime() - began).append(',').append(s).append("}\n"); Unit }
    private fun f(v: Float) = String.format(Locale.ROOT, "%.3f", v)

    override fun onSensorChanged(e: SensorEvent) {
        val v = e.values; val accel = e.sensor.type == Sensor.TYPE_ACCELEROMETER
        add("\"${if (accel) "accel" else "gyro"}\":[${f(v[0])},${f(v[1])},${f(v[2])}]")
        if (accel && maxOf(abs(v[0]), abs(v[1])) > 6f && abs(abs(v[0]) - abs(v[1])) > 2f)
            rotation = if (abs(v[1]) > abs(v[0])) (if (v[1] > 0) 0 else 180) else (if (v[0] > 0) 270 else 90)
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    override fun onProviderDisabled(p: String) {}
    override fun onProviderEnabled(p: String) {}
    @Deprecated("needed on Android 8 and 9") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}

    override fun onLocationChanged(l: Location) {
        val old = last
        if (old == null || l.elapsedRealtimeNanos - old.elapsedRealtimeNanos > 10_000_000_000L || l.accuracy <= old.accuracy * 1.5f) last = l
        add(String.format(Locale.ROOT, "\"gps\":[%.6f,%.6f],\"accuracy_m\":%.0f,\"speed\":%.1f,\"utc_ms\":%d,\"provider\":\"%s\"%s", l.latitude, l.longitude, l.accuracy, l.speed, l.time, (l.provider ?: "").filter { it.isLetter() }, if (mock(l)) ",\"simulated\":true" else ""))
    }

    fun take(): String = synchronized(lines) { lines.toString().also { lines.setLength(0) } }
    fun fix(): GpsFix? = last?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 30_000_000_000L }?.let {
        GpsFix(String.format(Locale.ROOT, "%.6f", it.latitude), String.format(Locale.ROOT, "%.6f", it.longitude), it.accuracy.toInt(), mock(it))
    }
    @Suppress("DEPRECATION") private fun mock(l: Location) = if (Build.VERSION.SDK_INT >= 31) l.isMock else l.isFromMockProvider
}

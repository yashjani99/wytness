package com.wytness.app.modes

import android.content.Context
import com.wytness.seal.CanonicalJson

data class Mode(val id: String, val name: String, val about: String, val steps: List<String>, val alerts: Boolean, val soundNotice: Boolean)

/** A mode is only settings from assets/modes.json. Adding one needs no new code. */
object Modes {
    @Volatile private var cached: List<Mode>? = null
    fun all(c: Context) = cached ?: parse(c.assets.open("modes.json").bufferedReader().use { it.readText() }).also { cached = it }
    fun get(c: Context, id: String) = all(c).firstOrNull { it.id == id } ?: all(c).first()
    @Suppress("UNCHECKED_CAST")
    fun parse(json: String) = (CanonicalJson.parse(json) as List<Map<String, Any?>>).map { Mode(it["id"] as String, it["name"] as String, it["about"] as String, it["steps"] as List<String>, it["alerts"] as Boolean, it["sound_notice"] as Boolean) }
}

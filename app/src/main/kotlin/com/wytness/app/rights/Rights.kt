package com.wytness.app.rights

import android.content.Context
import com.wytness.seal.CanonicalJson

data class Card(val code: String, val name: String, val reviewedBy: String?, val reviewedOn: String?, val title: String?, val basis: List<String>, val limits: String?) {
    /** Legal wording appears only after a named person has reviewed it. */
    val reviewed get() = !reviewedBy.isNullOrBlank() && !reviewedOn.isNullOrBlank() && !title.isNullOrBlank()
}

object Rights {
    const val CONDUCT = "I am recording this interaction. I will not interfere, and I will follow lawful directions."
    const val CONDUCT_FR = "J’enregistre cette interaction. Je ne vais pas intervenir et je suivrai les directives légales."
    @Volatile private var cached: List<Card>? = null
    fun all(c: Context) = cached ?: parse(c.assets.open("rights.json").bufferedReader().use { it.readText() }).also { cached = it }
    fun get(c: Context, code: String) = all(c).firstOrNull { it.code == code } ?: all(c).last()
    @Suppress("UNCHECKED_CAST")
    fun parse(json: String) = ((CanonicalJson.parse(json) as Map<String, Any?>)["cards"] as List<Map<String, Any?>>).map { Card(it["code"] as String, it["name"] as String, it["reviewed_by"] as String?, it["reviewed_on"] as String?, it["title"] as String?, it["basis"] as List<String>, it["limits"] as String?) }
}

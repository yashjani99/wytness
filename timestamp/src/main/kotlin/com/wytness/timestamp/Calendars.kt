package com.wytness.timestamp

import java.net.HttpURLConnection
import java.net.URI
import java.security.SecureRandom

fun interface Http { /** Returns the body, or null when not available. */ fun call(method: String, url: String, body: ByteArray?): ByteArray? }

/** Sends only salted hashes to free public calendars, and later collects the Bitcoin proof. */
class Calendars(private val http: Http = RealHttp, private val urls: List<String> = DEFAULT) {
    fun submit(digest: ByteArray): ByteArray? {
        val root = Node(digest)
        // The random salt means calendars cannot recognise a hash even if they later see the recording.
        val salt = Op(Op.APPEND, ByteArray(16).also { SecureRandom().nextBytes(it) })
        val salted = Node(salt.apply(digest)); val hash = Op(Op.SHA256)
        val sent = hash.apply(salted.msg)
        val target = Node(sent)
        for (u in urls) runCatching { http.call("POST", "$u/digest", sent)?.let { merge(target, Receipt.readTree(it, sent)) } }
        if (target.steps.isEmpty() && target.attestations.isEmpty()) return null
        root.steps += salt to salted; salted.steps += hash to target
        return Receipt.write(root)
    }

    /** Returns an improved receipt, or null if nothing new is available yet. */
    fun upgrade(receipt: ByteArray): ByteArray? {
        val root = Receipt.read(receipt)
        if (Receipt.isConfirmed(root)) return null
        var changed = false
        for ((node, a) in Receipt.attestations(root)) {
            if (a !is Pending || a.url !in TRUSTED) continue
            val more = runCatching { http.call("GET", "${a.url}/timestamp/${node.msg.joinToString("") { "%02x".format(it) }}", null)?.let { Receipt.readTree(it, node.msg) } }.getOrNull() ?: continue
            if (!Receipt.isConfirmed(more)) continue
            node.attestations.remove(a); merge(node, more); changed = true
        }
        return if (changed) Receipt.write(root) else null
    }

    private fun merge(into: Node, from: Node) { into.attestations += from.attestations; into.steps += from.steps }

    companion object {
        val DEFAULT = listOf("https://alice.btc.calendar.opentimestamps.org", "https://bob.btc.calendar.opentimestamps.org", "https://finney.calendar.eternitywall.com")
        /** Never fetch an address just because a receipt says so. */
        private val TRUSTED = DEFAULT.toSet()
    }
}

object RealHttp : Http {
    override fun call(method: String, url: String, body: ByteArray?): ByteArray? {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = 10_000; c.readTimeout = 10_000
            c.setRequestProperty("Accept", "application/vnd.opentimestamps.v1")
            c.setRequestProperty("User-Agent", "timestamp-client")
            if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded"); c.outputStream.use { it.write(body) } }
            if (c.responseCode != 200) return null
            return c.inputStream.use { s -> val out = java.io.ByteArrayOutputStream(); val b = ByteArray(4096); while (true) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n); if (out.size() > 100_000) return null }; out.toByteArray() }
        } finally { c.disconnect() }
    }
}

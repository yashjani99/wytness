package com.wytness.timestamp

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class TimestampTest {
    private val digest = sha256("hello".toByteArray())
    private val url = Calendars.DEFAULT[0]
    /** A bare tree as a calendar would send it. */
    private fun tree(msg: ByteArray, a: Attestation): ByteArray = Receipt.write(Node(msg.copyOf(32)).also { it.attestations += a }).drop(32 + 1 + 32).toByteArray()

    @Test fun `submit then upgrade`() {
        var posted: ByteArray? = null
        val c = Calendars({ m, u, b -> if (m == "POST" && u.startsWith(url)) { posted = b; tree(b!!, Pending(url)) } else if (m == "GET") tree(posted!!, Bitcoin(123456)) else null })
        val r = c.submit(digest)!!
        assertFalse(posted!!.contentEquals(digest))
        assertArrayEquals(digest, Receipt.read(r).msg); assertFalse(Receipt.isConfirmed(Receipt.read(r)))
        val up = c.upgrade(r)!!
        assertEquals(Bitcoin(123456), Receipt.attestations(Receipt.read(up)).single().second)
        assertNull(c.upgrade(up))
    }
    @Test fun `offline gives nothing`() = assertNull(Calendars({ _, _, _ -> null }).submit(digest))
    @Test fun `junk from a calendar is ignored`() = assertNull(Calendars({ _, _, _ -> ByteArray(50) { 7 } }).submit(digest))
    @Test fun `never contacts an address named only in a receipt`() {
        val r = Receipt.write(Node(digest).also { it.attestations += Pending("https://evil.example") })
        assertNull(Calendars({ _, _, _ -> fail("contacted"); null }).upgrade(r))
    }
    @Test fun `cut short receipts are refused`() {
        val r = Receipt.write(Node(digest).also { it.attestations += Bitcoin(5) })
        for (n in 0 until r.size) assertThrows(IllegalArgumentException::class.java) { Receipt.read(r.copyOf(n)) }
    }
    @Test fun `live calendar`() {
        assumeTrue(System.getenv("WYTNESS_LIVE") == "1")
        val d = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val r = Calendars().submit(d); assertNotNull(r)
        assertTrue(Receipt.attestations(Receipt.read(r!!)).any { it.second is Pending })
        File("build/live.ots").writeBytes(r); File("build/live.bin").writeBytes(d)
    }
}

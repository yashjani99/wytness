package com.wytness.app

import com.wytness.app.alerts.Alerts
import com.wytness.app.modes.Modes
import com.wytness.app.rights.Rights
import com.wytness.app.triggers.TriplePress
import com.wytness.seal.GpsFix
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ContentTest {
    private fun asset(n: String) = File("src/main/assets/$n").readText()
    @Test fun `ten modes, unique, only safety texts people`() { val m = Modes.parse(asset("modes.json")); assertEquals(10, m.map { it.id }.toSet().size); assertEquals("quick", m[0].id); assertEquals(listOf("safety"), m.filter { it.alerts }.map { it.id }) }
    @Test fun `no legal wording without a named review`() { for (c in Rights.parse(asset("rights.json"))) if (!c.reviewed) { assertNull(c.name, c.title); assertTrue(c.basis.isEmpty()) } }
    @Test fun `card needs both reviewer and date`() { val c = Rights.parse(asset("rights.json"))[0].copy(title = "x", reviewedBy = "A"); assertFalse(c.reviewed); assertTrue(c.copy(reviewedOn = "2027-01-01").reviewed) }
    @Test fun `three quick presses`() { val t = TriplePress(); assertEquals(listOf(1, 2, 3, 1), listOf(0L, 400, 800, 900).map(t::press)); val u = TriplePress(); assertEquals(listOf(1, 2, 2, 2), listOf(0L, 1000, 2000, 3000).map(u::press)) }
    @Test fun `alert text`() { assertEquals("I’ve started a safety recording with Wytness.", Alerts.message(null, null)); assertTrue("q=1.0,2.0" in Alerts.message(GpsFix("1.0", "2.0", 5), "L")) }
    @Test fun `never promises court or official status`() {
        val bad = Regex("court-admissible|admissible in court|official recording|legally binding", RegexOption.IGNORE_CASE)
        for (f in File("src/main").walk().filter { it.extension in setOf("kt", "xml", "json") }) assertFalse(f.path, bad.containsMatchIn(f.readText()))
    }
}

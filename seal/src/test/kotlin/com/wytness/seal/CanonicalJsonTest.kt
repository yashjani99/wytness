package com.wytness.seal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CanonicalJsonTest {
    @Test fun `sorts keys and drops whitespace`() =
        assertEquals("""{"a":[true,null,"x"],"b":-7}""",
            CanonicalJson.write(mapOf("b" to -7, "a" to listOf(true, null, "x"))))

    @Test fun `escapes only what it must`() =
        assertEquals("\"\\\"\\\\\\n\\u0001/é\u2028\"", CanonicalJson.write("\"\\\n\u0001/é\u2028"))

    @Test fun `refuses floating point and unsafe integers`() {
        assertThrows(IllegalArgumentException::class.java) { CanonicalJson.write(1.5) }
        assertThrows(IllegalArgumentException::class.java) { CanonicalJson.write(1L shl 53) }
    }

    @Test fun `round trips`() {
        val s = """{"a":{"b":[1,2,"q\"\\ é"]},"c":false,"d":null}"""
        assertEquals(s, CanonicalJson.write(CanonicalJson.parse(s)))
    }

    @Test fun `parser rejects ambiguity`() {
        for (bad in listOf("""{"a":1,"a":2}""", "{\"a\":1.0}", "{\"a\":01}", "[1,]", "{} x", "\"\u0001\"", "", "1e3", "\"\\ud800\""))
            assertThrows(bad, IllegalArgumentException::class.java) { CanonicalJson.parse(bad) }
    }

    @Test fun `parser limits nesting`() {
        assertThrows(IllegalArgumentException::class.java) { CanonicalJson.parse("[".repeat(5000)) }
    }
}

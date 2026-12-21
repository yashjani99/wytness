package com.wytness.seal

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Writes the shared sample recording once (WYTNESS_VECTORS=write), and always checks it still verifies. */
class VectorsTest {
    private val root = File(System.getProperty("wytness.vectors"))

    @Test fun `write sample`() {
        assumeTrue(System.getenv("WYTNESS_VECTORS") == "write")
        File(root, "good").apply { deleteRecursively() }.let { TestRecordings.make(it, 3, true) }
    }
    @Test fun `committed sample still verifies`() {
        val good = File(root, "good"); assumeTrue(good.exists())
        assertEquals(Verdict.INTACT, Verifier.verify(good).verdict)
    }
}

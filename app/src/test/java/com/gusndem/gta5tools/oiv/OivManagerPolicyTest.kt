package com.gusndem.gta5tools.oiv

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class OivManagerPolicyTest {
    @Test fun restoreAllUsesLifo() {
        val attempted = mutableListOf<String>()
        val outcome = OivManagerPolicy.restoreNewestFirst(listOf("a", "b", "c")) { attempted.add(it) }
        assertEquals(listOf("c", "b", "a"), attempted)
        assertEquals(3, outcome.completed)
        assertEquals(3, outcome.total)
        assertNull(outcome.failedId)
    }

    @Test fun restoreAllStopsOnFirstFailureAndDoesNotTouchOlderLayers() {
        val attempted = mutableListOf<String>()
        val outcome = OivManagerPolicy.restoreNewestFirst(listOf("a", "b", "c")) {
            attempted.add(it)
            if (it == "b") error("changed archive")
        }
        assertEquals(listOf("c", "b"), attempted)
        assertEquals(1, outcome.completed)
        assertEquals(3, outcome.total)
        assertEquals("b", outcome.failedId)
        assertEquals("changed archive", outcome.error)
    }

    @Test fun restoreAllRejectsAmbiguousSnapshot() {
        try {
            OivManagerPolicy.restoreNewestFirst(listOf("a", "a")) { fail("duplicate layer invoked") }
            fail("duplicate snapshot accepted")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun onlyOldestRestoreLayerCanBecomePermanent() {
        assertTrue(OivManagerPolicy.canMakePermanent(listOf("a", "b", "c"), "a"))
        assertFalse(OivManagerPolicy.canMakePermanent(listOf("a", "b", "c"), "c"))
        assertFalse(OivManagerPolicy.canMakePermanent(listOf("a", "b", "c"), "b"))
        assertTrue(OivManagerPolicy.canMakePermanent(listOf("b", "c"), "b"))
        assertTrue(OivManagerPolicy.canMakePermanent(listOf("c"), "c"))
        assertFalse(OivManagerPolicy.canMakePermanent(emptyList(), "c"))
        assertFalse(OivManagerPolicy.canMakePermanent(listOf("a", "a"), "a"))
    }

    @Test fun retainedSizeCountsLocalFilesAndUnknownTotalsStayUnknown() {
        val root = java.nio.file.Files.createTempDirectory("oiv-size-test").toFile()
        try {
            File(root, "entry.json").writeBytes(ByteArray(13))
            val backup = File(root, "backup").apply { mkdirs() }
            File(backup, "original.bin").writeBytes(ByteArray(100))
            File(backup, "manifest.json").writeBytes(ByteArray(27))
            assertEquals(140L, OivManagerPolicy.retainedBytes(root) ?: -1L)
            assertEquals(150L, OivManagerPolicy.totalBytes(listOf(140L, 10L)) ?: -1L)
            assertEquals(0L, OivManagerPolicy.totalBytes(emptyList()) ?: -1L)
            assertNull(OivManagerPolicy.totalBytes(listOf(140L, null)))
            assertNull(OivManagerPolicy.totalBytes(listOf(Long.MAX_VALUE, 1L)))
            assertNull(OivManagerPolicy.retainedBytes(File(root, "missing")))
        } finally { root.deleteRecursively() }
    }
}

package com.gusndem.gta5tools.oiv

import org.junit.Assert.*
import org.junit.Test

class OivStackPolicyTest {
    @Test fun newestOwnerWinsForSharedArchive() {
        val a = OivStackPolicy.Layer("a", setOf("androidi.rpf", "update.rpf"))
        val b = OivStackPolicy.Layer("b", setOf("androidi.rpf"))
        val c = OivStackPolicy.Layer("c", setOf("other.rpf"))
        assertEquals(mapOf("androidi.rpf" to "b", "update.rpf" to "a", "other.rpf" to "c"),
            OivStackPolicy.latestOwners(listOf(a, b, c)))
        assertEquals("a", OivStackPolicy.latestOwners(listOf(a))["androidi.rpf"])
    }

    @Test fun overlapRequiresExactRestoration() {
        val layers = listOf(OivStackPolicy.Layer("first", setOf("archive-a", "archive-b")))
        val overlap = OivStackPolicy.overlapping(setOf("archive-b", "archive-c"), layers)
        assertEquals(setOf("archive-b"), overlap)
        assertFalse(OivStackPolicy.allowFileOnlyRestore(overlap))
        val disjoint = OivStackPolicy.overlapping(setOf("archive-c"), layers)
        assertTrue(OivStackPolicy.allowFileOnlyRestore(disjoint))
    }

    @Test fun targetConflictHintNormalizesCaseAndAndroidAlias() {
        assertEquals("android/levels/trees.rpf", OivStackPolicy.normalizedPath("X64/Levels/Trees.RPF"))
        assertEquals("android/levels/trees.rpf", OivStackPolicy.normalizedPath("android/levels/trees.rpf"))
        assertNotEquals(OivStackPolicy.normalizedPath("x64foo/trees.rpf"),
            OivStackPolicy.normalizedPath("android/trees.rpf"))
    }
}

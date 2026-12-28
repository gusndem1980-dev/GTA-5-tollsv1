package com.gusndem.gta5tools.oiv

import org.junit.Assert.*
import org.junit.Test

class OivDirectorySelectionTest {
    private class Fixture {
        var saved: String? = null
        var activeRoot: String? = null
        var permissionAvailable = true
        var folderAvailable = true
        var acceptWrite = true
        val events = mutableListOf<String>()
        fun open() = OivDirectorySelection(
            read = { saved },
            write = { root: String ->
                events.add("save:$root")
                if (acceptWrite) saved = root
                acceptWrite
            },
            checkStack = { root: String ->
                events.add("stack:$root")
                require(activeRoot == null || activeRoot == root) { "different active root" }
            },
            takePermission = { root: String ->
                events.add("grant:$root")
                require(permissionAvailable) { "no permission" }
            },
            checkAccess = { root: String ->
                events.add("access:$root")
                require(permissionAvailable && folderAvailable) { "folder unavailable" }
            })
    }

    @Test fun selectOnceReusesSavedDirectoryWithoutRequestingNewPermission() {
        val fixture = Fixture()
        assertNull(fixture.open().restore())
        assertEquals("root-a", fixture.open().select("root-a"))
        assertEquals(listOf("stack:root-a", "grant:root-a", "access:root-a", "save:root-a"), fixture.events)
        fixture.events.clear()
        assertEquals("root-a", fixture.open().restore())
        assertEquals(listOf("stack:root-a", "access:root-a"), fixture.events)
    }

    @Test fun changeRootOnlyWhenNoOtherRootHasActivePackages() {
        val fixture = Fixture()
        fixture.open().select("root-a")
        fixture.activeRoot = "root-a"
        fixture.events.clear()
        try { fixture.open().select("root-b"); fail("Different root accepted") }
        catch (_: IllegalArgumentException) { }
        assertEquals("root-a", fixture.saved)
        assertEquals(listOf("stack:root-b"), fixture.events)

        // Reselecting the same folder is permitted, e.g. to renew its grant.
        assertEquals("root-a", fixture.open().select("root-a"))
        fixture.activeRoot = null
        assertEquals("root-b", fixture.open().select("root-b"))
        assertEquals("root-b", fixture.open().restore())
    }

    @Test fun unavailableSelectionNeverReplacesSavedRoot() {
        val fixture = Fixture()
        fixture.open().select("root-a")
        fixture.folderAvailable = false
        fixture.events.clear()
        try { fixture.open().select("root-b"); fail("Unavailable folder accepted") }
        catch (_: IllegalArgumentException) { }
        assertEquals("root-a", fixture.saved)
        assertFalse("save:root-b" in fixture.events)

        fixture.events.clear()
        try { fixture.open().restore(); fail("Unavailable saved folder reused") }
        catch (_: IllegalArgumentException) { }
        assertEquals("root-a", fixture.saved)
        assertEquals(listOf("stack:root-a", "access:root-a"), fixture.events)
    }

    @Test fun revokedGrantAndFailedPreferenceWriteAreNotTreatedAsSuccessful() {
        val fixture = Fixture()
        fixture.open().select("root-a")
        fixture.permissionAvailable = false
        try { fixture.open().restore(); fail("Revoked grant reused") }
        catch (_: IllegalArgumentException) { }
        try { fixture.open().select("root-b"); fail("Grant failure accepted") }
        catch (_: IllegalArgumentException) { }
        assertEquals("root-a", fixture.saved)
        fixture.permissionAvailable = true
        fixture.acceptWrite = false
        try { fixture.open().select("root-b"); fail("Preference save failure accepted") }
        catch (_: IllegalArgumentException) { }
        assertEquals("root-a", fixture.saved)
    }

    @Test fun wrongSavedRootIsRejectedAgainstExistingStackBeforeAccessCheck() {
        val fixture = Fixture()
        fixture.saved = "root-a"
        fixture.activeRoot = "root-b"
        try { fixture.open().restore(); fail("Mismatched root accepted") }
        catch (_: IllegalArgumentException) { }
        assertEquals(listOf("stack:root-a"), fixture.events)
        assertEquals("root-a", fixture.saved)
    }
}

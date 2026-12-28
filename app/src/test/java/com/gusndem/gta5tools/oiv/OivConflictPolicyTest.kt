package com.gusndem.gta5tools.oiv

import org.junit.Assert.*
import org.junit.Test

class OivConflictPolicyTest {
    private val a = "provider\u0000archive-a"
    private val b = "provider\u0000archive-b"
    private fun target(index: Int, archive: String, chain: List<String>, kind: OivConflictPolicy.Kind =
        OivConflictPolicy.Kind.REPLACE): OivConflictPolicy.Target =
        OivConflictPolicy.Target(index, chain.joinToString(" → "), archive,
            OivConflictPolicy.key(archive, chain), OivConflictPolicy.key(archive, chain, true), kind)

    @Test fun addOrReplaceIsBasedOnActualExistence() {
        assertEquals(OivConflictPolicy.Kind.ADD, OivConflictPolicy.classify(false, true))
        assertEquals(OivConflictPolicy.Kind.REPLACE, OivConflictPolicy.classify(true, true))
        assertEquals(OivConflictPolicy.Kind.REPLACE, OivConflictPolicy.classify(true, false))
        assertEquals(OivConflictPolicy.Kind.BLOCKED, OivConflictPolicy.classify(false, false))
    }

    @Test fun exactConflictsListNewestOwnersButNotOtherLeavesOrArchives() {
        val same = target(0, a, listOf("trees.rpf", "oak.ytd"))
        val other = target(1, a, listOf("trees.rpf", "pine.ytd"))
        val different = target(2, b, listOf("trees.rpf", "oak.ytd"))
        val older = OivConflictPolicy.History("A", "Mod A", setOf(a), setOf(same.exactKey!!), null)
        val newer = OivConflictPolicy.History("B", "Mod B", setOf(a), setOf(same.exactKey!!), null)
        val report = OivConflictPolicy.inspect(listOf(same, other, different), listOf(older, newer))
        assertEquals(1, report.conflictCount)
        assertEquals(1, report.sharedArchives)
        assertEquals(listOf("B", "A"), report.rows[0].matches.map { it.id })
        assertTrue(report.rows[0].matches.all { it.exact })
        assertTrue(report.rows[1].matches.isEmpty())
        assertTrue(report.rows[2].matches.isEmpty())
    }

    @Test fun caseInsensitiveExactKeysButAliasesOnlyForLegacyHints() {
        val android = target(0, a, listOf("android/trees.rpf", "Oak.YTD"))
        val x64 = target(0, a, listOf("x64/trees.rpf", "oak.ytd"))
        assertNotEquals(android.exactKey, x64.exactKey)
        assertEquals(android.aliasKey, x64.aliasKey)
        val v4 = OivConflictPolicy.History("v4", "Exact", setOf(a), setOf(x64.exactKey!!), setOf(x64.aliasKey))
        val v3 = OivConflictPolicy.History("v3", "Legacy alias", setOf(a), null, setOf(x64.aliasKey))
        val unknown = OivConflictPolicy.History("legacy", "Old backup", setOf(a), null, null)
        val report = OivConflictPolicy.inspect(listOf(android), listOf(v4, v3, unknown))
        assertEquals(listOf("Old backup"), report.unknownMods)
        assertEquals(listOf(OivConflictPolicy.Match("v3", "Legacy alias", false)), report.rows.single().matches)
        assertEquals(android.exactKey, target(0, a, listOf("ANDROID/TREES.RPF", "OAK.YTD")).exactKey)
    }

    @Test fun duplicateResolvedTargetsAndMissingReplaceAreBlocked() {
        val one = target(0, a, listOf("trees.rpf", "oak.ytd"))
        val duplicate = one.copy(index = 1, destination = "alias path")
        val missing = target(2, a, listOf("trees.rpf", "missing.ytd"), OivConflictPolicy.Kind.BLOCKED)
        val report = OivConflictPolicy.inspect(listOf(one, duplicate, missing), emptyList())
        assertTrue(report.blocked)
        assertTrue(report.rows.all { it.target.kind == OivConflictPolicy.Kind.BLOCKED })
    }
    @Test fun fileDirectoryAndNestedArchiveCollisionsAreBlocked() {
        val file = target(0, a, listOf("trees.rpf", "new"), OivConflictPolicy.Kind.ADD)
        val child = target(1, a, listOf("trees.rpf", "NEW/deep/item"), OivConflictPolicy.Kind.ADD)
        val unrelated = target(2, a, listOf("other.rpf", "new/deep/item"))
        val otherArchive = target(3, b, listOf("trees.rpf", "new/deep/item"))
        val report = OivConflictPolicy.inspect(listOf(file, child, unrelated, otherArchive), emptyList())
        assertEquals(listOf(OivConflictPolicy.Kind.BLOCKED, OivConflictPolicy.Kind.BLOCKED,
            OivConflictPolicy.Kind.REPLACE, OivConflictPolicy.Kind.REPLACE), report.rows.map { it.target.kind })
        val entireChild = target(4, a, listOf("trees.rpf"))
        assertTrue(OivConflictPolicy.inspect(listOf(entireChild, file), emptyList()).rows.all {
            it.target.kind == OivConflictPolicy.Kind.BLOCKED
        })
    }
}

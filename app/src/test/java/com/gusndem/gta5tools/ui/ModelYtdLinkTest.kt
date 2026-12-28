package com.gusndem.gta5tools.ui

import com.gusndem.gta5tools.rpfeditor.ModelFileKind
import com.gusndem.gta5tools.rpfeditor.Rpf7Entry
import com.gusndem.gta5tools.rpfeditor.RpfEntryKind
import org.junit.Assert.*
import org.junit.Test

class ModelYtdLinkTest {
    private fun resource(name: String, path: String = "props", index: Int = 1,
                         offset: Long = 512, encrypted: Boolean = false) =
        Rpf7Entry(index, name, RpfEntryKind.RESOURCE, path = path, dataOffset = offset,
            storedSize = 1024, encrypted = encrypted)

    @Test fun resolvesFreshEntriesAfterRebuildNotOldIndicesOrOffsets() {
        val original = resource("tree.ydr")
        val originalYtd = resource("tree.ytd", index = 2)
        val target = ModelYtdReturnTarget("content://root/one", listOf("levels/props.rpf"),
            original.displayPath, ModelFileKind.YDR, originalYtd.displayPath, "leaves")
        val rebuilt = resource("tree.ydr", index = 11, offset = 8192)
        val rebuiltYtd = resource("tree.ytd", index = 12, offset = 16384)
        val entries = listOf(rebuilt, rebuiltYtd)
        assertTrue(target.matchesContext("content://root/one", listOf("levels/props.rpf")))
        assertFalse(target.matchesContext("content://root/two", listOf("levels/props.rpf")))
        assertFalse(target.matchesContext("content://root/one", listOf("other/props.rpf")))
        assertSame(rebuilt, target.resolveModel(entries))
        assertSame(rebuiltYtd, target.resolvePair(entries))
        assertEquals(8192L, target.resolveModel(entries)?.dataOffset)
        assertEquals(16384L, target.resolvePair(entries)?.dataOffset)
    }

    @Test fun rejectsAmbiguousEncryptedWrongDirectoryAndWrongType() {
        val model = resource("car_hi.yft")
        val pair = resource("car.ytd")
        val target = ModelYtdReturnTarget("root", emptyList(), model.displayPath, ModelFileKind.YFT,
            pair.displayPath, null)
        assertSame(pair, target.resolvePair(listOf(model, pair)))
        assertNull(target.resolvePair(listOf(model, pair, pair.copy(index = 9))))
        assertNull(target.resolvePair(listOf(model, pair, pair.copy(name = "CAR.YTD"))))
        assertNull(target.resolvePair(listOf(model, pair.copy(encrypted = true))))
        assertNull(target.resolvePair(listOf(model, pair.copy(path = "different"))))
        assertNull(target.resolvePair(listOf(model, pair.copy(kind = RpfEntryKind.BINARY))))
        assertNull(target.resolveModel(listOf(model.copy(encrypted = true), pair)))
        assertNull(target.copy(modelKind = ModelFileKind.YDR).resolveModel(listOf(model, pair)))
    }

    @Test fun listsOnlyNamedSameDirectoryCompanionsInAliasOrder() {
        val model = resource("car_hi.yft")
        val exact = resource("car_hi.ytd")
        val base = resource("car.ytd")
        val high = resource("car+hi.ytd")
        val shared = resource("vehshare.ytd")
        val wrongDir = resource("car.ytd", path = "other")
        assertEquals(listOf(exact, base, high), ModelYtdLink.companions(
            listOf(model, high, base, wrongDir, exact, shared), model))
    }

    @Test fun pendingPathChangesAndTextureFilterAreConservative() {
        assertTrue(ModelYtdLink.affectedBy("props/tree.ydr", listOf("PROPS")))
        assertTrue(ModelYtdLink.affectedBy("props/tree.ydr", listOf("props/tree.ydr")))
        assertFalse(ModelYtdLink.affectedBy("props/tree.ydr", listOf("props2", "props/tree.ytd")))
        assertEquals("Bark_DIFF", ModelYtdLink.suggestedFilter("bark_diff", listOf("Bark_DIFF", "bark_normal")))
        assertEquals("", ModelYtdLink.suggestedFilter("bark", listOf("Bark_DIFF")))
        assertEquals("", ModelYtdLink.suggestedFilter(null, listOf("Bark_DIFF")))
    }
}

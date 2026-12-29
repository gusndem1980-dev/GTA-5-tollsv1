package com.gusndem.gta5tools.rpfeditor

import org.junit.Assert.assertEquals
import org.junit.Test

class RpfEntrySorterTest {
    @Test
    fun nameSortKeepsFoldersFirstAndUsesAlphabeticalOrder() {
        val input = listOf(
            RpfEntrySortKey("zeta.ytd", false, 100),
            RpfEntrySortKey("folder-b", true, 0),
            RpfEntrySortKey("Alpha.ytd", false, 10),
            RpfEntrySortKey("folder-a", true, 0)
        )

        val result = RpfEntrySorter.sort(input, RpfEntrySortOrder.NAME_ASC) { it }

        assertEquals(
            listOf("folder-a", "folder-b", "Alpha.ytd", "zeta.ytd"),
            result.map { it.name }
        )
    }

    @Test
    fun sizeDescendingSortsLargestFileFirstAndUsesNameForTies() {
        val input = listOf(
            RpfEntrySortKey("small.ytd", false, 10),
            RpfEntrySortKey("folder-z", true, 0),
            RpfEntrySortKey("large-b.ytd", false, 100),
            RpfEntrySortKey("large-a.ytd", false, 100),
            RpfEntrySortKey("folder-a", true, 0)
        )

        val result = RpfEntrySorter.sort(input, RpfEntrySortOrder.SIZE_DESC) { it }

        assertEquals(
            listOf("folder-a", "folder-z", "large-a.ytd", "large-b.ytd", "small.ytd"),
            result.map { it.name }
        )
    }

    @Test
    fun sizeAscendingSortsSmallestFileFirstAndKeepsFoldersFirst() {
        val input = listOf(
            RpfEntrySortKey("large.ytd", false, 100),
            RpfEntrySortKey("folder", true, 0),
            RpfEntrySortKey("small.ytd", false, 10),
            RpfEntrySortKey("medium.ytd", false, 50)
        )

        val result = RpfEntrySorter.sort(input, RpfEntrySortOrder.SIZE_ASC) { it }

        assertEquals(
            listOf("folder", "small.ytd", "medium.ytd", "large.ytd"),
            result.map { it.name }
        )
    }
}

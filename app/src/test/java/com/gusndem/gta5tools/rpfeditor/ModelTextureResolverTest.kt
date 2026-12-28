package com.gusndem.gta5tools.rpfeditor

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ModelTextureResolverTest {
    private fun header(id: Int): ByteArray = ByteBuffer.allocate(17).order(ByteOrder.LITTLE_ENDIAN)
        .putInt(0x37435352).putInt(13).putInt(1 shl 27).putInt(0).put(id.toByte()).array()

    private fun candidate(name: String, scope: Int, id: Int, reads: MutableList<Int>) =
        ModelTextureResolver.Candidate(name, scope, "$scope:$name") {
            reads.add(id)
            header(id)
        }

    @Test fun matchesActualTextureNamesAndStopsWhenResolved() {
        val reads = mutableListOf<Int>()
        val items = listOf(
            candidate("unrelated.ytd", 2, 1, reads),
            candidate("shared_props.ytd", 0, 2, reads),
            candidate("bark.ytd", 1, 3, reads),
            candidate("z_shared.ytd", 0, 4, reads)
        )
        val budget = ModelPreviewInput.Budget()
        val result = ModelTextureResolver.scan(items, setOf("BARK_diff", "LEAVES"), budget,
            parse = { it.last().toInt() },
            names = { id -> when (id) {
                3 -> listOf("bark_DIFF")
                2 -> listOf("leaves")
                else -> listOf("unrelated")
            } })
        assertEquals(listOf(3, 2), reads)
        assertEquals(listOf(3, 2), result.documents)
        assertEquals(2, result.scanned)
        assertEquals(2, result.matched)
        assertEquals(ModelPreviewInput.MAX_INPUT_BYTES - 34, budget.remainingInputBytes)
        assertEquals(ModelPreviewInput.MAX_EXPANDED_BYTES - 1024, budget.remainingExpandedBytes)
    }

    @Test fun unmatchedCandidatesDoNotRetainDocumentsAndRespectCountLimit() {
        val reads = mutableListOf<Int>()
        val items = (0 until 40).map { candidate("other_%02d.ytd".format(it), 0, it, reads) }
        val result = ModelTextureResolver.scan(items, setOf("missing_diff"), ModelPreviewInput.Budget(),
            parse = { it.last().toInt() }, names = { listOf("unrelated") })
        assertEquals(ModelTextureResolver.MAX_CANDIDATES, reads.size)
        assertEquals(ModelTextureResolver.MAX_CANDIDATES, result.scanned)
        assertTrue(result.documents.isEmpty())
        assertEquals(0, result.matched)
    }

    @Test fun noWantedTexturesMeansNoReads() {
        val reads = mutableListOf<Int>()
        val result = ModelTextureResolver.scan(listOf(candidate("any.ytd", 0, 1, reads)), emptySet(),
            ModelPreviewInput.Budget(), parse = { it.last().toInt() }, names = { listOf("any") })
        assertTrue(reads.isEmpty())
        assertEquals(0, result.scanned)
    }
}

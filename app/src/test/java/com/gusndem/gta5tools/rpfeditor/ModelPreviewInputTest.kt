package com.gusndem.gta5tools.rpfeditor

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ModelPreviewInputTest {
    @Test fun extensionDisambiguatesSharedVersionAndPreservesLegacyInterpretation() {
        assertEquals(ModelFileKind.YDR, ModelFileKind.fromName("tree.YDR"))
        assertEquals(ModelFileKind.YDD, ModelFileKind.resolve(165, null))
        assertEquals(ModelFileKind.YDR, ModelFileKind.resolve(165, ModelFileKind.YDR))
        assertEquals(ModelFileKind.YFT, ModelFileKind.resolve(162, ModelFileKind.YFT))
        assertNull(ModelFileKind.fromName("not_a_model.ytd"))
        expectRejected { ModelFileKind.resolve(162, ModelFileKind.YDR) }
    }

    @Test fun explicitSelectionRequiresExactlyOneModelAndPrioritizesCompanions() {
        val plan = ModelPreviewInput.select(listOf("shared.ytd", "car_HI.YFT", "car.ytd", "car_hi.ytd"))
        assertEquals(1, plan.modelIndex)
        assertEquals(ModelFileKind.YFT, plan.kind)
        assertEquals(listOf(3, 2, 0), plan.textureIndices)
        expectRejected { ModelPreviewInput.select(listOf("a.ydd", "b.ydr")) }
        expectRejected { ModelPreviewInput.select(listOf("tree.ydr", "image.png")) }
        expectRejected { ModelPreviewInput.select(listOf("a.ytd")) }
        expectRejected { ModelPreviewInput.select(listOf("tree.ydr", "TREE.YTD", "tree.ytd")) }
        expectRejected { ModelPreviewInput.select(listOf("one.yft") + (0..16).map { "$it.ytd" }) }
    }

    @Test fun readAndDeclaredAllocationLimitsRejectBeforeParsing() {
        assertArrayEquals(byteArrayOf(1, 2, 3), ModelPreviewInput.readBounded(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 3))
        expectRejected { ModelPreviewInput.readBounded(ByteArrayInputStream(ByteArray(4)), 3) }
        val valid = fixture()
        val budget = ModelPreviewInput.Budget()
        budget.accept(valid, 165)
        assertEquals(ModelPreviewInput.MAX_INPUT_BYTES - valid.size, budget.remainingInputBytes)
        assertEquals(ModelPreviewInput.MAX_EXPANDED_BYTES - 1024, budget.remainingExpandedBytes)
        expectRejected { budget.accept(valid, 162) }
        val giant = valid.copyOf().also {
            ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putInt(8, 0x07ffffff)
        }
        expectRejected { ModelPreviewInput.declaredSize(giant, 165) }
    }

    @Test fun standaloneDrawableParsesSyntheticTriangleWithoutVehicleOrPedAssumptions() {
        val model = YftModel.parse(fixture(), emptyList(), fileKind = ModelFileKind.YDR)
        assertFalse(model.isPed)
        assertEquals(1, model.geometries.size)
        assertEquals(3, model.vertexCount)
        assertEquals(3L, model.previewVertexCount)
        assertEquals(1L, model.previewTriangleCount)
        assertEquals(102L, model.previewGeometryBytes)
        assertEquals(0L, model.previewTextureBytes)
        assertEquals(0, model.sharedYtdScanned)
        assertEquals(EmbeddedTextureScan(), model.embeddedTextures)
        assertEquals(1, model.visibleParts)
        assertArrayEquals(shortArrayOf(0, 1, 2), model.geometries.single().indices)
        assertFalse(model.geometries.single().paint)
        val graphicsModel = YftModel.parse(fixture(graphicsData = true), emptyList(), fileKind = ModelFileKind.YDR)
        assertArrayEquals(model.geometries.single().vertices, graphicsModel.geometries.single().vertices, 0f)
        assertArrayEquals(model.geometries.single().indices, graphicsModel.geometries.single().indices)
        expectRejected { YftModel.parse(fixture(), emptyList(), fileKind = ModelFileKind.YDD) }
        expectRejected { YftModel.parse(fixture(badIndex = true), emptyList(), fileKind = ModelFileKind.YDR) }
    }

    private fun expectRejected(block: () -> Unit) {
        try { block(); fail("Expected invalid preview input to be rejected") }
        catch (_: IllegalArgumentException) { }
    }

    // A generated triangle, no game data or external asset. A raw RSC7 system
    // segment with one root drawable, one LOD/model/geometry, no shaders.
    private fun fixture(badIndex: Boolean = false, graphicsData: Boolean = false): ByteArray {
        val bytes = ByteArray(16 + 1024 + (if (graphicsData) 512 else 0))
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0, 0x37435352)
        b.putInt(4, 165)
        b.putInt(8, 1 shl 26) // two 512-byte system units
        if (graphicsData) b.putInt(12, 1 shl 27) // one graphics unit
        fun ptr(off: Int, target: Int) { b.putLong(16 + off, Rsc7.SYSTEM_BASE + target) }
        fun int(off: Int, value: Int) { b.putInt(16 + off, value) }
        fun short(off: Int, value: Int) { b.putShort(16 + off, value.toShort()) }
        fun fl(off: Int, value: Float) { b.putFloat(16 + off, value) }

        ptr(0x50, 0x80)
        ptr(0x80, 0xA0); short(0x88, 1)
        ptr(0xA0, 0xB0)
        ptr(0xB8, 0xE0); short(0xC0, 1)
        ptr(0xE0, 0x100)
        ptr(0x118, 0x180); ptr(0x138, 0x1E0)
        int(0x158, 3); short(0x160, 3); short(0x170, 12)
        ptr(0x1A0, 0x220); ptr(0x1B0, 0x1C0)
        int(0x1C0, 1); bytes[16 + 0x1C8] = 6
        ptr(0x1F0, 0x250)
        fl(0x220, 0f); fl(0x224, 0f); fl(0x228, 0f)
        fl(0x22C, 1f); fl(0x230, 0f); fl(0x234, 0f)
        fl(0x238, 0f); fl(0x23C, 1f); fl(0x240, 0f)
        short(0x250, 0); short(0x252, 1); short(0x254, if (badIndex) 3 else 2)
        if (graphicsData) {
            b.putLong(16 + 0x1A0, Rsc7.GRAPHICS_BASE + 0x20)
            b.putLong(16 + 0x1F0, Rsc7.GRAPHICS_BASE + 0x50)
            bytes.copyInto(bytes, 16 + 1024 + 0x20, 16 + 0x220, 16 + 0x244)
            bytes.copyInto(bytes, 16 + 1024 + 0x50, 16 + 0x250, 16 + 0x256)
        }
        return bytes
    }
}

package com.gusndem.gta5tools.rpfeditor

import org.junit.Assert.*
import org.junit.Test

class ModelInspectionTest {
    private fun geometry(indices: ShortArray = shortArrayOf(0, 1, 2), component: String? = null,
                         variant: Int = 0, count: Int = 1): ModelGeometry =
        ModelGeometry(FloatArray(24), indices, 0, null, false, false,
            pedComponent = component, pedVariant = variant, pedVariantCount = count)

    private fun model(vararg geometries: ModelGeometry) = VehicleModel(
        "synthetic", geometries.toList(), emptyMap(), floatArrayOf(0f, 0f, 0f), 1f,
        3 * geometries.size, emptyList()
    )

    @Test fun trianglesBecomeThreeLineSegmentsAndInvalidTrianglesAreSkipped() {
        val input = shortArrayOf(0, 1, 2, 0, 2, 3, 0, 1, 9, 0)
        assertArrayEquals(shortArrayOf(0, 1, 1, 2, 2, 0, 0, 2, 2, 3, 3, 0),
            ModelInspectionRules.lineIndices(input, 4))
        assertArrayEquals(shortArrayOf(0, -1, -1, 1, 1, 0),
            ModelInspectionRules.lineIndices(shortArrayOf(0, -1, 1), 65536))
        assertTrue(ModelInspectionRules.lineIndices(shortArrayOf(0, 1), 3).isEmpty())
        assertArrayEquals(shortArrayOf(0, 1, 2, 0, 2, 3, 0, 1, 9, 0), input)
    }

    @Test fun selectionAndIsolationRespectVisibleOutfit() {
        val m = model(geometry(), geometry(component = "uppr", variant = 0, count = 2),
            geometry(component = "uppr", variant = 1, count = 2))
        assertEquals(listOf(0, 1), ModelInspectionRules.visibleParts(m, 0))
        assertEquals(listOf(0, 2), ModelInspectionRules.visibleParts(m, 1))
        val selected = ModelInspection(selectedPart = 1, isolate = true, wireframe = true)
        assertEquals(listOf(1), ModelInspectionRules.renderedParts(m, 0, selected))
        assertEquals(listOf(0, 1), ModelInspectionRules.renderedParts(m, 0, selected.copy(isolate = false)))
        val normalized = ModelInspectionRules.normalize(m, 1, selected)
        assertNull(normalized.selectedPart)
        assertFalse(normalized.isolate)
        assertEquals(listOf(0, 2), ModelInspectionRules.renderedParts(m, 1, normalized))
    }

    @Test fun largeWireframeRequiresIsolationAndDoesNotAffectNormalRendering() {
        val indices = ShortArray(3_000_000)
        val m = model(geometry(indices), geometry(indices), geometry(indices))
        assertEquals(36_000_000L, ModelInspectionRules.wireframeBytes(m, listOf(0, 1, 2)))
        assertFalse(ModelInspectionRules.canWireframe(m, 0, ModelInspection()))
        val isolate = ModelInspection(selectedPart = 1, isolate = true, wireframe = true)
        assertTrue(ModelInspectionRules.canWireframe(m, 0, isolate))
        assertTrue(ModelInspectionRules.normalize(m, 0, isolate).wireframe)
        assertFalse(ModelInspectionRules.normalize(m, 0, isolate.copy(isolate = false)).wireframe)
        assertEquals(listOf(0, 1, 2), ModelInspectionRules.renderedParts(m, 0, ModelInspection()))
    }

    @Test fun cameraPresetsAreFiniteAndDefaultRestoresOriginalOrbit() {
        assertEquals(PreviewCamera(-35f, 18f, 1f), PreviewCameraPreset.DEFAULT.pose())
        assertEquals(180f, PreviewCameraPreset.FRONT.pose().yaw, 0f)
        assertTrue(PreviewCameraPreset.TOP.pose().pitch < 90f)
        assertTrue(PreviewBackground.WHITE.light)
        assertFalse(PreviewBackground.DEFAULT.light)
    }

    @Test fun autoRotationUsesBoundedFrameTimeAndPreservesOtherCameraAxes() {
        val start = PreviewCamera(yaw = 10f, pitch = 25f, zoom = 1.4f)
        val moved = PreviewAutoRotation.advance(start, 50_000_000L)
        assertEquals(10.9f, moved.yaw, 0.0001f)
        assertEquals(start.pitch, moved.pitch, 0f)
        assertEquals(start.zoom, moved.zoom, 0f)

        val stalled = PreviewAutoRotation.advance(start, 2_000_000_000L)
        assertEquals(11.8f, stalled.yaw, 0.0001f)
    }

    @Test fun autoRotationWrapsYawAndIgnoresNegativeFrameTime() {
        val wrapped = PreviewAutoRotation.advance(
            PreviewCamera(yaw = 179f), 100_000_000L
        )
        assertEquals(-179.2f, wrapped.yaw, 0.0001f)
        assertEquals(179f, PreviewAutoRotation.advance(
            PreviewCamera(yaw = 179f), -10L
        ).yaw, 0f)
    }
}

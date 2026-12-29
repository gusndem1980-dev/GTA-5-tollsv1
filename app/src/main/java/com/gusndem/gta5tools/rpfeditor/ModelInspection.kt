package com.gusndem.gta5tools.rpfeditor

import kotlin.math.min

internal enum class PreviewBackground(val red: Float, val green: Float, val blue: Float) {
    DEFAULT(0.14f, 0.15f, 0.18f), BLACK(0.03f, 0.03f, 0.03f),
    GRAY(0.45f, 0.47f, 0.50f), WHITE(0.94f, 0.94f, 0.94f);
    val light: Boolean get() = (red + green + blue) / 3f > 0.55f
}

internal data class PreviewCamera(val yaw: Float = -35f, val pitch: Float = 18f, val zoom: Float = 1f)

/** Bounded, opt-in orbit motion for the 3D preview. */
internal object PreviewAutoRotation {
    const val DEGREES_PER_SECOND = 18f
    const val MAX_FRAME_DELTA_NANOS = 100_000_000L

    fun advance(camera: PreviewCamera, elapsedNanos: Long): PreviewCamera {
        val bounded = elapsedNanos.coerceIn(0L, MAX_FRAME_DELTA_NANOS)
        val delta = bounded.toDouble() / 1_000_000_000.0 * DEGREES_PER_SECOND
        val rawYaw = camera.yaw + delta.toFloat()
        val wrappedYaw = ((rawYaw + 180f) % 360f + 360f) % 360f - 180f
        return camera.copy(yaw = wrappedYaw)
    }
}

// GTA +Y maps to GL -Z; vehicle front is therefore viewed from yaw 180.
internal enum class PreviewCameraPreset(val yaw: Float, val pitch: Float) {
    DEFAULT(-35f, 18f), FRONT(180f, 0f), REAR(0f, 0f),
    LEFT(-90f, 0f), RIGHT(90f, 0f), TOP(0f, 89f);
    fun pose() = PreviewCamera(yaw, pitch, 1f)
}

internal data class ModelInspection(
    val selectedPart: Int? = null,
    val isolate: Boolean = false,
    val wireframe: Boolean = false,
    val background: PreviewBackground = PreviewBackground.DEFAULT
)

internal object ModelInspectionRules {
    const val MAX_WIREFRAME_BYTES = 24L * 1024 * 1024

    fun visibleParts(model: VehicleModel, outfit: Int): List<Int> =
        model.geometries.indices.filter {
            val g = model.geometries[it]
            g.pedComponent == null || g.pedVariant == min(outfit.coerceAtLeast(0), g.pedVariantCount - 1)
        }

    fun renderedParts(model: VehicleModel, outfit: Int, options: ModelInspection): List<Int> {
        val visible = visibleParts(model, outfit)
        val selected = options.selectedPart
        return if (options.isolate && selected != null && selected in visible) listOf(selected) else visible
    }

    fun wireframeBytes(model: VehicleModel, parts: List<Int>): Long =
        parts.sumOf { model.geometries[it].indices.size.toLong() / 3 * 12 }

    fun canWireframe(model: VehicleModel, outfit: Int, options: ModelInspection): Boolean {
        val bytes = wireframeBytes(model, renderedParts(model, outfit, options))
        return bytes in 1..MAX_WIREFRAME_BYTES
    }

    fun normalize(model: VehicleModel, outfit: Int, options: ModelInspection): ModelInspection {
        val selected = options.selectedPart?.takeIf { it in visibleParts(model, outfit) }
        val safe = options.copy(selectedPart = selected, isolate = options.isolate && selected != null)
        return if (safe.wireframe && !canWireframe(model, outfit, safe)) safe.copy(wireframe = false) else safe
    }

    // GLES2 does not implement the desktop polygon-mode API. Expand each
    // complete valid triangle to three line segments; unsigned 16-bit indices.
    // Duplicate shared edges are intentional; do not allocate a large edge set.
    fun lineIndices(indices: ShortArray, vertexCount: Int): ShortArray {
        require(indices.size.toLong() / 3 * 12 <= MAX_WIREFRAME_BYTES)
        val out = ShortArray(indices.size / 3 * 6)
        var n = 0
        for (i in 0 until indices.size - 2 step 3) {
            val a = indices[i]; val b = indices[i + 1]; val c = indices[i + 2]
            if ((a.toInt() and 0xffff) >= vertexCount ||
                (b.toInt() and 0xffff) >= vertexCount ||
                (c.toInt() and 0xffff) >= vertexCount) continue
            out[n++] = a; out[n++] = b
            out[n++] = b; out[n++] = c
            out[n++] = c; out[n++] = a
        }
        return if (n == out.size) out else out.copyOf(n)
    }
}

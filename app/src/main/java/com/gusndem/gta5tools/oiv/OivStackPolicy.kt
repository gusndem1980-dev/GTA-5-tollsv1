package com.gusndem.gta5tools.oiv

import java.util.Locale

/** Pure ordering and overlap rules shared between coordinator and tests. */
internal object OivStackPolicy {
    data class Layer(val id: String, val keys: Set<String>)

    /** Oldest to newest; later installations own the current state of shared archives. */
    fun latestOwners(layers: List<Layer>): Map<String, String> = buildMap {
        for (layer in layers) for (key in layer.keys) put(key, layer.id)
    }

    fun overlapping(incoming: Set<String>, layers: List<Layer>): Set<String> =
        incoming.intersect(latestOwners(layers).keys)

    /** A non-byte-identical restore can invalidate the older transaction's known state. */
    fun allowFileOnlyRestore(overlap: Set<String>): Boolean = overlap.isEmpty()

    /** Conservative conflict hint, including x64/android aliases. Exact archive keys are separate. */
    fun normalizedPath(path: String): String = path.split('/').joinToString("/") {
        if (it.equals("x64", true)) "android" else it.lowercase(Locale.ROOT)
    }
}

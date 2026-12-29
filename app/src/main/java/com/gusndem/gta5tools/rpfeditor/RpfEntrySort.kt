package com.gusndem.gta5tools.rpfeditor

import java.util.Locale

internal enum class RpfEntrySortOrder(
    private val labelId: String,
    private val labelEn: String
) {
    NAME_ASC("Nama (A–Z)", "Name (A–Z)"),
    SIZE_DESC("Ukuran terbesar–terkecil", "Largest size first"),
    SIZE_ASC("Ukuran terkecil–terbesar", "Smallest size first");

    fun label(english: Boolean): String = if (english) labelEn else labelId
}

internal data class RpfEntrySortKey(
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long
)

internal object RpfEntrySorter {
    fun <T> sort(
        items: List<T>,
        order: RpfEntrySortOrder,
        keyOf: (T) -> RpfEntrySortKey
    ): List<T> = items.sortedWith { left, right ->
        compare(keyOf(left), keyOf(right), order)
    }

    private fun compare(
        left: RpfEntrySortKey,
        right: RpfEntrySortKey,
        order: RpfEntrySortOrder
    ): Int {
        // Keep folders first in every mode; folders themselves remain A–Z.
        if (left.isDirectory != right.isDirectory) {
            return if (left.isDirectory) -1 else 1
        }

        val nameComparison = left.name.lowercase(Locale.US)
            .compareTo(right.name.lowercase(Locale.US))
        if (left.isDirectory || order == RpfEntrySortOrder.NAME_ASC) {
            return nameComparison
        }

        val sizeComparison = when (order) {
            RpfEntrySortOrder.NAME_ASC -> 0
            RpfEntrySortOrder.SIZE_DESC -> right.sizeBytes.compareTo(left.sizeBytes)
            RpfEntrySortOrder.SIZE_ASC -> left.sizeBytes.compareTo(right.sizeBytes)
        }
        return if (sizeComparison != 0) sizeComparison else nameComparison
    }
}

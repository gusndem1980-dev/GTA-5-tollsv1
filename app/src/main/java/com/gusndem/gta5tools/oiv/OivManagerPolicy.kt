package com.gusndem.gta5tools.oiv

import java.io.File

/** Pure helpers: Restore All is deliberately a sequence of independent LIFO restores. */
internal object OivManagerPolicy {
    data class BatchOutcome(val completed: Int, val total: Int, val failedId: String? = null,
                            val error: String? = null)

    /** Input must be oldest to newest. A failure stops before any older layer is attempted. */
    fun restoreNewestFirst(ids: List<String>, restore: (String) -> Unit): BatchOutcome {
        require(ids.isNotEmpty() && ids.distinct().size == ids.size)
        var completed = 0
        for (id in ids.asReversed()) {
            try { restore(id) }
            catch (e: Exception) {
                return BatchOutcome(completed, ids.size, id, e.message ?: e.javaClass.simpleName)
            }
            completed++
        }
        return BatchOutcome(completed, ids.size)
    }

    /** Removing an older prefix preserves the state represented by all newer restore journals. */
    fun canMakePermanent(ids: List<String>, id: String): Boolean =
        ids.isNotEmpty() && ids.distinct().size == ids.size && ids.first() == id

    /** Logical file bytes retained on disk (not filesystem block allocation or ZIP size). */
    fun retainedBytes(root: File): Long? {
        if (!root.exists()) return null
        val pending = ArrayDeque<File>()
        pending.add(root)
        var total = 0L
        while (pending.isNotEmpty()) {
            val path = pending.removeLast()
            if (path.isDirectory) {
                val children = path.listFiles() ?: return null
                for (child in children) pending.add(child)
            } else if (path.isFile) {
                val length = path.length()
                if (length < 0L || length > Long.MAX_VALUE - total) return null
                total += length
            } else return null
        }
        return total
    }

    fun totalBytes(sizes: List<Long?>): Long? {
        var total = 0L
        for (size in sizes) {
            if (size == null || size < 0L || size > Long.MAX_VALUE - total) return null
            total += size
        }
        return total
    }
}

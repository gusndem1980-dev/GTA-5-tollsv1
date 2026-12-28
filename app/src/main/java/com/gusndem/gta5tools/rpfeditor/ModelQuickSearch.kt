package com.gusndem.gta5tools.rpfeditor

/** Current archive only: no I/O or recursive scans from search. */
internal object ModelQuickSearch {
    fun matches(query: String, fileName: String, displayPath: String): Boolean {
        val term = query.trim()
        return term.isEmpty() || fileName.contains(term, ignoreCase = true) ||
            displayPath.contains(term, ignoreCase = true)
    }
}

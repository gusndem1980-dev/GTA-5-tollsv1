package com.gusndem.gta5tools.oiv

import java.util.Locale

/** Archive identity includes provider/document ID; paths are relative to that document. */
internal object OivConflictPolicy {
    enum class Kind { ADD, REPLACE, BLOCKED }

    data class Target(val index: Int, val destination: String, val archiveKey: String,
                      val exactKey: String?, val aliasKey: String, val kind: Kind,
                      val issue: String? = null)
    data class History(val id: String, val title: String, val archives: Set<String>,
                       val exactKeys: Set<String>?, val aliasKeys: Set<String>?)
    data class Match(val id: String, val title: String, val exact: Boolean)
    data class Row(val target: Target, val matches: List<Match>)
    data class Inspection(val rows: List<Row>, val stackIds: List<String>,
                          val sharedArchives: Int, val unknownMods: List<String>) {
        val blocked: Boolean get() = rows.any { it.target.kind == Kind.BLOCKED }
        val conflictCount: Int get() = rows.count { it.matches.isNotEmpty() }
        val addCount: Int get() = rows.count { it.target.kind == Kind.ADD }
        val replaceCount: Int get() = rows.count { it.target.kind == Kind.REPLACE }
    }

    // Actual resolved paths are case-insensitive, but x64 and android are distinct
    // when both directories exist. V3's declared alias keys can only hint at a match.
    fun key(archive: String, chain: List<String>, aliases: Boolean = false): String =
        archive + "\u0000" + chain.joinToString("\u0000") {
            if (aliases) OivStackPolicy.normalizedPath(it) else it.lowercase(Locale.ROOT)
        }

    fun classify(exists: Boolean, addAllowed: Boolean): Kind =
        if (exists) Kind.REPLACE else if (addAllowed) Kind.ADD else Kind.BLOCKED

    fun inspect(targets: List<Target>, history: List<History>): Inspection {
        val duplicates = targets.mapNotNull { it.exactKey }.groupingBy { it }.eachCount()
        // A proposed file cannot also be a directory, nor can a package
        // replace an archive and simultaneously modify files inside it.
        val collisions = mutableSetOf<String>()
        for (target in targets) {
            val key = target.exactKey ?: continue
            val leafStart = key.lastIndexOf('\u0000') + 1
            var parent = key.lastIndexOf('/')
            while (parent >= leafStart) {
                val ancestor = key.substring(0, parent)
                if (ancestor in duplicates) {
                    collisions.add(ancestor)
                    collisions.add(key)
                }
                parent = key.lastIndexOf('/', parent - 1)
            }
            var separator = leafStart - 1
            while (separator > target.archiveKey.length) {
                val ancestor = key.substring(0, separator)
                if (ancestor in duplicates) {
                    collisions.add(ancestor)
                    collisions.add(key)
                }
                separator = key.lastIndexOf('\u0000', separator - 1)
            }
        }
        val rows = targets.map { target ->
            val checked = when {
                target.exactKey != null && (duplicates[target.exactKey] ?: 0) > 1 ->
                    target.copy(kind = Kind.BLOCKED, issue = "Duplicate resolved destination")
                target.exactKey != null && target.exactKey in collisions ->
                    target.copy(kind = Kind.BLOCKED, issue = "File/directory or nested archive target collision")
                else -> target
            }
            val matches = history.asReversed().mapNotNull { layer ->
                if (target.archiveKey !in layer.archives) null
                else if (layer.exactKeys != null) {
                    if (target.exactKey != null && target.exactKey in layer.exactKeys)
                        Match(layer.id, layer.title, true) else null
                } else if (layer.aliasKeys != null && target.aliasKey in layer.aliasKeys)
                    Match(layer.id, layer.title, false) else null
            }
            Row(checked, matches)
        }
        val incoming = targets.map { it.archiveKey }.toSet()
        val shared = history.flatMap { it.archives }.toSet().intersect(incoming)
        val unknown = history.filter { layer ->
            layer.exactKeys == null && layer.aliasKeys == null && layer.archives.any { it in incoming }
        }.map { it.title }
        return Inspection(rows, history.map { it.id }, shared.size, unknown)
    }
}

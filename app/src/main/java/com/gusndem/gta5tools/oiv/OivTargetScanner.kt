package com.gusndem.gta5tools.oiv

import android.os.ParcelFileDescriptor
import com.gusndem.gta5tools.rpfeditor.Rpf7Archive
import com.gusndem.gta5tools.rpfeditor.RpfEntryKind
import java.io.File

/** Read-only path validation. Uncompressed nested RPFs use positional metadata reads;
 * only compressed nested children need temporary extraction. No game writes or backup journal. */
internal class OivTargetScanner(private val engine: OivInstaller, private val cacheDir: File) {
    fun scan(pfd: ParcelFileDescriptor, length: Long, archiveKey: String,
             actions: List<IndexedValue<OivPackage.Action>>): List<OivConflictPolicy.Target> {
        val rows = mutableListOf<OivConflictPolicy.Target>()
        fun record(indexed: IndexedValue<OivPackage.Action>, chain: List<String>,
                   kind: OivConflictPolicy.Kind, issue: String? = null) {
            val action = indexed.value
            val actual = if (chain.isEmpty()) null else OivConflictPolicy.key(archiveKey, chain)
            rows.add(OivConflictPolicy.Target(indexed.index, action.destination(), archiveKey, actual,
                OivConflictPolicy.key(archiveKey, action.archives.drop(1) + action.target, true),
                kind, issue))
        }
        fun walk(fd: ParcelFileDescriptor, physicalLength: Long, base: Long, size: Long,
                 items: List<IndexedValue<OivPackage.Action>>, chain: List<String>, level: Int) {
            val archive = Rpf7Archive.parseSlice(fd, base, size, physicalLength)
            for (indexed in items.filter { it.value.archives.size == level + 1 }) {
                val a = indexed.value
                try {
                    val existing = engine.selectEntry(archive.entries, a.target)
                    val path = engine.resolvedLeafPath(archive.entries, a, existing)
                    if (existing == null && a.add) {
                        var parent = path.substringBeforeLast('/', "")
                        while (parent.isNotEmpty()) {
                            val ancestor = engine.selectEntry(archive.entries, parent)
                            if (ancestor != null) {
                                require(ancestor.kind == RpfEntryKind.DIRECTORY) { "Parent not a directory: $parent" }
                                break
                            }
                            parent = parent.substringBeforeLast('/', "")
                        }
                    }
                    val actualChain = chain + path
                    when {
                        existing != null && (existing.kind == RpfEntryKind.DIRECTORY || existing.encrypted) ->
                            record(indexed, actualChain, OivConflictPolicy.Kind.BLOCKED, "Directory or encrypted target")
                        existing == null && !a.add ->
                            record(indexed, actualChain, OivConflictPolicy.Kind.BLOCKED, "Replace target not found")
                        else -> record(indexed, actualChain, OivConflictPolicy.classify(existing != null, a.add))
                    }
                } catch (e: IllegalArgumentException) {
                    record(indexed, emptyList(), OivConflictPolicy.Kind.BLOCKED, e.message)
                } catch (e: IllegalStateException) {
                    record(indexed, emptyList(), OivConflictPolicy.Kind.BLOCKED, e.message)
                }
            }
            // Same nested child is parsed once even if the OIV uses different path aliases.
            val children = items.filter { it.value.archives.size > level + 1 }.groupBy {
                engine.selectEntry(archive.entries, it.value.archives[level + 1])
            }
            for ((entry, childItems) in children) {
                if (entry == null || entry.kind != RpfEntryKind.BINARY || entry.encrypted ||
                    !entry.displayPath.endsWith(".rpf", true) || entry.uncompressedSize < 16L) {
                    for (item in childItems) record(item, emptyList(), OivConflictPolicy.Kind.BLOCKED,
                        "Missing or unreadable nested RPF: ${item.value.archives[level + 1]}")
                    continue
                }
                val childBase = base + entry.dataOffset
                val childChain = chain + entry.displayPath
                if (entry.storedSize == 0L) {
                    walk(fd, physicalLength, childBase, entry.uncompressedSize, childItems, childChain, level + 1)
                } else {
                    require(entry.uncompressedSize <= OivPackage.MAX_PAYLOAD) { "Compressed nested archive too large" }
                    val temp = File.createTempFile("oiv-scan-", ".rpf", cacheDir)
                    try {
                        temp.outputStream().use { out ->
                            Rpf7Archive.extractEntry(fd, entry.copy(dataOffset = childBase), out, physicalLength)
                        }
                        require(temp.length() == entry.uncompressedSize) { "Nested archive length mismatch" }
                        ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { child ->
                            walk(child, temp.length(), 0L, temp.length(), childItems, childChain, level + 1)
                        }
                    } finally { temp.delete() }
                }
            }
        }
        walk(pfd, length, 0L, length, actions, emptyList(), 0)
        return rows.sortedBy { it.index }
    }
}

package com.gusndem.gta5tools.oiv

import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gusndem.gta5tools.rpfeditor.Rpf7Archive
import com.gusndem.gta5tools.rpfeditor.Rpf7Writer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Same nested rebuild callback as production, tested on a synthetic multi-level RPF. */
@RunWith(AndroidJUnit4::class)
class OivFastNestedInstrumentedTest {
    private fun create(empty: File, output: File, files: Map<String, File>) {
        ParcelFileDescriptor.open(empty, ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
            ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_WRITE or
                ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE).use { dst ->
                Rpf7Writer.rebuild(src, Rpf7Archive.parse(src, empty.length()), dst, emptyMap(), files, emptySet())
            }
        }
    }

    private fun extract(file: File, path: String): ByteArray =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            val entry = Rpf7Archive.parse(pfd, file.length()).entries.single { it.displayPath == path }
            ByteArrayOutputStream().apply {
                Rpf7Archive.extractEntry(pfd, entry, this, file.length())
            }.toByteArray()
        }

    @Test fun boundedSliceReadsChildMetadataWithoutCopy() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "rpf-slice-${System.nanoTime()}").apply { mkdirs() }
        try {
            val empty = File(root, "empty.rpf")
            val b = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
            b.putInt(0x52504637).putInt(1).putInt(1).putInt(0)
            b.putInt(0).putInt(0x7FFFFF00).putInt(1).putInt(0)
            empty.writeBytes(b.array())
            val child = File(root, "child.rpf")
            val payload = File(root, "data.txt").apply { writeText("payload") }
            create(empty, child, mapOf("data.txt" to payload))
            val container = File(root, "container.bin")
            container.outputStream().use { out ->
                out.write(ByteArray(512) { 0x55.toByte() })
                child.inputStream().use { it.copyTo(out) }
                out.write(ByteArray(512))
            }
            ParcelFileDescriptor.open(container, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                val parsed = Rpf7Archive.parseSlice(fd, 512L, child.length(), container.length())
                assertEquals("data.txt", parsed.entries.single { it.index != 0 }.displayPath)
                try {
                    Rpf7Archive.parseSlice(fd, 512L, 16L, container.length())
                    fail("Child read escaped the bounded slice")
                } catch (_: IllegalArgumentException) { }
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun compressedChildInspectionUsesPrivateTemporaryFile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "rpf-compressed-scan-${System.nanoTime()}").apply { mkdirs() }
        try {
            val empty = File(root, "empty.rpf")
            val b = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
            b.putInt(0x52504637).putInt(1).putInt(1).putInt(0)
            b.putInt(0).putInt(0x7FFFFF00).putInt(1).putInt(0)
            empty.writeBytes(b.array())
            val child = File(root, "child.rpf")
            val payload = File(root, "data.txt").apply { writeText("payload") }
            create(empty, child, mapOf("data.txt" to payload))
            val parent = File(root, "parent.rpf")
            create(empty, parent, mapOf("child.rpf" to child))
            val entry = ParcelFileDescriptor.open(parent, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                Rpf7Archive.parse(fd, parent.length()).entries.single { it.displayPath == "child.rpf" }
            }
            assertEquals(0L, entry.storedSize)
            val zipped = ByteArrayOutputStream()
            val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
            try {
                DeflaterOutputStream(zipped, deflater).use { out -> child.inputStream().use { it.copyTo(out) } }
            } finally { deflater.end() }
            val bytes = zipped.toByteArray()
            assertTrue(bytes.size in 1 until child.length().toInt())
            // Synthetic legacy layout: replace raw child bytes with raw DEFLATE and set u24 stored size.
            RandomAccessFile(parent, "rw").use { file ->
                file.seek(entry.dataOffset)
                file.write(bytes)
                file.seek(16L + entry.index * 16L + 2L)
                file.write(bytes.size and 0xff)
                file.write((bytes.size ushr 8) and 0xff)
                file.write((bytes.size ushr 16) and 0xff)
            }
            val original = parent.readBytes()
            val actions = listOf(OivPackage.Action(listOf("parent.rpf", "child.rpf"), "data.txt", "unused", true),
                OivPackage.Action(listOf("parent.rpf", "child.rpf"), "new.txt", "unused", true))
            val scanner = OivTargetScanner(OivInstaller(context.contentResolver, File(root, "backup")), root)
            val inspected = ParcelFileDescriptor.open(parent, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                scanner.scan(fd, parent.length(), "synthetic-doc", actions.withIndex().toList())
            }
            assertEquals(listOf(OivConflictPolicy.Kind.REPLACE, OivConflictPolicy.Kind.ADD), inspected.map { it.kind })
            assertArrayEquals(original, parent.readBytes())
            assertFalse(root.listFiles()!!.any { it.name.startsWith("oiv-scan-") })
        } finally { root.deleteRecursively() }
    }

    @Test fun twoLevelNestedAndDirectPatchRestoreExactParent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "fast-nested-test-${System.nanoTime()}").apply { mkdirs() }
        try {
            val home = File(root, "backup").apply { mkdirs() }
            val stage = File(home, "fast-payloads").apply { mkdirs() }
            val empty = File(root, "empty.rpf")
            val b = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
            b.putInt(0x52504637).putInt(1).putInt(1).putInt(0)
            b.putInt(0).putInt(0x7FFFFF00).putInt(1).putInt(0)
            empty.writeBytes(b.array())
            val old = File(root, "old.txt").apply { writeText("original entry") }
            val keep = File(root, "keep.txt").apply { writeText("unchanged entry") }
            val leaf = File(root, "leaf.rpf")
            create(empty, leaf, mapOf("old.txt" to old, "keep.txt" to keep))
            val middle = File(root, "middle.rpf")
            create(empty, middle, mapOf("deep/leaf.rpf" to leaf, "keep.txt" to keep))
            val parent = File(root, "parent.rpf")
            create(empty, parent, mapOf("nested/middle.rpf" to middle, "top.txt" to old, "keep.txt" to keep))
            val before = parent.readBytes()

            val nestedPath = listOf("parent.rpf", "nested/middle.rpf", "deep/leaf.rpf")
            val replace = OivPackage.Action(nestedPath, "old.txt", "unused1", false)
            val add = OivPackage.Action(nestedPath, "new/added.txt", "unused2", true)
            val direct = OivPackage.Action(listOf("parent.rpf"), "top.txt", "unused3", false)
            val payloads = linkedMapOf(
                replace to File(stage, "payload-0.bin").apply { writeText("replacement leaf") },
                add to File(stage, "payload-1.bin").apply { writeText("added leaf") },
                direct to File(stage, "payload-2.bin").apply { writeText("replacement parent") })
            val installer = OivInstaller(context.contentResolver, home)
            val scanner = OivTargetScanner(installer, root)
            val addExisting = OivPackage.Action(nestedPath, "keep.txt", "unused4", true)
            val missingReplace = OivPackage.Action(nestedPath, "missing.txt", "unused5", false)
            val targets = listOf(replace, add, direct, addExisting, missingReplace)
            fun scan(actions: List<OivPackage.Action>): List<OivConflictPolicy.Target> =
                ParcelFileDescriptor.open(parent, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    scanner.scan(fd, parent.length(), "synthetic-doc", actions.withIndex().toList())
                }
            val invalidParent = OivPackage.Action(nestedPath, "keep.txt/new/added.txt", "unused-parent", true)
            assertEquals(OivConflictPolicy.Kind.BLOCKED, scan(listOf(invalidParent)).single().kind)
            val inspected = scan(targets)
            assertEquals(listOf(OivConflictPolicy.Kind.REPLACE, OivConflictPolicy.Kind.ADD,
                OivConflictPolicy.Kind.REPLACE, OivConflictPolicy.Kind.REPLACE, OivConflictPolicy.Kind.BLOCKED),
                inspected.map { it.kind })
            assertEquals(OivConflictPolicy.key("synthetic-doc",
                listOf("nested/middle.rpf", "deep/leaf.rpf", "old.txt")), inspected.first().exactKey)
            assertArrayEquals(before, parent.readBytes())
            assertFalse(root.listFiles()!!.any { it.name.startsWith("oiv-scan-") })
            val aliasDuplicate = OivPackage.Action(
                listOf("parent.rpf", "NESTED/MIDDLE.RPF", "DEEP/LEAF.RPF"), "OLD.TXT", "unused6", true)
            assertTrue(OivConflictPolicy.inspect(scan(listOf(replace, aliasDuplicate)), emptyList()).blocked)
            val fast = OivFastAppend(context.contentResolver, home)
            var nestedBuildCount = 0
            val plan = fast.prepare("parent.rpf", Uri.fromFile(parent), listOf(replace, add, direct), payloads,
                nestedRebuild = { source, result, actions, work, undo, undoPlan ->
                    nestedBuildCount++
                    installer.rebuild(source, result, actions, 1, payloads, work, undo, undoPlan)
                },
                select = { entries, path -> entries.singleOrNull { it.displayPath == path } })
            assertEquals(1, nestedBuildCount)
            assertEquals(2, plan.getJSONArray("slots").length())
            assertEquals(2, home.listFiles()!!.count { it.name.matches(Regex("entry-[0-9]+\\.bin")) })
            assertArrayEquals(before, parent.readBytes()) // staging does not mutate the game archive
            val exports = mutableListOf<OivBackupExport.Entry>()
            OivUndo(home).exportEntries(plan.getJSONObject("undo"), "parent.rpf", exports)
            assertEquals(setOf("parent.rpf/nested/middle.rpf/deep/leaf.rpf/old.txt", "parent.rpf/top.txt"),
                exports.map { it.path }.toSet())
            fast.apply(plan)
            assertEquals(OivConflictPolicy.Kind.REPLACE, scan(listOf(add)).single().kind)
            assertArrayEquals(payloads.getValue(direct).readBytes(), extract(parent, "top.txt"))
            assertArrayEquals(keep.readBytes(), extract(parent, "keep.txt"))
            val installedMiddle = File(root, "installed-middle.rpf").apply { writeBytes(extract(parent, "nested/middle.rpf")) }
            val installedLeaf = File(root, "installed-leaf.rpf").apply { writeBytes(extract(installedMiddle, "deep/leaf.rpf")) }
            assertArrayEquals(payloads.getValue(replace).readBytes(), extract(installedLeaf, "old.txt"))
            assertArrayEquals(payloads.getValue(add).readBytes(), extract(installedLeaf, "new/added.txt"))
            assertArrayEquals(keep.readBytes(), extract(installedLeaf, "keep.txt"))
            stage.deleteRecursively() // same cleanup after a successful install
            fast.restore(plan, "active")
            assertArrayEquals(before, parent.readBytes())
            assertEquals(OivConflictPolicy.Kind.ADD, scan(listOf(add)).single().kind)
        } finally { root.deleteRecursively() }
    }
}

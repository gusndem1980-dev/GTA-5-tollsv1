package com.gusndem.gta5tools.oiv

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
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Runs on an Android device/emulator: real positional RPF reads/writes, no game assets. */
@RunWith(AndroidJUnit4::class)
class OivUndoInstrumentedTest {
    private fun emptyRpf(file: File) {
        val b = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0x52504637).putInt(1).putInt(1).putInt(0)
        b.putInt(0).putInt(0x7FFFFF00).putInt(1).putInt(0)
        file.writeBytes(b.array())
    }

    private fun parsed(file: File): Rpf7Archive =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use {
            Rpf7Archive.parse(it, file.length())
        }

    private fun build(source: File, output: File, replace: Map<String, File> = emptyMap(),
                      add: Map<String, File> = emptyMap(), folders: Set<String> = emptySet()) {
        ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
            ParcelFileDescriptor.open(output, ParcelFileDescriptor.MODE_READ_WRITE or
                ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE).use { dst ->
                Rpf7Writer.rebuild(src, Rpf7Archive.parse(src, source.length()), dst, replace, add, emptySet(), folders)
            }
        }
    }

    private fun extract(archive: File, path: String): ByteArray =
        ParcelFileDescriptor.open(archive, ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
            val entry = Rpf7Archive.parse(src, archive.length()).entries.single { it.displayPath == path }
            ByteArrayOutputStream().apply { Rpf7Archive.extractEntry(src, entry, this, archive.length()) }.toByteArray()
        }

    @Test fun originalFilesRestoredAndOnlyNewDirectoriesRemoved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "oiv-undo-test-${System.nanoTime()}").apply { mkdirs() }
        try {
            val backup = File(root, "backups").apply { mkdirs() }
            val work = File(root, "work").apply { mkdirs() }
            fun f(name: String, data: String) = File(root, name).apply { writeText(data) }
            val empty = File(root, "empty.rpf").also(::emptyRpf)
            val old = f("old.txt", "old bytes")
            val keep = f("keep.txt", "keep this")
            val replacement = f("new.txt", "replacement")
            val added = f("added.txt", "added bytes")

            val inner = File(root, "inner.rpf")
            build(empty, inner, add = mapOf("original.txt" to old, "keep.txt" to keep), folders = setOf("existing"))
            val outer = File(root, "outer.rpf")
            build(empty, outer, add = mapOf("nested/inner.rpf" to inner, "top.txt" to old))

            val undo = OivUndo(backup)
            val plan = undo.node()
            val child = undo.child(plan, "nested/inner.rpf")
            ParcelFileDescriptor.open(inner, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                val entry = parsed(inner).entries.single { it.displayPath == "original.txt" }
                undo.capture(child, pfd, entry, inner.length())
            }
            ParcelFileDescriptor.open(outer, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                val entry = parsed(outer).entries.single { it.displayPath == "top.txt" }
                undo.capture(plan, pfd, entry, outer.length())
            }

            val installedInner = File(root, "installed-inner.rpf")
            build(inner, installedInner, replace = mapOf("original.txt" to replacement),
                add = mapOf("new/deep/added.txt" to added, "existing/add.txt" to added))
            undo.added(child, parsed(inner), parsed(installedInner), setOf("new/deep/added.txt", "existing/add.txt"))
            val installedOuter = File(root, "installed-outer.rpf")
            build(outer, installedOuter, replace = mapOf("nested/inner.rpf" to installedInner, "top.txt" to replacement))
            undo.added(plan, parsed(outer), parsed(installedOuter), emptySet())

            val restored = File(root, "restored.rpf")
            undo.rebuild(installedOuter, restored, plan, work)
            assertArrayEquals(old.readBytes(), extract(restored, "top.txt"))
            val restoredInner = File(root, "restored-inner.rpf").apply { writeBytes(extract(restored, "nested/inner.rpf")) }
            assertArrayEquals(old.readBytes(), extract(restoredInner, "original.txt"))
            assertArrayEquals(keep.readBytes(), extract(restoredInner, "keep.txt"))
            val paths = parsed(restoredInner).entries.map { it.displayPath }.toSet()
            assertEquals(parsed(inner).entries.map { it.displayPath }.toSet(), paths)
            assertTrue(paths.contains("existing"))
            assertFalse(paths.contains("new"))
            assertEquals(2, backup.listFiles()!!.size)
            assertEquals(old.length() * 2, backup.listFiles()!!.sumOf { it.length() })

            val second = File(root, "restored-again.rpf")
            undo.rebuild(installedOuter, second, plan, work)
            assertArrayEquals(restored.readBytes(), second.readBytes())

            // A corrupted original must block the staged inverse, without touching input archives.
            val savedBackup = backup.listFiles()!!.first()
            savedBackup.writeText("corrupt")
            try {
                undo.rebuild(installedOuter, File(root, "corrupt-result.rpf"), plan, work)
                fail("Corrupted entry backup accepted")
            } catch (_: IllegalArgumentException) { }
            assertArrayEquals(replacement.readBytes(), extract(installedOuter, "top.txt"))
        } finally { root.deleteRecursively() }
    }
}

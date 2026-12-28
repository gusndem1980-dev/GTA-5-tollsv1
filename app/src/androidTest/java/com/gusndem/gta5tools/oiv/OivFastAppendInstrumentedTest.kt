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
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Synthetic archive: no game asset; positional I/O and recovery use actual device storage. */
@RunWith(AndroidJUnit4::class)
class OivFastAppendInstrumentedTest {
    @Test fun fastInstallRestoreAndPartialTailRollback() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "fast-test-${System.nanoTime()}").apply { mkdirs() }
        try {
            val home = File(root, "backup").apply { mkdirs() }
            val stage = File(home, "fast-payloads").apply { mkdirs() }
            val empty = File(root, "empty.rpf")
            val b = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
            b.putInt(0x52504637).putInt(1).putInt(1).putInt(0)
            b.putInt(0).putInt(0x7FFFFF00).putInt(1).putInt(0)
            empty.writeBytes(b.array())
            val original = File(root, "original.txt").apply { writeText("original!") }
            val keep = File(root, "keep.txt").apply { writeText("keep") }
            val archive = File(root, "test.rpf")
            ParcelFileDescriptor.open(empty, ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
                ParcelFileDescriptor.open(archive, ParcelFileDescriptor.MODE_READ_WRITE or
                    ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE).use { dst ->
                    Rpf7Writer.rebuild(src, Rpf7Archive.parse(src, empty.length()), dst,
                        emptyMap(), mapOf("data/original.txt" to original, "data/keep.txt" to keep), emptySet())
                }
            }
            val before = archive.readBytes()
            val payload = File(stage, "payload-0.bin").apply { writeText("new text payload") }
            val action = OivPackage.Action(listOf("test.rpf"), "data/original.txt", "unused", false)
            val fast = OivFastAppend(context.contentResolver, home)
            val plan = fast.prepare("test.rpf", Uri.fromFile(archive), listOf(action), mapOf(action to payload)) {
                entries, path -> entries.singleOrNull { it.displayPath == path }
            }
            fun extract(path: String): ByteArray = ParcelFileDescriptor.open(archive, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                val e = Rpf7Archive.parse(pfd, archive.length()).entries.single { it.displayPath == path }
                ByteArrayOutputStream().apply { Rpf7Archive.extractEntry(pfd, e, this, archive.length()) }.toByteArray()
            }
            fast.preflight(plan, "before")
            fast.apply(plan)
            assertArrayEquals(payload.readBytes(), extract("data/original.txt"))
            assertArrayEquals(keep.readBytes(), extract("data/keep.txt"))
            assertEquals(plan.getLong("newLength"), archive.length())
            fast.restore(plan, "active")
            assertArrayEquals(before, archive.readBytes())

            // Stack two independent backups for the same entry. Restore B must
            // expose A, not the original; restoring A first must refuse all writes.
            fast.apply(plan)
            val firstLayer = archive.readBytes()
            val secondHome = File(root, "backup-b").apply { mkdirs() }
            val secondStage = File(secondHome, "fast-payloads").apply { mkdirs() }
            val secondPayload = File(secondStage, "payload-0.bin").apply { writeText("third payload (mod B)") }
            val secondFast = OivFastAppend(context.contentResolver, secondHome)
            val secondPlan = secondFast.prepare("test.rpf", Uri.fromFile(archive), listOf(action),
                mapOf(action to secondPayload)) { entries, path -> entries.singleOrNull { it.displayPath == path } }
            secondFast.apply(secondPlan)
            assertArrayEquals(secondPayload.readBytes(), extract("data/original.txt"))
            val secondLayer = archive.readBytes()
            try { fast.restore(plan, "active"); fail("Older layer was restored out of order") }
            catch (_: IllegalArgumentException) { }
            assertArrayEquals(secondLayer, archive.readBytes())
            secondStage.deleteRecursively()
            secondFast.restore(secondPlan, "active")
            assertArrayEquals(firstLayer, archive.readBytes())
            assertArrayEquals(payload.readBytes(), extract("data/original.txt"))
            fast.restore(plan, "active")
            assertArrayEquals(before, archive.readBytes())

            // Simulate killed process after only a prefix of the new payload was written.
            val slot = plan.getJSONArray("slots").getJSONObject(0)
            RandomAccessFile(archive, "rw").use {
                it.seek(slot.getLong("offset"))
                it.write(payload.readBytes(), 0, 3)
            }
            fast.restore(plan, "pending")
            assertArrayEquals(before, archive.readBytes())

            // Corrupted append must not be truncated blindly.
            fast.apply(plan)
            RandomAccessFile(archive, "rw").use {
                it.seek(slot.getLong("offset"))
                it.write(0xFF)
            }
            val conflicted = archive.readBytes()
            try { fast.restore(plan, "active"); fail("Changed append accepted") }
            catch (_: IllegalArgumentException) { }
            assertArrayEquals(conflicted, archive.readBytes())
        } finally { root.deleteRecursively() }
    }
}

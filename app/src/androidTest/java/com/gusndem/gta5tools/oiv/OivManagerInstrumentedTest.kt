package com.gusndem.gta5tools.oiv

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gusndem.gta5tools.rpfeditor.Rpf7Archive
import com.gusndem.gta5tools.rpfeditor.Rpf7Writer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID

/** Synthetic on-device archives and V3/V5 journals, never real game assets. */
@RunWith(AndroidJUnit4::class)
class OivManagerInstrumentedTest {
    private fun archive(root: File, name: String): File {
        val empty = File(root, "$name-empty.rpf")
        val b = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0x52504637).putInt(1).putInt(1).putInt(0)
        b.putInt(0).putInt(0x7FFFFF00).putInt(1).putInt(0)
        empty.writeBytes(b.array())
        val payload = File(root, "$name-original.txt").apply { writeText("original") }
        val out = File(root, "$name.rpf")
        ParcelFileDescriptor.open(empty, ParcelFileDescriptor.MODE_READ_ONLY).use { src ->
            ParcelFileDescriptor.open(out, ParcelFileDescriptor.MODE_READ_WRITE or
                ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE).use { dst ->
                Rpf7Writer.rebuild(src, Rpf7Archive.parse(src, empty.length()), dst,
                    emptyMap(), mapOf("data.txt" to payload), emptySet())
            }
        }
        return out
    }

    private data class Layer(val id: String, val dir: File, val plan: JSONObject)

    private fun layer(context: Context, root: File, archive: File, index: Int, title: String,
                      oldMetadata: Boolean = false): Layer {
        val id = String.format(Locale.ROOT, "txn-%020d-%s", index.toLong(), UUID.randomUUID())
        val dir = File(root, id).apply { mkdirs() }
        val home = File(dir, "backup").apply { mkdirs() }
        val stage = File(home, "fast-payloads").apply { mkdirs() }
        val payload = File(stage, "payload-0.bin").apply { writeText("new payload for $title") }
        val action = OivPackage.Action(listOf(archive.name), "data.txt", "unused", false)
        val fast = OivFastAppend(context.contentResolver, home)
        val plan = fast.prepare(archive.name, Uri.fromFile(archive), listOf(action), mapOf(action to payload)) {
            entries, path -> entries.singleOrNull { it.displayPath == path }
        }
        fast.apply(plan)
        File(home, "transaction.json").writeText(JSONObject().put("title", title).put("mode", "fast")
            .put("phase", "active").put("targets", JSONArray().put(plan)).toString())
        val meta = JSONObject().put("title", title).put("state", "active").put("actionCount", 1)
        if (!oldMetadata) meta.put("installedAt", 1234L + index).put("changes", JSONArray().put(
            JSONObject().put("kind", "REPLACE").put("destination", action.destination())))
        File(dir, "entry.json").writeText(meta.toString())
        stage.deleteRecursively()
        return Layer(id, dir, plan)
    }

    @Test fun restoreAllRestoresExactPriorBytesAndKeepsHistory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "oiv-manager-${System.nanoTime()}").apply { mkdirs() }
        try {
            val stack = File(root, "stack").apply { mkdirs() }
            val target = archive(root, "test")
            val before = target.readBytes()
            val a = layer(context, stack, target, 1, "Mod A", oldMetadata = true)
            val b = layer(context, stack, target, 2, "Mod B")
            val installed = target.readBytes()
            val manager = OivStackInstaller(context.contentResolver, stack, File(root, "legacy"), root)
            val items = manager.managerSnapshot().items
            assertEquals(listOf(a.id, b.id), items.map { it.id })
            assertNull(items[0].installedAt)
            assertNull(items[0].changes)
            assertEquals(1236L, items[1].installedAt ?: -1L)
            assertEquals(OivConflictPolicy.Kind.REPLACE, items[1].changes!!.single().kind)
            assertTrue(items.all { (it.backupBytes ?: 0L) > 0L })
            try {
                manager.restoreAll(listOf(b.id, a.id)) { }
                fail("Stale/reversed snapshot accepted")
            } catch (_: IllegalArgumentException) { }
            assertArrayEquals(installed, target.readBytes())
            val result = manager.restoreAll(listOf(a.id, b.id)) { }
            assertEquals(2, result.outcome.completed)
            assertNull(result.outcome.failedId)
            assertTrue(result.historyWarnings.isEmpty())
            assertArrayEquals(before, target.readBytes())
            assertFalse(a.dir.exists())
            assertFalse(b.dir.exists())
            val reopened = OivStackInstaller(context.contentResolver, stack, File(root, "legacy"), root)
            val after = reopened.managerSnapshot()
            assertTrue(after.items.isEmpty())
            assertEquals(listOf("Mod A", "Mod B"), after.history.events.map { it.title })
            assertTrue(after.history.events.all { it.kind == OivManagerHistory.Kind.RESTORE })
        } finally { root.deleteRecursively() }
    }

    @Test fun restoreAllStopsAfterSuccessfulNewestAndFailedMiddle() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "oiv-manager-failure-${System.nanoTime()}").apply { mkdirs() }
        try {
            val stack = File(root, "stack").apply { mkdirs() }
            val targetA = archive(root, "a")
            val targetB = archive(root, "b")
            val targetC = archive(root, "c")
            val beforeC = targetC.readBytes()
            val a = layer(context, stack, targetA, 1, "A")
            val b = layer(context, stack, targetB, 2, "B")
            val c = layer(context, stack, targetC, 3, "C")
            val afterA = targetA.readBytes()
            val offset = b.plan.getJSONArray("slots").getJSONObject(0).getLong("offset")
            RandomAccessFile(targetB, "rw").use { it.seek(offset); it.write(0xff) }
            val corruptB = targetB.readBytes()
            val manager = OivStackInstaller(context.contentResolver, stack, File(root, "legacy"), root)
            val outcome = manager.restoreAll(listOf(a.id, b.id, c.id)) { }
            assertEquals(1, outcome.outcome.completed)
            assertEquals(b.id, outcome.outcome.failedId)
            assertArrayEquals(beforeC, targetC.readBytes())
            assertArrayEquals(corruptB, targetB.readBytes())
            assertArrayEquals(afterA, targetA.readBytes())
            assertTrue(a.dir.exists())
            assertTrue(b.dir.exists())
            assertFalse(c.dir.exists())
            val snapshot = manager.managerSnapshot()
            assertEquals(listOf(a.id, b.id), snapshot.items.map { it.id })
            assertFalse(snapshot.items.last().active)
            assertEquals(listOf("C"), snapshot.history.events.map { it.title })
        } finally { root.deleteRecursively() }
    }

    @Test fun makeOldestPermanentKeepsGameBytesAndNewerRestoreReturnsToPermanentState() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "oiv-permanent-${System.nanoTime()}").apply { mkdirs() }
        try {
            val stack = File(root, "stack").apply { mkdirs() }
            val target = archive(root, "shared")
            val original = target.readBytes()
            val a = layer(context, stack, target, 1, "Mod A")
            val afterA = target.readBytes()
            val b = layer(context, stack, target, 2, "Mod B")
            val afterB = target.readBytes()
            val manager = OivStackInstaller(context.contentResolver, stack, File(root, "legacy"), root)
            try {
                manager.makePermanent(b.id) { }
                fail("Newer backup removed before the older layer")
            } catch (_: IllegalArgumentException) { }
            assertTrue(File(b.dir, "backup/transaction.json").exists())
            assertArrayEquals(afterB, target.readBytes())

            val result = manager.makePermanent(a.id) { }
            assertFalse(result.cleanupPending)
            assertTrue((result.releasedBytes ?: 0L) > 0L)
            assertTrue(result.warnings.isEmpty())
            assertFalse(File(a.dir, "backup").exists())
            assertTrue(File(a.dir, "entry.json").exists())
            assertArrayEquals(afterB, target.readBytes())
            val snapshot = manager.managerSnapshot()
            assertEquals(listOf(b.id), snapshot.items.map { it.id })
            assertEquals(listOf(a.id), snapshot.permanent.map { it.id })
            assertEquals(OivManagerHistory.Kind.PERMANENT, snapshot.history.events.first().kind)

            // Simulate interrupted cleanup with a durable permanent marker: leftover private
            // backup is not a restore layer and can be removed without touching the game.
            val residue = File(a.dir, "backup").apply { mkdirs() }
            File(residue, "leftover.bin").writeBytes(ByteArray(23))
            val pending = manager.managerSnapshot()
            assertEquals(listOf(b.id), pending.items.map { it.id })
            assertTrue(pending.permanent.single().cleanupPending)
            assertEquals(23L, pending.permanent.single().remainingBytes ?: -1L)
            assertFalse(manager.cleanupPermanent(a.id).cleanupPending)
            assertFalse(residue.exists())
            assertArrayEquals(afterB, target.readBytes())

            val restored = manager.restoreAll(listOf(b.id)) { }
            assertEquals(1, restored.outcome.completed)
            assertArrayEquals(afterA, target.readBytes())
            assertFalse(original.contentEquals(target.readBytes()))
            val reopened = OivStackInstaller(context.contentResolver, stack, File(root, "legacy"), root)
            assertTrue(reopened.managerSnapshot().items.isEmpty())
            assertEquals("Mod A", reopened.managerSnapshot().permanent.single().title)
        } finally { root.deleteRecursively() }
    }

    @Test fun unknownCurrentArchiveBlocksPermanentBeforeBackupDeletion() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "oiv-permanent-conflict-${System.nanoTime()}").apply { mkdirs() }
        try {
            val stack = File(root, "stack").apply { mkdirs() }
            val target = archive(root, "shared")
            val a = layer(context, stack, target, 1, "A")
            val b = layer(context, stack, target, 2, "B")
            val offset = b.plan.getJSONArray("slots").getJSONObject(0).getLong("offset")
            RandomAccessFile(target, "rw").use { it.seek(offset); it.write(0xff) }
            val corrupt = target.readBytes()
            val manager = OivStackInstaller(context.contentResolver, stack, File(root, "legacy"), root)
            try {
                manager.makePermanent(a.id) { }
                fail("Backup discarded despite external archive change")
            } catch (_: IllegalArgumentException) { }
            val snapshot = manager.managerSnapshot()
            assertEquals(listOf(a.id, b.id), snapshot.items.map { it.id })
            assertTrue(snapshot.permanent.isEmpty())
            assertTrue(File(a.dir, "backup/transaction.json").exists())
            assertTrue(File(b.dir, "backup/transaction.json").exists())
            assertArrayEquals(corrupt, target.readBytes())
        } finally { root.deleteRecursively() }
    }

    @Test fun legacyFastBackupCanBecomePermanentWithoutDeletingItsMarker() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "oiv-permanent-legacy-${System.nanoTime()}").apply { mkdirs() }
        try {
            val stack = File(root, "stack").apply { mkdirs() }
            val target = archive(root, "legacy")
            val a = layer(context, stack, target, 1, "Legacy Mod", oldMetadata = true)
            val installed = target.readBytes()
            val legacy = File(root, "legacy-backup")
            assertTrue(File(a.dir, "backup").renameTo(legacy))
            assertTrue(a.dir.deleteRecursively())
            val manager = OivStackInstaller(context.contentResolver, stack, legacy, root)
            assertEquals("legacy", manager.managerSnapshot().items.single().id)
            assertFalse(manager.makePermanent("legacy") { }.cleanupPending)
            assertEquals(setOf("entry.json"), legacy.listFiles()!!.map { it.name }.toSet())
            assertArrayEquals(installed, target.readBytes())
            assertTrue(manager.managerSnapshot().items.isEmpty())
            assertEquals("legacy", manager.managerSnapshot().permanent.single().id)
        } finally { root.deleteRecursively() }
    }

    @Test fun historyPersistsAndCorruptionDoesNotOverwriteIt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "oiv-history-${System.nanoTime()}").apply { mkdirs() }
        try {
            val history = OivManagerHistory(root)
            val install = OivManagerHistory.Event(OivManagerHistory.Kind.INSTALL, "Tester", "fast", 100L, 1)
            assertNull(history.append(install))
            assertNull(history.append(install.copy(kind = OivManagerHistory.Kind.RESTORE, at = 200L)))
            assertEquals(listOf(OivManagerHistory.Kind.RESTORE, OivManagerHistory.Kind.INSTALL),
                OivManagerHistory(root).snapshot().events.map { it.kind })
            val file = File(root, "history.json")
            file.writeText("corrupt")
            assertNotNull(history.snapshot().warning)
            assertNotNull(history.append(install))
            assertEquals("corrupt", file.readText())
        } finally { root.deleteRecursively() }
    }
}

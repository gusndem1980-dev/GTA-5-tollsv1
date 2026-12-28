package com.gusndem.gta5tools.rpfeditor

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class EmbeddedBackupRecordTest {
    @Test fun persistsAndRejectsChangedOrWrongSource() {
        val dir = java.nio.file.Files.createTempDirectory("embedded-backup-test").toFile()
        try {
            val original = EmbeddedBackupRecord.sha("original".byteInputStream())
            val edited = EmbeddedBackupRecord.sha("edited".byteInputStream())
            val record = EmbeddedBackupRecord("content://root", "dlc.rpf", original, edited)
            record.write(dir)
            val read = EmbeddedBackupRecord.read(dir)
            assertEquals(record, read)
            assertTrue(read.allowsRestore("content://root", edited))
            assertTrue(read.allowsRestore("content://root", original))
            assertFalse(read.allowsRestore("content://other", edited))
            assertFalse(read.allowsRestore("content://root", EmbeddedBackupRecord.sha("other".byteInputStream())))
            assertEquals(original, EmbeddedBackupRecord.hex(EmbeddedBackupRecord.bytes(original)))
        } finally { dir.deleteRecursively() }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMalformedDigest() {
        EmbeddedBackupRecord("content://root", "dlc.rpf", "bad", "bad")
    }
}

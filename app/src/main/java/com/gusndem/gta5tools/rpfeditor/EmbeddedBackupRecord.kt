package com.gusndem.gta5tools.rpfeditor

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Properties

/** One durable restore point. No implicit overwrite of a previous backup. */
internal data class EmbeddedBackupRecord(
    val source: String, val name: String, val original: String, val installed: String
) {
    init {
        require(source.isNotBlank() && name.isNotBlank())
        require(original.matches(Regex("[0-9a-f]{64}")) && installed.matches(Regex("[0-9a-f]{64}")))
    }

    fun allowsRestore(uri: String, current: String): Boolean =
        uri == source && (current == installed || current == original)

    fun write(directory: File) {
        val properties = Properties().apply {
            setProperty("source", source); setProperty("name", name)
            setProperty("original", original); setProperty("installed", installed)
        }
        FileOutputStream(File(directory, "record.properties")).use {
            properties.store(it, null)
            it.fd.sync()
        }
    }

    companion object {
        fun read(directory: File): EmbeddedBackupRecord {
            val p = Properties().apply { File(directory, "record.properties").inputStream().use { load(it) } }
            return EmbeddedBackupRecord(p.getProperty("source"), p.getProperty("name"),
                p.getProperty("original"), p.getProperty("installed"))
        }
        fun sha(input: InputStream): String = input.use {
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                if (n > 0) md.update(buffer, 0, n)
            }
            hex(md.digest())
        }
        fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
        fun bytes(hex: String): ByteArray = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}

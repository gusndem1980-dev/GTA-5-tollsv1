package com.gusndem.gta5tools.radio.core

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Play-policy-compliant automatic backup utility.
 * Saves untouched original station archives into the "audio converter backup" folder:
 * - Android 10+ (API 29+): Download/audio converter backup/ via MediaStore.Downloads (zero permissions)
 * - Android 7-9 (API 24-28): app external Downloads/audio converter backup/
 */
object BackupHelper {
    const val BACKUP_FOLDER_NAME = "audio converter backup"

    data class BackupResult(val fileName: String, val locationLabel: String)

    fun buildBackupFileName(originalName: String?): String {
        val clean = (originalName ?: "station.rpf").substringAfterLast('/')
        val base = clean.substringBeforeLast('.').ifBlank { "station" }
        val ext = clean.substringAfterLast('.', "rpf").ifBlank { "rpf" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "${base}_backup_${stamp}.$ext"
    }

    fun backupStationFile(
        context: Context,
        sourceFile: File,
        originalName: String?
    ): BackupResult {
        require(sourceFile.exists() && sourceFile.length() > 0L) {
            "Original station file is missing or empty"
        }
        val backupName = buildBackupFileName(originalName)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val relPath = "${Environment.DIRECTORY_DOWNLOADS}/$BACKUP_FOLDER_NAME"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, backupName)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create backup entry in Downloads")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out, bufferSize = 256 * 1024)
                    }
                    out.flush()
                } ?: throw IllegalStateException("Could not open backup output stream")

                val done = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, done, null, null)
                return BackupResult(
                    fileName = backupName,
                    locationLabel = "Download/$BACKUP_FOLDER_NAME/$backupName"
                )
            } catch (e: Exception) {
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Exception) {
                }
                throw e
            }
        } else {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            val folder = File(baseDir, BACKUP_FOLDER_NAME).apply { mkdirs() }
            val dest = File(folder, backupName)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out, bufferSize = 256 * 1024)
                    out.flush()
                }
            }
            return BackupResult(
                fileName = backupName,
                locationLabel = "$BACKUP_FOLDER_NAME/$backupName"
            )
        }
    }
}

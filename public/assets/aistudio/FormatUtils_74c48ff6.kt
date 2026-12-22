package com.gusndem.gta5tools.radio.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.gusndem.gta5tools.radio.core.AppLang
import com.gusndem.gta5tools.radio.core.AppStrings
import java.util.Locale

data class UriFileInfo(val name: String, val sizeBytes: Long)

object FormatUtils {
    fun formatSize(bytes: Long): String {
        val useComma = AppStrings.currentLang == AppLang.ID
        return when {
            bytes >= 1024L * 1024L -> {
                val mb = String.format(Locale.US, "%.1f", bytes.toDouble() / (1024.0 * 1024.0))
                val s = if (useComma) mb.replace('.', ',') else mb
                "$s MB"
            }
            bytes >= 1024L -> "${(bytes / 1024L)} KB"
            else -> "$bytes B"
        }
    }

    fun formatDurationMs(ms: Long): String {
        if (ms <= 0L) return "--:--"
        val totalSec = (ms + 500L) / 1000L
        val m = totalSec / 60L
        val s = totalSec % 60L
        return String.format(Locale.US, "%d:%02d", m, s)
    }

    fun formatSamplesDuration(samples: Long, sampleRate: Int = 48000): String {
        if (samples <= 0L || sampleRate <= 0) return "--:--"
        return formatDurationMs((samples * 1000L) / sampleRate.toLong())
    }

    fun queryUriInfo(context: Context, uri: Uri, fallbackName: String): UriFileInfo {
        var name = fallbackName
        var size = 0L
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !c.isNull(nameIdx)) name = c.getString(nameIdx)
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                }
            }
        } catch (_: Exception) {
        }
        return UriFileInfo(name, size)
    }

    fun codecLabel(codec: Int?): String = when (codec) {
        13 -> "Opus"
        0 -> "PCM"
        4 -> "IMA ADPCM"
        5 -> "XMA2"
        7 -> "MP3"
        12 -> "Vorbis"
        null -> "—"
        else -> "Codec $codec"
    }
}

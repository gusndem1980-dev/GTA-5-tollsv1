package com.gusndem.gta5tools.radio.core

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Lightweight preview player for auditioning selected MP3/audio tracks
 * before packing them into an AWC/RPF archive.
 */
class AudioPreviewPlayer(private val context: Context) {
    private var player: MediaPlayer? = null
    private val _playingUri = MutableStateFlow<String?>(null)
    val playingUri: StateFlow<String?> = _playingUri.asStateFlow()

    fun toggle(uri: Uri) {
        val key = uri.toString()
        if (_playingUri.value == key) {
            stop()
            return
        }
        stop()
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context, uri)
                setOnCompletionListener { stop() }
                setOnErrorListener { _, _, _ ->
                    stop()
                    true
                }
                setOnPreparedListener { it.start() }
                prepareAsync()
            }
            player = mp
            _playingUri.value = key
        } catch (_: Exception) {
            stop()
        }
    }

    fun stop() {
        try {
            player?.stop()
        } catch (_: Exception) {
        }
        try {
            player?.release()
        } catch (_: Exception) {
        }
        player = null
        _playingUri.value = null
    }
}

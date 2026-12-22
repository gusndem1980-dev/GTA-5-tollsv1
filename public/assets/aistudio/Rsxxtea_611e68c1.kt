package com.gusndem.gta5tools.radio.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Rockstar's modified XXTEA (RSXXTEA) cipher.
 * Faithful Kotlin port of rsxxtea.js.
 * Operates on ByteArrays whose length is a multiple of 4; key = 16 bytes.
 */
object Rsxxtea {
    private const val DELTA: UInt = 0x9E3779B9u
    private const val CONST: UInt = 0x7B3A207Fu

    private fun toWords(data: ByteArray): UIntArray {
        val n = data.size / 4
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val out = UIntArray(n)
        for (i in 0 until n) {
            out[i] = buf.getInt(i * 4).toUInt()
        }
        return out
    }

    private fun fromWords(words: UIntArray): ByteArray {
        val out = ByteArray(words.size * 4)
        val buf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        for (i in words.indices) {
            buf.putInt(i * 4, words[i].toInt())
        }
        return out
    }

    fun decrypt(data: ByteArray, keyBytes: ByteArray): ByteArray {
        require(data.size >= 4 && data.size % 4 == 0) { "RSXXTEA data length must be a positive multiple of 4" }
        require(keyBytes.size == 16) { "RSXXTEA key must be 16 bytes" }
        val key = toWords(keyBytes)
        val v = toWords(data)
        val n = v.size
        var b = v[0]
        var i = DELTA * (6 + 52 / n).toUInt()
        while (true) {
            val e = ((i shr 2) and 3u).toInt()
            for (bi in n - 1 downTo 0) {
                val a = if (bi > 0) v[bi - 1] else v[n - 1]
                val mx = (((a shr 5) xor (b shl 2)) + ((b shr 3) xor (a shl 4))) xor
                    ((i xor b) + (key[(bi and 3) xor e] xor a xor CONST))
                b = v[bi] - mx
                v[bi] = b
            }
            i -= DELTA
            if (i == 0u) break
        }
        return fromWords(v)
    }

    fun encrypt(data: ByteArray, keyBytes: ByteArray): ByteArray {
        require(data.size >= 4 && data.size % 4 == 0) { "RSXXTEA data length must be a positive multiple of 4" }
        require(keyBytes.size == 16) { "RSXXTEA key must be 16 bytes" }
        val key = toWords(keyBytes)
        val v = toWords(data)
        val n = v.size
        var rounds = 6 + 52 / n
        var total = 0u
        var z = v[n - 1]
        while (rounds > 0) {
            rounds -= 1
            total += DELTA
            val e = ((total shr 2) and 3u).toInt()
            for (p in 0 until n) {
                val y = v[(p + 1) % n]
                val mx = (((z shr 5) xor (y shl 2)) + ((y shr 3) xor (z shl 4))) xor
                    ((total xor y) + (key[(p and 3) xor e] xor z xor CONST))
                z = v[p] + mx
                v[p] = z
            }
        }
        return fromWords(v)
    }
}

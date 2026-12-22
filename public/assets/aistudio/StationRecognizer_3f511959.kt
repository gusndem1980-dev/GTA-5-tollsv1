package com.gusndem.gta5tools.radio.core

/**
 * Station recognition and structural verification.
 * Faithful Kotlin port of stations.js.
 */
object StationRecognizer {
    class RefusalException(val code: String, message: String) : Exception(message)

    data class DetectedSlot(val name: String, val samples: Long)

    data class MixHit(val file: String, val part: StationData.MixPart)

    fun unsupportedError(fileName: String): RefusalException? {
        val u = StationData.UNSUPPORTED[fileName] ?: return null
        return when (u.kind) {
            "mix" -> RefusalException("UNSUPPORTED_MIX", AppStrings.refMix(u.friendly))
            "talk" -> RefusalException("UNSUPPORTED_TALK", AppStrings.refTalk(u.friendly))
            "encrypted" -> RefusalException("ENCRYPTED", AppStrings.refEncryptedNamed(u.friendly))
            else -> RefusalException("UNSUPPORTED_OTHER", AppStrings.refOther(u.friendly.lowercase()))
        }
    }

    fun encryptedError(): RefusalException =
        RefusalException("ENCRYPTED", AppStrings.refEncrypted())

    fun unknownError(): RefusalException =
        RefusalException("UNKNOWN", AppStrings.refUnknown())

    fun isSongIdent(ident: AwcEngine.SlotIdentity?): Boolean {
        if (ident == null || ident.markers == null) return false
        if (ident.chanIds.size != 2) return false
        val sf = ident.info.streamFormat ?: return false
        if (sf.channels.size != 2) return false
        for (c in sf.channels) {
            if (c.codec != AwcEngine.CODEC_OPUS) return false
            if (c.sampleRate != AwcEngine.RATE) return false
        }
        val ents = AwcEngine.parseMarkers(ident.markers)
        return ents.any { it.hash == AwcEngine.TRACKID }
    }

    private fun matchMap(map: StationData.DiscreteStation, detected: List<DetectedSlot>): Boolean {
        if (detected.size != map.slots.size) return false
        for (i in map.slots.indices) {
            if (detected[i].name != map.slots[i].name) return false
            if (detected[i].samples != map.slots[i].samples) return false
        }
        return true
    }

    fun matchMixPart(entryName: String, ident: AwcEngine.SlotIdentity?): MixHit? {
        if (ident == null || ident.markers == null || ident.chanIds.size != 2) return null
        val sf = ident.info.streamFormat ?: return null
        if (sf.channels.size != 2) return null
        for (c in sf.channels) {
            if (c.codec != AwcEngine.CODEC_OPUS) return null
            if (c.sampleRate != AwcEngine.RATE) return null
        }
        val vals = AwcEngine.parseMarkers(ident.markers)
            .filter { it.hash == AwcEngine.TRACKID }
            .map { it.value.toLong() and 0xFFFFFFFFL }
        if (vals.isEmpty()) return null

        for ((file, st) in StationData.MIX_STATIONS) {
            for (p in st.parts) {
                if (p.awcName != entryName) continue
                if (ident.samples != p.samples) continue
                if (vals.size != p.trackIds.size) continue
                var same = true
                for (q in vals.indices) {
                    if (vals[q] != p.trackIds[q]) {
                        same = false
                        break
                    }
                }
                if (same) return MixHit(file, p)
            }
        }
        return null
    }

    fun recognizeMix(fileName: String?, hits: List<MixHit>): StationData.MixStation? {
        fun complete(file: String): StationData.MixStation? {
            val st = StationData.MIX_STATIONS[file] ?: return null
            for (part in st.parts) {
                if (hits.none { it.file == file && it.part == part }) return null
            }
            return st
        }
        if (fileName != null && StationData.MIX_STATIONS.containsKey(fileName)) {
            return complete(fileName) ?: throw unknownError()
        }
        var found: StationData.MixStation? = null
        for (file in StationData.MIX_STATIONS.keys) {
            val m = complete(file)
            if (m != null) {
                if (found != null) throw unknownError()
                found = m
            }
        }
        return found
    }

    fun recognizeDiscrete(fileName: String?, detected: List<DetectedSlot>): StationData.DiscreteStation {
        if (fileName != null && StationData.DISCRETE_STATIONS.containsKey(fileName)) {
            val st = StationData.DISCRETE_STATIONS[fileName]!!
            if (matchMap(st, detected)) return st
            throw unknownError()
        }
        var found: StationData.DiscreteStation? = null
        for (st in StationData.DISCRETE_STATIONS.values) {
            if (matchMap(st, detected)) {
                if (found != null) throw unknownError()
                found = st
            }
        }
        return found ?: throw unknownError()
    }

    fun ngStation(fileName: String?): StationData.MixStation? =
        if (fileName != null) StationData.NG_STATIONS[fileName] else null
}

package com.gusndem.gta5tools.rpfeditor

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale

/** Model type is determined from the file extension, not just the shared RSC7 version. */
internal enum class ModelFileKind(val resourceVersion: Int) {
    YFT(162), YDD(165), YDR(165);

    companion object {
        fun fromName(name: String): ModelFileKind? = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "yft" -> YFT
            "ydd" -> YDD
            "ydr" -> YDR
            else -> null
        }

        fun resolve(version: Int, selected: ModelFileKind?): ModelFileKind {
            val kind = selected ?: when (version) {
                162 -> YFT
                165 -> YDD // Legacy callers keep the existing dictionary interpretation.
                else -> error("Unsupported model resource version: $version")
            }
            require(version == kind.resourceVersion) {
                "${kind.name} resource version $version is unsupported; expected ${kind.resourceVersion}."
            }
            return kind
        }
    }
}

/** Explicit loose-file selection. The user chooses the model and optional texture dictionaries. */
internal object ModelPreviewInput {
    const val MAX_YTD_FILES = 16
    const val MAX_INPUT_BYTES = 64 * 1024 * 1024
    const val MAX_EXPANDED_BYTES = 96L * 1024 * 1024

    data class Selection(val modelIndex: Int, val kind: ModelFileKind, val textureIndices: List<Int>)

    fun select(names: List<String>): Selection {
        require(names.isNotEmpty() && names.size <= MAX_YTD_FILES + 1) {
            "Choose one model and up to $MAX_YTD_FILES YTD files."
        }
        val models = names.mapIndexedNotNull { index, name ->
            ModelFileKind.fromName(name)?.let { index to it }
        }
        require(models.size == 1) { "Choose exactly one YFT, YDD or YDR model." }
        val (index, kind) = models.single()
        val textures = names.indices.filter { it != index }
        require(textures.all { names[it].endsWith(".ytd", true) }) {
            "Only YTD texture dictionaries can accompany the model."
        }
        require(names.map { it.lowercase(Locale.ROOT) }.distinct().size == names.size) {
            "Duplicate file names; choose unambiguous model and texture files."
        }
        val pairNames = pairedYtdNames(names[index])
        return Selection(index, kind, textures.sortedBy { i ->
            pairNames.indexOfFirst { it.equals(names[i], true) }.let { if (it < 0) Int.MAX_VALUE else it }
        })
    }

    fun pairedYtdNames(modelName: String): List<String> {
        val base = modelName.substringBeforeLast('.').lowercase(Locale.ROOT)
        val canonical = base.removeSuffix("_hi").removeSuffix("+hi")
        return listOf("$base.ytd", "$canonical.ytd", "$canonical+hi.ytd").distinct()
    }

    fun readBounded(input: InputStream, cap: Int): ByteArray {
        require(cap > 0) { "Preview input size limit reached." }
        val result = ByteArrayOutputStream(minOf(cap, 32 * 1024))
        val buffer = ByteArray(32 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) {
                val one = input.read()
                if (one < 0) break
                require(total < cap) { "Preview input exceeds the size limit." }
                result.write(one); total++
            } else {
                require(n <= cap - total) { "Preview input exceeds the size limit." }
                result.write(buffer, 0, n); total += n
            }
        }
        return result.toByteArray()
    }

    /** Check flags before any large RSC7 allocation. */
    internal fun declaredSize(bytes: ByteArray, expectedVersion: Int): Long {
        require(Rsc7.isRsc7(bytes)) { "Invalid RSC7 resource header." }
        val r = BinReader(bytes)
        require(r.u32(4) == expectedVersion) { "Unexpected RSC7 version: ${r.u32(4)}." }
        val system = r.u32(8)
        val graphics = r.u32(12)
        require((system ushr 28) != 9 && (graphics ushr 28) != 9) {
            "Encrypted resources are not supported."
        }
        return (Rsc7.sizeFromFlags(system) + Rsc7.sizeFromFlags(graphics)).also {
            require(it in 1..MAX_EXPANDED_BYTES) { "Declared resource exceeds the preview limit." }
        }
    }

    class Budget {
        var remainingInputBytes = MAX_INPUT_BYTES
            private set
        var remainingExpandedBytes = MAX_EXPANDED_BYTES
            private set

        fun accept(bytes: ByteArray, version: Int) {
            require(bytes.size <= remainingInputBytes) { "Combined preview input exceeds 64 MiB." }
            val expanded = declaredSize(bytes, version)
            require(expanded <= remainingExpandedBytes) { "Combined declared resources exceed 96 MiB." }
            remainingInputBytes -= bytes.size
            remainingExpandedBytes -= expanded
        }
    }
}

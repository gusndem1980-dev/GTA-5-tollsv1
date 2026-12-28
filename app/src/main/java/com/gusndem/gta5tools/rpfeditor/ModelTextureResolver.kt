package com.gusndem.gta5tools.rpfeditor

import java.util.Locale

/** Lazy, bounded lookup of dictionaries containing missing shader textures. */
internal object ModelTextureResolver {
    const val MAX_CANDIDATES = 24
    data class Candidate(val name: String, val scope: Int, val key: String, val read: (Int) -> ByteArray)
    data class Result<T>(val documents: List<T>, val scanned: Int, val matched: Int)
    fun key(name: String): String = name.lowercase(Locale.ROOT)
    private fun canonical(name: String): String =
        key(name).removeSuffix(".ytd").removeSuffix("_hi").removeSuffix("+hi")

    // Scope 0 = same directory, 1 = other current directories, 2+ = open parents.
    fun ordered(candidates: List<Candidate>, wanted: Set<String>): List<Candidate> {
        val names = wanted.map(::canonical)
        fun relation(c: Candidate): Int {
            val stem = canonical(c.name)
            if (names.any { it == stem }) return 0
            if (stem.length >= 3 && names.any { it.startsWith(stem + "_") || stem.startsWith(it + "_") }) return 1
            return 2
        }
        return candidates.distinctBy { it.key }
            .filter { it.scope == 0 || relation(it) < 2 }
            .sortedWith(compareBy<Candidate>({ relation(it) }, { it.scope }, { key(it.name) }, { it.key }))
            .take(MAX_CANDIDATES)
    }

    fun <T> scan(candidates: List<Candidate>, wanted: Set<String>,
                 budget: ModelPreviewInput.Budget, parse: (ByteArray) -> T,
                 names: (T) -> Collection<String>): Result<T> {
        val missing = wanted.map(::key).toMutableSet()
        val found = mutableListOf<T>()
        var scanned = 0
        var readRemaining = budget.remainingInputBytes
        if (missing.isEmpty()) return Result(emptyList(), 0, 0)
        for (candidate in ordered(candidates, missing)) {
            if (missing.isEmpty() || readRemaining <= 0 || budget.remainingInputBytes <= 0 ||
                budget.remainingExpandedBytes <= 0) break
            scanned++
            try {
                val bytes = candidate.read(minOf(readRemaining, budget.remainingInputBytes))
                require(bytes.size <= readRemaining) { "Candidate exceeds scan input budget." }
                readRemaining -= bytes.size
                // Even a non-matching dictionary counts against the scan budget.
                budget.accept(bytes, 13)
                val doc = parse(bytes)
                val matches = names(doc).map(::key).filter { it in missing }
                if (matches.isNotEmpty()) {
                    found.add(doc)
                    missing.removeAll(matches.toSet())
                }
            } catch (_: Exception) {
                // Unreadable, incompatible or oversized candidate: continue.
            }
        }
        return Result(found, scanned, found.size)
    }
}

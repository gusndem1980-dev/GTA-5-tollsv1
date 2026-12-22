package com.gusndem.gta5tools.rpfeditor

internal data class BatchEntryInfo(
    val name: String,
    val displayPath: String,
    val isDirectory: Boolean,
    val encrypted: Boolean,
    val markedDeleted: Boolean
)

internal data class BatchDecision(
    val action: String,
    val targetPath: String?,
    val reason: String?,
    val targetPaths: List<String> = listOfNotNull(targetPath)
)

internal fun batchParentPath(displayPath: String): String =
    displayPath.substringBeforeLast('/', "")

internal fun planBatchMatch(
    fileName: String,
    currentFolder: String,
    entries: List<BatchEntryInfo>,
    stagedAdditionPaths: List<String>,
    forceAsIs: Boolean = false
): BatchDecision {
    fun decideEntry(entry: BatchEntryInfo): BatchDecision = when {
        entry.isDirectory -> BatchDecision(
            "SKIP", null,
            "$fileName dilewati: ${entry.displayPath} adalah folder."
        )
        entry.encrypted && !forceAsIs -> BatchDecision(
            "SKIP", null,
            "$fileName dilewati: ${entry.displayPath} terenkripsi."
        )
        else -> BatchDecision(
            "REPLACE", entry.displayPath,
            if (entry.markedDeleted) "tanda hapus dibatalkan" else null
        )
    }

    fun decideAll(matches: List<BatchEntryInfo>): BatchDecision {
        val files = matches.filter { !it.isDirectory }
        if (files.isEmpty()) return decideEntry(matches.first())
        return BatchDecision(
            "REPLACE", files.first().displayPath,
            "di-replace apa adanya di ${files.size} tempat",
            files.map { it.displayPath }
        )
    }

    val nameMatches = entries.filter { it.name.equals(fileName, ignoreCase = true) }
    val inFolder = nameMatches.filter {
        batchParentPath(it.displayPath).equals(currentFolder, ignoreCase = true)
    }
    if (inFolder.size == 1) return decideEntry(inFolder[0])
    if (inFolder.size > 1 && forceAsIs) return decideAll(inFolder)
    if (inFolder.size > 1) return BatchDecision(
        "SKIP", null,
        "$fileName dilewati: nama sama ditemukan beberapa kali di folder ini."
    )

    val stagedMatches = stagedAdditionPaths.filter {
        it.substringAfterLast('/').equals(fileName, ignoreCase = true)
    }
    val stagedInFolder = stagedMatches.filter {
        batchParentPath(it).equals(currentFolder, ignoreCase = true)
    }
    if (stagedInFolder.size == 1) {
        return BatchDecision("REPLACE_STAGED", stagedInFolder[0], "mengganti file BARU yang belum tersimpan")
    }

    if (nameMatches.isEmpty()) {
        if (stagedMatches.size == 1) {
            return BatchDecision("REPLACE_STAGED", stagedMatches[0], "mengganti file BARU yang belum tersimpan")
        }
        if (stagedMatches.size > 1 && forceAsIs) return BatchDecision(
            "REPLACE_STAGED", stagedMatches.first(),
            "di-replace apa adanya di ${stagedMatches.size} tempat",
            stagedMatches
        )
        if (stagedMatches.size > 1) return BatchDecision(
            "SKIP", null,
            "$fileName dilewati: nama sama ada di beberapa file BARU ter-stage."
        )
        val target = if (currentFolder.isEmpty()) fileName else "$currentFolder/$fileName"
        return BatchDecision("ADD", target, null)
    }
    if (nameMatches.size == 1) return decideEntry(nameMatches[0])
    if (currentFolder.isNotEmpty()) {
        return BatchDecision("ADD", "$currentFolder/$fileName", null)
    }
    if (forceAsIs) return decideAll(nameMatches)
    return BatchDecision(
        "SKIP", null,
        "$fileName dilewati: nama sama ditemukan di beberapa tempat dan tidak ada di folder ini."
    )
}

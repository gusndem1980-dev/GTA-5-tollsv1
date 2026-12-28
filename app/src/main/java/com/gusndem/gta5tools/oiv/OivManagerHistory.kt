package com.gusndem.gta5tools.oiv

import android.system.Os
import android.system.OsConstants
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Informational history only. The transaction journals remain the recovery source of truth. */
internal class OivManagerHistory(private val root: File) {
    companion object {
        const val LIMIT = 100
        private const val MAX_BYTES = 1024L * 1024L
    }

    enum class Kind { INSTALL, RESTORE, PERMANENT }
    data class Event(val kind: Kind, val title: String, val mode: String, val at: Long,
                     val actionCount: Int)
    data class Snapshot(val events: List<Event> = emptyList(), val warning: String? = null)

    private val file = File(root, "history.json")

    private fun read(): List<Event> {
        if (!file.exists()) return emptyList()
        require(file.isFile && file.length() in 1L..MAX_BYTES) { "Invalid OIV history file" }
        val json = JSONObject(file.readText())
        require(json.getInt("version") == 1) { "Unsupported OIV history version" }
        val entries = json.getJSONArray("events")
        require(entries.length() <= LIMIT) { "Invalid OIV history length" }
        return (0 until entries.length()).map { i ->
            val row = entries.getJSONObject(i)
            val time = row.getLong("at")
            val count = row.getInt("actionCount")
            require(time > 0 && count >= 0) { "Invalid OIV history entry" }
            Event(Kind.valueOf(row.getString("kind")), row.getString("title"),
                row.getString("mode"), time, count)
        }
    }

    fun snapshot(): Snapshot = try { Snapshot(read().asReversed()) }
        catch (e: Exception) { Snapshot(warning = "Cannot read history: ${e.message}") }

    private fun sync(dir: File) {
        val fd = Os.open(dir.absolutePath, OsConstants.O_RDONLY, 0)
        try { Os.fsync(fd) } finally { Os.close(fd) }
    }

    /** Keep failed logging separate from a successful game operation. Never overwrite unreadable history. */
    fun append(event: Event): String? = try {
        val previous = read()
        if (!root.exists()) {
            require(root.mkdirs()) { "Cannot create history directory" }
            root.parentFile?.let(::sync)
        }
        val recent = (previous + event.copy(title = event.title.take(300))).takeLast(LIMIT)
        val rows = JSONArray()
        for (item in recent) rows.put(JSONObject().put("kind", item.kind.name)
            .put("title", item.title).put("mode", item.mode).put("at", item.at)
            .put("actionCount", item.actionCount))
        val bytes = JSONObject().put("version", 1).put("events", rows).toString().toByteArray(Charsets.UTF_8)
        require(bytes.size.toLong() <= MAX_BYTES) { "History size limit" }
        val temp = File(root, "history.tmp")
        FileOutputStream(temp).use { out -> out.write(bytes); out.fd.sync() }
        Os.rename(temp.absolutePath, file.absolutePath)
        sync(root)
        null
    } catch (e: Exception) { "History not saved: ${e.message}" }
}

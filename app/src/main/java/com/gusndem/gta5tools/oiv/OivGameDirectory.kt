package com.gusndem.gta5tools.oiv

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract as Docs

/** A private remembered SAF tree URI, never a broad storage permission or raw file path. */
internal class OivGameDirectory(context: Context, checkStack: (Uri) -> Unit) {
    private val resolver = context.contentResolver
    private val prefs = context.getSharedPreferences("oiv_game_directory", Context.MODE_PRIVATE)

    private val selection = OivDirectorySelection<Uri>(
        read = { prefs.getString("root_uri", null)?.let { Uri.parse(it) } },
        write = ::save,
        checkStack = { uri: Uri ->
            requireTree(uri)
            checkStack(uri)
        },
        takePermission = { uri: Uri ->
            resolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        },
        checkAccess = ::requireAccessible
    )

    private fun save(uri: Uri): Boolean {
        val previous = prefs.getString("root_uri", null)
        if (prefs.edit().putString("root_uri", uri.toString()).commit()) return true
        // commit() can update the in-memory map even if the disk write fails.
        // Restore the old value best-effort and report failure to the caller.
        val rollback = prefs.edit()
        if (previous == null) rollback.remove("root_uri") else rollback.putString("root_uri", previous)
        rollback.commit()
        return false
    }

    private fun requireTree(uri: Uri) {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT && uri.authority != null && Docs.isTreeUri(uri)) {
            "Not a valid game directory URI"
        }
    }

    /** A grant can remain listed even if the directory is moved/deleted; query it read-only. */
    private fun requireAccessible(uri: Uri) {
        requireTree(uri)
        require(resolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }) { "Saved folder permission is missing; choose it again" }
        val doc = Docs.buildDocumentUriUsingTree(uri, Docs.getTreeDocumentId(uri))
        val reachable = resolver.query(doc, arrayOf(Docs.Document.COLUMN_MIME_TYPE),
            null, null, null)?.use { cursor ->
            cursor.moveToFirst() && cursor.getString(0) == Docs.Document.MIME_TYPE_DIR
        } ?: false
        require(reachable) { "Game directory no longer available; choose it again" }
    }

    fun restore(): Uri? = selection.restore()
    fun select(uri: Uri): Uri = selection.select(uri)
    fun validateAccess(uri: Uri) = requireAccessible(uri)
}

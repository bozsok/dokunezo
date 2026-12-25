package hu.sajat.docviewer.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject

data class SavedFolderItem(
    val treeUriString: String,
    val displayName: String
)

/**
 * A felhasználó által ACTION_OPEN_DOCUMENT_TREE (Google Play-kompatibilis SAF)
 * segítségével hozzáadott mappák szálbiztos tárolója.
 */
object SavedFoldersRepository {

    private const val PREFS_NAME = "docviewer_saved_folders"
    private const val KEY_FOLDERS = "folders_json"
    private const val KEY_GRID_MODE = "browser_grid_mode"
    private val lock = Any()

    fun isGridMode(context: Context): Boolean = synchronized(lock) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_GRID_MODE, false)
    }

    fun setGridMode(context: Context, grid: Boolean) = synchronized(lock) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_GRID_MODE, grid)
            .apply()
    }

    fun loadAll(context: Context): List<SavedFolderItem> = synchronized(lock) {
        loadAllLocked(context)
    }

    fun addFolder(context: Context, treeUri: Uri): SavedFolderItem? = synchronized(lock) {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
            return null
        }

        val name = resolveTreeDisplayName(context, treeUri)
        val uriStr = treeUri.toString()
        val current = loadAllLocked(context).toMutableList()
        current.removeAll { it.treeUriString == uriStr }
        val added = SavedFolderItem(uriStr, name)
        current.add(0, added)
        persistLocked(context, current)
        added
    }

    fun remove(context: Context, treeUriString: String) = synchronized(lock) {
        try {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(treeUriString),
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
        }
        val current = loadAllLocked(context).filterNot { it.treeUriString == treeUriString }
        persistLocked(context, current)
    }

    private fun resolveTreeDisplayName(context: Context, treeUri: Uri): String {
        try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    if (idx >= 0) {
                        val n = cursor.getString(idx)
                        if (!n.isNullOrBlank()) return n
                    }
                }
            }
            val fallback = docId.substringAfterLast(':').substringAfterLast('/')
            if (fallback.isNotBlank()) return fallback
        } catch (_: Exception) {
        }
        return "Mappa"
    }

    private fun loadAllLocked(context: Context): List<SavedFolderItem> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_FOLDERS, null) ?: return emptyList()
        val result = mutableListOf<SavedFolderItem>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val uri = obj.optString("uri", "")
                val name = obj.optString("name", "")
                if (uri.isNotBlank() && name.isNotBlank()) {
                    result.add(SavedFolderItem(uri, name))
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return result
    }

    private fun persistLocked(context: Context, items: List<SavedFolderItem>) {
        val arr = JSONArray()
        for (item in items) {
            val obj = JSONObject()
            obj.put("uri", item.treeUriString)
            obj.put("name", item.displayName)
            arr.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FOLDERS, arr.toString())
            .apply()
    }
}

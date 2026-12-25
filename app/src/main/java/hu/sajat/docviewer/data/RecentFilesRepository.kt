package hu.sajat.docviewer.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import hu.sajat.docviewer.domain.DocumentType
import org.json.JSONArray
import org.json.JSONObject

data class RecentFileItem(
    val uriString: String,
    val displayName: String,
    val type: DocumentType,
    val lastOpenedMs: Long,
    val sizeBytes: Long = -1L
)

/**
 * A legutóbb megnyitott, tartós olvasási jogosultsággal rendelkező dokumentumok tárolója.
 * Kívülről érkezett, csak ideiglenes jogú URI-kat nem ment el.
 */
object RecentFilesRepository {

    private const val PREFS_NAME = "docviewer_recents"
    private const val KEY_ITEMS = "recent_items_json"
    private const val MAX_ITEMS = 12
    private val lock = Any()

    @JvmStatic
    fun loadAll(context: Context): List<RecentFileItem> = synchronized(lock) {
        loadAllLocked(context)
    }

    private fun loadAllLocked(context: Context): List<RecentFileItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        val result = mutableListOf<RecentFileItem>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val uriStr = obj.optString("uri", "")
                val name = obj.optString("name", "")
                val typeName = obj.optString("type", DocumentType.UNKNOWN.name)
                val ts = obj.optLong("ts", 0L)
                val size = obj.optLong("size", -1L)
                if (uriStr.isNotBlank() && name.isNotBlank()) {
                    val type = try {
                        DocumentType.valueOf(typeName)
                    } catch (_: Exception) {
                        DocumentType.UNKNOWN
                    }
                    result.add(RecentFileItem(uriStr, name, type, ts, size))
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return result
    }

    /**
     * Csak akkor menti a fájlt az előzmények közé, ha a tartós olvasási jog
     * (FLAG_GRANT_READ_URI_PERMISSION) sikeresen megszerezhető rá.
     */
    @JvmStatic
    fun saveIfPersistable(
        context: Context,
        uri: Uri,
        displayName: String,
        type: DocumentType,
        sizeBytes: Long = -1L
    ): Boolean =
        synchronized(lock) {
            if (type == DocumentType.UNKNOWN) return false
            if (uri.scheme != "file") {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: SecurityException) {
                    return false
                } catch (_: Exception) {
                    return false
                }
            }

            val current = loadAllLocked(context).toMutableList()
            val uriStr = uri.toString()
            current.removeAll { it.uriString == uriStr }
            current.add(0, RecentFileItem(uriStr, displayName, type, System.currentTimeMillis(), sizeBytes))
            val trimmed = if (current.size > MAX_ITEMS) {
                val evicted = current.subList(MAX_ITEMS, current.size)
                for (item in evicted) {
                    releaseReadPermission(context, item.uriString)
                }
                current.subList(0, MAX_ITEMS)
            } else {
                current
            }
            persistLocked(context, trimmed)
            true
        }

    @JvmStatic
    fun remove(context: Context, uriString: String) = synchronized(lock) {
        releaseReadPermission(context, uriString)
        val current = loadAllLocked(context).filterNot { it.uriString == uriString }
        persistLocked(context, current)
    }

    @JvmStatic
    fun clearAll(context: Context) = synchronized(lock) {
        val all = loadAllLocked(context)
        for (item in all) {
            releaseReadPermission(context, item.uriString)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ITEMS)
            .apply()
    }

    private fun releaseReadPermission(context: Context, uriString: String) {
        val parsed = Uri.parse(uriString)
        if (parsed.scheme == "file") return
        try {
            context.contentResolver.releasePersistableUriPermission(
                parsed,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // Ha a jogosultság már korábban megszűnt, figyelmen kívül hagyjuk.
        } catch (_: Exception) {
        }
    }

    private fun persistLocked(context: Context, items: List<RecentFileItem>) {
        val array = JSONArray()
        for (item in items) {
            val obj = JSONObject()
            obj.put("uri", item.uriString)
            obj.put("name", item.displayName)
            obj.put("type", item.type.name)
            obj.put("ts", item.lastOpenedMs)
            obj.put("size", item.sizeBytes)
            array.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, array.toString())
            .apply()
    }
}

package hu.sajat.docviewer.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

/**
 * Megnyitásonként egyedi alkönyvtárba másolja a SAF content:// URI-t,
 * így két azonos nevű dokumentum nem ütközik, és a takarítás megbízható.
 */
object CacheFileBridge {

    private const val CACHE_SUBDIR = "opened_docs"
    private const val BUFFER_SIZE = 16 * 1024

    /**
     * Egy megnyitott ideiglenes fájl fogantyúja. Bezáráskor törli a saját alkönyvtárát.
     */
    class CachedDocument(
        val sessionDir: File,
        val file: File,
        val displayName: String
    ) : AutoCloseable {
        override fun close() {
            sessionDir.deleteRecursively()
        }
    }

    /**
     * Lekéri a dokumentum kijelzésre alkalmas nevét a ContentResolverből.
     */
    @JvmStatic
    fun queryDisplayName(context: Context, uri: Uri): String {
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        } catch (_: Exception) {
            // Ha a szolgáltató nem támogatja a DISPLAY_NAME lekérdezést, az URI utolsó szegmensét használjuk.
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "dokumentum"
    }

    /**
     * Lekéri a dokumentum méretét bájtban a ContentResolverből (-1, ha nem ismert).
     */
    @JvmStatic
    fun queryFileSize(context: Context, uri: Uri): Long {
        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && !cursor.isNull(idx)) {
                        return cursor.getLong(idx)
                    }
                }
            }
        } catch (_: Exception) {
        }
        return -1L
    }

    /**
     * Átmásolja a megadott URI tartalmát egy megnyitásonként egyedi gyorsítótár-alkönyvtárba.
     */
    @JvmStatic
    @Throws(IOException::class)
    fun copyToUniqueCacheFile(context: Context, uri: Uri, forcedExtension: String? = null): CachedDocument {
        val displayName = queryDisplayName(context, uri)
        val ext = (forcedExtension?.trimStart('.')?.takeIf { it.isNotBlank() }
            ?: displayName.substringAfterLast('.', "").lowercase().takeIf { it.matches(Regex("^[a-z0-9]{1,8}$")) }
            ?: "bin")

        val baseDir = File(context.cacheDir, CACHE_SUBDIR)
        val sessionDir = File(baseDir, UUID.randomUUID().toString())
        if (!sessionDir.mkdirs() && !sessionDir.isDirectory) {
            throw IOException("Nem sikerült létrehozni az ideiglenes könyvtárat.")
        }

        val targetFile = File(sessionDir, "doc.$ext")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: throw IOException("A fájl nem olvasható.")
        } catch (e: Exception) {
            sessionDir.deleteRecursively()
            if (e is IOException) throw e
            throw IOException("Hiba a fájl másolásakor.", e)
        }

        return CachedDocument(sessionDir, targetFile, displayName)
    }

    /**
     * Az alkalmazás indulásakor törli a korábbi futásokból esetlegesen hátramaradt ideiglenes fájlokat.
     */
    @JvmStatic
    fun clearStaleCache(context: Context) {
        val baseDir = File(context.cacheDir, CACHE_SUBDIR)
        if (baseDir.exists()) {
            baseDir.deleteRecursively()
        }
        // Korábbi váratlan bezárásból hátramaradt LibreOffice ideiglenes másolatok törlése
        context.cacheDir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.startsWith("LibreOffice")) {
                f.delete()
            }
        }
    }
}

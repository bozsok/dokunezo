package hu.sajat.docviewer.ui.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.LruCache
import hu.sajat.docviewer.data.CacheFileBridge
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class PasswordProtectedPdfException : IOException("A PDF jelszóval védett.")

/**
 * Szálbiztos PdfRenderer munkamenet:
 * - Megpróbálja közvetlenül, pozicionálható ParcelFileDescriptorral megnyitni a fájlt;
 *   ha a szolgáltató csak adatfolyamot ad, automatikusan helyi gyorsítótármásolatot készít.
 * - Egyetlen dedikált háttérszálon renderel (PdfRenderer nem szálbiztos).
 * - Bájtban rögzített LruCache-t és oldalankénti bájtkorlátot használ OOM ellen.
 */
class PdfDocumentSession private constructor(
    private val renderer: PdfRenderer,
    private val pfd: ParcelFileDescriptor,
    private val cachedCopy: CacheFileBridge.CachedDocument?
) : AutoCloseable {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val closed = AtomicBoolean(false)

    val pageCount: Int = renderer.pageCount

    private val cacheMaxBytes: Int = min(
        48 * 1024 * 1024,
        max(16 * 1024 * 1024, (Runtime.getRuntime().maxMemory() / 6L).toInt())
    )
    private val maxSinglePageBytes: Long = min(20L * 1024L * 1024L, cacheMaxBytes / 2L)

    private val bitmapCache = object : LruCache<String, Bitmap>(cacheMaxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    private val pageRatios = FloatArray(pageCount) { 0f }

    fun getCachedBitmap(pageIndex: Int, targetWidthPx: Int): Bitmap? {
        return bitmapCache.get(cacheKey(pageIndex, targetWidthPx))
    }

    fun getKnownAspectRatio(pageIndex: Int): Float {
        if (pageIndex < 0 || pageIndex >= pageCount) return 1.414f
        val r = pageRatios[pageIndex]
        return if (r > 0f) r else 1.414f
    }

    fun renderPageAsync(
        pageIndex: Int,
        requestedWidthPx: Int,
        onRendered: (Bitmap, Float) -> Unit
    ) {
        if (closed.get() || pageIndex < 0 || pageIndex >= pageCount) return
        val safeReqWidth = max(64, requestedWidthPx)
        val key = cacheKey(pageIndex, safeReqWidth)

        bitmapCache.get(key)?.let { cached ->
            onRendered(cached, getKnownAspectRatio(pageIndex))
            return
        }

        executor.execute {
            if (closed.get()) return@execute
            bitmapCache.get(key)?.let { cached ->
                mainHandler.post {
                    if (!closed.get()) onRendered(cached, getKnownAspectRatio(pageIndex))
                }
                return@execute
            }

            try {
                renderer.openPage(pageIndex).use { page ->
                    val pageW = max(1, page.width)
                    val pageH = max(1, page.height)
                    val aspect = pageH.toFloat() / pageW.toFloat()
                    pageRatios[pageIndex] = aspect

                    var bmpW = safeReqWidth
                    var bmpH = max(1, (bmpW * aspect).toInt())

                    // Oldalankénti bájtkorlát érvényesítése (ARGB_8888 = 4 bájt/pixel)
                    val estimatedBytes = bmpW.toLong() * bmpH.toLong() * 4L
                    if (estimatedBytes > maxSinglePageBytes) {
                        val downscale = sqrt(maxSinglePageBytes.toDouble() / estimatedBytes.toDouble())
                        bmpW = max(64, floor(bmpW * downscale).toInt())
                        bmpH = max(64, floor(bmpH * downscale).toInt())
                    }

                    val bitmap = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    bitmapCache.put(key, bitmap)
                    mainHandler.post {
                        if (!closed.get()) onRendered(bitmap, aspect)
                    }
                }
            } catch (_: Throwable) {
                // Egyedi oldalhibánál nem omlasztjuk össze a megjelenítőt
            }
        }
    }

    fun clearCache() {
        bitmapCache.evictAll()
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        executor.execute {
            try {
                renderer.close()
            } catch (_: Exception) {
            }
            try {
                pfd.close()
            } catch (_: Exception) {
            }
            try {
                cachedCopy?.close()
            } catch (_: Exception) {
            }
            bitmapCache.evictAll()
        }
        executor.shutdown()
    }

    private fun cacheKey(pageIndex: Int, widthPx: Int): String {
        // 64 px-es lépcsőkre kerekítjük a kulcsot, hogy apró zoom-eltéréseknél ne töredezzen a cache
        val bucket = ((widthPx + 31) / 64) * 64
        return "${pageIndex}_$bucket"
    }

    companion object {
        @Throws(IOException::class)
        fun open(context: Context, uri: Uri): PdfDocumentSession {
            // 1. Próbálkozás közvetlen, pozicionálható ParcelFileDescriptorral
            var directPfd: ParcelFileDescriptor? = null
            try {
                directPfd = if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                    ParcelFileDescriptor.open(java.io.File(uri.path!!), ParcelFileDescriptor.MODE_READ_ONLY)
                } else {
                    context.contentResolver.openFileDescriptor(uri, "r")
                }
                if (directPfd != null) {
                    val renderer = PdfRenderer(directPfd)
                    return PdfDocumentSession(renderer, directPfd, null)
                }
            } catch (se: SecurityException) {
                try { directPfd?.close() } catch (_: Exception) {}
                throw PasswordProtectedPdfException()
            } catch (_: IllegalArgumentException) {
                // Nem pozicionálható fájlleíró (pl. adatfolyam / pipe) → helyi másolatra váltunk
                try { directPfd?.close() } catch (_: Exception) {}
            } catch (_: IOException) {
                try { directPfd?.close() } catch (_: Exception) {}
            }

            // 2. Fallback: helyi másolat egyedi gyorsítótár-alkönyvtárba
            val cached = CacheFileBridge.copyToUniqueCacheFile(context, uri, "pdf")
            var localPfd: ParcelFileDescriptor? = null
            try {
                localPfd = ParcelFileDescriptor.open(cached.file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(localPfd)
                return PdfDocumentSession(renderer, localPfd, cached)
            } catch (se: SecurityException) {
                try { localPfd?.close() } catch (_: Exception) {}
                cached.close()
                throw PasswordProtectedPdfException()
            } catch (e: Exception) {
                try { localPfd?.close() } catch (_: Exception) {}
                cached.close()
                if (e is IOException) throw e
                throw IOException("A PDF-fájl sérült vagy nem megnyitható.", e)
            }
        }
    }
}

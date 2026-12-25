package hu.sajat.docviewer.domain

import android.content.Context
import android.net.Uri
import hu.sajat.docviewer.data.CacheFileBridge
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Háromlépcsős, megbízható dokumentumtípus-felismerő:
 * 1. MIME-típus (ContentResolver)
 * 2. Fájlnév-kiterjesztés (DISPLAY_NAME)
 * 3. Konténer- és tartalomvizsgálat (%PDF-, ZIP + [Content_Types].xml, OLE2 konténer + folyamok)
 */
object DocumentRouter {

    private val PDF_MAGIC = byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x2D) // %PDF-
    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)       // PK..
    private val OLE2_MAGIC = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
    )

    @JvmStatic
    fun resolve(context: Context, uri: Uri): DocumentType {
        // 1. MIME-típus alapú felismerés
        val mime = try {
            context.contentResolver.getType(uri)?.lowercase(Locale.ROOT)
        } catch (_: Exception) {
            null
        }
        val byMime = fromMimeType(mime)
        if (byMime != DocumentType.UNKNOWN) {
            return byMime
        }

        // 2. Fájlnév-kiterjesztés alapú felismerés
        val displayName = CacheFileBridge.queryDisplayName(context, uri)
        val byExt = fromExtension(displayName)
        if (byExt != DocumentType.UNKNOWN) {
            return byExt
        }

        // 3. Konténer- és tartalomvizsgálat (pl. application/octet-stream vagy kiterjesztés nélküli URI)
        return inspectContent(context, uri, displayName)
    }

    @JvmStatic
    fun fromMimeType(mime: String?): DocumentType {
        return when (mime?.lowercase(Locale.ROOT)) {
            "application/pdf" -> DocumentType.PDF
            "application/msword" -> DocumentType.DOC
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> DocumentType.DOCX
            "application/vnd.ms-excel" -> DocumentType.XLS
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> DocumentType.XLSX
            "application/vnd.ms-powerpoint" -> DocumentType.PPT
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.openxmlformats-officedocument.presentationml.slideshow" -> DocumentType.PPTX
            else -> DocumentType.UNKNOWN
        }
    }

    @JvmStatic
    fun fromExtension(fileName: String?): DocumentType {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT) ?: return DocumentType.UNKNOWN
        return when (ext) {
            "pdf" -> DocumentType.PDF
            "doc" -> DocumentType.DOC
            "docx" -> DocumentType.DOCX
            "xls" -> DocumentType.XLS
            "xlsx" -> DocumentType.XLSX
            "ppt" -> DocumentType.PPT
            "pptx", "ppsx" -> DocumentType.PPTX
            else -> DocumentType.UNKNOWN
        }
    }

    private fun inspectContent(context: Context, uri: Uri, displayName: String): DocumentType {
        val header = ByteArray(16)
        val headerRead = try {
            context.contentResolver.openInputStream(uri)?.use { it.read(header) } ?: 0
        } catch (_: Exception) {
            return DocumentType.UNKNOWN
        }
        if (headerRead < 4) return DocumentType.UNKNOWN

        // %PDF-
        if (startsWith(header, headerRead, PDF_MAGIC)) {
            return DocumentType.PDF
        }

        // ZIP / OOXML: [Content_Types].xml és belső mappák vizsgálata
        if (startsWith(header, headerRead, ZIP_MAGIC)) {
            return inspectOoxmlZip(context, uri)
        }

        // OLE2 bináris konténer: belső folyamnevek vizsgálata (UTF-16LE directory bejegyzések)
        if (startsWith(header, headerRead, OLE2_MAGIC)) {
            return inspectOle2(context, uri, displayName)
        }

        return DocumentType.UNKNOWN
    }

    private fun inspectOoxmlZip(context: Context, uri: Uri): DocumentType {
        var contentTypesXml: String? = null
        var hasWord = false
        var hasExcel = false
        var hasPpt = false

        try {
            context.contentResolver.openInputStream(uri)?.use { raw ->
                ZipInputStream(raw).use { zis ->
                    var scanned = 0
                    while (scanned < 128) {
                        val entry = zis.nextEntry ?: break
                        scanned++
                        val name = entry.name
                        when {
                            name == "[Content_Types].xml" -> {
                                val baos = ByteArrayOutputStream()
                                val buf = ByteArray(4096)
                                var total = 0
                                while (total < 65536) {
                                    val r = zis.read(buf)
                                    if (r <= 0) break
                                    baos.write(buf, 0, r)
                                    total += r
                                }
                                contentTypesXml = baos.toString("UTF-8")
                            }
                            name.startsWith("word/") -> hasWord = true
                            name.startsWith("xl/") -> hasExcel = true
                            name.startsWith("ppt/") -> hasPpt = true
                        }
                        if (contentTypesXml != null) break
                    }
                }
            }
        } catch (_: Exception) {
            return DocumentType.UNKNOWN
        }

        val ct = contentTypesXml
        if (ct != null) {
            if (ct.contains("wordprocessingml.document.main+xml")) return DocumentType.DOCX
            if (ct.contains("spreadsheetml.sheet.main+xml")) return DocumentType.XLSX
            if (ct.contains("presentationml.presentation.main+xml") ||
                ct.contains("presentationml.slideshow.main+xml")
            ) return DocumentType.PPTX
        }

        return when {
            hasWord -> DocumentType.DOCX
            hasExcel -> DocumentType.XLSX
            hasPpt -> DocumentType.PPTX
            else -> DocumentType.UNKNOWN
        }
    }

    private fun inspectOle2(context: Context, uri: Uri, displayName: String): DocumentType {
        // Kiterjesztés előnyben, ha van
        val byExt = fromExtension(displayName)
        if (byExt != DocumentType.UNKNOWN) return byExt

        // Korlátozott méretű előnézet beolvasása az UTF-16LE OLE2 folyamnevek kereséséhez
        val sample = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val baos = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                val maxBytes = 256 * 1024
                while (total < maxBytes) {
                    val r = input.read(buf)
                    if (r <= 0) break
                    baos.write(buf, 0, r)
                    total += r
                }
                baos.toByteArray()
            }
        } catch (_: Exception) {
            null
        } ?: return DocumentType.UNKNOWN

        val utf16Text = try {
            String(sample, Charsets.UTF_16LE)
        } catch (_: Exception) {
            ""
        }
        return when {
            utf16Text.contains("WordDocument") -> DocumentType.DOC
            utf16Text.contains("Workbook") || utf16Text.contains("Book") -> DocumentType.XLS
            utf16Text.contains("PowerPoint Document") -> DocumentType.PPT
            else -> DocumentType.UNKNOWN
        }
    }

    private fun startsWith(data: ByteArray, length: Int, prefix: ByteArray): Boolean {
        if (length < prefix.size) return false
        for (i in prefix.indices) {
            if (data[i] != prefix[i]) return false
        }
        return true
    }
}

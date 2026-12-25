package hu.sajat.docviewer.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import hu.sajat.docviewer.data.CacheFileBridge
import hu.sajat.docviewer.data.RecentFilesRepository
import hu.sajat.docviewer.domain.DocumentRouter
import hu.sajat.docviewer.domain.DocumentType
import hu.sajat.docviewer.ui.pdf.PdfViewerActivity
import org.libreoffice.LibreOfficeMainActivity
import java.util.concurrent.Executors

/**
 * Egységes, külső „Megnyitás ezzel” (ACTION_VIEW) belépési pont mind a 7 formátumhoz.
 * A típusfelismerést háttérszálon végzi, kizárólag olvasási joggal továbbítja a megfelelő
 * megjelenítőnek, és csak tartósan újranyitható URI esetén menti az előzmények közé.
 */
class DocumentLaunchActivity : AppCompatActivity() {

    private val resolveExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri: Uri? = intent?.data
        if (uri == null) {
            Toast.makeText(this, "Nem érkezett megnyitható fájl.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val appCtx = applicationContext
        resolveExecutor.execute {
            val resolved = DocumentRouter.resolve(appCtx, uri)
            val displayName = if (resolved != DocumentType.UNKNOWN) {
                CacheFileBridge.queryDisplayName(appCtx, uri)
            } else {
                ""
            }
            if (resolved != DocumentType.UNKNOWN) {
                val sizeBytes = CacheFileBridge.queryFileSize(appCtx, uri)
                RecentFilesRepository.saveIfPersistable(appCtx, uri, displayName, resolved, sizeBytes)
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (resolved == DocumentType.UNKNOWN) {
                    Toast.makeText(this, "Nem támogatott fájlformátum.", Toast.LENGTH_SHORT).show()
                    finish()
                    return@runOnUiThread
                }

                val targetClass = if (resolved.isPdf) {
                    PdfViewerActivity::class.java
                } else {
                    LibreOfficeMainActivity::class.java
                }

                val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    setClass(this@DocumentLaunchActivity, targetClass)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (!resolved.isPdf) {
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                }
                startActivity(viewIntent)
                finish()
            }
        }
    }

    override fun onDestroy() {
        resolveExecutor.shutdown()
        super.onDestroy()
    }
}

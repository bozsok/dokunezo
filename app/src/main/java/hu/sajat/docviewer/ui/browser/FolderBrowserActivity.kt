package hu.sajat.docviewer.ui.browser

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import hu.sajat.docviewer.data.RecentFilesRepository
import hu.sajat.docviewer.data.SavedFoldersRepository
import hu.sajat.docviewer.domain.DocumentRouter
import hu.sajat.docviewer.domain.DocumentType
import hu.sajat.docviewer.ui.pdf.PdfViewerActivity
import org.libreoffice.LibreOfficeMainActivity
import org.libreoffice.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Saját használatra optimalizált, közvetlen DokuNéző fájlböngésző:
 * - Azonnal a Letöltések (Download) mappában nyílik meg, köztes képernyők és
 *   Android rendszer-fájlválasztó nélkül.
 * - Kerekített kártyás lista- és rácsnézet, gyors ugrás (Letöltések, Dokumentumok, Belső tárhely).
 */
class FolderBrowserActivity : AppCompatActivity() {

    private data class FileEntry(
        val file: File,
        val isDirectory: Boolean,
        val docType: DocumentType,
        val sizeBytes: Long,
        val lastModifiedMs: Long
    )

    private lateinit var tvTitle: TextView
    private lateinit var btnToggleLayout: ImageButton
    private lateinit var quickBar: View
    private lateinit var pathBar: View
    private lateinit var chipDownloads: TextView
    private lateinit var chipDocuments: TextView
    private lateinit var chipStorage: TextView
    private lateinit var chipToggleFilter: TextView
    private lateinit var tvPath: TextView
    private lateinit var tvCount: TextView
    private lateinit var emptyCard: View
    private lateinit var tvEmptyTitle: TextView
    private lateinit var tvEmptyDesc: TextView
    private lateinit var btnGrantStorage: View
    private lateinit var btnBrowserSystemPicker: View
    private lateinit var listContainer: FrameLayout
    private lateinit var rvItems: RecyclerView
    private lateinit var loadingView: ProgressBar

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val storageRoot: File = Environment.getExternalStorageDirectory()
    private val downloadsDir: File = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    private val documentsDir: File = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)

    private var currentDir: File = downloadsDir
    private var isGridMode = false
    private var docsOnlyFilter = true
    private var currentEntries: List<FileEntry> = emptyList()
    private var loadGeneration = 0L

    private lateinit var adapter: BrowserAdapter

    private val legacyPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            loadDirectory(currentDir)
        } else {
            showPermissionRequired()
        }
    }

    private val fallbackSystemPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            openUriOnBackground(uri, null, -1L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_folder_browser)

        tvTitle = findViewById(R.id.tv_browser_title)
        btnToggleLayout = findViewById(R.id.btn_toggle_layout)
        quickBar = findViewById(R.id.browser_quick_bar)
        pathBar = findViewById(R.id.browser_path_bar)
        chipDownloads = findViewById(R.id.chip_dir_downloads)
        chipDocuments = findViewById(R.id.chip_dir_documents)
        chipStorage = findViewById(R.id.chip_dir_storage)
        chipToggleFilter = findViewById(R.id.chip_toggle_filter)
        tvPath = findViewById(R.id.tv_browser_path)
        tvCount = findViewById(R.id.tv_browser_count)
        emptyCard = findViewById(R.id.browser_empty_card)
        tvEmptyTitle = findViewById(R.id.tv_browser_empty_title)
        tvEmptyDesc = findViewById(R.id.tv_browser_empty_desc)
        btnGrantStorage = findViewById(R.id.btn_grant_storage)
        btnBrowserSystemPicker = findViewById(R.id.btn_browser_system_picker)
        listContainer = findViewById(R.id.browser_list_container)
        rvItems = findViewById(R.id.rv_browser_items)
        loadingView = findViewById(R.id.browser_loading)

        isGridMode = SavedFoldersRepository.isGridMode(this)
        currentDir = if (downloadsDir.exists()) downloadsDir else storageRoot

        findViewById<View>(R.id.btn_browser_back).setOnClickListener { navigateUpOrFinish() }
        btnGrantStorage.setOnClickListener { requestStorageAccess() }
        btnBrowserSystemPicker.setOnClickListener { fallbackSystemPickerLauncher.launch(arrayOf("*/*")) }

        btnToggleLayout.setOnClickListener {
            isGridMode = !isGridMode
            SavedFoldersRepository.setGridMode(this, isGridMode)
            applyLayoutMode()
        }

        chipDownloads.setOnClickListener { loadDirectory(if (downloadsDir.exists()) downloadsDir else storageRoot) }
        chipDocuments.setOnClickListener { loadDirectory(if (documentsDir.exists()) documentsDir else storageRoot) }
        chipStorage.setOnClickListener { loadDirectory(storageRoot) }

        chipToggleFilter.setOnClickListener {
            docsOnlyFilter = !docsOnlyFilter
            updateFilterChip()
            renderEntries()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                navigateUpOrFinish()
            }
        })

        adapter = BrowserAdapter(
            isGrid = { isGridMode },
            onClick = { entry -> onEntryClicked(entry) }
        )
        rvItems.adapter = adapter
        applyLayoutMode()
        updateFilterChip()
    }

    override fun onResume() {
        super.onResume()
        if (hasStoragePermission()) {
            loadDirectory(currentDir)
        } else {
            showPermissionRequired()
        }
    }

    private fun hasStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            legacyPermLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun showPermissionRequired() {
        tvTitle.text = "Fájlok böngészése"
        quickBar.visibility = View.GONE
        pathBar.visibility = View.GONE
        loadingView.visibility = View.GONE
        listContainer.visibility = View.GONE
        emptyCard.visibility = View.VISIBLE
        tvEmptyTitle.text = "Tárhely-hozzáférés szükséges"
        tvEmptyDesc.text = "Engedélyezd egyszer a hozzáférést a fájlokhoz, hogy közvetlenül a DokuNézőben böngészhesd a Letöltések és minden más mappát."
        btnGrantStorage.visibility = View.VISIBLE
        btnBrowserSystemPicker.visibility = View.VISIBLE
    }

    private fun navigateUpOrFinish() {
        val parent = currentDir.parentFile
        val rootPath = storageRoot.absolutePath
        if (currentDir.absolutePath == downloadsDir.absolutePath ||
            currentDir.absolutePath == documentsDir.absolutePath ||
            currentDir.absolutePath == rootPath ||
            parent == null ||
            !parent.absolutePath.startsWith(rootPath)
        ) {
            finish()
        } else {
            loadDirectory(parent)
        }
    }

    private fun applyLayoutMode() {
        btnToggleLayout.setImageResource(
            if (isGridMode) R.drawable.ic_dn_list_view else R.drawable.ic_dn_grid_view
        )
        if (isGridMode) {
            listContainer.background = null
            listContainer.setPadding(0, 0, 0, 0)
            rvItems.layoutManager = GridLayoutManager(this, 2)
        } else {
            listContainer.setBackgroundResource(R.drawable.bg_dn_list_card)
            listContainer.clipToOutline = true
            val pad = (1 * resources.displayMetrics.density).toInt().coerceAtLeast(1)
            listContainer.setPadding(pad, pad, pad, pad)
            rvItems.layoutManager = LinearLayoutManager(this)
        }
        rvItems.adapter = adapter
        adapter.notifyDataSetChanged()
    }

    private fun updateQuickDirChips() {
        val activeText = ContextCompat.getColor(this, R.color.dn_on_primary)
        val inactiveText = ContextCompat.getColor(this, R.color.dn_on_surface_variant)

        val cur = currentDir.absolutePath
        val isDl = cur.startsWith(downloadsDir.absolutePath)
        val isDoc = cur.startsWith(documentsDir.absolutePath)
        val isRoot = !isDl && !isDoc

        setChipState(chipDownloads, isDl, activeText, inactiveText)
        setChipState(chipDocuments, isDoc, activeText, inactiveText)
        setChipState(chipStorage, isRoot, activeText, inactiveText)
    }

    private fun updateFilterChip() {
        val activeText = ContextCompat.getColor(this, R.color.dn_on_primary)
        val inactiveText = ContextCompat.getColor(this, R.color.dn_on_surface_variant)
        chipToggleFilter.text = if (docsOnlyFilter) "Csak dokumentumok" else "Minden fájl"
        setChipState(chipToggleFilter, !docsOnlyFilter, activeText, inactiveText)
    }

    private fun setChipState(chip: TextView, active: Boolean, activeText: Int, inactiveText: Int) {
        chip.setBackgroundResource(if (active) R.drawable.bg_dn_chip_active else R.drawable.bg_dn_chip_inactive)
        chip.setTextColor(if (active) activeText else inactiveText)
    }

    private fun loadDirectory(dir: File) {
        currentDir = dir
        val gen = ++loadGeneration
        quickBar.visibility = View.VISIBLE
        pathBar.visibility = View.VISIBLE
        updateQuickDirChips()

        tvTitle.text = when (dir.absolutePath) {
            downloadsDir.absolutePath -> "Letöltések"
            documentsDir.absolutePath -> "Dokumentumok"
            storageRoot.absolutePath -> "Belső tárhely"
            else -> dir.name
        }
        val relPath = dir.absolutePath.removePrefix(storageRoot.absolutePath).ifEmpty { "/" }
        tvPath.text = relPath

        loadingView.visibility = View.VISIBLE
        emptyCard.visibility = View.GONE
        listContainer.visibility = View.GONE

        ioExecutor.execute {
            val rawFiles = try {
                dir.listFiles()?.filter { !it.name.startsWith(".") } ?: emptyList()
            } catch (_: Exception) {
                emptyList()
            }

            val entries = rawFiles.map { f ->
                val isDir = f.isDirectory
                val type = if (isDir) DocumentType.UNKNOWN else DocumentRouter.fromExtension(f.name)
                FileEntry(
                    file = f,
                    isDirectory = isDir,
                    docType = type,
                    sizeBytes = if (isDir) -1L else f.length(),
                    lastModifiedMs = f.lastModified()
                )
            }.sortedWith(
                compareByDescending<FileEntry> { it.isDirectory }
                    .thenByDescending { it.lastModifiedMs }
            )

            runOnUiThread {
                if (isFinishing || isDestroyed || gen != loadGeneration) return@runOnUiThread
                loadingView.visibility = View.GONE
                currentEntries = entries
                renderEntries()
            }
        }
    }

    private fun renderEntries() {
        val visible = if (docsOnlyFilter) {
            currentEntries.filter { it.isDirectory || it.docType != DocumentType.UNKNOWN }
        } else {
            currentEntries
        }

        tvCount.text = "${visible.size} elem"
        adapter.submitList(visible)

        if (visible.isEmpty()) {
            listContainer.visibility = View.GONE
            emptyCard.visibility = View.VISIBLE
            tvEmptyTitle.text = "Üres mappa"
            tvEmptyDesc.text = if (docsOnlyFilter) {
                "Ebben a mappában nincs támogatott dokumentum."
            } else {
                "Ez a mappa jelenleg üres."
            }
            btnGrantStorage.visibility = View.GONE
            btnBrowserSystemPicker.visibility = View.GONE
        } else {
            emptyCard.visibility = View.GONE
            listContainer.visibility = View.VISIBLE
        }
    }

    private fun onEntryClicked(entry: FileEntry) {
        if (entry.isDirectory) {
            loadDirectory(entry.file)
            return
        }

        val uri = Uri.fromFile(entry.file)
        openUriOnBackground(uri, entry.file.name, entry.sizeBytes, entry.docType)
    }

    private fun openUriOnBackground(
        uri: Uri,
        knownName: String?,
        knownSize: Long,
        knownType: DocumentType = DocumentType.UNKNOWN
    ) {
        val appCtx = applicationContext
        ioExecutor.execute {
            val resolved = if (knownType != DocumentType.UNKNOWN) {
                knownType
            } else {
                DocumentRouter.resolve(appCtx, uri)
            }
            if (resolved == DocumentType.UNKNOWN) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(this, "Nem támogatott fájlformátum.", Toast.LENGTH_SHORT).show()
                    }
                }
                return@execute
            }

            val displayName = knownName ?: hu.sajat.docviewer.data.CacheFileBridge.queryDisplayName(appCtx, uri)
            val size = if (knownSize >= 0L) knownSize else hu.sajat.docviewer.data.CacheFileBridge.queryFileSize(appCtx, uri)
            RecentFilesRepository.saveIfPersistable(appCtx, uri, displayName, resolved, size)

            val targetClass = if (resolved.isPdf) {
                PdfViewerActivity::class.java
            } else {
                LibreOfficeMainActivity::class.java
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                    setClass(this@FolderBrowserActivity, targetClass)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (!resolved.isPdf) {
                        addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                }
                startActivity(viewIntent)
            }
        }
    }

    override fun onDestroy() {
        ioExecutor.shutdown()
        super.onDestroy()
    }

    private class BrowserAdapter(
        private val isGrid: () -> Boolean,
        private val onClick: (FileEntry) -> Unit
    ) : RecyclerView.Adapter<BrowserAdapter.Holder>() {

        private var items: List<FileEntry> = emptyList()

        fun submitList(newItems: List<FileEntry>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = items.size

        override fun getItemViewType(position: Int): Int = if (isGrid()) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val layoutId = if (viewType == 1) R.layout.item_browser_grid else R.layout.item_browser_list
            val view = LayoutInflater.from(parent.context).inflate(layoutId, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val entry = items[position]
            val ctx = holder.itemView.context
            val density = ctx.resources.displayMetrics.density

            holder.tvName.text = entry.file.name

            if (entry.isDirectory) {
                holder.ivFolder.visibility = View.VISIBLE
                holder.tvBadge.visibility = View.GONE
                holder.iconBox.background = GradientDrawable().apply {
                    cornerRadius = 12f * density
                    setColor(ContextCompat.getColor(ctx, R.color.dn_doc_word_bg))
                }
                holder.tvMeta.text = "Mappa"
            } else {
                holder.ivFolder.visibility = View.GONE
                holder.tvBadge.visibility = View.VISIBLE

                val (label, textColorRes, bgColorRes) = when (entry.docType) {
                    DocumentType.PDF -> Triple("PDF", R.color.dn_doc_pdf, R.color.dn_doc_pdf_bg)
                    DocumentType.DOC -> Triple("DOC", R.color.dn_doc_word, R.color.dn_doc_word_bg)
                    DocumentType.DOCX -> Triple("DOCX", R.color.dn_doc_word, R.color.dn_doc_word_bg)
                    DocumentType.XLS -> Triple("XLS", R.color.dn_doc_sheet, R.color.dn_doc_sheet_bg)
                    DocumentType.XLSX -> Triple("XLSX", R.color.dn_doc_sheet, R.color.dn_doc_sheet_bg)
                    DocumentType.PPT -> Triple("PPT", R.color.dn_doc_slide, R.color.dn_doc_slide_bg)
                    DocumentType.PPTX -> Triple("PPTX", R.color.dn_doc_slide, R.color.dn_doc_slide_bg)
                    DocumentType.UNKNOWN -> Triple("FÁJL", R.color.dn_on_surface_variant, R.color.dn_surface_container)
                }
                holder.tvBadge.text = label
                holder.tvBadge.setTextColor(ContextCompat.getColor(ctx, textColorRes))
                holder.iconBox.background = GradientDrawable().apply {
                    cornerRadius = 12f * density
                    setColor(ContextCompat.getColor(ctx, bgColorRes))
                }
                holder.tvMeta.text = formatMeta(entry.sizeBytes, entry.lastModifiedMs)
            }

            holder.btnMore.visibility = View.GONE
            holder.divider?.visibility = if (position == items.lastIndex) View.GONE else View.VISIBLE
            holder.clickRoot.setOnClickListener { onClick(entry) }
        }

        private fun formatMeta(sizeBytes: Long, modifiedMs: Long): String {
            val parts = mutableListOf<String>()
            val hu = Locale("hu", "HU")
            if (sizeBytes >= 0L) {
                parts.add(
                    when {
                        sizeBytes >= 1024L * 1024L -> String.format(hu, "%.1f MB", sizeBytes / (1024.0 * 1024.0))
                        sizeBytes >= 1024L -> String.format(hu, "%d KB", (sizeBytes + 512L) / 1024L)
                        else -> "$sizeBytes B"
                    }
                )
            }
            if (modifiedMs > 0L) {
                val raw = SimpleDateFormat("MMM d.", hu).format(Date(modifiedMs))
                parts.add(raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase(hu) else it.toString() })
            }
            return parts.joinToString(" · ")
        }

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val clickRoot: View = view.findViewById(R.id.browser_row_root) ?: view.findViewById(R.id.browser_grid_root)
            val iconBox: FrameLayout = view.findViewById(R.id.browser_icon_box)
            val ivFolder: ImageView = view.findViewById(R.id.iv_browser_folder)
            val tvBadge: TextView = view.findViewById(R.id.tv_browser_badge)
            val tvName: TextView = view.findViewById(R.id.tv_browser_name)
            val tvMeta: TextView = view.findViewById(R.id.tv_browser_meta)
            val btnMore: ImageButton = view.findViewById(R.id.btn_browser_more)
            val divider: View? = view.findViewById(R.id.browser_row_divider)
        }
    }
}

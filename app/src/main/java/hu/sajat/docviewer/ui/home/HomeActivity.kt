package hu.sajat.docviewer.ui.home

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import hu.sajat.docviewer.data.CacheFileBridge
import hu.sajat.docviewer.data.RecentFileItem
import hu.sajat.docviewer.data.RecentFilesRepository
import hu.sajat.docviewer.data.ThemePreferences
import hu.sajat.docviewer.domain.DocumentRouter
import hu.sajat.docviewer.domain.DocumentType
import hu.sajat.docviewer.ui.browser.FolderBrowserActivity
import hu.sajat.docviewer.ui.pdf.PdfViewerActivity
import org.libreoffice.LibreOfficeMainActivity
import org.libreoffice.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * DokuNéző főoldal (Source/terv/főoldal/screen.png és code.html alapján):
 * - „Dokumentum megnyitása” kártya + „Fájl kiválasztása” és „Minden fájl mutatása”
 * - „Legutóbbi fájlok” formátumszűrő chipekkel (Mind, PDF, DOCX, XLSX, PPTX)
 * - Kártyás fájllista fájlmérettel, magyar dátumformázással és helyi menüvel
 */
class HomeActivity : AppCompatActivity() {

    private enum class FilterType { ALL, PDF, DOCX, XLSX, PPTX }

    private lateinit var tvFileCount: TextView
    private lateinit var emptyStateCard: View
    private lateinit var tvEmptyRecents: TextView
    private lateinit var recentListCard: View
    private lateinit var rvRecentFiles: RecyclerView
    private lateinit var adapter: RecentFilesAdapter

    private lateinit var chipViews: Map<FilterType, TextView>
    private var activeFilter: FilterType = FilterType.ALL
    private var allItems: List<RecentFileItem> = emptyList()

    private val openExecutor = Executors.newSingleThreadExecutor()

    private val openSystemPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) openDocumentUri(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)

        tvFileCount = findViewById(R.id.tv_file_count)
        emptyStateCard = findViewById(R.id.empty_state_card)
        tvEmptyRecents = findViewById(R.id.tv_empty_recents)
        recentListCard = findViewById(R.id.recent_list_card)
        rvRecentFiles = findViewById(R.id.rv_recent_files)

        val btnToggleTheme = findViewById<ImageButton>(R.id.btn_toggle_theme)
        updateThemeToggleIcon(btnToggleTheme)
        btnToggleTheme.setOnClickListener {
            ThemePreferences.toggleTheme(this)
            updateThemeToggleIcon(btnToggleTheme)
        }

        findViewById<View>(R.id.btn_open_folders).setOnClickListener {
            startActivity(Intent(this, FolderBrowserActivity::class.java))
        }

        findViewById<View>(R.id.btn_system_picker).setOnClickListener {
            openSystemPickerLauncher.launch(arrayOf("*/*"))
        }

        chipViews = mapOf(
            FilterType.ALL to findViewById(R.id.chip_all),
            FilterType.PDF to findViewById(R.id.chip_pdf),
            FilterType.DOCX to findViewById(R.id.chip_docx),
            FilterType.XLSX to findViewById(R.id.chip_xlsx),
            FilterType.PPTX to findViewById(R.id.chip_pptx)
        )
        chipViews.forEach { (filter, view) ->
            view.setOnClickListener {
                activeFilter = filter
                updateChipStyles()
                applyFilter()
            }
        }

        adapter = RecentFilesAdapter(
            onClick = { item -> openRecentItem(item) },
            onMoreClick = { anchor, item -> showRowMenu(anchor, item) }
        )
        rvRecentFiles.layoutManager = LinearLayoutManager(this)
        rvRecentFiles.adapter = adapter
        updateChipStyles()
    }

    override fun onResume() {
        super.onResume()
        refreshRecents()
    }

    private fun updateThemeToggleIcon(button: ImageButton) {
        val isDark = ThemePreferences.isDarkMode(this)
        button.setImageResource(if (isDark) R.drawable.ic_dn_light_mode else R.drawable.ic_dn_dark_mode)
    }

    private fun refreshRecents() {
        allItems = RecentFilesRepository.loadAll(this)
        applyFilter()
    }

    private fun updateChipStyles() {
        val activeText = ContextCompat.getColor(this, R.color.dn_on_primary)
        val inactiveText = ContextCompat.getColor(this, R.color.dn_on_surface_variant)
        chipViews.forEach { (filter, view) ->
            val selected = (filter == activeFilter)
            view.setBackgroundResource(
                if (selected) R.drawable.bg_dn_chip_active else R.drawable.bg_dn_chip_inactive
            )
            view.setTextColor(if (selected) activeText else inactiveText)
        }
    }

    private fun applyFilter() {
        val filtered = when (activeFilter) {
            FilterType.ALL -> allItems
            FilterType.PDF -> allItems.filter { it.type == DocumentType.PDF }
            FilterType.DOCX -> allItems.filter { it.type == DocumentType.DOC || it.type == DocumentType.DOCX }
            FilterType.XLSX -> allItems.filter { it.type == DocumentType.XLS || it.type == DocumentType.XLSX }
            FilterType.PPTX -> allItems.filter { it.type == DocumentType.PPT || it.type == DocumentType.PPTX }
        }

        tvFileCount.text = "${filtered.size} fájl"
        adapter.submitList(filtered)

        if (filtered.isEmpty()) {
            recentListCard.visibility = View.GONE
            emptyStateCard.visibility = View.VISIBLE
            tvEmptyRecents.text = if (allItems.isEmpty()) {
                "Még nincs megnyitott dokumentum."
            } else {
                "Nincs ilyen típusú legutóbbi fájl."
            }
        } else {
            emptyStateCard.visibility = View.GONE
            recentListCard.visibility = View.VISIBLE
        }
    }

    private fun showRowMenu(anchor: View, item: RecentFileItem) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, MENU_REMOVE_ONE, 0, "Eltávolítás a listából")
        popup.menu.add(0, MENU_CLEAR_ALL, 1, "Összes előzmény törlése")
        popup.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                MENU_REMOVE_ONE -> {
                    RecentFilesRepository.remove(this, item.uriString)
                    refreshRecents()
                    true
                }
                MENU_CLEAR_ALL -> {
                    RecentFilesRepository.clearAll(this)
                    refreshRecents()
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private fun openRecentItem(item: RecentFileItem) {
        val uri = Uri.parse(item.uriString)
        val appCtx = applicationContext
        openExecutor.execute {
            val readable = try {
                if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                    java.io.File(uri.path!!).canRead()
                } else {
                    appCtx.contentResolver.openInputStream(uri)?.use { true } ?: false
                }
            } catch (_: Exception) {
                false
            }
            if (!readable) {
                RecentFilesRepository.remove(appCtx, item.uriString)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    Toast.makeText(
                        this,
                        "A fájl már nem érhető el a készüléken.",
                        Toast.LENGTH_LONG
                    ).show()
                    refreshRecents()
                }
                return@execute
            }
            resolveAndOpenOnBackground(uri)
        }
    }

    private fun openDocumentUri(uri: Uri) {
        openExecutor.execute {
            resolveAndOpenOnBackground(uri)
        }
    }

    private fun resolveAndOpenOnBackground(uri: Uri) {
        val appCtx = applicationContext
        val resolved = DocumentRouter.resolve(appCtx, uri)
        if (resolved == DocumentType.UNKNOWN) {
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    Toast.makeText(this, "Nem támogatott fájlformátum.", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }

        val displayName = CacheFileBridge.queryDisplayName(appCtx, uri)
        val sizeBytes = CacheFileBridge.queryFileSize(appCtx, uri)
        RecentFilesRepository.saveIfPersistable(appCtx, uri, displayName, resolved, sizeBytes)

        val targetClass = if (resolved.isPdf) {
            PdfViewerActivity::class.java
        } else {
            LibreOfficeMainActivity::class.java
        }

        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            val viewIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                setClass(this@HomeActivity, targetClass)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (!resolved.isPdf) {
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
            }
            startActivity(viewIntent)
        }
    }

    override fun onDestroy() {
        openExecutor.shutdown()
        super.onDestroy()
    }

    private class RecentFilesAdapter(
        private val onClick: (RecentFileItem) -> Unit,
        private val onMoreClick: (View, RecentFileItem) -> Unit
    ) : RecyclerView.Adapter<RecentFilesAdapter.Holder>() {

        private var items: List<RecentFileItem> = emptyList()

        fun submitList(newItems: List<RecentFileItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_recent_file, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            val ctx = holder.itemView.context
            holder.tvName.text = item.displayName
            holder.tvMeta.text = formatMeta(item.sizeBytes, item.lastOpenedMs)

            val (label, textColorRes, bgColorRes) = when (item.type) {
                DocumentType.PDF -> Triple("PDF", R.color.dn_doc_pdf, R.color.dn_doc_pdf_bg)
                DocumentType.DOC -> Triple("DOC", R.color.dn_doc_word, R.color.dn_doc_word_bg)
                DocumentType.DOCX -> Triple("DOCX", R.color.dn_doc_word, R.color.dn_doc_word_bg)
                DocumentType.XLS -> Triple("XLS", R.color.dn_doc_sheet, R.color.dn_doc_sheet_bg)
                DocumentType.XLSX -> Triple("XLSX", R.color.dn_doc_sheet, R.color.dn_doc_sheet_bg)
                DocumentType.PPT -> Triple("PPT", R.color.dn_doc_slide, R.color.dn_doc_slide_bg)
                DocumentType.PPTX -> Triple("PPTX", R.color.dn_doc_slide, R.color.dn_doc_slide_bg)
                DocumentType.UNKNOWN -> Triple("FÁJL", R.color.dn_on_surface_variant, R.color.dn_surface_container)
            }

            val density = ctx.resources.displayMetrics.density
            holder.tvBadge.text = label
            holder.tvBadge.setTextColor(ContextCompat.getColor(ctx, textColorRes))
            holder.tvBadge.background = GradientDrawable().apply {
                cornerRadius = 12f * density
                setColor(ContextCompat.getColor(ctx, bgColorRes))
            }

            holder.divider.visibility = if (position == items.lastIndex) View.GONE else View.VISIBLE
            holder.rowRoot.setOnClickListener { onClick(item) }
            holder.btnMore.setOnClickListener { onMoreClick(it, item) }
        }

        private fun formatMeta(sizeBytes: Long, lastOpenedMs: Long): String {
            val parts = mutableListOf<String>()
            if (sizeBytes >= 0L) {
                parts.add(formatSizeHu(sizeBytes))
            }
            if (lastOpenedMs > 0L) {
                parts.add(formatDateHu(lastOpenedMs))
            }
            return parts.joinToString(" · ")
        }

        private fun formatSizeHu(bytes: Long): String {
            val hu = Locale("hu", "HU")
            return when {
                bytes >= 1024L * 1024L -> String.format(hu, "%.1f MB", bytes / (1024.0 * 1024.0))
                bytes >= 1024L -> String.format(hu, "%d KB", (bytes + 512L) / 1024L)
                else -> "$bytes B"
            }
        }

        private fun formatDateHu(timestampMs: Long): String {
            val now = Calendar.getInstance()
            val target = Calendar.getInstance().apply { timeInMillis = timestampMs }
            val hu = Locale("hu", "HU")

            val sameYear = now.get(Calendar.YEAR) == target.get(Calendar.YEAR)
            val dayDiff = now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR)
            return when {
                sameYear && dayDiff == 0 -> {
                    val time = SimpleDateFormat("HH:mm", hu).format(Date(timestampMs))
                    "Ma, $time"
                }
                sameYear && dayDiff == 1 -> "Tegnap"
                else -> {
                    val raw = SimpleDateFormat("MMM d.", hu).format(Date(timestampMs))
                    raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase(hu) else it.toString() }
                }
            }
        }

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val rowRoot: View = view.findViewById(R.id.row_root)
            val tvBadge: TextView = view.findViewById(R.id.tv_file_badge)
            val tvName: TextView = view.findViewById(R.id.tv_file_name)
            val tvMeta: TextView = view.findViewById(R.id.tv_file_meta)
            val btnMore: ImageButton = view.findViewById(R.id.btn_row_more)
            val divider: View = view.findViewById(R.id.row_divider)
        }
    }

    companion object {
        private const val MENU_REMOVE_ONE = 1
        private const val MENU_CLEAR_ALL = 2

        private val SUPPORTED_MIME_TYPES = arrayOf(
            "application/pdf",
            "application/msword",
            "application/vnd.ms-excel",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "application/vnd.openxmlformats-officedocument.presentationml.slideshow"
        )
    }
}

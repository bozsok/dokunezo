package hu.sajat.docviewer.ui.pdf

import android.content.ComponentCallbacks2
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import hu.sajat.docviewer.data.CacheFileBridge
import org.libreoffice.R
import java.util.concurrent.Executors
import kotlin.math.min

/**
 * Natív Android PdfRenderer alapú, csak olvasásra szolgáló PDF-megjelenítő.
 */
class PdfViewerActivity : AppCompatActivity() {

    private lateinit var toolbar: Toolbar
    private lateinit var zoomContainer: ZoomablePdfContainer
    private lateinit var recyclerView: RecyclerView
    private lateinit var pageIndicator: TextView
    private lateinit var loadingView: ProgressBar
    private lateinit var errorContainer: View
    private lateinit var errorText: TextView

    private val openExecutor = Executors.newSingleThreadExecutor()
    private val uiHandler = Handler(Looper.getMainLooper())
    private val hideIndicatorRunnable = Runnable {
        pageIndicator.animate()
            .alpha(0f)
            .setDuration(150L)
            .withEndAction { pageIndicator.visibility = View.GONE }
            .start()
    }
    private var session: PdfDocumentSession? = null
    private var adapter: PdfPageAdapter? = null
    private var currentLoadId: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pdf_viewer)

        toolbar = findViewById(R.id.pdf_toolbar)
        zoomContainer = findViewById(R.id.pdf_zoom_container)
        recyclerView = findViewById(R.id.pdf_recycler_view)
        pageIndicator = findViewById(R.id.pdf_page_indicator)
        loadingView = findViewById(R.id.pdf_loading)
        errorContainer = findViewById(R.id.pdf_error_container)
        errorText = findViewById(R.id.pdf_error_text)

        toolbar.setNavigationOnClickListener { finish() }
        findViewById<Button>(R.id.pdf_error_back_button).setOnClickListener { finish() }

        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                when (newState) {
                    RecyclerView.SCROLL_STATE_DRAGGING,
                    RecyclerView.SCROLL_STATE_SETTLING -> showPageIndicatorTemporarily(autoHide = false)
                    RecyclerView.SCROLL_STATE_IDLE -> scheduleHidePageIndicator()
                }
            }

            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy != 0) {
                    updatePageIndicatorText()
                    showPageIndicatorTemporarily(autoHide = rv.scrollState == RecyclerView.SCROLL_STATE_IDLE)
                }
            }
        })

        zoomContainer.onZoomSettled = { scale ->
            // Nagyítás befejezésekor élesebbre újrarendereljük a látható oldalakat (max 3x, bájtkorláton belül)
            adapter?.updateRenderScale(min(scale, 3f))
        }

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val uri: Uri? = intent?.data
        if (uri == null) {
            showError("Nem érkezett megnyitható PDF-fájl.")
            return
        }

        val displayName = CacheFileBridge.queryDisplayName(this, uri)
        toolbar.title = displayName

        closeCurrentSession()
        val loadId = ++currentLoadId
        loadingView.visibility = View.VISIBLE
        errorContainer.visibility = View.GONE
        pageIndicator.visibility = View.GONE

        openExecutor.execute {
            try {
                val opened = PdfDocumentSession.open(applicationContext, uri)
                runOnUiThread {
                    if (isFinishing || isDestroyed || loadId != currentLoadId) {
                        opened.close()
                        return@runOnUiThread
                    }
                    closeCurrentSession()
                    session = opened
                    loadingView.visibility = View.GONE
                    if (opened.pageCount == 0) {
                        showError("Ez a PDF-dokumentum nem tartalmaz oldalakat.")
                        return@runOnUiThread
                    }
                    val baseWidth = resources.displayMetrics.widthPixels.coerceAtLeast(360)
                    val pageAdapter = PdfPageAdapter(opened, baseWidth)
                    adapter = pageAdapter
                    recyclerView.adapter = pageAdapter
                    updatePageIndicatorText()
                    pageIndicator.visibility = View.GONE
                }
            } catch (_: PasswordProtectedPdfException) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && loadId == currentLoadId) {
                        showError("Ez a PDF-dokumentum jelszóval védett, jelenleg nem nyitható meg.")
                    }
                }
            } catch (_: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && loadId == currentLoadId) {
                        showError("A PDF-fájl nem nyitható meg vagy sérült.")
                    }
                }
            }
        }
    }

    private fun updatePageIndicatorText() {
        val total = session?.pageCount ?: return
        val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
        val firstVisible = lm.findFirstVisibleItemPosition()
        val lastVisible = lm.findLastVisibleItemPosition()
        if (firstVisible < 0 || lastVisible < 0) return

        // Ha elértük a dokumentum legalsó pontját és az utolsó oldal látszik, azt mutatjuk
        if (!recyclerView.canScrollVertically(1) && lastVisible == total - 1) {
            pageIndicator.text = "$total / $total"
            return
        }

        // Egyébként azt az oldalt mutatjuk, amely a képernyő függőleges közepét fedi (vagy a legnagyobb látható területű)
        val rvHeight = recyclerView.height
        val centerY = rvHeight / 2
        var bestPos = firstVisible
        var maxVisibleHeight = -1

        for (pos in firstVisible..lastVisible) {
            val child = lm.findViewByPosition(pos) ?: continue
            if (child.top <= centerY && child.bottom >= centerY) {
                bestPos = pos
                break
            }
            val visibleTop = child.top.coerceAtLeast(0)
            val visibleBottom = child.bottom.coerceAtMost(rvHeight)
            val visibleH = (visibleBottom - visibleTop).coerceAtLeast(0)
            if (visibleH > maxVisibleHeight) {
                maxVisibleHeight = visibleH
                bestPos = pos
            }
        }

        pageIndicator.text = "${bestPos + 1} / $total"
    }

    private fun showPageIndicatorTemporarily(autoHide: Boolean) {
        val total = session?.pageCount ?: return
        if (total <= 1) return
        uiHandler.removeCallbacks(hideIndicatorRunnable)
        pageIndicator.animate().cancel()
        updatePageIndicatorText()
        pageIndicator.alpha = 1f
        pageIndicator.visibility = View.VISIBLE
        if (autoHide) {
            scheduleHidePageIndicator()
        }
    }

    private fun scheduleHidePageIndicator() {
        uiHandler.removeCallbacks(hideIndicatorRunnable)
        uiHandler.postDelayed(hideIndicatorRunnable, 500L)
    }

    private fun showError(message: String) {
        loadingView.visibility = View.GONE
        pageIndicator.visibility = View.GONE
        errorText.text = message
        errorContainer.visibility = View.VISIBLE
    }

    private fun closeCurrentSession() {
        recyclerView.adapter = null
        adapter = null
        session?.close()
        session = null
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            session?.clearCache()
        }
    }

    override fun onDestroy() {
        uiHandler.removeCallbacks(hideIndicatorRunnable)
        closeCurrentSession()
        openExecutor.shutdown()
        super.onDestroy()
    }

    private class PdfPageAdapter(
        private val session: PdfDocumentSession,
        private val baseWidthPx: Int
    ) : RecyclerView.Adapter<PdfPageAdapter.PageViewHolder>() {

        private var renderScale: Float = 1f

        fun updateRenderScale(newScale: Float) {
            val clamped = newScale.coerceIn(1f, 3f)
            if (kotlin.math.abs(clamped - renderScale) >= 0.25f) {
                renderScale = clamped
                notifyDataSetChanged()
            }
        }

        override fun getItemCount(): Int = session.pageCount

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_pdf_page, parent, false)
            return PageViewHolder(view)
        }

        override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
            holder.boundPosition = position
            val targetWidth = (baseWidthPx * renderScale).toInt()
            val expectedHeight = (baseWidthPx * session.getKnownAspectRatio(position)).toInt()

            holder.imageView.minimumHeight = expectedHeight

            val cached = session.getCachedBitmap(position, targetWidth)
            if (cached != null) {
                holder.imageView.setImageBitmap(cached)
                return
            }

            // Ha van 1x-es előnézet a cache-ben, addig azt mutatjuk, míg az élesebb render elkészül
            val fallback = session.getCachedBitmap(position, baseWidthPx)
            holder.imageView.setImageBitmap(fallback)

            session.renderPageAsync(position, targetWidth) { bitmap, aspect ->
                if (holder.boundPosition == position) {
                    holder.imageView.minimumHeight = (baseWidthPx * aspect).toInt()
                    holder.imageView.setImageBitmap(bitmap)
                }
            }
        }

        class PageViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val imageView: ImageView = view.findViewById(R.id.pdf_page_image)
            var boundPosition: Int = RecyclerView.NO_POSITION
        }
    }
}

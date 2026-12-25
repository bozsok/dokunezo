package hu.sajat.docviewer.ui.pdf

import android.content.Context
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.FrameLayout
import kotlin.math.max
import kotlin.math.min

/**
 * Pinch-to-zoom (1x–4x), dupla koppintásos nagyítás (1x <-> 2.5x) és pásztázás (pan)
 * konténer a belső PDF RecyclerView köré. Nagyítás végén jelzi az új skálát az éles újrarendereléshez.
 */
class ZoomablePdfContainer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    var currentScale: Float = 1f
        private set

    var onZoomSettled: ((Float) -> Unit)? = null

    private var translateX = 0f
    private var translateY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var isDragging = false

    private val minScale = 1f
    private val maxScale = 4f
    private val doubleTapScale = 2.5f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val prevScale = currentScale
                val nextScale = (currentScale * detector.scaleFactor).coerceIn(minScale, maxScale)
                if (nextScale != prevScale) {
                    val focusX = detector.focusX - width / 2f
                    val focusY = detector.focusY - height / 2f
                    val factor = nextScale / prevScale
                    translateX = (translateX - focusX) * factor + focusX
                    translateY = (translateY - focusY) * factor + focusY
                    currentScale = nextScale
                    applyTransform()
                }
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                onZoomSettled?.invoke(currentScale)
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (currentScale > 1.15f) {
                    currentScale = 1f
                    translateX = 0f
                    translateY = 0f
                } else {
                    val focusX = e.x - width / 2f
                    val focusY = e.y - height / 2f
                    currentScale = doubleTapScale
                    translateX = -focusX * (doubleTapScale - 1f)
                    translateY = -focusY * (doubleTapScale - 1f)
                }
                applyTransform()
                onZoomSettled?.invoke(currentScale)
                return true
            }
        }
    )

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(ev)
        gestureDetector.onTouchEvent(ev)

        if (scaleDetector.isInProgress) {
            isDragging = false
            return true
        }

        if (currentScale > 1.01f) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchX = ev.x
                    lastTouchY = ev.y
                    isDragging = true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isDragging && ev.pointerCount == 1) {
                        val dx = ev.x - lastTouchX
                        val dy = ev.y - lastTouchY
                        lastTouchX = ev.x
                        lastTouchY = ev.y

                        val prevTx = translateX
                        val prevTy = translateY
                        translateX += dx
                        translateY += dy
                        applyTransform()

                        // Ha a függőleges határ elérése után tovább görget a felhasználó,
                        // engedjük tovább a RecyclerView-nak az oldalak közötti görgetést.
                        val consumedX = translateX != prevTx
                        val consumedY = translateY != prevTy
                        if (consumedX || consumedY) {
                            return true
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isDragging = false
                }
            }
        }

        return super.dispatchTouchEvent(ev)
    }

    private fun applyTransform() {
        val child: View = getChildAt(0) ?: return
        val maxTx = max(0f, (width * (currentScale - 1f)) / 2f)
        val maxTy = max(0f, (height * (currentScale - 1f)) / 2f)
        translateX = translateX.coerceIn(-maxTx, maxTx)
        translateY = translateY.coerceIn(-maxTy, maxTy)
        if (currentScale <= 1.01f) {
            currentScale = 1f
            translateX = 0f
            translateY = 0f
        }
        child.scaleX = currentScale
        child.scaleY = currentScale
        child.translationX = translateX
        child.translationY = translateY
    }
}

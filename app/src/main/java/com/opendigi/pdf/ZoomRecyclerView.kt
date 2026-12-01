package com.opendigi.pdf

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.max
import kotlin.math.min

/**
 * RecyclerView com zoom por pinça e toque duplo.
 * Em 100% a rolagem é a normal da lista; com zoom, o próprio componente trata o arraste.
 */
class ZoomRecyclerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : RecyclerView(context, attrs) {

    var scale = 1f
        private set
    private var posX = 0f
    private var posY = 0f
    private var superCancelled = false

    /** Chamado quando o gesto de zoom termina, para redesenhar as páginas com mais nitidez. */
    var onZoomSettled: ((Float) -> Unit)? = null
    var onSingleTap: (() -> Unit)? = null

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoomTo(scale * d.scaleFactor, d.focusX, d.focusY)
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            onZoomSettled?.invoke(scale)
        }
    })

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            onSingleTap?.invoke()
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (scale > 1.05f) zoomTo(1f, e.x, e.y) else zoomTo(DOUBLE_TAP_SCALE, e.x, e.y)
            onZoomSettled?.invoke(scale)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
            if (scale <= 1f || scaleDetector.isInProgress) return false
            posX -= dx
            val before = computeVerticalScrollOffset()
            scrollBy(0, (dy / scale).toInt())
            val consumed = (computeVerticalScrollOffset() - before) * scale
            posY -= (dy - consumed)
            clamp()
            invalidate()
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
            if (scale <= 1f) return false
            fling(0, (-vy / scale).toInt())
            return true
        }
    })

    fun zoomTo(newScale: Float, focusX: Float, focusY: Float) {
        val s = newScale.coerceIn(MIN_SCALE, MAX_SCALE)
        val factor = s / scale
        posX = focusX - (focusX - posX) * factor
        posY = focusY - (focusY - posY) * factor
        scale = s
        clamp()
        invalidate()
    }

    private fun clamp() {
        if (scale <= 1f) {
            scale = 1f
            posX = 0f
            posY = 0f
            return
        }
        posX = min(0f, max(width - width * scale, posX))
        posY = min(0f, max(height - height * scale, posY))
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            superCancelled = false
            if (scale > 1f) stopScroll()
        }
        scaleDetector.onTouchEvent(ev)
        val handledByGesture = gestureDetector.onTouchEvent(ev)

        if (scale > 1f || scaleDetector.isInProgress || ev.pointerCount > 1) {
            if (!superCancelled) {
                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                super.onTouchEvent(cancel)
                cancel.recycle()
                superCancelled = true
            }
            return true
        }
        if (superCancelled) return handledByGesture
        return super.onTouchEvent(ev) || handledByGesture
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        // Com zoom ou com dois dedos, todos os toques vêm para cá.
        if (scale > 1f || e.pointerCount > 1) return true
        return super.onInterceptTouchEvent(e)
    }

    override fun dispatchDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(posX, posY)
        canvas.scale(scale, scale)
        super.dispatchDraw(canvas)
        canvas.restore()
    }

    companion object {
        const val MIN_SCALE = 1f
        const val MAX_SCALE = 5f
        const val DOUBLE_TAP_SCALE = 2.5f
    }
}

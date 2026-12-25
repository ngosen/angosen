package io.github.ngosen.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.ngosen.keyboard.PhotoFit
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** The whole photo with a frame around the part behind the keys: a drag moves the frame, two fingers resize it. */
internal class PhotoPlaceView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    var photo: Photo? = null
        set(value) {
            field = value
            requestLayout()
            invalidate()
        }

    /** The keyboard's height for its width. */
    var shape = 0.8f
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }
    private var x = 0.5f
    private var y = 0.5f
    private var zoom = 1f

    /** Told each new place, 0 to 1 both ways, and how much is enlarged, while the frame changes. */
    var onPlace: ((x: Float, y: Float, zoom: Float) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shade = Paint().apply { color = 0x99000000.toInt() }
    private val dark = line(4f, 0xff1b1f1d.toInt())
    private val light = line(2f, 0xffffffff.toInt())
    private val whole = RectF()
    private val part = RectF()
    private var finger = -1
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val roomX get() = whole.width() - part.width() - dark.strokeWidth
    private val roomY get() = whole.height() - part.height() - dark.strokeWidth
    private var drags = false
    private var moving = false
    private var downX = 0f
    private var downY = 0f
    private var pinchSpan = 0f
    private var pinchZoom = 1f
    private var lastX = 0f
    private var lastY = 0f

    private fun line(dp: Float, colour: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp * density
        color = colour
    }

    fun place(x: Float, y: Float, zoom: Float) {
        this.x = x
        this.y = y
        this.zoom = zoom
        invalidate()
    }

    /** Enlarges the photo around the middle of what shows. */
    fun zoomTo(value: Float) {
        val p = photo?.picture ?: return
        val old = crop(p)
        zoom = value.coerceIn(1f, PhotoFit.MOST_ZOOM)
        val new = crop(p)
        x = PhotoFit.place(old.left + old.width / 2, new.width, p.width.toFloat())
        y = PhotoFit.place(old.top + old.height / 2, new.height, p.height.toFloat())
        invalidate()
        onPlace?.invoke(x, y, zoom)
    }

    private fun crop(p: Bitmap) =
        PhotoFit.crop(p.width, p.height, SHAPE_WIDTH, (SHAPE_WIDTH * shape).roundToInt().coerceAtLeast(1), x, y, zoom)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val p = photo?.picture
        val most = (MOST_HEIGHT_DP * density).roundToInt()
        setMeasuredDimension(width, if (p == null) most else minOf(most, (width.toLong() * p.height / p.width).toInt().coerceAtLeast(1)))
    }

    override fun onDraw(canvas: Canvas) {
        val p = photo?.picture ?: return
        val scale = minOf(width.toFloat() / p.width, height.toFloat() / p.height)
        val left = (width - p.width * scale) / 2
        whole.set(left, 0f, left + p.width * scale, p.height * scale)
        canvas.drawBitmap(p, null, whole, picture)
        val c = crop(p)
        part.set(left + c.left * scale, c.top * scale, left + (c.left + c.width) * scale, (c.top + c.height) * scale)
        canvas.drawRect(whole.left, whole.top, whole.right, part.top, shade)
        canvas.drawRect(whole.left, part.bottom, whole.right, whole.bottom, shade)
        canvas.drawRect(whole.left, part.top, part.left, part.bottom, shade)
        canvas.drawRect(part.right, part.top, whole.right, part.bottom, shade)
        // Light on dark, to show on any photo; inside, or the edges of the view would cut it.
        part.inset(dark.strokeWidth / 2, dark.strokeWidth / 2)
        canvas.drawRect(part, dark)
        canvas.drawRect(part, light)
    }

    @SuppressLint("ClickableViewAccessibility") // a drag, with nothing for a click to do
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (photo == null) return false
                // Outside the frame one finger scrolls the page, but a pinch may start there.
                val near = NEAR_DP * density
                drags = event.x in part.left - near..part.right + near && event.y in part.top - near..part.bottom + near
                moving = false
                downX = event.x
                downY = event.y
                // The page would take a drag up or down for a scroll: right when the frame cannot go there.
                if (drags && roomY > 1) parent.requestDisallowInterceptTouchEvent(true)
            }
            // Android's own detector ignores fingers close together, as they are on a view this small.
            MotionEvent.ACTION_POINTER_DOWN -> if (event.pointerCount == 2) {
                parent.requestDisallowInterceptTouchEvent(true)
                pinchSpan = span(event)
                pinchZoom = zoom
            }
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 2) {
                if (pinchSpan > 0) zoomTo(pinchZoom * span(event) / pinchSpan)
            } else if (drags && event.pointerCount == 1 && event.getPointerId(0) == finger) {
                if (!moving) {
                    val dx = abs(event.x - downX)
                    val dy = abs(event.y - downY)
                    // A tap or a resting finger moves nothing.
                    if (maxOf(dx, dy) < slop) return true
                    if (roomY <= 1 && dy > dx) {
                        drags = false
                        return true
                    }
                    moving = true
                    parent.requestDisallowInterceptTouchEvent(true)
                }
                if (roomX > 1) x = (x + (event.x - lastX) / roomX).coerceIn(0f, 1f)
                if (roomY > 1) y = (y + (event.y - lastY) / roomY).coerceIn(0f, 1f)
                invalidate()
                onPlace?.invoke(x, y, zoom)
            }
            // A third finger, or one of the two gone: the next pinch starts afresh.
            MotionEvent.ACTION_POINTER_UP -> {
                pinchSpan = 0f
                drags = true
                moving = true
            }
        }
        // The finger left after a pinch starts its drag from where it is.
        finger = event.getPointerId(0)
        lastX = event.x
        lastY = event.y
        return true
    }

    private fun span(event: MotionEvent) =
        hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0)).coerceAtLeast(LEAST_SPAN_DP * density)

    private companion object {
        const val LEAST_SPAN_DP = 24
        const val NEAR_DP = 8
        const val MOST_HEIGHT_DP = 200
        const val SHAPE_WIDTH = 1000
    }
}

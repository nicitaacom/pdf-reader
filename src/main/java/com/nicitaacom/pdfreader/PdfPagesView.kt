package com.nicitaacom.pdfreader

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.pdf.PdfRendererPreV
import android.graphics.pdf.RenderParams
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.SizeF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.OverScroller
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 1 open PDF: the pages under each other, each as wide as the screen at 100%.
 * 1 finger scrolls, 2 fingers zoom (100% - 300%), a double tap zooms to 200% and back.
 *
 * The screen shows 2 layers:
 * - [pictures]: every page near the screen, rendered once at 100%
 * - [sharp]: only the part that is on the screen, rendered at the current zoom - 1 whole page at 300% would take 26 MB
 *
 * Android's PDF engine does 1 thing at a time, so [worker] is 1 thread and does 1 job at a time. [startNextJob] picks
 * the job from what is on the screen at that moment: a fast scroll through 500 pages never renders the pages it passed.
 *
 * NewApi + InlinedApi: Android 14 got PdfRendererPreV with a Google Play system update (S extension 13, the SHARK 9 has
 * 24). On a phone without that update [open] ends in NoClassDefFoundError and ReaderActivity shows what to install.
 */
@SuppressLint("ViewConstructor", "NewApi", "InlinedApi")
class PdfPagesView(context: Context, private val colours: Colours) : View(context) {
    private class Sharp(val bitmap: Bitmap, val x: Int, val y: Int, val zoom: Float)

    private val worker = Executors.newSingleThreadExecutor()
    private var pdf: PdfRendererPreV? = null
    private var isBusy = false
    private var isClosed = false
    private var startAt = 0f

    // page sizes in PDF points. Every page starts with the size of page 1, measurePages() finds the right ones
    private var sizes = emptyArray<SizeF>()
    private var measured = 0

    // the top of each page at 100% in pixels, 1 entry more than pages: the last one is the end of the PDF
    private var tops = FloatArray(0)
    private val gap = context.dp(8)

    var zoom = 1f
        private set
    private var offsetX = 0f // how far the PDF is scrolled, in pixels at the current zoom
    private var offsetY = 0f

    private val pictures = HashMap<Int, Bitmap>()
    private var sharp: Sharp? = null
        set(value) {
            free(field?.bitmap)
            field = value
        }
    private val blank = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

    private val paper = Paint().apply { color = if (colours.isDark) Color.BLACK else Color.WHITE }
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        if (colours.isDark) colorFilter = ColorMatrixColorFilter(DARK_PAGE)
    }

    private val scroller = OverScroller(context)
    private var zoomAnimation: ValueAnimator? = null

    // the round label at the right edge: page 3 / 12 while scrolling, 150% while zooming. A finger can drag it
    private var page = -1
    private val label = RectF()
    private var labelText = ""
    private var labelAlpha = 0f
    private var isLabelDragged = false
    private var grabbedAt = 0f
    private val labelFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colours.fill }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colours.textOn(colours.fill)
        textSize = context.dp(14).toFloat()
        textAlign = Paint.Align.CENTER
    }
    private val labelFade = ValueAnimator.ofFloat(1f, 0f).apply {
        startDelay = 1500
        duration = 300
        addUpdateListener {
            labelAlpha = it.animatedValue as Float
            invalidate()
        }
    }

    // ---- open and close

    /** `startAt` 3.25 = a quarter of page 4 is scrolled past. `onError` gets the reason when the PDF does not open. */
    fun open(file: File, startAt: Float, onOpen: () -> Unit, onError: (Throwable) -> Unit) {
        this.startAt = startAt
        worker.execute {
            val opened = runCatching {
                val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val pdf = try {
                    PdfRendererPreV(descriptor)
                } catch (error: Throwable) {
                    descriptor.close()
                    throw error
                }
                val firstSize = pdf.openPage(0).use(::sizeOf)
                pdf to Array(pdf.pageCount) { firstSize }
            }
            context.mainExecutor.execute {
                opened.onFailure(onError).onSuccess { (pdf, sizes) ->
                    if (isClosed) return@onSuccess pdf.close()
                    this.pdf = pdf
                    this.sizes = sizes
                    onOpen()
                    if (width > 0) layoutPages(startAt)
                }
            }
        }
    }

    fun close() {
        isClosed = true
        labelFade.cancel()
        zoomAnimation?.cancel()
        freeAll()
        val opened = pdf
        worker.execute { opened?.close() }
        worker.shutdown()
    }

    // ---- where each page is

    /** 3.25 = a quarter of page 4 is scrolled past. Stays right when a page size changes or the phone is turned. */
    val position: Float
        get() {
            if (sizes.isEmpty() || tops.isEmpty()) return startAt
            val y = offsetY / zoom
            val page = pageAt(y)
            return page + ((y - tops[page]) / heightOf(page)).coerceIn(0f, 0.999f)
        }

    private val lastPage get() = sizes.size - 1
    private val visible get() = pageAt(offsetY / zoom)..pageAt((offsetY + height) / zoom)
    private val maxX get() = width * zoom - width
    private val maxY get() = (tops.last() - gap) * zoom - height

    private fun heightOf(page: Int) = tops[page + 1] - tops[page] - gap

    // y in pixels at 100%
    private fun pageAt(y: Float): Int {
        val found = tops.binarySearch(y)
        return (if (found >= 0) found else -found - 2).coerceIn(0, lastPage)
    }

    // the page's rectangle on the screen. Whole pixels: half a pixel would blur the text
    private fun placeOf(page: Int): Rect {
        val left = -offsetX.roundToInt()
        val top = (tops[page] * zoom - offsetY).roundToInt()
        return Rect(left, top, left + (width * zoom).roundToInt(), top + (heightOf(page) * zoom).roundToInt())
    }

    private fun layoutPages(position: Float) {
        var top = 0f
        tops = FloatArray(sizes.size + 1)
        for (page in sizes.indices) {
            tops[page] = top
            top += width * sizes[page].height / sizes[page].width + gap
        }
        tops[sizes.size] = top
        val page = position.toInt().coerceIn(0, lastPage)
        moveTo(offsetX, (tops[page] + (position - page) * heightOf(page)) * zoom)
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        if (sizes.isEmpty() || width == 0) return
        val position = position
        if (width != oldWidth) {
            freeAll()
        }
        layoutPages(position)
    }

    // at once: left to Android's clean-up, the pictures of 20 passed pages stay in memory for a while
    private fun free(picture: Bitmap?) {
        if (picture !== blank) picture?.recycle()
    }

    private fun freeAll() {
        pictures.values.forEach(::free)
        pictures.clear()
        sharp = null
    }

    // ---- move and zoom

    private fun moveTo(x: Float, y: Float) {
        offsetX = x.coerceIn(0f, max(0f, maxX))
        // a PDF shorter than the screen stays in the middle
        offsetY = if (maxY <= 0) maxY / 2 else y.coerceIn(0f, maxY)
        updatePage()
        invalidate()
        startNextJob()
    }

    // the point under the fingers stays under the fingers
    private fun zoomTo(newZoom: Float, x: Float, y: Float) {
        val factor = newZoom.coerceIn(1f, MAX_ZOOM) / zoom
        zoom = newZoom.coerceIn(1f, MAX_ZOOM)
        moveTo((offsetX + x) * factor - x, (offsetY + y) * factor - y)
        showLabel(resources.getString(R.string.percent, (zoom * 100).roundToInt()))
    }

    private fun animateZoom(newZoom: Float, x: Float, y: Float) {
        scroller.forceFinished(true)
        zoomAnimation?.cancel()
        zoomAnimation = ValueAnimator.ofFloat(zoom, newZoom).apply {
            duration = 200
            addUpdateListener { zoomTo(it.animatedValue as Float, x, y) }
            // after a zoom from the ☰ menu no finger is lifted, so nothing else would start the sharp layer
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = startNextJob()
            })
            start()
        }
    }

    /** Zoom in from the ☰ menu: 150%, 200%, 300%, then back to 100% */
    val nextZoom: Float get() = ZOOM_STEPS.firstOrNull { it > zoom + 0.01f } ?: 1f

    // towards the top left, where the text starts: from the middle, 300% showed only the empty paper below a short invoice
    fun zoomToNext() {
        if (sizes.isNotEmpty()) animateZoom(nextZoom, width * TEXT_START, height * TEXT_START)
    }

    private val zoomDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomTo(zoom * detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    }).apply { isQuickScaleEnabled = false }

    private val moveDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent): Boolean {
            scroller.forceFinished(true)
            return true
        }

        override fun onScroll(first: MotionEvent?, now: MotionEvent, moveX: Float, moveY: Float): Boolean {
            moveTo(offsetX + moveX, offsetY + moveY)
            if (!zoomDetector.isInProgress) showPageLabel()
            return true
        }

        override fun onFling(first: MotionEvent?, now: MotionEvent, speedX: Float, speedY: Float): Boolean {
            scroller.fling(
                offsetX.roundToInt(), offsetY.roundToInt(), -speedX.roundToInt(), -speedY.roundToInt(),
                0, maxX.roundToInt(), 0, max(0f, maxY).roundToInt(),
            )
            postInvalidateOnAnimation()
            return true
        }

        override fun onDoubleTap(event: MotionEvent): Boolean {
            animateZoom(if (zoom > 1.05f) 1f else 2f, event.x, event.y)
            return true
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (tops.isEmpty() || dragLabel(event)) return true
        zoomDetector.onTouchEvent(event)
        moveDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP) startNextJob()
        return true
    }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        moveTo(scroller.currX.toFloat(), scroller.currY.toFloat())
        showPageLabel()
        postInvalidateOnAnimation()
    }

    // ---- render

    private fun startNextJob() {
        val pdf = pdf ?: return
        if (isBusy || isClosed || tops.isEmpty()) return
        val visible = visible
        val near = max(0, visible.first - 1)..min(lastPage, visible.last + 1)
        for (page in pictures.keys.filter { it !in near }) free(pictures.remove(page))
        val isBlurred = visible.any { page -> (pictures[page]?.width ?: 0) < (width * zoom).roundToInt() }
        if (!isBlurred) sharp = null

        val nextVisible = visible.firstOrNull { it !in pictures }
        val nextNear = near.firstOrNull { it !in pictures }
        when {
            nextVisible != null -> renderPage(pdf, nextVisible)
            isBlurred && isStill() && !isSharpDone() -> renderSharp(pdf)
            nextNear != null -> renderPage(pdf, nextNear)
            measured < sizes.size && isStill() -> measurePages(pdf)
        }
    }

    private fun isStill() =
        scroller.isFinished && zoomAnimation?.isRunning != true && !zoomDetector.isInProgress

    private fun isSharpDone(): Boolean =
        sharp?.let { it.zoom == zoom && it.x == offsetX.roundToInt() && it.y == offsetY.roundToInt() } ?: false

    // `work` on the worker thread, `show` on the main thread, then the next job. A page that fails stays white
    private fun <T> startJob(work: () -> T, show: (T) -> Unit, onError: () -> Unit) {
        isBusy = true
        worker.execute {
            val result = runCatching(work)
            context.mainExecutor.execute {
                isBusy = false
                if (!isClosed) {
                    result.onSuccess(show).onFailure { onError() }
                    invalidate()
                    startNextJob()
                }
            }
        }
    }

    private fun renderPage(pdf: PdfRendererPreV, page: Int) {
        val width = width
        startJob(
            work = {
                pdf.openPage(page).use {
                    val size = sizeOf(it)
                    val height = max(1f, width * size.height / size.width)
                    val shrink = min(1f, sqrt(MAX_PICTURE_PIXELS / (width * height)))
                    val bitmap = Bitmap.createBitmap(
                        max(1, (width * shrink).roundToInt()), max(1, (height * shrink).roundToInt()), Bitmap.Config.ARGB_8888,
                    )
                    bitmap.eraseColor(Color.WHITE)
                    it.render(bitmap, null, null, ON_SCREEN)
                    size to bitmap
                }
            },
            show = { (size, bitmap) ->
                if (width == this.width) {
                    // before updateSizes: it starts the next job, and without the picture that is the same page again
                    pictures[page] = bitmap
                    updateSizes(page, listOf(size))
                }
            },
            onError = { pictures[page] = blank },
        )
    }

    private fun renderSharp(pdf: PdfRendererPreV) {
        val x = offsetX.roundToInt()
        val y = offsetY.roundToInt()
        val zoom = zoom
        val screen = Rect(0, 0, width, height)
        val places = visible.map { it to placeOf(it) }
        startJob(
            work = {
                val bitmap = Bitmap.createBitmap(screen.width(), screen.height(), Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                val white = Paint().apply { color = Color.WHITE }
                for ((page, place) in places) {
                    val part = Rect(screen)
                    if (!part.intersect(place)) continue
                    canvas.drawRect(part, white)
                    pdf.openPage(page).use {
                        val matrix = Matrix()
                        matrix.setScale(place.width() / it.width.toFloat(), place.height() / it.height.toFloat())
                        matrix.postTranslate(place.left.toFloat(), place.top.toFloat())
                        it.render(bitmap, part, matrix, ON_SCREEN)
                    }
                }
                Sharp(bitmap, x, y, zoom)
            },
            show = { sharp = it },
            onError = { sharp = Sharp(blank, x, y, zoom) },
        )
    }

    private fun measurePages(pdf: PdfRendererPreV) {
        val from = measured
        val count = sizes.size
        startJob(
            work = {
                val found = ArrayList<SizeF>()
                val end = SystemClock.uptimeMillis() + 40
                while (from + found.size < count && SystemClock.uptimeMillis() < end) {
                    found.add(pdf.openPage(from + found.size).use(::sizeOf))
                }
                found
            },
            show = { found ->
                measured = from + found.size
                updateSizes(from, found)
            },
            onError = { measured = from + 1 },
        )
    }

    private fun sizeOf(page: PdfRendererPreV.Page) = SizeF(max(1, page.width).toFloat(), max(1, page.height).toFloat())

    private fun updateSizes(from: Int, found: List<SizeF>) {
        if (found.indices.all { sizes[from + it] == found[it] }) return
        val position = position
        found.forEachIndexed { index, size -> sizes[from + index] = size }
        scroller.forceFinished(true)
        layoutPages(position)
    }

    // ---- draw

    override fun onDraw(canvas: Canvas) {
        if (tops.isEmpty()) return
        for (page in visible) {
            val place = placeOf(page)
            canvas.drawRect(place, paper)
            pictures[page]?.let { canvas.drawBitmap(it, null, place, picture) }
        }
        sharp?.let {
            val scale = zoom / it.zoom
            val left = it.x * scale - offsetX.roundToInt()
            val top = it.y * scale - offsetY.roundToInt()
            canvas.drawBitmap(
                it.bitmap, null, RectF(left, top, left + it.bitmap.width * scale, top + it.bitmap.height * scale), picture,
            )
        }
        if (labelAlpha > 0) drawLabel(canvas)
    }

    private fun drawLabel(canvas: Canvas) {
        val labelHeight = context.dp(36).toFloat()
        val margin = context.dp(8)
        val right = width - margin.toFloat()
        val top = margin + scrolled() * (height - labelHeight - 2 * margin)
        label.set(right - labelPaint.measureText(labelText) - context.dp(28), top, right, top + labelHeight)
        labelFill.alpha = (labelAlpha * 255).roundToInt()
        labelPaint.alpha = labelFill.alpha
        canvas.drawRoundRect(label, labelHeight / 2, labelHeight / 2, labelFill)
        val textY = label.centerY() - (labelPaint.ascent() + labelPaint.descent()) / 2
        canvas.drawText(labelText, label.centerX(), textY, labelPaint)
    }

    // ---- the page label

    // 0 = the start of the PDF, 1 = its end
    private fun scrolled(): Float = if (maxY <= 0) 0f else offsetY / maxY

    // at the start of the PDF the page at the top edge counts, at its end the one at the bottom edge
    private fun updatePage() {
        val now = pageAt((offsetY + scrolled() * height) / zoom)
        if (now == page) return
        page = now
        // also what a screen reader reads out for the PDF
        contentDescription = resources.getString(R.string.page_of, page + 1, sizes.size)
    }

    private fun showPageLabel() {
        if (maxY > 0) showLabel(contentDescription.toString())
    }

    private fun showLabel(text: String) {
        labelText = text
        labelFade.cancel()
        labelAlpha = 1f
        if (!isLabelDragged) labelFade.start()
        invalidate()
    }

    private fun dragLabel(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val reach = context.dp(12)
                isLabelDragged = labelAlpha > 0.3f && maxY > 0 && event.x > label.left - reach &&
                    event.y > label.top - reach && event.y < label.bottom + reach
                if (isLabelDragged) {
                    grabbedAt = event.y - label.top
                    scroller.forceFinished(true)
                    showPageLabel()
                }
            }
            MotionEvent.ACTION_MOVE -> if (isLabelDragged) {
                val margin = context.dp(8)
                val way = height - label.height() - 2 * margin
                moveTo(offsetX, ((event.y - grabbedAt - margin) / way).coerceIn(0f, 1f) * maxY)
                showPageLabel()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (isLabelDragged) {
                isLabelDragged = false
                showPageLabel()
                return true
            }
        }
        return isLabelDragged
    }

    private companion object {
        const val MAX_ZOOM = 3f
        val ZOOM_STEPS = floatArrayOf(1.5f, 2f, MAX_ZOOM)

        // the usual empty margin of a page: at 300% the first letter of a line is still on the screen
        const val TEXT_START = 0.12f

        // 16 MB: only a page far longer than A4 reaches it, the sharp layer then covers the difference
        const val MAX_PICTURE_PIXELS = 4_000_000f

        // lazy: it is part of the same update as PdfRendererPreV, so nothing may touch it before a PDF is open
        val ON_SCREEN: RenderParams by lazy {
            RenderParams.Builder(RenderParams.RENDER_MODE_FOR_DISPLAY)
                .setRenderFlags(RenderParams.FLAG_RENDER_TEXT_ANNOTATIONS or RenderParams.FLAG_RENDER_HIGHLIGHT_ANNOTATIONS)
                .build()
        }

        // white paper turns black and black text white. Colours keep their hue: red stays red, only brighter
        val DARK_PAGE = floatArrayOf(
            0.574f, -1.430f, -0.144f, 0f, 255f,
            -0.426f, -0.430f, -0.144f, 0f, 255f,
            -0.426f, -1.430f, 0.856f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        )
    }
}

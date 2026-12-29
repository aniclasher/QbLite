package com.qblite.app.ui.detail

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.qblite.app.R

/**
 * Lightweight hardware-accelerated Canvas view rendering torrent piece completion.
 *
 * Preallocates all [Paint], [RectF], and [Path] instances and performs zero heap
 * allocations inside [onDraw]. When piece count exceeds the view's pixel width,
 * adjacent pieces are bucketed per pixel column and contiguous runs of the same
 * state are coalesced into single drawRect calls (renders 10,000+ pieces in < 1 ms).
 */
class PiecesBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        const val STATE_MISSING: Byte = 0
        const val STATE_DOWNLOADING: Byte = 1
        const val STATE_HAVE: Byte = 2
        const val STATE_HIGH_PRIORITY: Byte = 3
        private val EMPTY_BYTES = ByteArray(0)
    }

    private val density = resources.displayMetrics.density
    private val cornerRadius = 6f * density
    private val strokeWidth = 1f * density
    private val accentBarHeight = 3f * density

    private val havePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.status_seeding)
    }

    private val downloadingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.status_downloading)
    }

    private val highPriorityPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.status_checking)
    }

    private val missingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.divider_subtle)
    }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.bg_surface)
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = this@PiecesBarView.strokeWidth
        color = ContextCompat.getColor(context, R.color.divider_subtle)
    }

    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.accent_primary)
    }

    // Reused geometry objects (zero per-frame allocations)
    private val boundsRect = RectF()
    private val drawRect = RectF()
    private val clipPath = Path()

    private var pieceStates: ByteArray = EMPTY_BYTES
    private var pieceCount: Int = 0
    private var isSequential: Boolean = false
    private var hasFirstLastPriority: Boolean = false

    // Scratch buffer resized only when pieceCount grows
    private var scratchStates: ByteArray = EMPTY_BYTES

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    /**
     * Update directly from a compact [ByteArray] of piece states
     * ([STATE_MISSING], [STATE_HAVE], [STATE_DOWNLOADING], [STATE_HIGH_PRIORITY]).
     */
    fun setPieceStates(
        states: ByteArray,
        sequential: Boolean = false,
        firstLastPriority: Boolean = false
    ) {
        val changed = pieceStates !== states ||
            pieceCount != states.size ||
            isSequential != sequential ||
            hasFirstLastPriority != firstLastPriority
        pieceStates = states
        pieceCount = states.size
        isSequential = sequential
        hasFirstLastPriority = firstLastPriority
        if (changed) {
            invalidate()
        }
    }

    /**
     * Convenience overload accepting boolean arrays of completed and actively downloading pieces.
     * Reuses an internal buffer to avoid allocating on every 1 s refresh tick.
     */
    fun setPieces(
        have: BooleanArray,
        downloading: BooleanArray? = null,
        highPriority: BooleanArray? = null,
        sequential: Boolean = false,
        firstLastPriority: Boolean = false
    ) {
        val count = have.size
        if (scratchStates.size < count) {
            scratchStates = ByteArray(count)
        }
        val buf = scratchStates
        for (i in 0 until count) {
            val state = when {
                have[i] -> STATE_HAVE
                downloading != null && i < downloading.size && downloading[i] -> STATE_DOWNLOADING
                highPriority != null && i < highPriority.size && highPriority[i] -> STATE_HIGH_PRIORITY
                else -> STATE_MISSING
            }
            buf[i] = state
        }
        pieceStates = buf
        pieceCount = count
        isSequential = sequential
        hasFirstLastPriority = firstLastPriority
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val halfStroke = strokeWidth * 0.5f
        boundsRect.set(
            paddingLeft + halfStroke,
            paddingTop + halfStroke,
            (w - paddingRight) - halfStroke,
            (h - paddingBottom) - halfStroke
        )
        clipPath.reset()
        if (boundsRect.width() > 0f && boundsRect.height() > 0f) {
            clipPath.addRoundRect(boundsRect, cornerRadius, cornerRadius, Path.Direction.CW)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val drawWidth = boundsRect.width()
        val drawHeight = boundsRect.height()
        if (drawWidth <= 0f || drawHeight <= 0f) return

        val saveCount = canvas.save()
        canvas.clipPath(clipPath)

        // Base background
        canvas.drawRect(boundsRect, bgPaint)

        val left = boundsRect.left
        val top = boundsRect.top
        val bottom = boundsRect.bottom
        val count = pieceCount
        val states = pieceStates

        if (count > 0 && count <= states.size) {
            val pixelWidth = drawWidth.toInt().coerceAtLeast(1)
            if (count > pixelWidth) {
                drawBucketed(canvas, states, count, pixelWidth, left, top, drawWidth, bottom)
            } else {
                drawSegments(canvas, states, count, left, top, drawWidth, bottom)
            }

            if (isSequential) {
                drawRect.set(left, bottom - accentBarHeight, left + drawWidth, bottom)
                canvas.drawRect(drawRect, accentPaint)
            } else if (hasFirstLastPriority) {
                val markWidth = (drawWidth * 0.04f).coerceAtLeast(4f * density).coerceAtMost(drawWidth * 0.2f)
                drawRect.set(left, top, left + markWidth, top + accentBarHeight)
                canvas.drawRect(drawRect, highPriorityPaint)
                drawRect.set(left + drawWidth - markWidth, top, left + drawWidth, top + accentBarHeight)
                canvas.drawRect(drawRect, highPriorityPaint)
            }
        } else {
            canvas.drawRect(boundsRect, missingPaint)
        }

        canvas.restoreToCount(saveCount)
        canvas.drawRoundRect(boundsRect, cornerRadius, cornerRadius, borderPaint)
    }

    private fun drawBucketed(
        canvas: Canvas,
        states: ByteArray,
        count: Int,
        pixelWidth: Int,
        left: Float,
        top: Float,
        drawWidth: Float,
        bottom: Float
    ) {
        val colWidth = drawWidth / pixelWidth
        var runStartCol = 0
        var runState: Byte = -1

        for (col in 0 until pixelWidth) {
            val startIdx = ((col.toLong() * count) / pixelWidth).toInt()
            var endIdx = (((col + 1).toLong() * count) / pixelWidth).toInt()
            if (endIdx <= startIdx) endIdx = (startIdx + 1).coerceAtMost(count)

            var hasDownloading = false
            var hasHighPriority = false
            var haveCount = 0
            val bucketSize = endIdx - startIdx

            for (i in startIdx until endIdx) {
                when (states[i]) {
                    STATE_HAVE -> haveCount++
                    STATE_DOWNLOADING -> hasDownloading = true
                    STATE_HIGH_PRIORITY -> hasHighPriority = true
                }
            }

            val colState = when {
                hasDownloading -> STATE_DOWNLOADING
                haveCount == bucketSize || haveCount * 2 >= bucketSize -> STATE_HAVE
                hasHighPriority -> STATE_HIGH_PRIORITY
                else -> STATE_MISSING
            }

            if (runState == (-1).toByte()) {
                runState = colState
                runStartCol = col
            } else if (colState != runState) {
                drawRun(canvas, runState, left + runStartCol * colWidth, top, left + col * colWidth, bottom)
                runState = colState
                runStartCol = col
            }
        }

        if (runState != (-1).toByte()) {
            drawRun(canvas, runState, left + runStartCol * colWidth, top, left + drawWidth, bottom)
        }
    }

    private fun drawSegments(
        canvas: Canvas,
        states: ByteArray,
        count: Int,
        left: Float,
        top: Float,
        drawWidth: Float,
        bottom: Float
    ) {
        val segWidth = drawWidth / count
        val useGap = segWidth >= 4f * density
        val gap = if (useGap) 1f * density else 0f

        if (useGap) {
            for (i in 0 until count) {
                val x0 = left + i * segWidth + gap * 0.5f
                val x1 = left + (i + 1) * segWidth - gap * 0.5f
                drawRun(canvas, states[i], x0, top, x1, bottom)
            }
            return
        }

        var runStart = 0
        var runState = states[0]
        for (i in 1 until count) {
            val s = states[i]
            if (s != runState) {
                drawRun(canvas, runState, left + runStart * segWidth, top, left + i * segWidth, bottom)
                runState = s
                runStart = i
            }
        }
        drawRun(canvas, runState, left + runStart * segWidth, top, left + drawWidth, bottom)
    }

    private fun drawRun(
        canvas: Canvas,
        state: Byte,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float
    ) {
        val paint = when (state) {
            STATE_HAVE -> havePaint
            STATE_DOWNLOADING -> downloadingPaint
            STATE_HIGH_PRIORITY -> highPriorityPaint
            else -> missingPaint
        }
        drawRect.set(x0, y0, x1, y1)
        canvas.drawRect(drawRect, paint)
    }
}

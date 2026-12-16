package home.tv.tv7.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import home.tv.tv7.R
import home.tv.tv7.data.Programme
import java.time.Instant

private fun View.dp(value: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics)

private fun View.sp(value: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

private fun View.text(size: Float, color: Int, family: String = "sans-serif") = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
    textSize = sp(size)
    this.color = context.getColor(color)
    typeface = Typeface.create(family, Typeface.NORMAL)
}

private fun View.fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = context.getColor(color) }

/** One channel's programmes across the guide's span, drawn: a page of rows holds dozens of cells. */
class ProgrammeStrip(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val cell = fill(R.color.tile)
    private val endedCell = fill(R.color.tile_ended)
    private val elapsed = fill(R.color.tile_elapsed)
    private val focusedCell = fill(R.color.text)
    private val title = text(15f, R.color.text)
    private val focusedTitle = text(15f, R.color.on_focus, "sans-serif-medium")
    private val endedTitle = text(15f, R.color.text_ended)
    private val time = text(12f, R.color.text_secondary)
    private val focusedTime = text(12f, R.color.on_focus_secondary)
    private val radius = dp(6f)
    private val gap = dp(2f)
    private val inset = dp(3f)
    private val padding = dp(10f)
    private val minTextWidth = dp(28f)
    private val bounds = RectF()

    private var programmes: List<Programme> = emptyList()
    private var window: Instant = Instant.EPOCH
    private var now: Instant = Instant.EPOCH
    private var focusedId: String? = null
    private var formats: Formats? = null

    fun bind(programmes: List<Programme>, window: Instant, now: Instant, focusedId: String?, formats: Formats) {
        this.programmes = GuideTime.visible(programmes, window)
        this.window = window
        this.now = now
        this.focusedId = focusedId
        this.formats = formats
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val formats = formats ?: return
        val width = width.toFloat()
        val nowX = GuideTime.fraction(now, window) * width
        for (programme in programmes) {
            bounds.set(
                GuideTime.fraction(programme.start, window) * width + gap / 2,
                inset,
                GuideTime.fraction(programme.stop, window) * width - gap / 2,
                height - inset,
            )
            if (bounds.width() <= 0f) continue
            val focused = programme.id == focusedId
            val ended = !programme.stop.isAfter(now)
            val background = when {
                focused -> focusedCell
                ended -> endedCell
                else -> cell
            }
            canvas.drawRoundRect(bounds, radius, radius, background)
            // Progress as a shade rather than a now line, which would cross the text.
            if (!focused && programme.isOn(now)) {
                canvas.save()
                canvas.clipRect(bounds.left, bounds.top, nowX, bounds.bottom)
                canvas.drawRoundRect(bounds, radius, radius, elapsed)
                canvas.restore()
            }
            drawLabels(canvas, programme, focused, ended, formats)
        }
    }

    private fun drawLabels(canvas: Canvas, programme: Programme, focused: Boolean, ended: Boolean, formats: Formats) {
        val room = bounds.width() - 2 * padding
        if (room < minTextWidth) return
        val titlePaint = when {
            focused -> focusedTitle
            ended -> endedTitle
            else -> title
        }
        val continued = if (programme.start.isBefore(window)) "‹ " else ""
        val titleText = TextUtils.ellipsize(continued + programme.title, titlePaint, room, TextUtils.TruncateAt.END)
        val titleBaseline = bounds.top + (bounds.height() - titlePaint.textSize - time.textSize) / 2 + titlePaint.textSize
        canvas.drawText(titleText, 0, titleText.length, bounds.left + padding, titleBaseline, titlePaint)
        val timePaint = if (focused) focusedTime else time
        val timeText = TextUtils.ellipsize(formats.span(programme), timePaint, room, TextUtils.TruncateAt.END)
        canvas.drawText(timeText, 0, timeText.length, bounds.left + padding, titleBaseline + time.textSize * 1.35f, timePaint)
    }
}

/** The guide's time labels, one per slot, above the programme strips. */
class TimeRuler(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    private val label = text(14f, R.color.text_secondary)
    private val tick = fill(R.color.text_ended)
    private val nowMarker = fill(R.color.text)
    private val marker = Path()
    private val tickWidth = dp(1f)
    private val tickHeight = dp(6f)
    private val labelInset = dp(6f)
    private val labelLift = dp(3f)
    private val markerHalfWidth = dp(5f)

    private var window: Instant = Instant.EPOCH
    private var now: Instant = Instant.EPOCH
    private var formats: Formats? = null

    fun bind(window: Instant, now: Instant, formats: Formats) {
        this.window = window
        this.now = now
        this.formats = formats
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val formats = formats ?: return
        val width = width.toFloat()
        val bottom = height.toFloat()
        for (mark in GuideTime.marks(window)) {
            val x = GuideTime.fraction(mark, window) * width
            canvas.drawRect(x, bottom - tickHeight, x + tickWidth, bottom, tick)
            canvas.drawText(formats.time(mark), x + labelInset, bottom - tickHeight - labelLift, label)
        }
        if (now.isAfter(window) && now.isBefore(GuideTime.end(window))) {
            val x = GuideTime.fraction(now, window) * width
            marker.rewind()
            marker.moveTo(x - markerHalfWidth, bottom - tickHeight)
            marker.lineTo(x + markerHalfWidth, bottom - tickHeight)
            marker.lineTo(x, bottom)
            marker.close()
            canvas.drawPath(marker, nowMarker)
        }
    }
}

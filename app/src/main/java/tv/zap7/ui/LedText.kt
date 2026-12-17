package tv.zap7.ui

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.Gravity
import android.widget.TextView
import tv.zap7.R

/**
 * Text on the red LED display of the logo: the lit segments drawn over every segment of each cell in a dim ghost
 * colour, as an unlit display shows them. The lit font comes from the view's style (`Text.Led`); the ghost font
 * gives each character the same advance, so the two layers line up for any text.
 */
class LedText(context: Context, attributes: AttributeSet?) : TextView(context, attributes) {
    private val ghostTypeface = resources.getFont(R.font.zap7_led_ghost)
    private val ghostColour = context.getColor(R.color.led_ghost)

    override fun onDraw(canvas: Canvas) {
        val layout = layout
        if (layout != null) {
            // TextView.onDraw sets the paint's colour itself, so only the typeface needs putting back.
            val litTypeface = paint.typeface
            paint.typeface = ghostTypeface
            paint.color = ghostColour
            val boxHeight = measuredHeight - extendedPaddingTop - extendedPaddingBottom
            canvas.save()
            canvas.translate(
                compoundPaddingLeft.toFloat(),
                (extendedPaddingTop + verticalOffset(gravity, boxHeight, layout.height)).toFloat(),
            )
            layout.draw(canvas)
            canvas.restore()
            paint.typeface = litTypeface
        }
        super.onDraw(canvas)
    }
}

/** Where TextView places its text vertically in a taller box, which the ghost layer has to match. */
internal fun verticalOffset(gravity: Int, boxHeight: Int, textHeight: Int): Int {
    if (textHeight >= boxHeight) return 0
    return when (gravity and Gravity.VERTICAL_GRAVITY_MASK) {
        Gravity.BOTTOM -> boxHeight - textHeight
        Gravity.CENTER_VERTICAL -> (boxHeight - textHeight) / 2
        else -> 0
    }
}

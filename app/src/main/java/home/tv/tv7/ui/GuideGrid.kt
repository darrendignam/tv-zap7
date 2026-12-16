package home.tv.tv7.ui

import home.tv.tv7.data.Programme
import java.time.Duration
import java.time.Instant

/** The guide grid's time axis: [SPAN] on screen, moved in [SLOT] steps, never starting before the slot that holds now. */
object GuideTime {
    val SLOT: Duration = Duration.ofMinutes(30)
    val SPAN: Duration = Duration.ofMinutes(90)

    fun origin(now: Instant): Instant = Instant.ofEpochSecond(Math.floorDiv(now.epochSecond, SLOT.seconds) * SLOT.seconds)

    fun end(window: Instant): Instant = window.plus(SPAN)

    /** Where the ruler labels go: every slot from [window] to the end of the span. */
    fun marks(window: Instant): List<Instant> = (0 until SPAN.toMinutes() / SLOT.toMinutes()).map { window.plus(SLOT.multipliedBy(it)) }

    /** [at] as a fraction of the span from [window], clamped to it. */
    fun fraction(at: Instant, window: Instant): Float =
        (Duration.between(window, at).toMillis().toFloat() / SPAN.toMillis()).coerceIn(0f, 1f)

    fun visible(programmes: List<Programme>, window: Instant): List<Programme> =
        programmes.filter { it.stop.isAfter(window) && it.start.isBefore(end(window)) }
}

/**
 * The guide grid's focus: a channel [row], the [programme] on it (null where the guide has none), the [time] that Up and
 * Down keep to, and the [window] start of the span on screen.
 */
data class GuideFocus(val row: Int, val programme: Programme?, val time: Instant, val window: Instant)

/** Moves through the grid. Rows hold one channel's programmes in time order; only those not yet ended take the focus. */
object GuideNavigation {
    fun start(row: Int, programmes: List<Programme>, now: Instant): GuideFocus =
        toRow(GuideFocus(row, null, now, GuideTime.origin(now)), row, programmes, now)

    /** Up and Down: the programme on at the focus's time, else the first one on screen. The span stays. */
    fun toRow(focus: GuideFocus, row: Int, programmes: List<Programme>, now: Instant): GuideFocus {
        val focusable = focusable(programmes, now)
        val programme = focusable.firstOrNull { it.isOn(focus.time) } ?: GuideTime.visible(focusable, focus.window).firstOrNull()
        return focus.copy(row = row, programme = programme)
    }

    /** Right: the next programme; the span moves on a slot at a time until it starts before the last slot. Null at the end. */
    fun next(focus: GuideFocus, programmes: List<Programme>, now: Instant): GuideFocus? {
        val focusable = focusable(programmes, now)
        val index = focusable.indexOfFirst { it.id == focus.programme?.id }
        val target = (if (index >= 0) focusable.getOrNull(index + 1) else focusable.firstOrNull { !it.start.isBefore(focus.time) })
            ?: return null
        var window = focus.window
        while (!target.start.isBefore(GuideTime.end(window).minus(GuideTime.SLOT))) window = window.plus(GuideTime.SLOT)
        return GuideFocus(focus.row, target, maxOf(target.start, window, now), window)
    }

    /**
     * Left: the previous programme; the span moves back a slot at a time until it ends after the first slot. From the first
     * programme the span returns to now. Null when there is nowhere to go.
     */
    fun previous(focus: GuideFocus, programmes: List<Programme>, now: Instant): GuideFocus? {
        val focusable = focusable(programmes, now)
        val origin = GuideTime.origin(now)
        val index = focusable.indexOfFirst { it.id == focus.programme?.id }
        val target = if (index >= 0) focusable.getOrNull(index - 1) else focusable.lastOrNull { it.start.isBefore(focus.time) }
        if (target == null) {
            return if (focus.window.isAfter(origin)) toRow(focus.copy(time = now, window = origin), focus.row, programmes, now) else null
        }
        var window = focus.window
        while (!target.stop.isAfter(window.plus(GuideTime.SLOT)) && window.isAfter(origin)) window = window.minus(GuideTime.SLOT)
        return GuideFocus(focus.row, target, maxOf(target.start, window, now), window)
    }

    /** After a minute or a new guide: the same programme while it is listed and not ended, else the one on at the focus's time. */
    fun refresh(focus: GuideFocus, programmes: List<Programme>, now: Instant): GuideFocus {
        val window = maxOf(focus.window, GuideTime.origin(now))
        val moved = focus.copy(time = maxOf(focus.time, window, now), window = window)
        val kept = focusable(programmes, now).firstOrNull { it.id == focus.programme?.id }
        return if (kept != null) moved.copy(programme = kept) else toRow(moved, focus.row, programmes, now)
    }

    /** The first row to show so that [row] is on screen with a row of context beyond it, scrolling as little as possible. */
    fun firstVisible(row: Int, top: Int, visible: Int, count: Int): Int {
        val margin = if (visible > 2) 1 else 0
        val first = when {
            row < top + margin -> row - margin
            row > top + visible - 1 - margin -> row - visible + 1 + margin
            else -> top
        }
        return first.coerceIn(0, (count - visible).coerceAtLeast(0))
    }

    private fun focusable(programmes: List<Programme>, now: Instant): List<Programme> = programmes.filter { it.stop.isAfter(now) }
}

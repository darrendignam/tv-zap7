package home.tv.tv7.ui

import android.view.KeyEvent
import home.tv.tv7.data.Channel

object ChannelCursor {
    /**
     * The channel [step] places from [from] in [list], wrapping at both ends. From a channel that is not in the list
     * (a favourites list without the one playing), the nearest by number in that direction.
     */
    fun step(list: List<Channel>, from: Channel?, step: Int): Channel? {
        if (list.isEmpty()) return null
        val index = list.indexOfFirst { it.id == from?.id }
        if (index >= 0) return list[Math.floorMod(index + step, list.size)]
        val number = from?.number ?: 0
        return if (step >= 0) {
            list.firstOrNull { it.number > number } ?: list.first()
        } else {
            list.lastOrNull { it.number < number } ?: list.last()
        }
    }
}

/** Digits typed on the remote. The caller commits after a pause, or at once when [type] says the number is complete. */
class NumberEntry(private val maxDigits: Int) {
    var digits: String = ""
        private set

    /** True when [maxDigits] digits are typed and nothing longer can follow. */
    fun type(digit: Int): Boolean {
        require(digit in 0..9) { "not a digit: $digit" }
        if (digits.length >= maxDigits) digits = ""
        digits += digit
        return digits.length >= maxDigits
    }

    /** The typed number, or null for none or 0; the entry is empty afterwards. */
    fun take(): Int? {
        val number = digits.toIntOrNull()?.takeIf { it > 0 }
        digits = ""
        return number
    }

    fun clear() {
        digits = ""
    }

    companion object {
        fun forChannelCount(count: Int): NumberEntry = NumberEntry(count.coerceAtLeast(1).toString().length)
    }
}

/**
 * The guide shows its channels in fixed pages of a screenful each, so a page always holds the same channels. Paging
 * keys move a whole page and keep the focus on the same line of the screen: Page Up and Page Down as named, CH+ up the
 * screen unless swapped.
 */
object GuidePaging {
    const val UP = -1
    const val DOWN = 1

    /** The first row of the page that holds [row]. */
    fun pageStart(row: Int, pageSize: Int): Int = row - row % pageSize

    /**
     * The row a page [direction] from [row], on the same line of the screen; the last row where the last page is
     * shorter. Null on the first page going up and on the last page going down.
     */
    fun jump(row: Int, direction: Int, pageSize: Int, count: Int): Int? {
        val target = row + direction * pageSize
        return when {
            target < 0 || count == 0 -> null
            target < count -> target
            pageStart(row, pageSize) == pageStart(count - 1, pageSize) -> null
            else -> count - 1
        }
    }

    /** [UP] or [DOWN] a page, or null for a key that does not page. */
    fun direction(keyCode: Int, channelUpPagesUp: Boolean): Int? = when (keyCode) {
        KeyEvent.KEYCODE_PAGE_UP -> UP
        KeyEvent.KEYCODE_PAGE_DOWN -> DOWN
        KeyEvent.KEYCODE_CHANNEL_UP -> if (channelUpPagesUp) UP else DOWN
        KeyEvent.KEYCODE_CHANNEL_DOWN -> if (channelUpPagesUp) DOWN else UP
        else -> null
    }
}

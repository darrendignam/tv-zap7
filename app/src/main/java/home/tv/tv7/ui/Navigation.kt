package home.tv.tv7.ui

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

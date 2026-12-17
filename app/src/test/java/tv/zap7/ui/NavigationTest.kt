package tv.zap7.ui

import android.view.KeyEvent
import tv.zap7.XmlStrings
import tv.zap7.data.Channel
import tv.zap7.data.Credit
import tv.zap7.data.Programme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

private fun channel(number: Int) = Channel(number, "233.50.230.$number:5000", "Channel $number", null, "de", "udp://233.50.230.$number:5000", null, null, null)

class ChannelCursorTest {
    private val all = (1..5).map(::channel)

    @Test
    fun stepsAndWrapsAtBothEnds() {
        assertEquals(3, ChannelCursor.step(all, all[1], 1)?.number)
        assertEquals(1, ChannelCursor.step(all, all[4], 1)?.number)
        assertEquals(5, ChannelCursor.step(all, all[0], -1)?.number)
    }

    @Test
    fun fromAChannelOutsideTheFavouritesGoesToTheNearestByNumber() {
        val favourites = listOf(channel(2), channel(4))
        assertEquals(4, ChannelCursor.step(favourites, channel(3), 1)?.number)
        assertEquals(2, ChannelCursor.step(favourites, channel(3), -1)?.number)
        assertEquals("past the last favourite wraps to the first", 2, ChannelCursor.step(favourites, channel(5), 1)?.number)
        assertEquals(4, ChannelCursor.step(favourites, channel(1), -1)?.number)
    }

    @Test
    fun nothingToStepThrough() {
        assertNull(ChannelCursor.step(emptyList(), channel(1), 1))
        assertEquals(1, ChannelCursor.step(all, null, 1)?.number)
    }
}

class NumberEntryTest {
    @Test
    fun threeDigitsCompleteAtOnceForA242ChannelLineup() {
        val entry = NumberEntry.forChannelCount(242)
        assertFalse(entry.type(1))
        assertFalse(entry.type(0))
        assertTrue(entry.type(5))
        assertEquals(105, entry.take())
        assertEquals("", entry.digits)
    }

    @Test
    fun shorterNumbersWaitForThePause() {
        val entry = NumberEntry.forChannelCount(242)
        entry.type(0)
        assertFalse(entry.type(7))
        assertEquals("07", entry.digits)
        assertEquals(7, entry.take())
    }

    @Test
    fun zeroIsNoChannelAndAFullEntryStartsOver() {
        val entry = NumberEntry(2)
        entry.type(0)
        assertNull(entry.take())
        entry.type(4)
        entry.type(2)
        entry.type(9)
        assertEquals("a digit after a complete entry starts a new one", "9", entry.digits)
    }

    @Test
    fun onlyDigits() {
        assertThrows(IllegalArgumentException::class.java) { NumberEntry(3).type(10) }
    }
}

class GuidePagingTest {
    @Test
    fun channelUpPagesUpTheScreenByDefault() {
        assertEquals(GuidePaging.UP, GuidePaging.direction(KeyEvent.KEYCODE_CHANNEL_UP, channelUpPagesUp = true))
        assertEquals(GuidePaging.DOWN, GuidePaging.direction(KeyEvent.KEYCODE_CHANNEL_DOWN, channelUpPagesUp = true))
    }

    @Test
    fun swappedChannelKeysPageTheOtherWay() {
        assertEquals(GuidePaging.DOWN, GuidePaging.direction(KeyEvent.KEYCODE_CHANNEL_UP, channelUpPagesUp = false))
        assertEquals(GuidePaging.UP, GuidePaging.direction(KeyEvent.KEYCODE_CHANNEL_DOWN, channelUpPagesUp = false))
    }

    @Test
    fun pageKeysKeepTheirDirectionEitherWay() {
        for (channelUpPagesUp in listOf(true, false)) {
            assertEquals("Page Up, swap $channelUpPagesUp", GuidePaging.UP, GuidePaging.direction(KeyEvent.KEYCODE_PAGE_UP, channelUpPagesUp))
            assertEquals("Page Down, swap $channelUpPagesUp", GuidePaging.DOWN, GuidePaging.direction(KeyEvent.KEYCODE_PAGE_DOWN, channelUpPagesUp))
        }
    }

    @Test
    fun otherKeysDoNotPage() {
        assertNull(GuidePaging.direction(KeyEvent.KEYCODE_DPAD_DOWN, channelUpPagesUp = true))
        assertNull(GuidePaging.direction(KeyEvent.KEYCODE_DPAD_CENTER, channelUpPagesUp = false))
    }

    @Test
    fun pagesAreFixedMultiplesOfThePageSize() {
        val starts = listOf(0, 7, 8, 9, 15, 16, 239).associateWith { GuidePaging.pageStart(it, pageSize = 8) }
        println("page starts for 8 rows a page: $starts")
        assertEquals(mapOf(0 to 0, 7 to 0, 8 to 8, 9 to 8, 15 to 8, 16 to 16, 239 to 232), starts)
    }

    @Test
    fun jumpKeepsTheFocusOnTheSameLineOfTheScreen() {
        for (row in listOf(0, 3, 7)) {
            val down = GuidePaging.jump(row, GuidePaging.DOWN, pageSize = 8, count = 240)
            println("row $row, line ${row % 8}: a page down is row $down, line ${down?.rem(8)}")
            assertEquals(row + 8, down)
            assertEquals(row, GuidePaging.jump(row + 8, GuidePaging.UP, pageSize = 8, count = 240))
        }
    }

    @Test
    fun jumpStopsAtTheFirstAndLastPages() {
        assertNull("up from the first page", GuidePaging.jump(5, GuidePaging.UP, pageSize = 8, count = 240))
        assertNull("down from the last page", GuidePaging.jump(233, GuidePaging.DOWN, pageSize = 8, count = 240))
        assertNull("no channels", GuidePaging.jump(0, GuidePaging.DOWN, pageSize = 8, count = 0))
    }

    @Test
    fun jumpOntoAShortLastPageTakesItsLastRow() {
        // 20 channels in pages of 8: rows 16 to 19 on the last page, its lines 4 to 7 blank.
        assertEquals(19, GuidePaging.jump(14, GuidePaging.DOWN, pageSize = 8, count = 20))
        assertEquals(18, GuidePaging.jump(10, GuidePaging.DOWN, pageSize = 8, count = 20))
        assertEquals(11, GuidePaging.jump(19, GuidePaging.UP, pageSize = 8, count = 20))
    }
}

class FormatsTest {
    private val formats = Formats(ZoneId.of("Europe/Zurich"), XmlStrings())
    private val programme = Programme(
        id = "p", channelId = "c",
        start = Instant.parse("2026-12-14T19:10:00Z"), stop = Instant.parse("2026-12-14T20:10:00Z"),
        title = "1 gegen 100", subTitle = "Quiz", description = null, categories = listOf("Show", "Game"),
        country = "Schweiz", episode = "S2 E4", ageRating = "12", subtitles = true,
        credits = listOf(Credit("host", "Susanne Kunz"), Credit("guest", "A"), Credit("guest", "B")),
    )

    @Test
    fun localTimesInTheTvsZone() {
        assertEquals("20:10 – 21:10", formats.span(programme))
        assertEquals("Monday 14 December", formats.day(programme.start))
    }

    @Test
    fun guideDisplayReadsAsOneClock() {
        assertEquals("Monday 14 December 20:10", formats.dayAndTime(programme.start))
        assertEquals("the date turns at local midnight", "Tuesday 15 December 00:05", formats.dayAndTime(Instant.parse("2026-12-14T23:05:00Z")))
    }

    @Test
    fun remainingRoundsUpToTheMinute() {
        assertEquals("25 min left", formats.remaining(programme, Instant.parse("2026-12-14T19:45:30Z")))
        assertEquals("Starts in 10 min", formats.remaining(programme, Instant.parse("2026-12-14T19:00:00Z")))
    }

    @Test
    fun remainingFromAnHourOnIsInHours() {
        assertEquals("1 h left", formats.remaining(programme, Instant.parse("2026-12-14T19:10:00Z")))
        assertEquals("Starts in 2 h 10 min", formats.remaining(programme, Instant.parse("2026-12-14T17:00:00Z")))
        assertEquals("59 min left", formats.remaining(programme, Instant.parse("2026-12-14T19:11:00Z")))
    }

    @Test
    fun scheduleWrapsOnlyBetweenItsParts() {
        val schedule = formats.schedule(programme, Instant.parse("2026-12-14T17:00:00Z"))
        assertEquals("Monday 14 December · 20:10 – 21:10 · Starts in 2 h 10 min", schedule.replace(' ', ' '))
        assertEquals(
            "a break may only follow a separator: $schedule",
            listOf("Monday 14 December ·", "20:10 – 21:10 ·", "Starts in 2 h 10 min"),
            schedule.split(' '),
        )
    }

    @Test
    fun detailsListOnlyWhatExists() {
        assertEquals("Quiz · S2 E4 · Show, Game · Schweiz · Age 12+ · Subtitles", formats.details(programme))
        val bare = programme.copy(subTitle = null, episode = null, categories = emptyList(), country = null, ageRating = null, subtitles = false)
        assertEquals("", formats.details(bare))
    }

    @Test
    fun creditsGroupedByRole() {
        assertEquals("Host: Susanne Kunz\nGuest: A, B", formats.credits(programme))
        assertNull(formats.credits(programme.copy(credits = emptyList())))
    }
}

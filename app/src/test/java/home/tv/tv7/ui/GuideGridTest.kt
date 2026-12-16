package home.tv.tv7.ui

import home.tv.tv7.data.Programme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

private fun at(time: String): Instant =
    if (time.startsWith("+")) Instant.parse("2026-12-15T${time.drop(1)}:00Z") else Instant.parse("2026-12-14T$time:00Z")

private fun programme(id: String, start: String, stop: String) =
    Programme(id, "channel", at(start), at(stop), id, null, null, emptyList(), null, null, null, false, emptyList())

private fun GuideFocus.describe() = "row $row, ${programme?.id}, time $time, window $window"

class GuideTimeTest {
    @Test
    fun originIsTheSlotHoldingNow() {
        assertEquals(at("20:30"), GuideTime.origin(at("20:55")))
        assertEquals(at("21:00"), GuideTime.origin(at("21:00")))
        assertEquals(at("21:00"), GuideTime.origin(Instant.parse("2026-12-14T21:29:59Z")))
    }

    @Test
    fun marksEverySlotAcrossTheSpan() {
        assertEquals(listOf(at("20:30"), at("21:00"), at("21:30")), GuideTime.marks(at("20:30")))
        assertEquals(at("22:00"), GuideTime.end(at("20:30")))
    }

    @Test
    fun fractionIsClampedToTheSpan() {
        val window = at("20:30")
        assertEquals(0f, GuideTime.fraction(at("20:00"), window))
        assertEquals(0.5f, GuideTime.fraction(at("21:15"), window))
        assertEquals(1f, GuideTime.fraction(at("23:00"), window))
    }

    @Test
    fun visibleAreTheProgrammesOverlappingTheSpan() {
        val programmes = listOf(programme("before", "20:00", "20:30"), programme("across", "20:15", "20:45"), programme("after", "22:00", "22:30"))
        assertEquals(listOf("across"), GuideTime.visible(programmes, at("20:30")).map { it.id })
    }
}

class GuideNavigationTest {
    private val now = at("20:55")
    private val news = listOf(
        programme("puls", "20:00", "20:50"),
        programme("10vor10", "20:50", "21:15"),
        programme("meteo", "21:15", "21:25"),
        programme("eco", "21:25", "22:05"),
        programme("crime", "22:05", "22:55"),
        programme("newsflash", "22:55", "23:05"),
        programme("barbarella", "23:05", "+00:45"),
    )
    private val film = listOf(programme("film", "20:15", "22:10"), programme("tagesschau", "22:10", "23:00"))

    @Test
    fun startsOnWhatIsOnNowWithTheSpanFromNowsSlot() {
        val focus = GuideNavigation.start(0, news, now)
        println("start: ${focus.describe()}")
        assertEquals(GuideFocus(0, news[1], now, at("20:30")), focus)
    }

    @Test
    fun rightWalksForwardAndMovesTheSpanBeforeTheLastSlot() {
        var focus: GuideFocus? = GuideNavigation.start(0, news, now)
        val steps = mutableListOf<GuideFocus>()
        while (true) {
            focus = GuideNavigation.next(focus!!, news, now) ?: break
            steps += focus
            println("right: ${focus.describe()}")
        }
        assertEquals(listOf("meteo", "eco", "crime", "newsflash", "barbarella"), steps.map { it.programme?.id })
        assertEquals(
            "the span stays while a programme starts before its last slot",
            listOf(at("20:30"), at("20:30"), at("21:30"), at("22:00"), at("22:30")),
            steps.map { it.window },
        )
        assertEquals("Up and Down keep to the focused programme's start", steps.map { it.programme!!.start }, steps.map { it.time })
    }

    @Test
    fun leftWalksBackToNowButNotToEndedProgrammes() {
        var focus = GuideFocus(0, news[6], at("23:05"), at("22:30"))
        val steps = mutableListOf<GuideFocus>()
        while (true) {
            focus = GuideNavigation.previous(focus, news, now) ?: break
            steps += focus
            println("left: ${focus.describe()}")
        }
        assertEquals(listOf("newsflash", "crime", "eco", "meteo", "10vor10"), steps.map { it.programme?.id })
        assertEquals(listOf(at("22:30"), at("22:00"), at("21:30"), at("20:30"), at("20:30")), steps.map { it.window })
        assertEquals("the programme on now keeps to now, not its start", now, steps.last().time)
    }

    @Test
    fun leftFromTheFirstProgrammeReturnsTheSpanToNow() {
        val scrolled = GuideFocus(1, film[0], at("21:30"), at("21:30"))
        val back = GuideNavigation.previous(scrolled, film, now)
        println("left from the first programme: ${back?.describe()}")
        assertEquals(GuideFocus(1, film[0], now, at("20:30")), back)
        assertNull("nowhere further left", GuideNavigation.previous(back!!, film, now))
    }

    @Test
    fun upAndDownKeepTheTimeAcrossRows() {
        val crime = GuideFocus(0, news[4], at("22:05"), at("21:30"))
        val down = GuideNavigation.toRow(crime, 1, film, now)
        println("down: ${down.describe()}")
        assertEquals(GuideFocus(1, film[0], at("22:05"), at("21:30")), down)
        val up = GuideNavigation.toRow(down, 0, news, now)
        assertEquals("back on the first row, the same programme", news[4], up.programme)
    }

    @Test
    fun aRowWithoutGuideHasNoProgrammeAndKeepsTheTime() {
        val start = GuideNavigation.start(0, news, now)
        val empty = GuideNavigation.toRow(start, 2, emptyList(), now)
        println("empty row: ${empty.describe()}")
        assertEquals(GuideFocus(2, null, now, at("20:30")), empty)
        assertNull(GuideNavigation.next(empty, emptyList(), now))
        assertNull(GuideNavigation.previous(empty, emptyList(), now))
        assertEquals(news[1], GuideNavigation.toRow(empty, 0, news, now).programme)
    }

    @Test
    fun aGapAtTheTimeFallsBackToTheFirstProgrammeOnScreen() {
        val late = listOf(programme("late", "21:40", "22:00"))
        val focus = GuideNavigation.toRow(GuideNavigation.start(0, news, now), 3, late, now)
        assertEquals(late[0], focus.programme)
        assertEquals("the time stays for the next row", now, focus.time)
    }

    @Test
    fun rightFromARowWithoutAProgrammeOnScreenFindsTheNextOne() {
        val later = listOf(programme("later", "22:30", "23:00"))
        val empty = GuideFocus(4, null, now, at("20:30"))
        val next = GuideNavigation.next(empty, later, now)
        println("right into later programmes: ${next?.describe()}")
        assertEquals("it starts before the span's last slot", GuideFocus(4, later[0], at("22:30"), at("22:00")), next)
    }

    @Test
    fun refreshKeepsTheProgrammeUntilItEnds() {
        val focus = GuideNavigation.start(0, news, now)
        val renewed = news.map { it.copy(title = "${it.title} (new guide)") }
        assertEquals("a new guide's copy of the same programme", renewed[1], GuideNavigation.refresh(focus, renewed, at("21:00")).programme)

        val later = at("21:16")
        val moved = GuideNavigation.refresh(focus, news, later)
        println("after 10vor10 ended: ${moved.describe()}")
        assertEquals(GuideFocus(0, news[2], later, at("21:00")), moved)
    }

    @Test
    fun refreshLeavesALaterSpanWhereItIs() {
        val ahead = GuideFocus(0, news[5], at("22:55"), at("22:00"))
        assertEquals(ahead, GuideNavigation.refresh(ahead, news, at("21:16")))
    }

    @Test
    fun firstVisibleScrollsOnlyToKeepARowOfContext() {
        assertEquals(0, GuideNavigation.firstVisible(row = 0, top = 0, visible = 8, count = 240))
        assertEquals(0, GuideNavigation.firstVisible(row = 6, top = 0, visible = 8, count = 240))
        assertEquals("the last row on screen scrolls one on", 1, GuideNavigation.firstVisible(row = 7, top = 0, visible = 8, count = 240))
        assertEquals(4, GuideNavigation.firstVisible(row = 5, top = 6, visible = 8, count = 240))
        assertEquals("a page jump", 94, GuideNavigation.firstVisible(row = 100, top = 0, visible = 8, count = 240))
        assertEquals("never past the end", 232, GuideNavigation.firstVisible(row = 239, top = 0, visible = 8, count = 240))
        assertEquals("fewer rows than fit", 0, GuideNavigation.firstVisible(row = 1, top = 0, visible = 8, count = 2))
    }
}

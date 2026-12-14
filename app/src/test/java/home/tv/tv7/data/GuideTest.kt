package home.tv.tv7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class GuideParserTest {
    private val page = GuideParser.parsePage(fixture("epg-page1.json"))

    @Test
    fun readsEveryEntryAndTheNextPage() {
        println("programmes: ${page.programmes.map { "${it.channelId} ${it.start} ${it.title}" }}")
        assertEquals(4, page.programmes.size)
        assertEquals("https://api.tv.init7.net/api/epg/?limit=500&offset=500", page.next)
    }

    @Test
    fun keysProgrammesByMulticastAddress() {
        val srf1 = page.programmes.filter { it.channelId == "233.50.230.80:5000" }
        assertEquals(listOf("1 gegen 100", "Puls"), srf1.map { it.title })
        assertEquals(Instant.parse("2026-12-14T19:10:00Z"), srf1.first().start)
        assertEquals(Instant.parse("2026-12-14T20:10:00Z"), srf1.first().stop)
    }

    @Test
    fun richEntryKeepsItsOptionalFields() {
        val rich = page.programmes.first { it.title == "Star Academy, la quotidienne" }
        println("rich entry: $rich")
        assertEquals(listOf("Series", "Reality"), rich.categories)
        assertEquals("France", rich.country)
        assertTrue(rich.subtitles)
        assertEquals(listOf(Credit("host", "Karima Charni")), rich.credits)
        assertNull("a year as the season is not an episode label", rich.episode)
        assertTrue(rich.description!!.startsWith("La Quotidienne"))
    }

    @Test
    fun sparseEntryHasNoInventedDetails() {
        val sparse = page.programmes.last()
        assertNull(sparse.description)
        assertNull(sparse.ageRating)
        assertEquals(emptyList<Credit>(), sparse.credits)
    }

    @Test
    fun timestampOrRepeatedTitleIsNoSubtitle() {
        fun subTitleOf(subTitle: String) = GuideParser.parsePage(
            """{"next":null,"results":[{"pk":"m","title":"Meteo","sub_title":"$subTitle","channel":{"src":"udp://@233.50.230.3:5000"},
               "timeslot":{"lower":"2026-12-14T20:45:00Z","upper":"2026-12-14T20:50:00Z"}}]}""",
        ).programmes.single().subTitle
        assertNull(subTitleOf("14.12.2026 21:45."))
        assertNull(subTitleOf("14.12.2026"))
        assertNull(subTitleOf("Meteo"))
        assertEquals("Wetter für Basel", subTitleOf("Wetter für Basel"))
    }

    @Test
    fun lastPageHasNoNext() {
        val json = """{"count":0,"next":null,"previous":null,"results":[]}"""
        assertNull(GuideParser.parsePage(json).next)
    }
}

class GuideTest {
    private val channel = "233.50.230.80:5000"
    private val guide = Guide.of(GuideParser.parsePage(fixture("epg-page1.json")).programmes, Instant.EPOCH)

    @Test
    fun currentAndNextAroundAProgrammeChange() {
        val before = Instant.parse("2026-12-14T20:09:59Z")
        assertEquals("1 gegen 100", guide.current(channel, before)?.title)
        assertEquals("Puls", guide.next(channel, before)?.title)
        val atChange = Instant.parse("2026-12-14T20:10:00Z")
        assertEquals("a programme starts at its lower bound", "Puls", guide.current(channel, atChange)?.title)
    }

    @Test
    fun upcomingStartsWithTheProgrammeOnNow() {
        val at = Instant.parse("2026-12-14T19:30:00Z")
        assertEquals(listOf("1 gegen 100", "Puls"), guide.upcoming(channel, at).map { it.title })
    }

    @Test
    fun unknownChannelHasNoProgrammes() {
        assertNull(guide.current("233.50.230.250:5000", Instant.parse("2026-12-14T19:30:00Z")))
        assertFalse(guide.isEmpty)
        assertTrue(Guide.EMPTY.isEmpty)
    }

    @Test
    fun repeatedEntriesAcrossPagesAreKeptOnce() {
        val programmes = GuideParser.parsePage(fixture("epg-page1.json")).programmes
        val merged = Guide.of(programmes + programmes, Instant.EPOCH)
        assertEquals(2, merged.programmes(channel).size)
    }

    @Test
    fun progressIsClampedToTheProgramme() {
        val programme = guide.programmes(channel).first()
        assertEquals(0f, programme.progress(Instant.parse("2026-12-14T19:00:00Z")))
        assertEquals(0.5f, programme.progress(Instant.parse("2026-12-14T19:40:00Z")))
        assertEquals(1f, programme.progress(Instant.parse("2026-12-14T21:00:00Z")))
    }
}

class EpisodeTest {
    @Test
    fun xmltvNsIsZeroBased() {
        assertEquals("S7 E1", Episode.format("6.0."))
        assertEquals("S4 E5", Episode.format("3.4/5."))
        assertEquals("S8", Episode.format("7.."))
        assertEquals("Episode 5/10", Episode.format(".4/10."))
        assertEquals("Episode 3", Episode.format(".2."))
    }

    @Test
    fun yearAsSeasonAndEmptyValuesGiveNoLabel() {
        assertNull(Episode.format("2025.."))
        assertNull(Episode.format(".."))
        assertNull(Episode.format(null))
    }
}

package home.tv.tv7.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

fun fixture(name: String): String =
    requireNotNull(LineupTest::class.java.getResource("/fixtures/$name")) { "missing fixture $name" }.readText()

class M3uTest {
    @Test
    fun parsesInit7LineupEntries() {
        val entries = M3u.parse(fixture("lineup.m3u"))
        println("lineup entries: ${entries.map { it.name }}")
        assertEquals(listOf("SRF 1", "SRF zwei", "SRF info", "3+ SERIES"), entries.map { it.name })
        val srf1 = entries.first()
        assertEquals("udp://@233.50.230.80:5000", srf1.url)
        assertEquals("SRF1.ch", srf1.attributes["tvg-name"])
        assertEquals("de", srf1.attributes["group-title"])
        assertEquals("https://api.tv.init7.net/media/logos/1102_SRF1.ch.png", srf1.attributes["tvg-logo"])
    }

    @Test
    fun strayQuoteBeforeTvgNameInFullHdListIsSkipped() {
        val entries = M3u.parse(fixture("fhd-mc.m3u"))
        println("Full HD entries: $entries")
        assertEquals("SRF1.ch", entries.first().attributes["tvg-name"])
        assertEquals("1108", entries.first().attributes["tvg-chno"])
        assertEquals("SRF 1 FHD", entries.first().name)
    }

    @Test
    fun nameMayContainCommasAndLinesWithoutInfoAreIgnored() {
        val text = "#EXTM3U\nudp://@233.50.230.9:5000\n#EXTINF:-1 group-title=\"en\",Kids, Family & More\n\nudp://@233.50.230.10:5000\n"
        val entries = M3u.parse(text)
        assertEquals(1, entries.size)
        assertEquals("Kids, Family & More", entries.single().name)
        assertEquals("udp://@233.50.230.10:5000", entries.single().url)
    }
}

class MulticastTest {
    @Test
    fun idDropsSchemeAndAt() {
        assertEquals("233.50.230.80:5000", Multicast.idOf("udp://@233.50.230.80:5000"))
        assertEquals("233.50.230.80:5000", Multicast.idOf("rtp://233.50.230.80:5000"))
        assertEquals("udp://233.50.230.80:5000", Multicast.uriOf("233.50.230.80:5000"))
    }

    @Test
    fun nonMulticastUrlsHaveNoId() {
        assertNull(Multicast.idOf("https://api.tv.init7.net/api/live/?channel=abc"))
        assertNull(Multicast.idOf("udp://@example.org:5000"))
    }
}

class LineupTest {
    private val sources = LineupSources(fixture("lineup.m3u"), fixture("tvchannel.json"), fixture("fhd-mc.m3u"), fixture("fhd-hls.m3u"))

    @Test
    fun numbersFollowTheM3uOrder() {
        val channels = Lineup.build(sources)
        println("lineup: ${channels.map { "${it.number} ${it.name} hls=${it.hlsUri != null} fhd=${it.fullHd != null}" }}")
        assertEquals(listOf(1, 2, 3, 4), channels.map { it.number })
        assertEquals(listOf("SRF 1", "SRF zwei", "SRF info", "3+ SERIES"), channels.map { it.name })
    }

    @Test
    fun apiAddsHlsAndPkByMulticastAddress() {
        val srf1 = Lineup.build(sources).first()
        assertEquals("233.50.230.80:5000", srf1.id)
        assertEquals("udp://233.50.230.80:5000", srf1.multicastUri)
        assertEquals("https://api.tv.init7.net/api/live/?channel=b87abb69-d5ed-44c5-8cab-0f7be4ef51b1", srf1.hlsUri)
        assertEquals("b87abb69-d5ed-44c5-8cab-0f7be4ef51b1", srf1.apiId)
    }

    @Test
    fun fullHdVariantsMatchByTvgName() {
        val channels = Lineup.build(sources)
        val srf1 = channels.first { it.name == "SRF 1" }
        assertEquals("udp://233.50.230.1:5000", srf1.fullHd?.multicastUri)
        assertEquals("https://vtvapi03.sys.init7.net/api/live/?channel=ed7d7676-9b05-419a-99b4-5f993d238f80", srf1.fullHd?.hlsUri)
        assertNull("SRF info has no Full HD feed in the fixture", channels.first { it.name == "SRF info" }.fullHd)
    }

    @Test
    fun multicastOnlyChannelHasNoHls() {
        val series = Lineup.build(sources).last()
        assertEquals("3+ SERIES", series.name)
        assertNull(series.hlsUri)
        assertNull(series.apiId)
    }

    @Test
    fun missingFullHdListsStillBuildTheLineup() {
        val channels = Lineup.build(sources.copy(fullHdMulticastM3u = "", fullHdHlsM3u = ""))
        assertEquals(4, channels.size)
        assertEquals(emptyList<FullHdVariant>(), channels.mapNotNull { it.fullHd })
    }

    @Test
    fun repeatedMulticastAddressIsKeptOnceAndNumbersStayDense() {
        val doubled = "#EXTM3U\n#EXTINF:0,One\nudp://@233.50.230.1:5000\n#EXTINF:0,Copy\nudp://@233.50.230.1:5000\n#EXTINF:0,Two\nudp://@233.50.230.2:5000\n"
        val channels = Lineup.merge(M3u.parse(doubled), emptyList(), emptyList(), emptyList())
        assertEquals(listOf(1 to "One", 2 to "Two"), channels.map { it.number to it.name })
    }

    @Test
    fun apiChannelWithoutHlsFlagGetsNoHlsUri() {
        val json = """{"results":[{"pk":"x","src":"udp://@233.50.230.5:5000","hls_src":"https://example/live","has_hls":false,"logo":null}]}"""
        val api = Lineup.parseApiChannels(json).single()
        assertNull(api.hlsUri)
        assertNull(api.logoUrl)
    }
}

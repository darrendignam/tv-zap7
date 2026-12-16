package home.tv.tv7.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

/** Answers from a map; a missing URL is a network failure, as when the TV is offline. */
class FakeHttp(private val answers: MutableMap<String, String>) : Http {
    val requested = mutableListOf<String>()

    override suspend fun get(url: String): String {
        requested += url
        val match = answers.entries.firstOrNull { url.startsWith(it.key) }
            ?: throw Init7Exception.Unreachable(url, IOException("offline in test"))
        return match.value
    }
}

class RepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val start = Instant.parse("2026-12-14T19:30:00Z")
    private val lineupAnswers = mutableMapOf(
        Init7Api.LINEUP_M3U to fixture("lineup.m3u"),
        Init7Api.API_CHANNELS to fixture("tvchannel.json"),
        Init7Api.FULL_HD_MULTICAST_M3U to fixture("fhd-mc.m3u"),
        Init7Api.FULL_HD_HLS_M3U to fixture("fhd-hls.m3u"),
    )

    private fun repository(http: Http, at: Instant) =
        Repository(Init7Api(http), Store(folder.root), Clock.fixed(at, ZoneOffset.UTC))

    @Test
    fun freshCacheIsServedWithoutTheNetwork() = runTest {
        repository(FakeHttp(lineupAnswers), start).lineup()
        val offline = FakeHttp(mutableMapOf())
        val result = repository(offline, start.plus(Duration.ofHours(5))).lineup()
        println("requests while cache fresh: ${offline.requested}")
        assertEquals(4, result.channels.size)
        assertEquals(emptyList<String>(), offline.requested)
        assertNull(result.refreshFailure)
    }

    @Test
    fun staleCacheIsKeptWhenTheRefreshFails() = runTest {
        repository(FakeHttp(lineupAnswers), start).lineup()
        val result = repository(FakeHttp(mutableMapOf()), start.plus(Duration.ofHours(7))).lineup()
        println("refresh failure: ${result.refreshFailure}")
        assertEquals(4, result.channels.size)
        assertTrue(result.refreshFailure is Init7Exception.Unreachable)
    }

    @Test
    fun noCacheAndNoNetworkFailsWithTheCause() = runTest {
        try {
            repository(FakeHttp(mutableMapOf()), start).lineup()
            fail("expected Unreachable")
        } catch (failure: Init7Exception.Unreachable) {
            assertEquals(Init7Api.LINEUP_M3U, failure.url)
        }
    }

    @Test
    fun forceRefreshIgnoresAFreshCache() = runTest {
        repository(FakeHttp(lineupAnswers), start).lineup()
        val http = FakeHttp(lineupAnswers)
        repository(http, start.plus(Duration.ofMinutes(1))).lineup(forceRefresh = true)
        assertTrue("requested: ${http.requested}", Init7Api.LINEUP_M3U in http.requested)
    }

    @Test
    fun unreachableFullHdListsDoNotStopTheLineup() = runTest {
        val answers = lineupAnswers.filterKeys { !it.startsWith("https://www.init7.net") }.toMutableMap()
        val channels = repository(FakeHttp(answers), start).lineup().channels
        assertEquals(4, channels.size)
        assertNull(channels.first().fullHd)
    }

    @Test
    fun emptyLineupIsABadResponseNotAnEmptyScreen() = runTest {
        val answers = lineupAnswers.toMutableMap().apply { put(Init7Api.LINEUP_M3U, "#EXTM3U\n") }
        try {
            repository(FakeHttp(answers), start).lineup()
            fail("expected BadResponse")
        } catch (failure: Init7Exception.BadResponse) {
            assertEquals(Init7Api.LINEUP_M3U, failure.url)
        }
    }

    @Test
    fun guideFollowsEveryPage() = runTest {
        val first = fixture("epg-page1.json")
        val last = """{"count":7,"next":null,"previous":null,"results":[]}"""
        val http = FakeHttp(mutableMapOf("https://api.tv.init7.net/api/epg/?limit=500&offset=500" to last, "${Init7Api.BASE}epg/?stop__gte=" to first))
        val guide = repository(http, start).guide()
        println("guide requests: ${http.requested}")
        assertEquals(2, http.requested.size)
        assertTrue("from half an hour back", http.requested.first().contains("stop__gte=2026-12-14T19%3A00%3A00Z"))
        assertTrue(http.requested.first().contains("start__lte=2026-12-15T01%3A30%3A00Z"))
        assertEquals("1 gegen 100", guide.current("233.50.230.80:5000", start)?.title)
        assertEquals(start, guide.fetchedAt)
    }

    @Test
    fun unreadableGuideIsABadResponseNamingTheUrl() = runTest {
        val http = FakeHttp(mutableMapOf("${Init7Api.BASE}epg/" to "<html>maintenance</html>"))
        try {
            repository(http, start).guide()
            fail("expected BadResponse")
        } catch (failure: Init7Exception.BadResponse) {
            assertTrue(failure.url.startsWith("${Init7Api.BASE}epg/"))
        }
    }
}

class Init7ApiTest {
    @Test
    fun notAllowedWhenTheConnectionIsNotInit7() = runTest {
        val http = FakeHttp(mutableMapOf(Init7Api.ALLOWED to """{"ip":"192.0.2.1","allowed":false}"""))
        try {
            Init7Api(http).checkAllowed()
            fail("expected NotAllowed")
        } catch (expected: Init7Exception.NotAllowed) {
            assertNotNull(expected.message)
        }
    }

    @Test
    fun allowedConnectionPasses() = runTest {
        Init7Api(FakeHttp(mutableMapOf(Init7Api.ALLOWED to """{"allowed":true,"authenticated":false}"""))).checkAllowed()
    }
}

class StoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun roundTripKeepsTextAndTime() {
        val store = Store(folder.root)
        val at = Instant.parse("2026-12-14T19:30:00Z")
        store.write("lineup.m3u", "#EXTM3U\nline two\n", at)
        assertEquals(Cached("#EXTM3U\nline two\n", at), store.read("lineup.m3u"))
    }

    @Test
    fun missingOrDamagedFileReadsAsNoCache() {
        val store = Store(folder.root)
        assertNull(store.read("absent"))
        folder.newFile("damaged").writeText("not a time\nbody")
        assertNull(store.read("damaged"))
    }
}

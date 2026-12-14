package home.tv.tv7.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.temporal.ChronoUnit

sealed class Init7Exception(message: String, cause: Throwable? = null) : IOException(message, cause) {
    /** TV7 is granted by IP address: this connection is not an Init7 line. */
    class NotAllowed : Init7Exception("This connection is not an Init7 line")
    class HttpStatus(val url: String, val code: Int) : Init7Exception("HTTP $code from $url")
    class Unreachable(val url: String, cause: IOException) : Init7Exception("Cannot reach $url: ${cause.message}", cause)
    class BadResponse(val url: String, cause: Exception) : Init7Exception("Unexpected answer from $url: ${cause.message}", cause)
}

fun interface Http {
    /** The body of a 200 answer; anything else is an [Init7Exception]. */
    suspend fun get(url: String): String
}

/** Plain HttpURLConnection: 15 s timeouts and two retries for network failures and 5xx, as the app stays open for days. */
class UrlConnectionHttp(
    private val userAgent: String,
    private val timeoutMs: Int = 15_000,
    private val retries: Int = 2,
    private val retryDelayMs: Long = 1_000,
) : Http {
    override suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        var attempt = 0
        var body: String? = null
        while (body == null) {
            try {
                body = fetchOnce(url)
            } catch (failure: Init7Exception) {
                if (!isTransient(failure) || attempt >= retries) throw failure
                attempt++
                delay(retryDelayMs * attempt)
            }
        }
        body
    }

    private fun isTransient(failure: Init7Exception): Boolean =
        failure is Init7Exception.Unreachable || (failure is Init7Exception.HttpStatus && failure.code >= 500)

    private fun fetchOnce(url: String): String {
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (failure: IOException) {
            throw Init7Exception.Unreachable(url, failure)
        }
        try {
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.setRequestProperty("User-Agent", userAgent)
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw Init7Exception.HttpStatus(url, code)
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (failure: Init7Exception) {
            throw failure
        } catch (failure: IOException) {
            throw Init7Exception.Unreachable(url, failure)
        } finally {
            connection.disconnect()
        }
    }
}

class Init7Api(private val http: Http) {
    suspend fun checkAllowed() {
        val allowed = parsed(ALLOWED) { JSONObject(it).getBoolean("allowed") }
        if (!allowed) throw Init7Exception.NotAllowed()
    }

    /** The Full HD lists live on www.init7.net and only upgrade 7 channels: without them the lineup still works. */
    suspend fun lineupSources(): LineupSources = coroutineScope {
        val lineup = async { http.get(LINEUP_M3U) }
        val channels = async { http.get(API_CHANNELS) }
        val fullHdMulticast = async { optional(FULL_HD_MULTICAST_M3U) }
        val fullHdHls = async { optional(FULL_HD_HLS_M3U) }
        LineupSources(lineup.await(), channels.await(), fullHdMulticast.await(), fullHdHls.await())
    }

    /** Every channel's programmes overlapping [from, to), following the pages. */
    suspend fun guide(from: Instant, to: Instant): List<Programme> {
        val programmes = mutableListOf<Programme>()
        var url: String? = "${BASE}epg/?stop__gte=${iso(from)}&start__lte=${iso(to)}&limit=$PAGE_SIZE"
        while (url != null) {
            val page = parsed(url, GuideParser::parsePage)
            programmes += page.programmes
            url = page.next
        }
        return programmes
    }

    private suspend fun optional(url: String): String = try {
        http.get(url)
    } catch (missing: Init7Exception) {
        ""
    }

    private suspend fun <T> parsed(url: String, parse: (String) -> T): T {
        val body = http.get(url)
        return try {
            parse(body)
        } catch (failure: JSONException) {
            throw Init7Exception.BadResponse(url, failure)
        } catch (failure: RuntimeException) {
            throw Init7Exception.BadResponse(url, failure)
        }
    }

    private fun iso(at: Instant): String = URLEncoder.encode(at.truncatedTo(ChronoUnit.SECONDS).toString(), "UTF-8")

    companion object {
        const val BASE = "https://api.tv.init7.net/api/"
        const val ALLOWED = "${BASE}v4/allowed/"
        const val API_CHANNELS = "${BASE}tvchannel/?lang_order=de&limit=300"
        const val LINEUP_M3U = "https://api.init7.net/tvchannels.m3u"
        const val FULL_HD_MULTICAST_M3U = "https://www.init7.net/files/srg-fhd-mc.m3u"
        const val FULL_HD_HLS_M3U = "https://www.init7.net/files/srg-fhd-hls.m3u"
        private const val PAGE_SIZE = 500
    }
}

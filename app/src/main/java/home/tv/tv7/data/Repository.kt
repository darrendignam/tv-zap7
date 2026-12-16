package home.tv.tv7.data

import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant

data class Cached(val text: String, val savedAt: Instant)

/** Text files with the time they were saved on the first line, written whole or not at all. */
class Store(private val dir: File) {
    fun read(name: String): Cached? {
        val file = File(dir, name)
        if (!file.isFile) return null
        val content = try {
            file.readText()
        } catch (unreadable: IOException) {
            return null
        }
        val newline = content.indexOf('\n')
        val savedAt = content.substring(0, newline.coerceAtLeast(0)).toLongOrNull() ?: return null
        return Cached(content.substring(newline + 1), Instant.ofEpochMilli(savedAt))
    }

    fun write(name: String, text: String, savedAt: Instant) {
        dir.mkdirs()
        val temporary = File(dir, "$name.tmp")
        temporary.writeText("${savedAt.toEpochMilli()}\n$text")
        if (!temporary.renameTo(File(dir, name))) throw IOException("could not replace $name in $dir")
    }
}

data class LineupResult(
    val channels: List<Channel>,
    /** Set when the refresh failed and an older copy is shown. */
    val refreshFailure: Init7Exception?,
)

/** The lineup is cached for 6 h and kept when a refresh fails; the guide is held in memory by the caller. */
class Repository(private val api: Init7Api, private val store: Store, private val clock: Clock) {
    suspend fun lineup(forceRefresh: Boolean = false): LineupResult {
        val cached = cachedSources()
        val now = clock.instant()
        if (cached != null && !forceRefresh && Duration.between(cached.second, now) < LINEUP_MAX_AGE) {
            return LineupResult(Lineup.build(cached.first), null)
        }
        return try {
            val sources = api.lineupSources()
            val channels = Lineup.build(sources)
            if (channels.isEmpty()) throw Init7Exception.BadResponse(Init7Api.LINEUP_M3U, IllegalStateException("no channels"))
            save(sources, now)
            LineupResult(channels, null)
        } catch (failure: Init7Exception) {
            if (cached == null) throw failure
            LineupResult(Lineup.build(cached.first), failure)
        }
    }

    /** From [GUIDE_LOOKBACK] ago, so the guide grid's first half hour has the programmes that ended in it. */
    suspend fun guide(): Guide {
        val now = clock.instant()
        return Guide.of(api.guide(now.minus(GUIDE_LOOKBACK), now.plus(GUIDE_WINDOW)), now)
    }

    private fun cachedSources(): Pair<LineupSources, Instant>? {
        val parts = FILES.map { store.read(it) ?: return null }
        val sources = LineupSources(parts[0].text, parts[1].text, parts[2].text, parts[3].text)
        return sources to parts.minOf { it.savedAt }
    }

    private fun save(sources: LineupSources, at: Instant) {
        val texts = listOf(sources.lineupM3u, sources.apiChannelsJson, sources.fullHdMulticastM3u, sources.fullHdHlsM3u)
        try {
            FILES.zip(texts).forEach { (name, text) -> store.write(name, text, at) }
        } catch (unwritable: IOException) {
            // The lineup on screen is fine; only the next start downloads it again.
        }
    }

    companion object {
        val LINEUP_MAX_AGE: Duration = Duration.ofHours(6)
        val GUIDE_MAX_AGE: Duration = Duration.ofHours(3)
        val GUIDE_WINDOW: Duration = Duration.ofHours(6)
        val GUIDE_LOOKBACK: Duration = Duration.ofMinutes(30)
        private val FILES = listOf("lineup.m3u", "tvchannel.json", "fhd-mc.m3u", "fhd-hls.m3u")
    }
}

package home.tv.tv7.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

data class Credit(val position: String, val name: String)

/** One EPG entry. Init7 fills the optional fields unevenly, so every one of them may be missing. */
data class Programme(
    val id: String,
    val channelId: String,
    val start: Instant,
    val stop: Instant,
    val title: String,
    val subTitle: String?,
    val description: String?,
    val categories: List<String>,
    val country: String?,
    val episode: String?,
    val ageRating: String?,
    val subtitles: Boolean,
    val credits: List<Credit>,
) {
    fun isOn(at: Instant): Boolean = !at.isBefore(start) && at.isBefore(stop)

    /** 0 to 1 through the programme at [at]. */
    fun progress(at: Instant): Float {
        val length = stop.toEpochMilli() - start.toEpochMilli()
        if (length <= 0) return 0f
        return ((at.toEpochMilli() - start.toEpochMilli()).toFloat() / length).coerceIn(0f, 1f)
    }
}

data class GuidePage(val programmes: List<Programme>, val next: String?)

class Guide private constructor(private val byChannel: Map<String, List<Programme>>, val fetchedAt: Instant) {
    val isEmpty: Boolean get() = byChannel.isEmpty()

    fun programmes(channelId: String): List<Programme> = byChannel[channelId].orEmpty()

    fun current(channelId: String, at: Instant): Programme? = programmes(channelId).firstOrNull { it.isOn(at) }

    fun next(channelId: String, at: Instant): Programme? {
        val after = current(channelId, at)?.stop ?: at
        return programmes(channelId).firstOrNull { !it.start.isBefore(after) && it.start.isAfter(at) }
    }

    /** From the programme on at [at] onwards. */
    fun upcoming(channelId: String, at: Instant): List<Programme> = programmes(channelId).filter { it.stop.isAfter(at) }

    companion object {
        val EMPTY = Guide(emptyMap(), Instant.EPOCH)

        /** Sorted per channel; an entry repeated across pages is kept once. */
        fun of(programmes: List<Programme>, fetchedAt: Instant): Guide {
            val byChannel = programmes
                .distinctBy { it.id }
                .groupBy { it.channelId }
                .mapValues { (_, list) -> list.sortedBy { it.start } }
            return Guide(byChannel, fetchedAt)
        }
    }
}

object GuideParser {
    /** SRF info fills sub_title with the slot's own date ("14.12.2026 21:45."), which only repeats the times. */
    private val TIMESTAMP = Regex("""\d{1,2}\.\d{1,2}\.\d{4}( \d{1,2}:\d{2})?\.?""")

    fun parsePage(json: String): GuidePage {
        val page = JSONObject(json)
        val results = page.getJSONArray("results")
        val programmes = (0 until results.length()).mapNotNull { parseProgramme(results.getJSONObject(it)) }
        return GuidePage(programmes, page.text("next"))
    }

    private fun parseProgramme(item: JSONObject): Programme? {
        val channelId = item.optJSONObject("channel")?.text("src")?.let(Multicast::idOf) ?: return null
        val timeslot = item.getJSONObject("timeslot")
        val episode = item.text("episode_num")?.takeIf { item.text("episode_num_system") == "xmltv_ns" }
        val title = item.text("title") ?: ""
        return Programme(
            id = item.getString("pk"),
            channelId = channelId,
            start = Instant.parse(timeslot.getString("lower")),
            stop = Instant.parse(timeslot.getString("upper")),
            title = title,
            subTitle = item.text("sub_title")?.takeUnless { TIMESTAMP.matches(it) || it == title },
            description = item.text("desc"),
            categories = item.optJSONArray("categories").strings(),
            country = item.text("country"),
            episode = Episode.format(episode),
            ageRating = item.text("rating")?.takeIf { item.text("rating_system") == "age" },
            subtitles = item.optBoolean("subtitles"),
            credits = item.optJSONArray("credits").objects().mapNotNull { credit ->
                val name = credit.text("name") ?: return@mapNotNull null
                Credit(credit.text("position") ?: "", name)
            },
        )
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf(String::isNotEmpty) }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}

object Episode {
    private const val FIRST_YEAR_AS_SEASON = 1000

    /**
     * xmltv_ns is zero-based `season.episode/total.part`: "6.0." is S7 E1. Some entries carry a year as the season
     * ("2025.."), which says nothing an episode label should, so it is left out.
     */
    fun format(xmltvNs: String?): String? {
        if (xmltvNs == null) return null
        val fields = xmltvNs.split('.')
        val season = fields.getOrNull(0)?.number()?.takeIf { it < FIRST_YEAR_AS_SEASON }?.plus(1)
        val episodeField = fields.getOrNull(1).orEmpty()
        val episode = episodeField.number()?.plus(1)
        val total = episodeField.substringAfter('/', "").trim().toIntOrNull()
        return when {
            season != null && episode != null -> "S$season E$episode"
            season != null -> "S$season"
            episode != null && total != null -> "Episode $episode/$total"
            episode != null -> "Episode $episode"
            else -> null
        }
    }

    private fun String.number(): Int? = substringBefore('/').trim().toIntOrNull()
}

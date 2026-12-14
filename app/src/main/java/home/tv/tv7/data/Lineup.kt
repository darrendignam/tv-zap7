package home.tv.tv7.data

import org.json.JSONObject

/** What the lineup takes from the channel API (tvchannel/), keyed like the M3U by multicast address. */
data class ApiChannel(val id: String, val apiId: String, val hlsUri: String?, val logoUrl: String?)

/** The four downloads a lineup is built from, kept as sent so a cached copy rebuilds the same lineup. */
data class LineupSources(
    val lineupM3u: String,
    val apiChannelsJson: String,
    val fullHdMulticastM3u: String,
    val fullHdHlsM3u: String,
)

object Lineup {
    fun parseApiChannels(json: String): List<ApiChannel> {
        val results = JSONObject(json).getJSONArray("results")
        return (0 until results.length()).mapNotNull { index ->
            val item = results.getJSONObject(index)
            val id = item.text("src")?.let(Multicast::idOf) ?: return@mapNotNull null
            ApiChannel(
                id = id,
                apiId = item.getString("pk"),
                hlsUri = item.text("hls_src")?.takeIf { item.optBoolean("has_hls") },
                logoUrl = item.text("logo"),
            )
        }
    }

    fun build(sources: LineupSources): List<Channel> = merge(
        lineup = M3u.parse(sources.lineupM3u),
        api = parseApiChannels(sources.apiChannelsJson),
        fullHdMulticast = M3u.parse(sources.fullHdMulticastM3u),
        fullHdHls = M3u.parse(sources.fullHdHlsM3u),
    )

    /** The M3U decides which channels exist and their order; numbers count from 1 in that order. */
    fun merge(
        lineup: List<M3uEntry>,
        api: List<ApiChannel>,
        fullHdMulticast: List<M3uEntry>,
        fullHdHls: List<M3uEntry>,
    ): List<Channel> {
        val apiById = api.associateBy { it.id }
        val fullHdHlsByName = fullHdHls.mapNotNull { entry -> entry.attributes["tvg-name"]?.let { it to entry.url } }.toMap()
        val fullHdByName = fullHdMulticast.mapNotNull { entry ->
            val name = entry.attributes["tvg-name"] ?: return@mapNotNull null
            val id = Multicast.idOf(entry.url) ?: return@mapNotNull null
            name to FullHdVariant(Multicast.uriOf(id), fullHdHlsByName[name])
        }.toMap()
        val seen = HashSet<String>()
        return lineup
            .mapNotNull { entry -> Multicast.idOf(entry.url)?.let { id -> id to entry } }
            .filter { (id, _) -> seen.add(id) }
            .mapIndexed { index, (id, entry) ->
                val fromApi = apiById[id]
                Channel(
                    number = index + 1,
                    id = id,
                    name = entry.name,
                    logoUrl = entry.attributes["tvg-logo"] ?: fromApi?.logoUrl,
                    language = entry.attributes["group-title"].orEmpty(),
                    multicastUri = Multicast.uriOf(id),
                    hlsUri = fromApi?.hlsUri,
                    apiId = fromApi?.apiId,
                    fullHd = entry.attributes["tvg-name"]?.let(fullHdByName::get),
                )
            }
    }
}

/** A string field, or null when it is missing, JSON null or empty. */
internal fun JSONObject.text(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf { it.isNotEmpty() }

package home.tv.tv7.data

/**
 * One channel of the lineup. [id] is the multicast group and port ("233.50.230.80:5000"): the only key the M3U, the
 * channel API and the EPG share.
 */
data class Channel(
    val number: Int,
    val id: String,
    val name: String,
    val logoUrl: String?,
    val language: String,
    val multicastUri: String,
    /** Null for the multicast-only channels, where the API's live/ answers 410. */
    val hlsUri: String?,
    /** The API's pk, which per-channel EPG requests take. Null for multicast-only channels. */
    val apiId: String?,
    val fullHd: FullHdVariant?,
)

/** Init7's separate Full HD feed of an SRG channel (HEVC 1080p50, ~27 Mbit/s), matched by tvg-name. */
data class FullHdVariant(val multicastUri: String, val hlsUri: String?)

object Multicast {
    private val ADDRESS = Regex("""^(?:udp|rtp)://@?(\d{1,3}(?:\.\d{1,3}){3}):(\d{1,5})""")

    /** "udp://@233.50.230.80:5000" to "233.50.230.80:5000", or null for anything that is not a multicast URL. */
    fun idOf(url: String): String? = ADDRESS.find(url.trim())?.let { "${it.groupValues[1]}:${it.groupValues[2]}" }

    /** Without the "@", which Uri parsing reads as empty user info. */
    fun uriOf(id: String): String = "udp://$id"
}

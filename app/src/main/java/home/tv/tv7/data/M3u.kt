package home.tv.tv7.data

data class M3uEntry(val name: String, val url: String, val attributes: Map<String, String>)

object M3u {
    private val ATTRIBUTE = Regex("""([A-Za-z0-9-]+)="([^"]*)"""")

    /**
     * Entries of an extended M3U. Init7's Full HD lists put a stray quote before tvg-name
     * (`tvg-logo="…" "tvg-name="SRF1.ch"`); attributes are matched one by one, so it is skipped.
     */
    fun parse(text: String): List<M3uEntry> {
        val entries = mutableListOf<M3uEntry>()
        var info: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF") -> info = line
                line.isEmpty() || line.startsWith("#") -> Unit
                info != null -> {
                    entries += M3uEntry(displayName(info), line, attributes(info))
                    info = null
                }
            }
        }
        return entries
    }

    private fun attributes(info: String): Map<String, String> =
        ATTRIBUTE.findAll(info).associate { it.groupValues[1] to it.groupValues[2] }

    /** The text after the comma that follows the last attribute. */
    private fun displayName(info: String): String {
        val afterAttributes = info.substring(info.lastIndexOf('"') + 1)
        return afterAttributes.substringAfter(',', "").trim()
    }
}

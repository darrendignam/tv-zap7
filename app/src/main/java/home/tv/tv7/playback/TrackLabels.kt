package home.tv.tv7.playback

import java.util.Locale

/** Names for what the stream says, nothing guessed: an unknown language code is shown as the code. */
object TrackLabels {
    private val AUDIO_DESCRIPTION = setOf("nar", "qad")
    private val NO_LANGUAGE = setOf("und", "mis", "zxx")
    private const val NO_VALUE = -1
    private val SUBTITLE_KINDS = mapOf(
        "application/dvbsubs" to "DVB",
        "application/vnd.dvb.teletext" to "Teletext",
        "application/cea-608" to "Closed captions",
        "application/cea-708" to "Closed captions",
    )
    /** "deu" to "de": Locale names two-letter codes only, and a PMT may carry three. */
    private val TWO_LETTER: Map<String, String> by lazy {
        Locale.getISOLanguages().associateBy { Locale(it).isO3Language }
    }

    fun isAudioDescription(language: String?): Boolean = language?.lowercase(Locale.ROOT) in AUDIO_DESCRIPTION

    fun language(code: String?): String? {
        val normalized = code?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() } ?: return null
        return when {
            normalized in AUDIO_DESCRIPTION -> "Audio description"
            normalized == "qaa" -> "Original audio"
            normalized == "mul" -> "Multiple languages"
            normalized in NO_LANGUAGE -> null
            else -> {
                val name = Locale.forLanguageTag(TWO_LETTER[normalized] ?: normalized).getDisplayLanguage(Locale.ENGLISH)
                if (name.isEmpty() || name.equals(normalized, ignoreCase = true)) normalized.uppercase(Locale.ROOT) else name
            }
        }
    }

    fun audioCodec(mimeType: String?): String? = when (mimeType) {
        null -> null
        "audio/ac3" -> "Dolby Digital"
        "audio/eac3", "audio/eac3-joc" -> "Dolby Digital Plus"
        "audio/mpeg-L1", "audio/mpeg-L2" -> "MPEG audio"
        "audio/mpeg" -> "MP3"
        "audio/mp4a-latm" -> "AAC"
        else -> mimeType.substringAfter('/').uppercase(Locale.ROOT)
    }

    fun channels(count: Int): String? = when (count) {
        NO_VALUE, 0 -> null
        1 -> "mono"
        2 -> "stereo"
        6 -> "5.1"
        8 -> "7.1"
        else -> "$count ch"
    }

    fun audio(language: String?, mimeType: String?, channelCount: Int): String =
        listOfNotNull(language(language) ?: "Unknown language", audioCodec(mimeType), channels(channelCount)).joinToString(" · ")

    /** Media3 may parse subtitles during extraction: then the original format is in codecs, not the MIME type. */
    fun subtitle(language: String?, mimeType: String?, codecs: String?): String {
        val kind = listOf(mimeType, codecs).firstNotNullOfOrNull { SUBTITLE_KINDS[it] }
        val name = language(language)
        return when {
            name != null -> listOfNotNull(name, kind).joinToString(" · ")
            kind != null -> kind
            else -> "Subtitles"
        }
    }

    fun videoCodec(mimeType: String?): String? = when (mimeType) {
        null -> null
        "video/mpeg2" -> "MPEG-2"
        "video/avc" -> "H.264"
        "video/hevc" -> "HEVC"
        else -> mimeType.substringAfter('/').uppercase(Locale.ROOT)
    }

    fun resolution(height: Int): String? = when {
        height >= 2160 -> "4K"
        height >= 1080 -> "Full HD"
        height >= 720 -> "HD"
        height > 0 -> "SD"
        else -> null
    }
}

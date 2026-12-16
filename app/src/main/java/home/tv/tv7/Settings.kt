package home.tv.tv7

import android.content.SharedPreferences

class Settings(private val prefs: SharedPreferences) {
    var preferMulticast: Boolean
        get() = prefs.getBoolean(PREFER_MULTICAST, false)
        set(value) = prefs.edit().putBoolean(PREFER_MULTICAST, value).apply()

    /** The 7 SRG channels in their Full HD versions (HEVC 1080p50) where Init7 has them. */
    var fullHd: Boolean
        get() = prefs.getBoolean(FULL_HD, true)
        set(value) = prefs.edit().putBoolean(FULL_HD, value).apply()

    var subtitles: Boolean
        get() = prefs.getBoolean(SUBTITLES, false)
        set(value) = prefs.edit().putBoolean(SUBTITLES, value).apply()

    var lastChannelId: String?
        get() = prefs.getString(LAST_CHANNEL, null)
        set(value) = prefs.edit().putString(LAST_CHANNEL, value).apply()

    /** The channel list and the guide show, and CH+/CH- step through, the favourites only. */
    var favouritesOnly: Boolean
        get() = prefs.getBoolean(FAVOURITES_ONLY, false)
        set(value) = prefs.edit().putBoolean(FAVOURITES_ONLY, value).apply()

    /** In the guide, CH+ pages up the screen, towards lower numbers; off, it pages down. */
    var channelUpPagesUp: Boolean
        get() = prefs.getBoolean(CHANNEL_UP_PAGES_UP, true)
        set(value) = prefs.edit().putBoolean(CHANNEL_UP_PAGES_UP, value).apply()

    val favourites: Set<String>
        get() = prefs.getStringSet(FAVOURITES, emptySet()).orEmpty()

    /** True when [channelId] is a favourite afterwards. */
    fun toggleFavourite(channelId: String): Boolean {
        val updated = favourites.toMutableSet()
        val added = channelId !in updated
        if (added) updated.add(channelId) else updated.remove(channelId)
        prefs.edit().putStringSet(FAVOURITES, updated).apply()
        return added
    }

    private companion object {
        const val PREFER_MULTICAST = "prefer_multicast"
        const val FULL_HD = "full_hd"
        const val SUBTITLES = "subtitles"
        const val LAST_CHANNEL = "last_channel"
        const val FAVOURITES_ONLY = "favourites_only"
        const val FAVOURITES = "favourites"
        const val CHANNEL_UP_PAGES_UP = "channel_up_pages_up"
    }
}

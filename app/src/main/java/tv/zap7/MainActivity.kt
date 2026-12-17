package tv.zap7

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import tv.zap7.data.Channel
import tv.zap7.data.Guide
import tv.zap7.data.Init7Api
import tv.zap7.data.Init7Exception
import tv.zap7.data.Repository
import tv.zap7.data.Store
import tv.zap7.data.UrlConnectionHttp
import tv.zap7.playback.PlaybackStatus
import tv.zap7.playback.StatusText
import tv.zap7.playback.StreamChoice
import tv.zap7.playback.TrackLabels
import tv.zap7.playback.Transport
import tv.zap7.playback.TvPlayer
import tv.zap7.ui.Banner
import tv.zap7.ui.ChannelCursor
import tv.zap7.ui.ChannelListPanel
import tv.zap7.ui.Formats
import tv.zap7.ui.GuidePanel
import tv.zap7.ui.LogoLoader
import tv.zap7.ui.MenuItem
import tv.zap7.ui.MenuPanel
import tv.zap7.ui.NumberEntry
import tv.zap7.ui.RowState
import tv.zap7.ui.StreamBadges
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

@OptIn(UnstableApi::class)
class MainActivity : Activity(), TvPlayer.Listener, ChannelListPanel.Listener, GuidePanel.Listener {
    private enum class Overlay { NONE, LIST, MENU, GUIDE }

    private data class TrackChoice(val group: Tracks.Group, val index: Int, val format: Format, val selected: Boolean)

    private val scope = MainScope()
    private val handler = Handler(Looper.getMainLooper())
    private val clock: Clock = Clock.systemUTC()
    private val strings: Strings by lazy { ResourceStrings(resources) }
    private val formats by lazy { Formats(ZoneId.systemDefault(), strings) }
    private val trackLabels by lazy { TrackLabels(strings) }
    private val statusMessages by lazy { StatusText(strings) }

    private lateinit var settings: Settings
    private lateinit var api: Init7Api
    private lateinit var repository: Repository
    private lateinit var player: TvPlayer
    private lateinit var banner: Banner
    private lateinit var channelList: ChannelListPanel
    private lateinit var menu: MenuPanel
    private lateinit var guidePanel: GuidePanel
    private lateinit var status: View
    private lateinit var statusSpinner: View
    private lateinit var statusText: TextView
    private lateinit var numberBox: View
    private lateinit var numberDigits: TextView
    private lateinit var numberName: TextView
    private lateinit var toast: TextView

    private var channels: List<Channel> = emptyList()
    private var lineupLoadedAt: Instant? = null
    private var lineupRetryAfter: Instant = Instant.EPOCH
    private var loadingLineup = false
    private var guide: Guide = Guide.EMPTY
    private var guideRetryAfter: Instant = Instant.EPOCH
    private var loadingGuide = false
    private var current: Channel? = null
    private var previous: Channel? = null
    private var zapTarget: Channel? = null
    private var numberEntry = NumberEntry.forChannelCount(0)
    private var tracks: Tracks = Tracks.EMPTY
    private var videoFormat: Format? = null
    private var playback: PlaybackStatus? = null
    private var accessMessage: String? = null
    private var lineupMessage: String? = null
    private var bannerExpanded = false
    private var started = false

    private val settleZap = Runnable { zapTarget?.let { tune(it, announce = false) } }
    private val hideBanner = Runnable {
        banner.hide()
        bannerExpanded = false
    }
    private val hideToast = Runnable { toast.visibility = View.GONE }
    private val hideNumberBox = Runnable { numberBox.visibility = View.GONE }
    private val commitNumber = Runnable { commitNumber() }
    private val tick = object : Runnable {
        override fun run() {
            refreshBanner()
            refreshOverlays()
            loadGuideIfStale()
            loadLineupIfDue()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        settings = Settings(getSharedPreferences(PREFERENCES, MODE_PRIVATE))
        api = Init7Api(UrlConnectionHttp(TvPlayer.USER_AGENT))
        repository = Repository(api, Store(File(filesDir, "lineup")), clock)
        val logos = LogoLoader(scope, File(cacheDir, "logos"), TvPlayer.USER_AGENT)
        val root = findViewById<View>(android.R.id.content)
        banner = Banner(root, logos, formats)
        channelList = ChannelListPanel(root, logos, this)
        menu = MenuPanel(root)
        guidePanel = GuidePanel(root, logos, formats, this)
        status = findViewById(R.id.status)
        statusSpinner = findViewById(R.id.status_spinner)
        statusText = findViewById(R.id.status_text)
        numberBox = findViewById(R.id.number_box)
        numberDigits = findViewById(R.id.number_digits)
        numberName = findViewById(R.id.number_name)
        toast = findViewById(R.id.toast)
        player = TvPlayer(this, this)
        findViewById<PlayerView>(R.id.video).player = player.exoPlayer
        scope.launch { checkAccess() }
        scope.launch { loadLineup(force = false) }
    }

    override fun onStart() {
        super.onStart()
        started = true
        current?.let { tune(it, announce = true) }
        handler.post(tick)
    }

    override fun onStop() {
        started = false
        handler.removeCallbacks(tick)
        handler.removeCallbacks(settleZap)
        zapTarget = null
        player.stop()
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        player.release()
        scope.cancel()
        super.onDestroy()
    }

    // Loading

    private suspend fun checkAccess() {
        try {
            api.checkAllowed()
        } catch (notAllowed: Init7Exception.NotAllowed) {
            accessMessage = describe(notAllowed)
            renderStatus()
        } catch (unreachable: Init7Exception) {
            // Network problems show through the lineup load, which needs the same connection.
        }
    }

    private suspend fun loadLineup(force: Boolean) {
        if (loadingLineup) return
        loadingLineup = true
        renderStatus()
        try {
            val result = repository.lineup(force)
            lineupLoadedAt = clock.instant()
            lineupMessage = null
            applyLineup(result.channels)
        } catch (failure: Init7Exception) {
            lineupRetryAfter = clock.instant().plus(LINEUP_RETRY)
            if (channels.isEmpty()) lineupMessage = getString(R.string.lineup_retry, describe(failure), LINEUP_RETRY.seconds)
        } finally {
            loadingLineup = false
            renderStatus()
        }
    }

    private fun loadLineupIfDue() {
        val now = clock.instant()
        val loadedAt = lineupLoadedAt
        val due = if (loadedAt == null) !now.isBefore(lineupRetryAfter) else Duration.between(loadedAt, now) >= Repository.LINEUP_MAX_AGE
        if (due) scope.launch { loadLineup(force = false) }
    }

    private fun applyLineup(updated: List<Channel>) {
        channels = updated
        numberEntry = NumberEntry.forChannelCount(updated.size)
        val playing = current
        val same = playing?.let { channel -> updated.firstOrNull { it.id == channel.id } }
        val start = same ?: updated.firstOrNull { it.id == settings.lastChannelId } ?: updated.firstOrNull()
        when {
            same != null -> current = same
            start != null -> tune(start, announce = true)
        }
        refreshOverlays()
        loadGuideIfStale()
    }

    private fun loadGuideIfStale(force: Boolean = false) {
        if (loadingGuide || channels.isEmpty()) return
        val now = clock.instant()
        val fresh = !guide.isEmpty && Duration.between(guide.fetchedAt, now) < Repository.GUIDE_MAX_AGE
        if (!force && (fresh || now.isBefore(guideRetryAfter))) return
        loadingGuide = true
        scope.launch {
            try {
                guide = repository.guide()
                refreshBanner()
                refreshOverlays()
            } catch (failure: Init7Exception) {
                guideRetryAfter = clock.instant().plus(GUIDE_RETRY)
            } finally {
                loadingGuide = false
            }
        }
    }

    private fun reloadAll() {
        showToast(getString(R.string.reloading))
        scope.launch { loadLineup(force = true) }
        loadGuideIfStale(force = true)
    }

    // Tuning

    private fun tune(channel: Channel, announce: Boolean) {
        handler.removeCallbacks(settleZap)
        zapTarget = null
        if (current?.id != channel.id) previous = current
        current = channel
        settings.lastChannelId = channel.id
        tracks = Tracks.EMPTY
        videoFormat = null
        if (started) player.play(StreamChoice.pick(channel, settings.preferMulticast, settings.fullHd), settings.subtitles)
        if (announce) showBanner(channel) else refreshBanner()
        refreshOverlays()
    }

    private fun retune() {
        current?.let { tune(it, announce = false) }
    }

    /**
     * The banner follows every press at once; the stream loads once the presses stop. With the channel list open, the
     * presses step through its own channels and move its focus instead, as its rows already show what is on.
     */
    private fun zap(step: Int) {
        val inList = channelList.isShown
        val target = ChannelCursor.step(if (inList) listChannels() else zapChannels(), zapTarget ?: current, step) ?: return
        zapTarget = target
        if (inList) channelList.focusChannel(target.id) else showBanner(target)
        handler.removeCallbacks(settleZap)
        handler.postDelayed(settleZap, ZAP_SETTLE_MS)
    }

    private fun favouriteChannels(): List<Channel> {
        val favourites = settings.favourites
        return channels.filter { it.id in favourites }
    }

    private fun zapChannels(): List<Channel> = if (settings.favouritesOnly) favouriteChannels().ifEmpty { channels } else channels

    private fun listChannels(): List<Channel> = if (settings.favouritesOnly) favouriteChannels() else channels

    private fun typeDigit(digit: Int) {
        if (channels.isEmpty()) return
        val complete = numberEntry.type(digit)
        handler.removeCallbacks(hideNumberBox)
        numberDigits.text = numberEntry.digits
        numberName.text = numberEntry.digits.toIntOrNull()?.let { number -> channels.firstOrNull { it.number == number }?.name }.orEmpty()
        numberBox.visibility = View.VISIBLE
        handler.removeCallbacks(commitNumber)
        if (complete) commitNumber() else handler.postDelayed(commitNumber, NUMBER_COMMIT_MS)
    }

    /** Tunes the typed channel; in the guide, moves the focus to it instead. */
    private fun commitNumber() {
        val number = numberEntry.take()
        val channel = number?.let { typed -> channels.firstOrNull { it.number == typed } }
        val found = when {
            channel == null -> false
            guidePanel.isShown -> guidePanel.focusChannel(channel.id)
            else -> tune(channel, announce = true).let { true }
        }
        if (found) {
            numberBox.visibility = View.GONE
            return
        }
        numberName.text = when {
            number == null -> getString(R.string.no_channel)
            channel == null -> getString(R.string.no_channel_number, number)
            else -> getString(R.string.not_a_favourite, channel.name)
        }
        handler.postDelayed(hideNumberBox, NOT_FOUND_MS)
    }

    // Keys

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            back()
            return true
        }
        val handled = when (overlay()) {
            Overlay.LIST -> when (keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP -> zap(1).let { true }
                KeyEvent.KEYCODE_CHANNEL_DOWN -> zap(-1).let { true }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> switchScope().let { true }
                KeyEvent.KEYCODE_GUIDE -> openGuide().let { true }
                else -> false
            }
            Overlay.MENU -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MENU -> menu.hide().let { true }
                else -> false
            }
            Overlay.GUIDE -> when (keyCode) {
                KeyEvent.KEYCODE_GUIDE -> guidePanel.hide().let { true }
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> typeDigit(keyCode - KeyEvent.KEYCODE_0).let { true }
                // Chosen on release, so that holding OK can toggle the favourite instead.
                in OK_KEYS -> event.startTracking().let { true }
                else -> guidePanel.onKeyDown(keyCode)
            }
            Overlay.NONE -> watchingKey(keyCode, event)
        }
        // The TV opens its own live TV for channel and digit keys that the app leaves.
        return handled || keyCode in TV_KEYS || super.onKeyDown(keyCode, event)
    }

    /** A handled long press cancels the release, so a held OK never also opens or chooses. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val released = keyCode in OK_KEYS && event.isTracking && !event.isCanceled
        when {
            released && overlay() == Overlay.NONE -> openList()
            released && overlay() == Overlay.GUIDE -> guidePanel.choose()
            else -> return super.onKeyUp(keyCode, event)
        }
        return true
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode in OK_KEYS && overlay() == Overlay.GUIDE) {
            guidePanel.toggleFavourite()
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    private fun watchingKey(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_DPAD_UP -> zap(1)
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_DPAD_DOWN -> zap(-1)
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> typeDigit(keyCode - KeyEvent.KEYCODE_0)
            // Opens on release, so a held OK cannot reach the list's hold-to-favourite.
            in OK_KEYS -> event.startTracking()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_GUIDE -> openGuide()
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MENU -> openMenu()
            KeyEvent.KEYCODE_INFO -> toggleInfo()
            KeyEvent.KEYCODE_LAST_CHANNEL -> previous?.let { tune(it, announce = true) } ?: showToast(getString(R.string.no_previous_channel))
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> cycleAudio()
            KeyEvent.KEYCODE_CAPTIONS -> toggleSubtitles()
            else -> return false
        }
        return true
    }

    private fun back() {
        when {
            numberBox.visibility == View.VISIBLE -> {
                handler.removeCallbacks(commitNumber)
                numberEntry.clear()
                numberBox.visibility = View.GONE
            }
            overlay() != Overlay.NONE -> closeOverlays()
            banner.isShown -> hideBanner.run()
            else -> finish()
        }
    }

    // Overlays

    private fun overlay(): Overlay = when {
        guidePanel.isShown -> Overlay.GUIDE
        channelList.isShown -> Overlay.LIST
        menu.isShown -> Overlay.MENU
        else -> Overlay.NONE
    }

    private fun rowState() = RowState(guide, settings.favourites, current?.id, clock.instant())

    private fun openList() {
        if (channels.isEmpty()) return
        closeOverlays()
        hideBanner.run()
        channelList.show(listChannels(), settings.favouritesOnly, current?.id, rowState())
    }

    /** All channels or the favourites, for the list, the guide and CH+/CH- alike. */
    private fun switchScope() {
        settings.favouritesOnly = !settings.favouritesOnly
        if (channelList.isShown) channelList.show(listChannels(), settings.favouritesOnly, current?.id, rowState())
        refreshOverlays()
    }

    private fun openGuide() {
        if (channels.isEmpty()) return
        closeOverlays()
        hideBanner.run()
        guidePanel.show(listChannels(), settings.favouritesOnly, current?.id, rowState())
        loadGuideIfStale()
    }

    private fun openMenu() {
        closeOverlays()
        hideBanner.run()
        menu.show(menuItems())
    }

    private fun closeOverlays() {
        channelList.hide()
        menu.hide()
        guidePanel.hide()
    }

    private fun refreshOverlays() {
        val state = rowState()
        channelList.update(listChannels(), settings.favouritesOnly, state)
        guidePanel.update(listChannels(), settings.favouritesOnly, state)
        if (menu.isShown) menu.update(menuItems())
    }

    private fun showBanner(channel: Channel, expanded: Boolean = false) {
        bannerExpanded = expanded
        banner.show(channel, guide, clock.instant(), badgesFor(channel), expanded)
        handler.removeCallbacks(hideBanner)
        handler.postDelayed(hideBanner, if (expanded) BANNER_EXPANDED_MS else BANNER_MS)
    }

    private fun refreshBanner() {
        val channel = zapTarget ?: current ?: return
        if (banner.isShown) banner.show(channel, guide, clock.instant(), badgesFor(channel), bannerExpanded)
    }

    private fun toggleInfo() {
        val channel = current ?: return
        if (banner.isShown && bannerExpanded) hideBanner.run() else showBanner(channel, expanded = true)
    }

    private fun badgesFor(channel: Channel): StreamBadges? {
        val stream = player.stream?.takeIf { it.channelId == channel.id } ?: return null
        val format = videoFormat
        val transport = when (stream.transport) {
            Transport.HLS -> "HLS"
            Transport.MULTICAST -> "Multicast"
        }
        return StreamBadges(TrackLabels.resolution(format?.height ?: 0), TrackLabels.videoCodec(format?.sampleMimeType), transport)
    }

    private fun showToast(text: String) {
        toast.text = text
        toast.visibility = View.VISIBLE
        handler.removeCallbacks(hideToast)
        handler.postDelayed(hideToast, TOAST_MS)
    }

    // Tracks and menu

    /**
     * Tracks the player can play, including those beyond the decoder's declared limits: some TVs (MediaTek) declare
     * no channel count for their MP2 decoder, which then plays stereo MP2 fine.
     */
    private fun trackChoices(type: Int): List<TrackChoice> = tracks.groups
        .filter { it.type == type }
        .flatMap { group ->
            (0 until group.length).filter { group.isTrackSupported(it, true) }.map { index ->
                TrackChoice(group, index, group.getTrackFormat(index), group.isTrackSelected(index))
            }
        }

    private fun audioLabel(choice: TrackChoice) =
        trackLabels.audio(choice.format.language, choice.format.sampleMimeType, choice.format.channelCount)

    private fun subtitleLabel(choice: TrackChoice) =
        trackLabels.subtitle(choice.format.language, choice.format.sampleMimeType, choice.format.codecs)

    private fun cycleAudio() {
        val audio = trackChoices(C.TRACK_TYPE_AUDIO)
        if (audio.size < 2) {
            showToast(getString(if (audio.isEmpty()) R.string.no_audio_track else R.string.one_audio_track))
            return
        }
        val next = audio[(audio.indexOfFirst { it.selected } + 1) % audio.size]
        player.selectTrack(next.group, next.index)
        showToast(getString(R.string.audio_chosen, audioLabel(next)))
    }

    private fun toggleSubtitles() {
        val text = trackChoices(C.TRACK_TYPE_TEXT)
        when {
            text.isEmpty() -> showToast(getString(R.string.no_subtitles))
            text.any { it.selected } -> setSubtitles(null)
            else -> setSubtitles(text.first())
        }
    }

    private fun setSubtitles(choice: TrackChoice?) {
        settings.subtitles = choice != null
        if (choice == null) {
            player.disableSubtitles()
            showToast(getString(R.string.subtitles_off))
        } else {
            player.selectTrack(choice.group, choice.index)
            showToast(getString(R.string.subtitles_chosen, subtitleLabel(choice)))
        }
    }

    private fun menuItems(): List<MenuItem> {
        val items = mutableListOf<MenuItem>()
        val audio = trackChoices(C.TRACK_TYPE_AUDIO)
        if (audio.isNotEmpty()) {
            items += MenuItem.Header(getString(R.string.menu_audio))
            audio.forEach { choice -> items += MenuItem.Option(audioLabel(choice), tick(choice.selected)) { player.selectTrack(choice.group, choice.index) } }
        }
        val text = trackChoices(C.TRACK_TYPE_TEXT)
        if (text.isNotEmpty()) {
            items += MenuItem.Header(getString(R.string.menu_subtitles))
            items += MenuItem.Option(getString(R.string.off), tick(text.none { it.selected })) { setSubtitles(null) }
            text.forEach { choice ->
                items += MenuItem.Option(subtitleLabel(choice), tick(choice.selected)) { setSubtitles(choice) }
            }
        }
        current?.let { channel ->
            items += MenuItem.Header("${channel.number}  ${channel.name}")
            items += MenuItem.Option(getString(R.string.menu_favourite), if (channel.id in settings.favourites) "★" else "") { onFavouriteToggled(channel) }
        }
        items += MenuItem.Header(getString(R.string.menu_settings))
        items += MenuItem.Option(getString(R.string.menu_channels), getString(if (settings.favouritesOnly) R.string.tab_favourites else R.string.menu_channels_all)) {
            switchScope()
        }
        items += MenuItem.Option(getString(R.string.menu_channel_up), getString(if (settings.channelUpPagesUp) R.string.menu_page_up else R.string.menu_page_down)) {
            settings.channelUpPagesUp = !settings.channelUpPagesUp
            menu.update(menuItems())
        }
        items += MenuItem.Option(getString(R.string.menu_prefer_multicast), onOff(settings.preferMulticast)) {
            settings.preferMulticast = !settings.preferMulticast
            retune()
            menu.update(menuItems())
        }
        items += MenuItem.Option(getString(R.string.menu_full_hd), onOff(settings.fullHd)) {
            settings.fullHd = !settings.fullHd
            if (current?.fullHd != null) retune()
            menu.update(menuItems())
        }
        items += MenuItem.Option(getString(R.string.menu_reload), "") { reloadAll() }
        streamDetails()?.let {
            items += MenuItem.Header(getString(R.string.menu_stream))
            items += MenuItem.Info(it)
        }
        return items
    }

    private fun streamDetails(): String? {
        val stream = player.stream ?: return null
        val transport = when (stream.transport) {
            Transport.HLS -> "HLS"
            Transport.MULTICAST -> "Multicast ${stream.uri.removePrefix("udp://")}"
        }
        val lines = mutableListOf(listOfNotNull(transport, getString(R.string.stream_full_hd_feed).takeIf { stream.fullHd }).joinToString(" · "))
        videoFormat?.let { format ->
            lines += listOfNotNull(
                TrackLabels.videoCodec(format.sampleMimeType),
                "${format.width}×${format.height}".takeIf { format.width > 0 && format.height > 0 },
                format.frameRate.takeIf { it > 0 }?.let { String.format(Locale.ENGLISH, "%.0f fps", it) },
            ).joinToString(" · ")
        }
        trackChoices(C.TRACK_TYPE_AUDIO).firstOrNull { it.selected }?.let { lines += audioLabel(it) }
        return lines.joinToString("\n")
    }

    private fun tick(selected: Boolean) = if (selected) "✓" else ""

    private fun onOff(on: Boolean) = getString(if (on) R.string.on else R.string.off)

    // Status

    private fun renderStatus() {
        val state = playback
        val message = accessMessage ?: lineupMessage
        val (text, spinner) = when {
            message != null -> message to false
            channels.isEmpty() -> getString(R.string.loading_channels) to loadingLineup
            state == null || state is PlaybackStatus.Playing -> null to false
            state is PlaybackStatus.Loading -> null to true
            else -> statusMessages.of(state, current?.hlsUri != null) to true
        }
        status.visibility = if (text == null && !spinner) View.GONE else View.VISIBLE
        statusSpinner.visibility = if (spinner) View.VISIBLE else View.GONE
        statusText.text = text.orEmpty()
        statusText.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    private fun describe(failure: Init7Exception): String = when (failure) {
        is Init7Exception.NotAllowed -> getString(R.string.init7_not_allowed)
        is Init7Exception.Unreachable -> getString(R.string.init7_unreachable)
        is Init7Exception.HttpStatus -> getString(R.string.init7_http_status, failure.code)
        is Init7Exception.BadResponse -> getString(R.string.init7_bad_response)
    }

    // Listeners

    override fun onStatus(status: PlaybackStatus) {
        playback = status
        renderStatus()
    }

    override fun onTracksChanged(tracks: Tracks) {
        this.tracks = tracks
        if (menu.isShown) menu.update(menuItems())
    }

    override fun onVideoFormatChanged(format: Format?) {
        videoFormat = format
        refreshBanner()
    }

    override fun onChannelChosen(channel: Channel) {
        closeOverlays()
        tune(channel, announce = true)
    }

    override fun onChannelPreviewed(channel: Channel) = tune(channel, announce = false)

    override fun onFullScreen(channel: Channel) {
        closeOverlays()
        showBanner(channel)
    }

    override fun onFavouriteToggled(channel: Channel) {
        val added = settings.toggleFavourite(channel.id)
        showToast(getString(if (added) R.string.favourite_added else R.string.favourite_removed, channel.name))
        refreshOverlays()
    }

    override fun onScopeSwitched() = switchScope()

    override fun now(): Instant = clock.instant()

    override fun channelUpPagesUp(): Boolean = settings.channelUpPagesUp

    private companion object {
        const val PREFERENCES = "zap7"
        const val ZAP_SETTLE_MS = 300L
        const val NUMBER_COMMIT_MS = 1_500L
        const val NOT_FOUND_MS = 1_500L
        const val BANNER_MS = 5_000L
        const val BANNER_EXPANDED_MS = 15_000L
        const val TOAST_MS = 2_500L
        const val TICK_MS = 30_000L
        val LINEUP_RETRY: Duration = Duration.ofSeconds(30)
        val GUIDE_RETRY: Duration = Duration.ofMinutes(5)
        val OK_KEYS = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
        val TV_KEYS = setOf(KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN) + (KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9)
    }
}

package home.tv.tv7.ui

import android.view.View
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import home.tv.tv7.R
import home.tv.tv7.data.Channel
import home.tv.tv7.data.Guide
import home.tv.tv7.data.Programme
import java.time.Instant

/** OK opens it: every channel or the favourites, with what is on now. */
class ChannelListPanel(root: View, logos: LogoLoader, listener: Listener) {
    interface Listener {
        fun onChannelChosen(channel: Channel)
        fun onFavouriteToggled(channel: Channel)
    }

    private val panel: View = root.findViewById(R.id.channel_list)
    private val tabAll: TextView = root.findViewById(R.id.tab_all)
    private val tabFavourites: TextView = root.findViewById(R.id.tab_favourites)
    private val empty: TextView = root.findViewById(R.id.list_empty)
    private val rows: RecyclerView = root.findViewById(R.id.channel_rows)
    private val adapter = ChannelAdapter(logos, listener::onChannelChosen, listener::onFavouriteToggled)

    init {
        rows.layoutManager = LinearLayoutManager(root.context)
        rows.adapter = adapter
        rows.itemAnimator = null
    }

    val isShown: Boolean get() = panel.visibility == View.VISIBLE

    fun show(channels: List<Channel>, favouritesOnly: Boolean, focusId: String?, state: RowState) {
        render(channels, favouritesOnly, state)
        panel.visibility = View.VISIBLE
        rows.focusPosition(adapter.positionOf(focusId).coerceAtLeast(0).takeIf { channels.isNotEmpty() } ?: -1)
    }

    /** New contents with the focus kept on the same row, or the nearest one left when rows went away. */
    fun update(channels: List<Channel>, favouritesOnly: Boolean, state: RowState) {
        if (!isShown) return
        val focused = rows.focusedChild?.let(rows::getChildAdapterPosition) ?: RecyclerView.NO_POSITION
        val structural = render(channels, favouritesOnly, state)
        if (structural && focused != RecyclerView.NO_POSITION && channels.isNotEmpty()) {
            rows.focusPosition(focused.coerceAtMost(channels.size - 1))
        }
    }

    fun hide() {
        panel.visibility = View.GONE
    }

    private fun render(channels: List<Channel>, favouritesOnly: Boolean, state: RowState): Boolean {
        tabAll.isSelected = !favouritesOnly
        tabFavourites.isSelected = favouritesOnly
        empty.visibility = if (channels.isEmpty()) View.VISIBLE else View.GONE
        return adapter.submit(channels, state)
    }
}

/** The ▶ menu: audio, subtitles, this channel, settings and stream details. */
class MenuPanel(root: View) {
    private val panel: View = root.findViewById(R.id.menu_panel)
    private val rows: RecyclerView = root.findViewById(R.id.menu_rows)
    private val adapter = MenuAdapter()

    init {
        rows.layoutManager = LinearLayoutManager(root.context)
        rows.adapter = adapter
        rows.itemAnimator = null
    }

    val isShown: Boolean get() = panel.visibility == View.VISIBLE

    fun show(items: List<MenuItem>) {
        adapter.submit(items)
        panel.visibility = View.VISIBLE
        rows.focusPosition(items.indexOfFirst { it is MenuItem.Option })
    }

    fun update(items: List<MenuItem>) {
        if (!isShown) return
        val focused = rows.focusedChild?.let(rows::getChildAdapterPosition) ?: RecyclerView.NO_POSITION
        adapter.submit(items)
        if (focused != RecyclerView.NO_POSITION) rows.focusPosition(focused.coerceAtMost(items.size - 1))
    }

    fun hide() {
        panel.visibility = View.GONE
    }
}

/** Channels on the left, the focused channel's programmes in the middle, the focused programme's details on the right. */
class GuidePanel(root: View, logos: LogoLoader, private val formats: Formats, private val listener: Listener) {
    interface Listener {
        fun onChannelChosen(channel: Channel)
        fun now(): Instant
    }

    private val panel: View = root.findViewById(R.id.guide_panel)
    private val day: TextView = root.findViewById(R.id.guide_day)
    private val clock: TextView = root.findViewById(R.id.guide_clock)
    private val channelRows: RecyclerView = root.findViewById(R.id.guide_channels)
    private val programmeRows: RecyclerView = root.findViewById(R.id.guide_programmes)
    private val title: TextView = root.findViewById(R.id.detail_title)
    private val time: TextView = root.findViewById(R.id.detail_time)
    private val meta: TextView = root.findViewById(R.id.detail_meta)
    private val description: TextView = root.findViewById(R.id.detail_description)
    private val credits: TextView = root.findViewById(R.id.detail_credits)
    private val noGuide: String = root.context.getString(R.string.no_guide)

    private var guide: Guide = Guide.EMPTY
    private var focusedChannel: Channel? = null
    private val channels = ChannelAdapter(logos, listener::onChannelChosen, onFocus = ::showProgrammes, onRight = ::focusProgrammes)
    private val programmes = ProgrammeAdapter(formats, ::onProgrammeChosen, ::showDetails, ::focusChannels)

    init {
        channelRows.layoutManager = LinearLayoutManager(root.context)
        channelRows.adapter = channels
        channelRows.itemAnimator = null
        programmeRows.layoutManager = LinearLayoutManager(root.context)
        programmeRows.adapter = programmes
        programmeRows.itemAnimator = null
    }

    val isShown: Boolean get() = panel.visibility == View.VISIBLE

    fun show(list: List<Channel>, focusId: String?, state: RowState) {
        guide = state.guide
        updateClock(state.now)
        channels.submit(list, state)
        panel.visibility = View.VISIBLE
        channelRows.focusPosition(channels.positionOf(focusId).coerceAtLeast(0).takeIf { list.isNotEmpty() } ?: -1)
    }

    /** A new guide or minute: rows and the clock refresh in place; only a programme that ended moves the focus. */
    fun update(state: RowState) {
        if (!isShown) return
        guide = state.guide
        updateClock(state.now)
        channels.submit(channels.channels, state)
        val channel = focusedChannel ?: return
        val upcoming = guide.upcoming(channel.id, state.now)
        val programmesHadFocus = programmeRows.hasFocus()
        if (programmes.submit(upcoming, state.now)) {
            if (programmesHadFocus) focusProgrammes() else showDetails(upcoming.firstOrNull())
        }
    }

    fun hide() {
        panel.visibility = View.GONE
        focusedChannel = null
    }

    private fun updateClock(now: Instant) {
        day.text = formats.day(now)
        clock.text = formats.time(now)
    }

    private fun showProgrammes(channel: Channel) {
        focusedChannel = channel
        val now = listener.now()
        val upcoming = guide.upcoming(channel.id, now)
        programmes.submit(upcoming, now)
        programmeRows.scrollToPosition(0)
        showDetails(upcoming.firstOrNull())
    }

    private fun showDetails(programme: Programme?) {
        if (programme == null) {
            title.text = noGuide
            listOf(time, meta, description, credits).forEach { it.text = "" }
            return
        }
        val now = listener.now()
        title.text = programme.title
        time.text = "${formats.day(programme.start)} · ${formats.span(programme)} · ${formats.remaining(programme, now)}"
        meta.text = formats.details(programme)
        description.text = programme.description.orEmpty()
        credits.text = formats.credits(programme).orEmpty()
        listOf(meta, description, credits).forEach { it.visibility = if (it.text.isEmpty()) View.GONE else View.VISIBLE }
    }

    private fun focusProgrammes(): Boolean {
        if (programmes.itemCount == 0) return false
        programmeRows.focusPosition(0)
        return true
    }

    private fun focusChannels(): Boolean {
        channelRows.focusPosition(channels.positionOf(focusedChannel?.id))
        return true
    }

    /** Only what is on now can be watched: there is no replay without Init7's paid add-on. */
    private fun onProgrammeChosen(programme: Programme) {
        val channel = focusedChannel ?: return
        if (programme.isOn(listener.now())) listener.onChannelChosen(channel)
    }
}

data class StreamBadges(val resolution: String?, val videoCodec: String?, val transport: String?)

class Banner(root: View, private val logos: LogoLoader, private val formats: Formats) {
    private val panel: View = root.findViewById(R.id.banner)
    private val logo: ImageView = root.findViewById(R.id.banner_logo)
    private val number: TextView = root.findViewById(R.id.banner_number)
    private val name: TextView = root.findViewById(R.id.banner_name)
    private val badges: TextView = root.findViewById(R.id.banner_badges)
    private val now: TextView = root.findViewById(R.id.banner_now)
    private val timing: View = root.findViewById(R.id.banner_timing)
    private val span: TextView = root.findViewById(R.id.banner_span)
    private val progress: ProgressBar = root.findViewById(R.id.banner_progress)
    private val left: TextView = root.findViewById(R.id.banner_left)
    private val next: TextView = root.findViewById(R.id.banner_next)
    private val description: TextView = root.findViewById(R.id.banner_description)
    private val clock: TextView = root.findViewById(R.id.banner_clock)

    val isShown: Boolean get() = panel.visibility == View.VISIBLE

    fun show(channel: Channel, guide: Guide, at: Instant, stream: StreamBadges?, expanded: Boolean) {
        logos.load(channel.logoUrl, logo)
        number.text = channel.number.toString()
        name.text = channel.name
        badges.text = listOfNotNull(stream?.resolution, stream?.videoCodec, stream?.transport).joinToString("  ·  ")
        clock.text = formats.time(at)
        val current = guide.current(channel.id, at)
        now.text = current?.title.orEmpty()
        now.visibility = if (current == null) View.GONE else View.VISIBLE
        timing.visibility = if (current == null) View.GONE else View.VISIBLE
        if (current != null) {
            span.text = formats.span(current)
            progress.progress = (current.progress(at) * PROGRESS_MAX).toInt()
            left.text = formats.remaining(current, at)
        }
        val following = guide.next(channel.id, at)
        next.text = following?.let { "Next  ${formats.time(it.start)}  ${it.title}" }.orEmpty()
        next.visibility = if (following == null) View.GONE else View.VISIBLE
        val details = current?.let { listOfNotNull(formats.details(it).takeIf(String::isNotEmpty), it.description).joinToString("\n") }
        description.text = details.orEmpty()
        description.visibility = if (expanded && !details.isNullOrEmpty()) View.VISIBLE else View.GONE
        panel.visibility = View.VISIBLE
    }

    fun hide() {
        panel.visibility = View.GONE
    }
}

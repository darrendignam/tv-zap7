package home.tv.tv7.ui

import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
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
import java.time.temporal.ChronoUnit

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

/**
 * Channels down the left with their programmes across the next hours, the focused programme's details on the right, and
 * the video playing on in the bottom right corner. Nothing in it takes the focus: the activity passes it the keys.
 */
class GuidePanel(root: View, logos: LogoLoader, private val formats: Formats, private val listener: Listener) {
    interface Listener {
        fun onChannelPreviewed(channel: Channel)
        fun onFullScreen(channel: Channel)
        fun onFavouriteToggled(channel: Channel)
        fun onScopeSwitched()
        fun now(): Instant
        fun channelUpPagesUp(): Boolean
    }

    private val panel: View = root.findViewById(R.id.guide_panel)
    private val stage: View = root.findViewById(R.id.stage)
    private val tabAll: TextView = root.findViewById(R.id.guide_tab_all)
    private val tabFavourites: TextView = root.findViewById(R.id.guide_tab_favourites)
    private val day: TextView = root.findViewById(R.id.guide_day)
    private val clock: TextView = root.findViewById(R.id.guide_clock)
    private val ruler: TimeRuler = root.findViewById(R.id.guide_ruler)
    private val rows: RecyclerView = root.findViewById(R.id.guide_rows)
    private val empty: TextView = root.findViewById(R.id.guide_empty)
    private val channelLine: TextView = root.findViewById(R.id.detail_channel)
    private val title: TextView = root.findViewById(R.id.detail_title)
    private val time: TextView = root.findViewById(R.id.detail_time)
    private val meta: TextView = root.findViewById(R.id.detail_meta)
    private val description: TextView = root.findViewById(R.id.detail_description)
    private val hint: TextView = root.findViewById(R.id.guide_hint)
    private val noGuide: String = root.context.getString(R.string.no_guide)
    private val resources = root.resources
    private val rowHeight = resources.getDimensionPixelSize(R.dimen.guide_row_height)
    private val layoutManager = LinearLayoutManager(root.context)
    private val adapter = GuideRowAdapter(logos, formats)

    private var channels: List<Channel> = emptyList()
    private var guide: Guide = Guide.EMPTY
    private var favourites: Set<String> = emptySet()
    private var playingId: String? = null
    private var favouritesOnly = false
    private var now: Instant = Instant.EPOCH
    private var focus: GuideFocus? = null
    private var onTabs = false
    private var top = 0
    private var descriptionWithoutCredits: String? = null

    init {
        rows.layoutManager = layoutManager
        rows.adapter = adapter
        rows.itemAnimator = null
        rows.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) rows.post { scrollToFocus() }
        }
        // A description cut at the last whole line that fits, with an ellipsis, rather than mid-line.
        description.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            val lines = ((bottom - top) / description.lineHeight).coerceAtLeast(1)
            if (description.maxLines != lines) description.post { description.maxLines = lines }
        }
        // Credits only where they fit whole: cut short, they leave a lone ellipsis under the description.
        description.viewTreeObserver.addOnPreDrawListener {
            val shorter = descriptionWithoutCredits
            if (shorter == null || !description.isCut()) return@addOnPreDrawListener true
            descriptionWithoutCredits = null
            description.text = shorter
            false
        }
    }

    val isShown: Boolean get() = panel.visibility == View.VISIBLE

    fun show(channels: List<Channel>, favouritesOnly: Boolean, focusId: String?, state: RowState) {
        panel.visibility = View.VISIBLE
        placeVideo(inCorner = true)
        focus = null
        onTabs = false
        apply(channels, favouritesOnly, focusId, state)
        placeFocus()
        render()
    }

    /**
     * New channels, guide or minute. The focus stays on its channel where the list still has it, else on the same row;
     * after a switch between All and Favourites, it is placed as when the guide opens.
     */
    fun update(channels: List<Channel>, favouritesOnly: Boolean, state: RowState) {
        if (!isShown) return
        val switched = favouritesOnly != this.favouritesOnly
        apply(channels, favouritesOnly, focusedChannel()?.id, state)
        if (switched) placeFocus()
        render()
    }

    fun hide() {
        panel.visibility = View.GONE
        placeVideo(inCorner = false)
        focus = null
    }

    /** Arrows, CH+/CH- and the page keys; true when handled. OK and the digits are the activity's. */
    fun onKeyDown(keyCode: Int): Boolean {
        now = listener.now()
        if (onTabs) return tabsKey(keyCode)
        val current = focus ?: return false
        val moved = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> if (current.row == 0) return enterTabs() else toRow(current, current.row - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> toRow(current, current.row + 1)
            KeyEvent.KEYCODE_DPAD_LEFT -> GuideNavigation.previous(current, programmesAt(current.row), now)
            KeyEvent.KEYCODE_DPAD_RIGHT -> GuideNavigation.next(current, programmesAt(current.row), now)
            else -> {
                val page = pageDirection(keyCode) ?: return false
                toRow(current, current.row + page * visibleRows())
            }
        }
        if (moved != null) {
            focus = moved
            render()
        }
        return true
    }

    /** OK: the focused channel plays in the corner, and full screen once it plays there; on the tabs, back to the grid. */
    fun choose() {
        if (onTabs) return leaveTabs()
        val channel = focusedChannel() ?: return
        if (channel.id == playingId) listener.onFullScreen(channel) else listener.onChannelPreviewed(channel)
    }

    /** Hold OK: the focused channel in or out of the favourites. */
    fun toggleFavourite() {
        if (!onTabs) focusedChannel()?.let(listener::onFavouriteToggled)
    }

    /** A typed channel number moves the focus to it; false when the list shown does not have it. */
    fun focusChannel(channelId: String): Boolean {
        val row = channels.indexOfFirst { it.id == channelId }
        if (row < 0) return false
        now = listener.now()
        onTabs = false
        focus = focus?.let { toRow(it, row) ?: it } ?: GuideNavigation.start(row, programmesAt(row), now)
        render()
        return true
    }

    private fun apply(channels: List<Channel>, favouritesOnly: Boolean, focusId: String?, state: RowState) {
        this.channels = channels
        guide = state.guide
        favourites = state.favourites
        playingId = state.playingId
        now = state.now
        this.favouritesOnly = favouritesOnly
        val previous = focus
        val row = channels.indexOfFirst { it.id == focusId }.takeIf { it >= 0 }
            ?: previous?.row?.coerceAtMost(channels.size - 1)
            ?: 0
        focus = when {
            channels.isEmpty() -> null
            previous == null -> GuideNavigation.start(row, guide.programmes(channels[row].id), now)
            else -> GuideNavigation.refresh(previous.copy(row = row), guide.programmes(channels[row].id), now)
        }
        if (focus == null) onTabs = true
    }

    private fun tabsKey(keyCode: Int): Boolean {
        val page = pageDirection(keyCode)
        when {
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> if (favouritesOnly) listener.onScopeSwitched()
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> if (!favouritesOnly) listener.onScopeSwitched()
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN || page == GuidePaging.DOWN -> leaveTabs()
            keyCode == KeyEvent.KEYCODE_DPAD_UP || page == GuidePaging.UP -> Unit
            else -> return false
        }
        return true
    }

    private fun pageDirection(keyCode: Int): Int? = GuidePaging.direction(keyCode, listener.channelUpPagesUp())

    private fun enterTabs(): Boolean {
        onTabs = true
        render()
        return true
    }

    private fun leaveTabs() {
        if (focus == null) return
        onTabs = false
        render()
    }

    private fun toRow(from: GuideFocus, row: Int): GuideFocus? {
        val target = row.coerceIn(0, channels.size - 1)
        return if (target == from.row) null else GuideNavigation.toRow(from, target, programmesAt(target), now)
    }

    private fun programmesAt(row: Int): List<Programme> = guide.programmes(channels[row].id)

    private fun focusedChannel(): Channel? = focus?.let { channels.getOrNull(it.row) }

    /** To the minute, which programmes start and end on, so a key press rebinds only the rows whose focus changed. */
    private fun gridState() = GridState(
        guide,
        focus?.window ?: GuideTime.origin(now),
        now.truncatedTo(ChronoUnit.MINUTES),
        if (onTabs) -1 else focus?.row ?: -1,
        focus?.programme?.id,
        playingId,
    )

    private fun render() {
        tabAll.isSelected = !favouritesOnly
        tabFavourites.isSelected = favouritesOnly
        tabAll.isActivated = onTabs && !favouritesOnly
        tabFavourites.isActivated = onTabs && favouritesOnly
        empty.visibility = if (channels.isEmpty()) View.VISIBLE else View.GONE
        val state = gridState()
        day.text = formats.day(state.window)
        clock.text = formats.time(now)
        ruler.bind(state.window, state.now, formats)
        adapter.submit(channels, state)
        scrollToFocus()
        showDetails()
    }

    /** The focused row with [CONTEXT_ROWS] above it. */
    private fun placeFocus() {
        top = ((focus?.row ?: 0) - CONTEXT_ROWS).coerceAtLeast(0)
        layoutManager.scrollToPositionWithOffset(top, 0)
    }

    private fun visibleRows(): Int = if (rows.height > 0) (rows.height / rowHeight).coerceAtLeast(1) else FALLBACK_ROWS

    private fun scrollToFocus() {
        val row = focus?.row ?: return
        val first = GuideNavigation.firstVisible(row, top, visibleRows(), channels.size)
        if (first == top && layoutManager.findFirstVisibleItemPosition() == top) return
        top = first
        layoutManager.scrollToPositionWithOffset(top, 0)
    }

    private fun showDetails() {
        val channel = focusedChannel()
        val programme = focus?.programme
        val playing = channel != null && channel.id == playingId
        channelLine.text = channel?.let {
            val favourite = if (it.id in favourites) "  ★" else ""
            "${it.number}  ${it.name}$favourite${if (playing) "  ▶ playing" else ""}"
        }.orEmpty()
        hint.setText(if (playing) R.string.guide_hint_full_screen else R.string.guide_hint_play)
        descriptionWithoutCredits = null
        if (programme == null) {
            title.text = if (channel == null) "" else noGuide
            listOf(time, meta, description).forEach { it.text = "" }
            return
        }
        title.text = programme.title
        time.text = formats.schedule(programme, now)
        meta.text = formats.details(programme)
        meta.visibility = if (meta.text.isEmpty()) View.GONE else View.VISIBLE
        val credits = formats.credits(programme)
        description.text = listOfNotNull(programme.description, credits).joinToString("\n\n")
        if (credits != null) descriptionWithoutCredits = programme.description
    }

    /** Ends in an ellipsis or short of its text, once laid out with its line limit. */
    private fun TextView.isCut(): Boolean {
        val lines = layout ?: return false
        val last = lines.lineCount - 1
        return last >= 0 && (lines.getEllipsisCount(last) > 0 || lines.getLineEnd(last) < lines.text.length)
    }

    private fun placeVideo(inCorner: Boolean) {
        stage.layoutParams = if (inCorner) {
            FrameLayout.LayoutParams(
                resources.getDimensionPixelSize(R.dimen.guide_video_width),
                resources.getDimensionPixelSize(R.dimen.guide_video_height),
                Gravity.BOTTOM or Gravity.END,
            ).apply {
                marginEnd = resources.getDimensionPixelSize(R.dimen.guide_margin_end)
                bottomMargin = resources.getDimensionPixelSize(R.dimen.guide_margin_bottom)
            }
        } else {
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
    }

    private companion object {
        /** Rows shown above the playing channel when the guide opens. */
        const val CONTEXT_ROWS = 2
        /** Rows on screen before the grid's first layout gives the real count. */
        const val FALLBACK_ROWS = 8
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

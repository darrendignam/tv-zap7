package home.tv.tv7.ui

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import home.tv.tv7.R
import home.tv.tv7.data.Channel
import home.tv.tv7.data.Guide
import java.time.Instant

/** What a channel row shows besides the channel: the guide, the favourites and the channel playing. */
data class RowState(val guide: Guide, val favourites: Set<String>, val playingId: String?, val now: Instant)

/** Channel rows for the channel list. */
class ChannelAdapter(
    private val logos: LogoLoader,
    private val onClick: (Channel) -> Unit,
    private val onLongClick: (Channel) -> Unit,
) : RecyclerView.Adapter<ChannelAdapter.Row>() {
    var channels: List<Channel> = emptyList()
        private set
    private var state = RowState(Guide.EMPTY, emptySet(), null, Instant.EPOCH)

    class Row(view: View) : RecyclerView.ViewHolder(view) {
        val number: TextView = view.findViewById(R.id.row_number)
        val logo: ImageView = view.findViewById(R.id.row_logo)
        val name: TextView = view.findViewById(R.id.row_name)
        val now: TextView = view.findViewById(R.id.row_now)
        val progress: ProgressBar = view.findViewById(R.id.row_progress)
    }

    /** True when the rows changed; the same channels again are rebound in place, which keeps the focus. */
    @SuppressLint("NotifyDataSetChanged")
    fun submit(channels: List<Channel>, state: RowState): Boolean {
        val structural = channels.map { it.id } != this.channels.map { it.id }
        this.channels = channels
        this.state = state
        if (structural) notifyDataSetChanged() else notifyItemRangeChanged(0, channels.size)
        return structural
    }

    fun positionOf(channelId: String?): Int = channels.indexOfFirst { it.id == channelId }

    override fun getItemCount(): Int = channels.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row {
        val row = Row(LayoutInflater.from(parent.context).inflate(R.layout.row_channel, parent, false))
        row.itemView.setOnClickListener { row.channel()?.let(onClick) }
        row.itemView.setOnLongClickListener { row.channel()?.let(onLongClick); true }
        return row
    }

    private fun Row.channel(): Channel? = channels.getOrNull(bindingAdapterPosition)

    override fun onBindViewHolder(row: Row, position: Int) {
        val channel = channels[position]
        row.number.text = channel.number.toString()
        logos.load(channel.logoUrl, row.logo)
        val playing = if (channel.id == state.playingId) "▶ " else ""
        val favourite = if (channel.id in state.favourites) "  ★" else ""
        row.name.text = "$playing${channel.name}$favourite"
        val programme = state.guide.current(channel.id, state.now)
        row.now.text = programme?.title.orEmpty()
        row.now.visibility = if (programme == null) View.GONE else View.VISIBLE
        row.progress.visibility = if (programme == null) View.INVISIBLE else View.VISIBLE
        row.progress.progress = ((programme?.progress(state.now) ?: 0f) * PROGRESS_MAX).toInt()
    }
}

/** What the guide grid's rows draw besides their channels. [focusedRow] is -1 while the focus is on the tabs. */
data class GridState(
    val guide: Guide,
    val window: Instant,
    val now: Instant,
    val focusedRow: Int,
    val focusedProgrammeId: String?,
    val playingId: String?,
)

/** The guide grid's rows: a channel's number and logo, then its programmes across the span. Rows never take the focus. */
class GuideRowAdapter(private val logos: LogoLoader, private val formats: Formats) : RecyclerView.Adapter<GuideRowAdapter.Row>() {
    private var channels: List<Channel> = emptyList()
    private var state = GridState(Guide.EMPTY, Instant.EPOCH, Instant.EPOCH, -1, null, null)

    class Row(view: View) : RecyclerView.ViewHolder(view) {
        val number: TextView = view.findViewById(R.id.guide_row_number)
        val logo: ImageView = view.findViewById(R.id.guide_row_logo)
        val name: TextView = view.findViewById(R.id.guide_row_name)
        val programmes: ProgrammeStrip = view.findViewById(R.id.guide_row_programmes)
    }

    /** Rebinds what changed: every row for new channels, the rows on screen for a new span or minute, else the focus's rows. */
    @SuppressLint("NotifyDataSetChanged")
    fun submit(channels: List<Channel>, state: GridState) {
        val previous = this.state
        val structural = channels.map { it.id } != this.channels.map { it.id }
        this.channels = channels
        this.state = state
        when {
            structural -> notifyDataSetChanged()
            previous.copy(focusedRow = state.focusedRow, focusedProgrammeId = state.focusedProgrammeId) != state ->
                notifyItemRangeChanged(0, channels.size, STATE_ONLY)
            else -> setOf(previous.focusedRow, state.focusedRow).filter { it in channels.indices }.forEach { notifyItemChanged(it, STATE_ONLY) }
        }
    }

    override fun getItemCount(): Int = channels.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row =
        Row(LayoutInflater.from(parent.context).inflate(R.layout.row_guide, parent, false))

    override fun onBindViewHolder(row: Row, position: Int) {
        val channel = channels[position]
        logos.load(channel.logoUrl, row.logo)
        row.name.text = channel.name
        row.name.visibility = if (channel.logoUrl == null) View.VISIBLE else View.GONE
        bindState(row, channel, position)
    }

    override fun onBindViewHolder(row: Row, position: Int, payloads: List<Any>) {
        if (payloads.isEmpty()) onBindViewHolder(row, position) else bindState(row, channels[position], position)
    }

    private fun bindState(row: Row, channel: Channel, position: Int) {
        val focused = position == state.focusedRow
        row.itemView.isActivated = focused
        row.number.text = if (channel.id == state.playingId) "▶ ${channel.number}" else channel.number.toString()
        row.programmes.bind(
            state.guide.programmes(channel.id),
            state.window,
            state.now,
            state.focusedProgrammeId.takeIf { focused },
            formats,
        )
    }

    private companion object {
        /** A payload that skips the logo: only the focus, span, minute or channel playing changed. */
        val STATE_ONLY = Any()
    }
}

sealed interface MenuItem {
    data class Header(val text: String) : MenuItem
    data class Option(val label: String, val value: String, val action: () -> Unit) : MenuItem
    data class Info(val text: String) : MenuItem
}

class MenuAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var items: List<MenuItem> = emptyList()
        private set

    private class Header(view: View) : RecyclerView.ViewHolder(view) {
        val text: TextView = view.findViewById(R.id.menu_header)
    }

    private class Option(view: View) : RecyclerView.ViewHolder(view) {
        val label: TextView = view.findViewById(R.id.menu_label)
        val value: TextView = view.findViewById(R.id.menu_value)
    }

    private class Info(view: View) : RecyclerView.ViewHolder(view) {
        val text: TextView = view.findViewById(R.id.menu_info)
    }

    @SuppressLint("NotifyDataSetChanged")
    fun submit(items: List<MenuItem>) {
        this.items = items
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun getItemViewType(position: Int): Int = when (items[position]) {
        is MenuItem.Header -> R.layout.row_menu_header
        is MenuItem.Option -> R.layout.row_menu_option
        is MenuItem.Info -> R.layout.row_menu_info
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(viewType, parent, false)
        return when (viewType) {
            R.layout.row_menu_header -> Header(view)
            R.layout.row_menu_info -> Info(view)
            else -> Option(view).also { row ->
                view.setOnClickListener { (items.getOrNull(row.bindingAdapterPosition) as? MenuItem.Option)?.action?.invoke() }
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = items[position]) {
            is MenuItem.Header -> (holder as Header).text.text = item.text
            is MenuItem.Info -> (holder as Info).text.text = item.text
            is MenuItem.Option -> {
                holder as Option
                holder.label.text = item.label
                holder.value.text = item.value
            }
        }
    }
}

/** Scrolls [position] into view and focuses its row once laid out. */
fun RecyclerView.focusPosition(position: Int) {
    if (position < 0) return
    (layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(position, height / 3)
    post {
        val row = findViewHolderForAdapterPosition(position)?.itemView
        if (row != null) row.requestFocus() else post { findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() }
    }
}

const val PROGRESS_MAX = 1000

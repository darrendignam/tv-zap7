package home.tv.tv7.ui

import android.annotation.SuppressLint
import android.view.KeyEvent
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
import home.tv.tv7.data.Programme
import java.time.Instant

/** What a channel row shows besides the channel: the guide, the favourites and the channel playing. */
data class RowState(val guide: Guide, val favourites: Set<String>, val playingId: String?, val now: Instant)

/** Channel rows for the channel list and the guide's channel column. */
class ChannelAdapter(
    private val logos: LogoLoader,
    private val onClick: (Channel) -> Unit,
    private val onLongClick: ((Channel) -> Unit)? = null,
    private val onFocus: ((Channel) -> Unit)? = null,
    /** Right arrow on a row; true when handled. */
    private val onRight: (() -> Boolean)? = null,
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
        onLongClick?.let { longClick ->
            row.itemView.setOnLongClickListener { row.channel()?.let(longClick); true }
        }
        onFocus?.let { focus ->
            row.itemView.setOnFocusChangeListener { _, hasFocus -> if (hasFocus) row.channel()?.let(focus) }
        }
        onRight?.let { right ->
            row.itemView.setOnKeyListener { _, keyCode, event ->
                keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && event.action == KeyEvent.ACTION_DOWN && right()
            }
        }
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

class ProgrammeAdapter(
    private val formats: Formats,
    private val onClick: (Programme) -> Unit,
    private val onFocus: (Programme) -> Unit,
    /** Left arrow on a row; true when handled. */
    private val onLeft: () -> Boolean,
) : RecyclerView.Adapter<ProgrammeAdapter.Row>() {
    var programmes: List<Programme> = emptyList()
        private set
    private var now: Instant = Instant.EPOCH

    class Row(view: View) : RecyclerView.ViewHolder(view) {
        val time: TextView = view.findViewById(R.id.programme_time)
        val title: TextView = view.findViewById(R.id.programme_title)
        val subtitle: TextView = view.findViewById(R.id.programme_subtitle)
    }

    /** True when the rows changed; the same programmes again are rebound in place, which keeps the focus. */
    @SuppressLint("NotifyDataSetChanged")
    fun submit(programmes: List<Programme>, now: Instant): Boolean {
        val structural = programmes.map { it.id } != this.programmes.map { it.id }
        this.programmes = programmes
        this.now = now
        if (structural) notifyDataSetChanged() else notifyItemRangeChanged(0, programmes.size)
        return structural
    }

    override fun getItemCount(): Int = programmes.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row {
        val row = Row(LayoutInflater.from(parent.context).inflate(R.layout.row_programme, parent, false))
        row.itemView.setOnClickListener { programmes.getOrNull(row.bindingAdapterPosition)?.let(onClick) }
        row.itemView.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) programmes.getOrNull(row.bindingAdapterPosition)?.let(onFocus)
        }
        row.itemView.setOnKeyListener { _, keyCode, event ->
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT && event.action == KeyEvent.ACTION_DOWN && onLeft()
        }
        return row
    }

    override fun onBindViewHolder(row: Row, position: Int) {
        val programme = programmes[position]
        row.time.text = if (programme.isOn(now)) "Now" else formats.time(programme.start)
        row.title.text = programme.title
        row.subtitle.text = programme.subTitle ?: programme.episode.orEmpty()
        row.subtitle.visibility = if (row.subtitle.text.isEmpty()) View.GONE else View.VISIBLE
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

package tv.zap7.ui

import tv.zap7.R
import tv.zap7.Strings
import tv.zap7.data.Programme
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class Formats(private val zone: ZoneId, private val strings: Strings) {
    private val time = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT).withZone(zone)
    /** Monday first, as java.time numbers the days. */
    private val weekdays = strings.array(R.array.weekdays)
    private val months = strings.array(R.array.months)

    fun time(at: Instant): String = time.format(at)

    /** The guide's LED display: today's date and the time, read as one clock. */
    fun dayAndTime(at: Instant): String = "${day(at)} ${time(at)}"

    /** Day names from the resources rather than the TV's locale data, which may lack a language such as Romansh. */
    fun day(at: Instant): String {
        val date = at.atZone(zone)
        return strings.get(R.string.format_day, weekdays[date.dayOfWeek.value - 1], date.dayOfMonth, months[date.monthValue - 1])
            .replaceFirstChar { it.titlecase(strings.locale) }
    }

    fun span(programme: Programme): String = "${time(programme.start)} – ${time(programme.stop)}"

    /** "25 min left", or "Starts in 10 min" before the start; from an hour on, "1 h 35 min left". */
    fun remaining(programme: Programme, at: Instant): String = when {
        at.isBefore(programme.start) -> strings.get(R.string.starts_in, length(Duration.between(at, programme.start)))
        else -> strings.get(R.string.time_left, length(Duration.between(at, programme.stop)))
    }

    /** Day, times and what is left, each kept whole, so a narrow column wraps only between them. */
    fun schedule(programme: Programme, at: Instant): String =
        listOf(day(programme.start), span(programme), remaining(programme, at))
            .joinToString("$NO_BREAK· ") { it.replace(' ', NO_BREAK) }

    /** Title with the episode and country details that exist, for the guide's detail pane. */
    fun details(programme: Programme): String = listOfNotNull(
        programme.subTitle,
        programme.episode,
        programme.categories.takeIf { it.isNotEmpty() }?.joinToString(", "),
        programme.country,
        programme.ageRating?.let { strings.get(R.string.age_rating, it) },
        strings.get(R.string.subtitles).takeIf { programme.subtitles },
    ).joinToString(" · ")

    fun credits(programme: Programme): String? = programme.credits
        .groupBy({ it.position.replaceFirstChar { first -> first.uppercase(Locale.ENGLISH) } }, { it.name })
        .entries
        .joinToString("\n") { (position, names) ->
            strings.get(R.string.credit_line, position.ifEmpty { strings.get(R.string.credit_with) }, names.joinToString(", "))
        }
        .takeIf { it.isNotEmpty() }

    private fun length(duration: Duration): String {
        val minutes = (duration.seconds + 59).coerceAtLeast(0) / 60
        return when {
            minutes < 60 -> strings.get(R.string.duration_minutes, minutes)
            minutes % 60 == 0L -> strings.get(R.string.duration_hours, minutes / 60)
            else -> strings.get(R.string.duration_hours_minutes, minutes / 60, minutes % 60)
        }
    }

    private companion object {
        const val NO_BREAK = '\u00A0'
    }
}

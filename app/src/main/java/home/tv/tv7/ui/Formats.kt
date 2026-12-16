package home.tv.tv7.ui

import home.tv.tv7.data.Programme
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class Formats(private val zone: ZoneId) {
    private val time = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH).withZone(zone)
    private val day = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH).withZone(zone)

    fun time(at: Instant): String = time.format(at)

    fun day(at: Instant): String = day.format(at)

    fun span(programme: Programme): String = "${time(programme.start)} – ${time(programme.stop)}"

    /** "25 min left", or "Starts in 10 min" before the start; from an hour on, "1 h 35 min left". */
    fun remaining(programme: Programme, at: Instant): String = when {
        at.isBefore(programme.start) -> "Starts in ${length(Duration.between(at, programme.start))}"
        else -> "${length(Duration.between(at, programme.stop))} left"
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
        programme.ageRating?.let { "Age $it+" },
        "Subtitles".takeIf { programme.subtitles },
    ).joinToString(" · ")

    fun credits(programme: Programme): String? = programme.credits
        .groupBy({ it.position.replaceFirstChar { first -> first.uppercase(Locale.ENGLISH) } }, { it.name })
        .entries
        .joinToString("\n") { (position, names) -> "${position.ifEmpty { "With" }}: ${names.joinToString(", ")}" }
        .takeIf { it.isNotEmpty() }

    private fun length(duration: Duration): String {
        val minutes = (duration.seconds + 59).coerceAtLeast(0) / 60
        return when {
            minutes < 60 -> "$minutes min"
            minutes % 60 == 0L -> "${minutes / 60} h"
            else -> "${minutes / 60} h ${minutes % 60} min"
        }
    }

    private companion object {
        const val NO_BREAK = ' '
    }
}

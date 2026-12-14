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

    /** "25 min left", or "Starts in 10 min" before the start. */
    fun remaining(programme: Programme, at: Instant): String = when {
        at.isBefore(programme.start) -> "Starts in ${minutes(Duration.between(at, programme.start))} min"
        else -> "${minutes(Duration.between(at, programme.stop))} min left"
    }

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

    private fun minutes(duration: Duration): Long = (duration.seconds + 59).coerceAtLeast(0) / 60
}

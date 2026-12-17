package tv.zap7.ui

import android.view.Gravity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.zap7.TrueTypeFont
import tv.zap7.XmlStrings
import java.io.File
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

class LedTextTest {
    private val lit = TrueTypeFont(File(XmlStrings.RES, "font/zap7_led.ttf"))
    private val ghost = TrueTypeFont(File(XmlStrings.RES, "font/zap7_led_ghost.ttf"))
    private val zone = ZoneId.of("Europe/Zurich")

    /** "" for the default values folder, then every translation's qualifier. */
    private val qualifiers: List<String> = XmlStrings.RES.listFiles().orEmpty()
        .filter { it.name.startsWith("values") && File(it, "strings.xml").exists() }
        .map { it.name.removePrefix("values").removePrefix("-") }
        .sorted()

    /** Every text a LedText shows: the guide's tabs, each day of a year, every minute of the clock, the app's name. */
    private fun ledTexts(strings: XmlStrings): List<String> {
        val formats = Formats(zone, strings)
        val year = Instant.parse("2026-01-01T12:00:00Z")
        val days = (0L until 366L).map { formats.day(year.plus(Duration.ofDays(it))) }
        val minutes = (0L until 24L * 60L).map { formats.time(year.plus(Duration.ofMinutes(it))) }
        return listOf(strings.string("tab_all"), strings.string("tab_favourites"), strings.string("app_name")) +
            days + minutes
    }

    @Test
    fun everyLedTextHasGlyphsOfEqualWidthInBothFonts() {
        println("languages: ${qualifiers.map { it.ifEmpty { "default" } }}")
        for (qualifier in qualifiers) {
            val texts = ledTexts(XmlStrings(qualifier))
            val characters = texts.flatMap { text -> text.codePoints().toArray().asList() }.toSortedSet()
            println("${qualifier.ifEmpty { "default" }}: ${texts.size} texts, ${characters.size} characters, e.g. ${texts.first()} / ${texts[3]}")
            for (codePoint in characters) {
                val name = "U+%04X '%s' in values-%s".format(codePoint, String(Character.toChars(codePoint)), qualifier)
                assertTrue("$name has no lit glyph", lit.glyphs.containsKey(codePoint))
                assertTrue("$name has no ghost glyph", ghost.glyphs.containsKey(codePoint))
                assertEquals("$name advances differ", lit.advance(codePoint), ghost.advance(codePoint))
            }
        }
    }

    @Test
    fun theFontsMapTheSameCharactersToTheSameAdvances() {
        println("${lit.glyphs.size} characters mapped")
        assertEquals(lit.glyphs.keys, ghost.glyphs.keys)
        for (codePoint in lit.glyphs.keys) {
            assertEquals("U+%04X".format(codePoint), lit.advance(codePoint), ghost.advance(codePoint))
        }
    }

    @Test
    fun lowerCaseAndAccentsUseTheCapitalGlyph() {
        for ((variant, capital) in listOf('a' to 'A', 'é' to 'E', 'ü' to 'U', 'î' to 'I', 'ç' to 'C')) {
            assertEquals("$variant draws as $capital", lit.glyphs[capital.code], lit.glyphs[variant.code])
        }
        assertEquals("a no-break space is a blank cell", lit.glyphs[' '.code], lit.glyphs[' '.code])
    }

    /** The guide's top row as guide_panel.xml lays it out: two tabs, then the date and clock as one display. */
    @Test
    fun theGuidesTopRowFitsInEveryLanguage() {
        val dimens = File(XmlStrings.RES, "values/dimens.xml").readText()
        fun dimen(name: String): Double = Regex("""<dimen name="$name">(\d+)dp</dimen>""").find(dimens)
            ?.groupValues?.get(1)?.toDouble() ?: error("no dimen $name")
        val row = TV_WIDTH - dimen("guide_margin_start") - dimen("guide_margin_end")
        val year = Instant.parse("2026-01-01T22:59:00Z")
        for (qualifier in qualifiers) {
            val strings = XmlStrings(qualifier)
            val formats = Formats(zone, strings)
            val tabs = listOf("tab_all", "tab_favourites").sumOf { lit.width(strings.string(it), TAB_SIZE) + TAB_PADDING } + TAB_GAP
            val longest = (0L until 366L).map { formats.dayAndTime(year.plus(Duration.ofDays(it))) }.maxBy { lit.width(it, CLOCK_SIZE) }
            val width = tabs + CLOCK_GAP + lit.width(longest, CLOCK_SIZE)
            println("${qualifier.ifEmpty { "default" }}: %.0f of %.0f dp, longest \"$longest\"".format(width, row))
            assertTrue("values-$qualifier: \"$longest\" needs %.0f of %.0f dp".format(width, row), width <= row)
        }
    }

    @Test
    fun ghostLayerFollowsTheVerticalGravity() {
        assertEquals(0, verticalOffset(Gravity.TOP, 100, 40))
        assertEquals(30, verticalOffset(Gravity.CENTER_VERTICAL, 100, 40))
        assertEquals(30, verticalOffset(Gravity.CENTER, 100, 40))
        assertEquals(60, verticalOffset(Gravity.BOTTOM or Gravity.END, 100, 40))
        assertEquals("text taller than its box starts at the top", 0, verticalOffset(Gravity.BOTTOM, 30, 40))
    }

    private companion object {
        /** A 1080p Android TV is 960 dp across. */
        const val TV_WIDTH = 960.0
        const val TAB_SIZE = 20.0
        const val TAB_PADDING = 20.0
        const val TAB_GAP = 12.0
        const val CLOCK_GAP = 24.0
        const val CLOCK_SIZE = 24.0
    }
}

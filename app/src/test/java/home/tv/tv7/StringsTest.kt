package home.tv.tv7

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class StringsTest {
    private val strings = XmlStrings()

    @Test
    fun whiteSpaceCollapsesOutsideQuotesOnly() {
        assertEquals("a b", XmlStrings.decode("  a \n   b  "))
        assertEquals("a  b", XmlStrings.decode("\"a  b\""))
        assertEquals("line\nnext", XmlStrings.decode("line\\nnext"))
        assertEquals("it's \"x\" @", XmlStrings.decode("it\\'s \\\"x\\\" \\@"))
        assertEquals("…", XmlStrings.decode("\\u2026"))
    }

    @Test
    fun englishIsTheDefault() {
        assertEquals(Locale.ENGLISH, strings.locale)
        assertEquals(7, strings.array(R.array.weekdays).size)
        assertEquals(12, strings.array(R.array.months).size)
    }

    @Test
    fun formatArgumentsFillTheirPlaces() {
        val next = strings.get(R.string.banner_next, "21:55", "Schrille Nacht")
        println(next)
        assertEquals("the quoted double spaces survive", "Next  21:55  Schrille Nacht", next)
        assertEquals("Init7's stream server did not answer.", strings.get(R.string.status_server))
        assertEquals("No channel 412", strings.get(R.string.no_channel_number, 412))
    }
}

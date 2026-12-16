package home.tv.tv7

import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The string resources of one values folder, read from the source XML the way Android reads them: unquoted runs of
 * white space collapse to one space, quotes keep it, and backslash escapes are decoded. A name the folder lacks
 * comes from the default folder, as on the TV.
 */
class XmlStrings(qualifier: String = "") : Strings {
    private val default = if (qualifier.isEmpty()) null else XmlStrings()
    private val file = File(RES, if (qualifier.isEmpty()) "values/strings.xml" else "values-$qualifier/strings.xml")

    val strings: Map<String, String>
    val arrays: Map<String, List<String>>

    init {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        strings = root.children("string").associate { it.getAttribute("name") to decode(it.textContent) }
        arrays = root.children("string-array").associate { array ->
            array.getAttribute("name") to array.children("item").map { decode(it.textContent) }
        }
    }

    override val locale: Locale = Locale.forLanguageTag(string("language_tag"))

    override fun get(id: Int, vararg args: Any): String {
        val template = string(name(id, R.string::class.java))
        return if (args.isEmpty()) template else String.format(locale, template, *args)
    }

    override fun array(id: Int): List<String> {
        val name = name(id, R.array::class.java)
        return arrays[name] ?: default?.arrays?.get(name) ?: error("no string array $name in $file")
    }

    fun string(name: String): String = strings[name] ?: default?.strings?.get(name) ?: error("no string $name in $file")

    companion object {
        /** Gradle runs unit tests in the module's folder. */
        val RES = File("src/main/res")

        private fun name(id: Int, type: Class<*>): String =
            type.fields.firstOrNull { it.getInt(null) == id }?.name ?: error("no ${type.simpleName} resource $id")

        private fun Element.children(tag: String): List<Element> {
            val nodes = getElementsByTagName(tag)
            return (0 until nodes.length).map { nodes.item(it) as Element }.filter { it.parentNode == this }
        }

        fun decode(raw: String): String {
            val text = StringBuilder()
            var quoted = false
            var index = 0
            while (index < raw.length) {
                val char = raw[index]
                when {
                    char == '\\' && index + 1 < raw.length -> {
                        when (val escaped = raw[index + 1]) {
                            'n' -> text.append('\n')
                            't' -> text.append('\t')
                            'u' -> {
                                text.append(raw.substring(index + 2, index + 6).toInt(16).toChar())
                                index += 4
                            }
                            else -> text.append(escaped)
                        }
                        index += 2
                        continue
                    }
                    char == '"' -> quoted = !quoted
                    char.isWhitespace() && !quoted -> if (text.isEmpty() || text.last() != ' ') text.append(' ')
                    else -> text.append(char)
                }
                index++
            }
            return text.toString().trim(' ')
        }
    }
}

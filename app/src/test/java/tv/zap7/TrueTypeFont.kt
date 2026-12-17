package tv.zap7

import java.io.File
import java.nio.ByteBuffer

/** A TrueType font's character map and advance widths, read straight from the file so JVM tests can check a font. */
class TrueTypeFont(file: File) {
    private val data = ByteBuffer.wrap(file.readBytes())
    private val tables: Map<String, Int> = (0 until unsigned16(4)).associate { index ->
        val record = 12 + 16 * index
        String(ByteArray(4) { data.get(record + it) }, Charsets.US_ASCII) to data.getInt(record + 8)
    }

    /** Code point to glyph index, from the Windows Unicode (3, 1) format 4 subtable. */
    val glyphs: Map<Int, Int> = readCharacterMap()

    private val advances: IntArray = run {
        val metrics = unsigned16(table("hhea") + 34)
        val start = table("hmtx")
        IntArray(metrics) { unsigned16(start + 4 * it) }
    }

    private val unitsPerEm: Int = unsigned16(table("head") + 18)

    /** Glyphs past the last metric share its advance, as the format allows. */
    fun advance(codePoint: Int): Int? = glyphs[codePoint]?.let { advances[minOf(it, advances.size - 1)] }

    /** The width [text] takes at [size] (sp, so dp at the TV's font scale of 1). */
    fun width(text: String, size: Double): Double = text.codePoints().toArray().sumOf { codePoint ->
        (advance(codePoint) ?: error("no glyph for U+%04X".format(codePoint))).toDouble()
    } / unitsPerEm * size

    private fun table(tag: String): Int = tables[tag] ?: error("no $tag table")

    private fun unsigned16(offset: Int): Int = data.getShort(offset).toInt() and 0xFFFF

    private fun readCharacterMap(): Map<Int, Int> {
        val cmap = table("cmap")
        val subtable = (0 until unsigned16(cmap + 2)).map { cmap + 4 + 8 * it }
            .firstOrNull { unsigned16(it) == 3 && unsigned16(it + 2) == 1 }
            ?.let { cmap + data.getInt(it + 4) } ?: error("no Windows Unicode character map")
        check(unsigned16(subtable) == 4) { "character map format ${unsigned16(subtable)}, expected 4" }
        val segments = unsigned16(subtable + 6) / 2
        val ends = subtable + 14
        val starts = ends + 2 * segments + 2
        val deltas = starts + 2 * segments
        val rangeOffsets = deltas + 2 * segments
        val map = mutableMapOf<Int, Int>()
        for (segment in 0 until segments) {
            val start = unsigned16(starts + 2 * segment)
            val end = unsigned16(ends + 2 * segment)
            val delta = unsigned16(deltas + 2 * segment)
            val rangeOffsetAt = rangeOffsets + 2 * segment
            val rangeOffset = unsigned16(rangeOffsetAt)
            for (codePoint in start..end) {
                if (codePoint == 0xFFFF) continue
                val glyph = if (rangeOffset == 0) {
                    (codePoint + delta) and 0xFFFF
                } else {
                    unsigned16(rangeOffsetAt + rangeOffset + 2 * (codePoint - start)).let { if (it == 0) 0 else (it + delta) and 0xFFFF }
                }
                if (glyph != 0) map[codePoint] = glyph
            }
        }
        return map
    }
}

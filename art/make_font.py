#!/usr/bin/env python3
"""Zap7 LED: the logo's 16-segment display as two fonts, for the guide's top row, the clocks and the menu logo.

Usage: make_font.py <app res dir>
Writes font/zap7_led.ttf, the lit segments, and font/zap7_led_ghost.ttf, every segment of each cell, which the app
draws dimly beneath the lit text. Each character has the same advance in both fonts, so the two layers line up.
Needs Python 3 with Pillow (for make_art.py) and fontTools.
"""
import argparse
import unicodedata
from pathlib import Path

from fontTools.fontBuilder import FontBuilder
from fontTools.misc.timeTools import timestampFromString
from fontTools.pens.ttGlyphPen import TTGlyphPen

from make_art import LIT, SEGMENTS, Display, cell_segments

UNITS_PER_EM = 1000
CAP_HEIGHT = 700
ASCENT = 850
DESCENT = 150
# Fixed, so the same source always writes the same bytes.
TIMESTAMP = timestampFromString("Thu Dec 17 00:00:00 2026")

# The display's alphabet, shared with the logo so the font and the logo light the same segments.
SEGMENT_GLYPHS = LIT
# Dots sit in narrow cells, as on a clock display; each tuple is a dot centre as a fraction of the cell height.
DOT_GLYPHS = {".": (0.94,), ":": (0.3, 0.72), "·": (0.5,)}
COMMA = ","
ELLIPSIS = "…"
# Characters drawn with another character's glyph.
ALIASES = {
    " ": " ", " ": " ", " ": " ", " ": " ", "–": "-", "−": "-",
    "‘": "'", "’": "'", "“": '"', "”": '"', "«": "<", "»": ">", "ß": "S",
}


class Cell:
    """One character cell of the font's display, in font units with y up and the baseline at 0."""

    def __init__(self):
        self.display = Display(CAP_HEIGHT)
        self.advance = round(self.display.cell_width + self.display.spacing)
        self.narrow_advance = round(self.advance / 2)
        self.dot = self.display.thickness * 1.4

    def to_font(self, points, left):
        """Leans y-down display points like the logo and flips them onto the font's baseline."""
        lean = self.display.lean
        return [(round(left + x + (CAP_HEIGHT - y) * lean), round(CAP_HEIGHT - y)) for x, y in points]

    def segments(self, lit):
        left = (self.advance - self.display.cell_width - CAP_HEIGHT * self.display.lean) / 2
        shapes = cell_segments(0, 0, self.display.cell_width, CAP_HEIGHT, self.display.thickness, self.display.gap)
        return [self.to_font(shapes[name], left) for name in SEGMENTS if name in lit]

    def dot_at(self, centre_x, centre_y):
        half = self.dot / 2
        return [(centre_x - half, centre_y - half), (centre_x + half, centre_y - half),
                (centre_x + half, centre_y + half), (centre_x - half, centre_y + half)]

    def dots(self, heights, advance):
        centre_x = (advance - CAP_HEIGHT * self.display.lean * 0.5) / 2
        return [self.to_font(self.dot_at(centre_x, CAP_HEIGHT * height), 0) for height in heights]

    def comma(self):
        centre_x = (self.narrow_advance - CAP_HEIGHT * self.display.lean * 0.5) / 2
        dot = self.dot_at(centre_x, CAP_HEIGHT * 0.94)
        half = self.dot / 2
        tail = [(centre_x - half, CAP_HEIGHT * 0.94 + half), (centre_x + half, CAP_HEIGHT * 0.94 + half),
                (centre_x - half * 1.4, CAP_HEIGHT * 0.94 + self.dot * 1.6), (centre_x - half * 2.4, CAP_HEIGHT * 0.94 + self.dot * 1.6)]
        return [self.to_font(dot, 0), self.to_font(tail, 0)]

    def ellipsis(self):
        span = self.advance - self.display.spacing
        lefts = [self.display.spacing / 2 + span * fraction for fraction in (0.15, 0.5, 0.85)]
        return [self.to_font(self.dot_at(x, CAP_HEIGHT * 0.94), 0) for x in lefts]


def clockwise(contour):
    """TrueType fills outer contours drawn clockwise, with y up."""
    area = sum(x1 * y2 - x2 * y1 for (x1, y1), (x2, y2) in zip(contour, contour[1:] + contour[:1]))
    return contour[::-1] if area > 0 else contour


def glyph_name(char):
    return "space" if char == " " else f"uni{ord(char):04X}"


def outlines(cell, ghost):
    """Glyph name to (advance, contours) for every drawn character."""
    every_segment = set(SEGMENTS)
    glyphs = {}
    for char, lit in SEGMENT_GLYPHS.items():
        glyphs[glyph_name(char)] = (cell.advance, cell.segments(every_segment if ghost else lit))
    for char, heights in DOT_GLYPHS.items():
        glyphs[glyph_name(char)] = (cell.narrow_advance, cell.dots(heights, cell.narrow_advance))
    glyphs[glyph_name(COMMA)] = (cell.narrow_advance, cell.comma())
    glyphs[glyph_name(ELLIPSIS)] = (cell.advance, cell.ellipsis())
    return glyphs


def character_map(glyphs):
    """Every character the font draws: its own glyphs, lower case as capitals, accented letters as their base."""
    mapping = {ord(char): glyph_name(char) for char in [*SEGMENT_GLYPHS, *DOT_GLYPHS, COMMA, ELLIPSIS]}
    for char in SEGMENT_GLYPHS:
        if char.isalpha():
            mapping[ord(char.lower())] = glyph_name(char)
    for code in range(0x00C0, 0x0180):
        base = unicodedata.normalize("NFD", chr(code))[0].upper()
        if base in SEGMENT_GLYPHS and base.isalpha():
            mapping[code] = glyph_name(base)
    for char, target in ALIASES.items():
        mapping[ord(char)] = glyph_name(target)
    missing = {name for name in mapping.values() if name not in glyphs}
    if missing:
        raise ValueError(f"characters map to undrawn glyphs: {sorted(missing)}")
    return mapping


def build(path, family, ghost):
    cell = Cell()
    glyphs = outlines(cell, ghost)
    order = [".notdef", *glyphs]
    pens = {".notdef": TTGlyphPen(None)}
    for name, (_, contours) in glyphs.items():
        pen = TTGlyphPen(None)
        for contour in contours:
            contour = clockwise(contour)
            pen.moveTo(contour[0])
            for point in contour[1:]:
                pen.lineTo(point)
            pen.closePath()
        pens[name] = pen
    builder = FontBuilder(UNITS_PER_EM, isTTF=True)
    builder.setupGlyphOrder(order)
    builder.setupCharacterMap(character_map(glyphs))
    builder.setupGlyf({name: pen.glyph() for name, pen in pens.items()})
    table = builder.font["glyf"]
    advances = {".notdef": cell.advance} | {name: advance for name, (advance, _) in glyphs.items()}
    builder.setupHorizontalMetrics({name: (advances[name], getattr(table[name], "xMin", 0)) for name in order})
    builder.setupHorizontalHeader(ascent=ASCENT, descent=-DESCENT)
    postscript = family.replace(" ", "") + "-Regular"
    builder.setupNameTable({
        "copyright": "Copyright (c) 2026 TICKERTAPE TECH LIMITED",
        "familyName": family, "styleName": "Regular", "uniqueFontIdentifier": postscript,
        "fullName": family, "psName": postscript, "version": "Version 1.000",
        "licenseDescription": "MIT License",
    })
    builder.setupOS2(sTypoAscender=ASCENT, sTypoDescender=-DESCENT, sTypoLineGap=0, usWinAscent=ASCENT,
                     usWinDescent=DESCENT, sCapHeight=CAP_HEIGHT, sxHeight=CAP_HEIGHT, achVendID="NONE", fsType=0)
    builder.setupPost()
    head = builder.font["head"]
    head.created = head.modified = TIMESTAMP
    builder.font.recalcTimestamp = False
    path.parent.mkdir(parents=True, exist_ok=True)
    builder.save(path)
    print(f"wrote {path}")


def main():
    parser = argparse.ArgumentParser(description="Draw the Zap7 LED fonts.")
    parser.add_argument("res", type=Path, help="the app's res directory")
    arguments = parser.parse_args()
    build(arguments.res / "font/zap7_led.ttf", "Zap7 LED", ghost=False)
    build(arguments.res / "font/zap7_led_ghost.ttf", "Zap7 LED Ghost", ghost=True)


if __name__ == "__main__":
    main()

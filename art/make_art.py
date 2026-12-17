#!/usr/bin/env python3
"""Zap7 launcher art: ZAP7 on a red 16-segment LED display, drawn as polygons on a black panel.

Usage: make_art.py <app res dir>
Writes drawable-nodpi/banner.png (320x180) and mipmap-xhdpi/ic_launcher.png (96x96).
Needs only Python 3 and Pillow: no fonts, no SVG renderer.
"""
import argparse
import math
from pathlib import Path

from PIL import Image, ImageDraw

PANEL = "#0A0A0A"
LED = "#FF4136"
GHOST = "#250E0C"
BANNER_SIZE = (320, 180)
LAUNCHER_ICON = 96
# Below this icon size the unlit ghost segments turn into noise, so they are left out.
GHOST_MINIMUM = 128
# Polygons are drawn this many times larger, then box-filtered down: Pillow's polygons have no antialiasing.
OVERSAMPLE = 8

# a1 a2 top, b c right, d1 d2 bottom, e f left, g1 g2 middle,
# h i j upper diagonal / vertical / diagonal, k l m lower diagonal / vertical / diagonal.
SEGMENTS = ("a1", "a2", "b", "c", "d1", "d2", "e", "f", "g1", "g2", "h", "i", "j", "k", "l", "m")
# The 7 is the Z without its bottom segments: both light the same top bar and diagonal.
LIT = {
    "Z": {"a1", "a2", "j", "k", "d1", "d2"},
    "7": {"a1", "a2", "j", "k"},
    "A": {"a1", "a2", "b", "c", "e", "f", "g1", "g2"},
    "P": {"a1", "a2", "b", "e", "f", "g1", "g2"},
}


def cell_segments(x, y, width, height, thickness, gap):
    """Upright polygons for one cell; the outer edges of the ink fill exactly (x, y, width, height)."""
    half = thickness / 2
    left, right = x + half, x + width - half
    top, bottom = y + half, y + height - half
    centre, middle = x + width / 2, y + height / 2

    def horizontal(start, end, level):
        start, end = start + gap, end - gap
        return [(start, level), (start + half, level - half), (end - half, level - half), (end, level),
                (end - half, level + half), (start + half, level + half)]

    def vertical(column, start, end):
        start, end = start + gap, end - gap
        return [(column, start), (column + half, start + half), (column + half, end - half), (column, end),
                (column - half, end - half), (column - half, start + half)]

    def diagonal(box_left, box_top, box_right, box_bottom, rising):
        box_left, box_right = box_left + half + gap, box_right - half - gap
        box_top, box_bottom = box_top + half + gap, box_bottom - half - gap
        box_width, box_height = box_right - box_left, box_bottom - box_top
        length = math.hypot(box_width, box_height)
        # Offsets along the box edges that give the strip a perpendicular width of `thickness`.
        step_down = thickness * length / (2 * box_width) if box_width > 0 else math.inf
        step_across = thickness * length / (2 * box_height) if box_height > 0 else math.inf
        if step_across >= box_width or step_down >= box_height:
            raise ValueError(f"a {width:.1f}x{height:.1f} cell is too narrow for diagonals {thickness:.1f} thick")
        if rising:
            return [(box_right - step_across, box_top), (box_right, box_top), (box_right, box_top + step_down),
                    (box_left + step_across, box_bottom), (box_left, box_bottom), (box_left, box_bottom - step_down)]
        return [(box_left, box_top), (box_left + step_across, box_top), (box_right, box_bottom - step_down),
                (box_right, box_bottom), (box_right - step_across, box_bottom), (box_left, box_top + step_down)]

    return {
        "a1": horizontal(left, centre, top), "a2": horizontal(centre, right, top),
        "d1": horizontal(left, centre, bottom), "d2": horizontal(centre, right, bottom),
        "g1": horizontal(left, centre, middle), "g2": horizontal(centre, right, middle),
        "f": vertical(left, top, middle), "e": vertical(left, middle, bottom),
        "b": vertical(right, top, middle), "c": vertical(right, middle, bottom),
        "i": vertical(centre, top, middle), "l": vertical(centre, middle, bottom),
        "h": diagonal(left, top, centre, middle, rising=False),
        "j": diagonal(centre, top, right, middle, rising=True),
        "k": diagonal(left, middle, centre, bottom, rising=True),
        "m": diagonal(centre, middle, right, bottom, rising=False),
    }


class Display:
    """A row of 16-segment cells, leaning right by `slant` degrees like a real LED module.

    Every size is a fraction of the cell height, so one Display scales to any lockup.
    """

    def __init__(self, height, width_ratio=0.64, thickness_ratio=0.09, gap_ratio=0.016, spacing_ratio=0.18,
                 slant=8.0):
        self.height = height
        self.cell_width = height * width_ratio
        self.thickness = height * thickness_ratio
        self.gap = height * gap_ratio
        self.spacing = height * spacing_ratio
        self.lean = math.tan(math.radians(slant))

    def width(self, text):
        count = len(text)
        return count * self.cell_width + (count - 1) * self.spacing + self.height * self.lean

    def shapes(self, text, x, y, lit=LED, ghost=GHOST):
        """(polygon, colour) pairs; pass ghost=None to leave unlit segments out."""
        bottom = y + self.height
        shapes = []
        for index, char in enumerate(text):
            left = x + index * (self.cell_width + self.spacing)
            segments = cell_segments(left, y, self.cell_width, self.height, self.thickness, self.gap)
            for name in SEGMENTS:
                colour = lit if name in LIT[char] else ghost
                if colour:
                    leaned = [(px + (bottom - py) * self.lean, py) for px, py in segments[name]]
                    shapes.append((leaned, colour))
        return shapes


def banner_shapes():
    """ZAP7 filling the 320x180 banner."""
    width, height = BANNER_SIZE
    main = Display(92)
    return main.shapes("ZAP7", (width - main.width("ZAP7")) / 2, (height - main.height) / 2)


def icon_shapes(size):
    """ZA over P7 in a square; wide cells keep the Z and 7 diagonals readable down to 32 px."""
    ghost = GHOST if size >= GHOST_MINIMUM else None
    rows = Display(size * 0.35, width_ratio=0.86, thickness_ratio=0.11, spacing_ratio=0.2)
    row_gap = rows.height * 0.22
    x = (size - rows.width("ZA")) / 2
    top = (size - (2 * rows.height + row_gap)) / 2
    return rows.shapes("ZA", x, top, ghost=ghost) + rows.shapes("P7", x, top + rows.height + row_gap, ghost=ghost)


def render(size, shapes):
    width, height = size
    image = Image.new("RGB", (width * OVERSAMPLE, height * OVERSAMPLE), PANEL)
    draw = ImageDraw.Draw(image)
    for points, colour in shapes:
        draw.polygon([(px * OVERSAMPLE, py * OVERSAMPLE) for px, py in points], fill=colour)
    return image.resize(size, Image.Resampling.BOX)


def main():
    parser = argparse.ArgumentParser(description="Draw the Zap7 launcher banner and icon.")
    parser.add_argument("res", type=Path, help="the app's res directory")
    arguments = parser.parse_args()
    outputs = {
        "drawable-nodpi/banner.png": render(BANNER_SIZE, banner_shapes()),
        "mipmap-xhdpi/ic_launcher.png": render((LAUNCHER_ICON, LAUNCHER_ICON),
                                               icon_shapes(LAUNCHER_ICON)),
    }
    for relative, image in outputs.items():
        path = arguments.res / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        image.save(path, optimize=True)
        print(f"wrote {path}")


if __name__ == "__main__":
    main()

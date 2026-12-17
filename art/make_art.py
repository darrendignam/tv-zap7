#!/usr/bin/env python3
"""Zap7 launcher art, drawn as polygons on a black panel: ZAP7 on a red 16-segment LED display for the
banner, and the red line-art rabbit-ear TV with ZAP7 on its screen for the icon.

Usage: make_art.py <app res dir> [--tag TEXT]
Writes drawable-nodpi/banner.png (320x180) and mipmap-xhdpi/ic_launcher.png (96x96).
--tag draws a short text in small segments beneath ZAP7 on both.
Needs only Python 3 and Pillow: no fonts, no SVG renderer.
"""
import argparse
import math
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageDraw

PANEL = "#0A0A0A"
LED = "#FF4136"
GHOST = "#250E0C"
BANNER_SIZE = (320, 180)
LAUNCHER_ICON = 96
# Below this icon size the unlit ghost segments turn into noise, so the TV is simplified (see Detail).
GHOST_MINIMUM = 128
ICON_MARGIN = 0.05
# Polygons are drawn this many times larger, then box-filtered down: Pillow's polygons have no antialiasing.
OVERSAMPLE = 8

# a1 a2 top, b c right, d1 d2 bottom, e f left, g1 g2 middle,
# h i j upper diagonal / vertical / diagonal, k l m lower diagonal / vertical / diagonal.
SEGMENTS = ("a1", "a2", "b", "c", "d1", "d2", "e", "f", "g1", "g2", "h", "i", "j", "k", "l", "m")
# Lit segments per character: capitals, digits and some punctuation.
# The 7 is the Z without its bottom segments: both light the same top bar and diagonal.
LIT = {
    "Z": {"a1", "a2", "j", "k", "d1", "d2"},
    "7": {"a1", "a2", "j", "k"},
    "A": {"a1", "a2", "b", "c", "e", "f", "g1", "g2"},
    "P": {"a1", "a2", "b", "e", "f", "g1", "g2"},
    "R": {"a1", "a2", "b", "e", "f", "g1", "g2", "m"},
    "O": {"a1", "a2", "b", "c", "d1", "d2", "e", "f"},
    "0": {"a1", "a2", "b", "c", "d1", "d2", "e", "f", "j", "k"},
    "1": {"b", "c", "j"},
    "2": {"a1", "a2", "b", "d1", "d2", "e", "g1", "g2"},
    "3": {"a1", "a2", "b", "c", "d1", "d2", "g2"},
    "4": {"b", "c", "f", "g1", "g2"},
    "5": {"a1", "a2", "c", "d1", "d2", "f", "g1", "g2"},
    "6": {"a1", "a2", "c", "d1", "d2", "e", "f", "g1", "g2"},
    "8": {"a1", "a2", "b", "c", "d1", "d2", "e", "f", "g1", "g2"},
    "9": {"a1", "a2", "b", "c", "d1", "d2", "f", "g1", "g2"},
    "B": {"a1", "a2", "b", "c", "d1", "d2", "g2", "i", "l"},
    "C": {"a1", "a2", "d1", "d2", "e", "f"},
    "D": {"a1", "a2", "b", "c", "d1", "d2", "i", "l"},
    "E": {"a1", "a2", "d1", "d2", "e", "f", "g1"},
    "F": {"a1", "a2", "e", "f", "g1"},
    "G": {"a1", "a2", "c", "d1", "d2", "e", "f", "g2"},
    "H": {"b", "c", "e", "f", "g1", "g2"},
    "I": {"a1", "a2", "d1", "d2", "i", "l"},
    "J": {"b", "c", "d1", "d2", "e"},
    "K": {"e", "f", "g1", "j", "m"},
    "L": {"d1", "d2", "e", "f"},
    "M": {"b", "c", "e", "f", "h", "j"},
    "N": {"b", "c", "e", "f", "h", "m"},
    "Q": {"a1", "a2", "b", "c", "d1", "d2", "e", "f", "m"},
    "S": {"a1", "a2", "c", "d1", "d2", "f", "g1", "g2"},
    "T": {"a1", "a2", "i", "l"},
    "U": {"b", "c", "d1", "d2", "e", "f"},
    "V": {"e", "f", "j", "k"},
    "W": {"b", "c", "e", "f", "k", "m"},
    "X": {"h", "j", "k", "m"},
    "Y": {"h", "j", "l"},
    " ": set(),
    "-": {"g1", "g2"},
    "_": {"d1", "d2"},
    "+": {"g1", "g2", "i", "l"},
    "=": {"d1", "d2", "g1", "g2"},
    "*": {"g1", "g2", "h", "i", "j", "k", "l", "m"},
    "/": {"j", "k"},
    "\\": {"h", "m"},
    "'": {"i"},
    '"': {"b", "f"},
    "<": {"j", "m"},
    ">": {"h", "k"},
    "(": {"j", "m"},
    ")": {"h", "k"},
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

    @classmethod
    def fitted(cls, text, width, **ratios):
        """The Display on which `text` is exactly `width` wide."""
        return cls(width / cls(1, **ratios).width(text), **ratios)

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


def tag_display(main, share=1 / 3):
    """The small display for a tag beneath the main one, right-aligned to the 7, at `share` of its cell height.

    Returns that Display and its gap below the main display.
    """
    return Display(main.height * share, thickness_ratio=0.14, spacing_ratio=0.24), main.height / 6


def banner_shapes(tag):
    """ZAP7 filling the 320x180 banner; with a tag, ZAP7 moves up and the tag sits small beneath it."""
    width, height = BANNER_SIZE
    main = Display(84 if tag else 92)
    x = (width - main.width("ZAP7")) / 2
    if not tag:
        return main.shapes("ZAP7", x, (height - main.height) / 2)
    small, gap = tag_display(main)
    top = (height - (main.height + gap + small.height)) / 2
    small_x = x + main.width("ZAP7") - small.width(tag)
    return main.shapes("ZAP7", x, top) + small.shapes(tag, small_x, top + main.height + gap)


# The TV lives in a 512-unit box; these are the outer edges of its ink.
TV_LEFT, TV_TOP, TV_RIGHT, TV_BOTTOM = 48, 17, 464, 478
EAR = ((246, 180), (190, 112), (220, 100), (156, 32))
LEG = ((104, 440), (142, 440), (128, 478), (94, 478))
BODY = (48, 190, 464, 446)
BODY_RADIUS = 44
SCREEN = (74, 214, 438, 364)
SCREEN_RADIUS = 30


@dataclass(frozen=True)
class Detail:
    """How much of the TV to draw. Widths are in TV units; the whole TV is 461 units tall."""

    body_stroke: float
    ear_width: float
    ball_radius: float
    # 0 drops the screen frame, knobs and control strip: ZAP7 then fills the inside of the body.
    screen_stroke: float
    vents: int
    ghosts: bool
    # Share of their full length the antennas keep; shorter ears leave more of the icon for the screen.
    ear_reach: float
    segment_width: float
    segment_thickness: float


FULL = Detail(body_stroke=12, ear_width=14, ball_radius=15, screen_stroke=6, vents=8, ghosts=True, ear_reach=1,
              segment_width=0.64, segment_thickness=0.09)
MEDIUM = Detail(body_stroke=22, ear_width=22, ball_radius=21, screen_stroke=0, vents=4, ghosts=False,
                ear_reach=0.9, segment_width=0.7, segment_thickness=0.12)
SMALL = Detail(body_stroke=34, ear_width=28, ball_radius=24, screen_stroke=0, vents=0, ghosts=False,
               ear_reach=0.78, segment_width=0.8, segment_thickness=0.16)


def detail_for(size):
    if size >= GHOST_MINIMUM:
        return FULL
    return MEDIUM if size >= 64 else SMALL


def mirrored(points):
    return [(TV_LEFT + TV_RIGHT - x, y) for x, y in points]


def arc(centre_x, centre_y, radius, start, end, steps):
    angles = [math.radians(start + (end - start) * step / steps) for step in range(steps + 1)]
    return [(centre_x + radius * math.cos(angle), centre_y + radius * math.sin(angle)) for angle in angles]


def disc(centre_x, centre_y, radius):
    return arc(centre_x, centre_y, radius, 0, 360, 48)[:-1]


def rounded_rectangle(left, top, right, bottom, radius):
    radius = max(0.0, min(radius, (right - left) / 2, (bottom - top) / 2))
    return (arc(right - radius, top + radius, radius, -90, 0, 12)
            + arc(right - radius, bottom - radius, radius, 0, 90, 12)
            + arc(left + radius, bottom - radius, radius, 90, 180, 12)
            + arc(left + radius, top + radius, radius, 180, 270, 12))


def frame(left, top, right, bottom, radius, stroke):
    """A red outline centred on the rectangle's edge, filled with the panel colour."""
    half = stroke / 2
    return [(rounded_rectangle(left - half, top - half, right + half, bottom + half, radius + half), LED),
            (rounded_rectangle(left + half, top + half, right - half, bottom - half, radius - half), PANEL)]


def thick_line(points, width):
    """Outline of a polyline `width` wide, with mitred joins and flat ends."""
    normals = []
    for (x1, y1), (x2, y2) in zip(points, points[1:]):
        length = math.hypot(x2 - x1, y2 - y1)
        normals.append(((y1 - y2) / length, (x2 - x1) / length))
    # A mitre offset touches both neighbouring edges: (n1 + n2) / (1 + n1 . n2), in half widths.
    joins = [((a[0] + b[0]) / (1 + a[0] * b[0] + a[1] * b[1]), (a[1] + b[1]) / (1 + a[0] * b[0] + a[1] * b[1]))
             for a, b in zip(normals, normals[1:])]
    offsets = [normals[0]] + joins + [normals[-1]]
    half = width / 2
    left = [(x + dx * half, y + dy * half) for (x, y), (dx, dy) in zip(points, offsets)]
    right = [(x - dx * half, y - dy * half) for (x, y), (dx, dy) in zip(points, offsets)]
    return left + right[::-1]


def framed_screen(detail, tag):
    """The full TV front: framed screen, two knobs, and vents or a small tag panel in the control strip."""
    left, top, right, bottom = SCREEN
    shapes = frame(left, top, right, bottom, SCREEN_RADIUS, detail.screen_stroke)
    display = Display(98, thickness_ratio=detail.segment_thickness)
    shapes += display.shapes("ZAP7", left + (right - left - display.width("ZAP7")) / 2,
                             top + (bottom - top - display.height) / 2, ghost=GHOST if detail.ghosts else None)
    for knob_x in (104, 158):
        shapes += frame(knob_x - 19, 383, knob_x + 19, 421, 19, detail.screen_stroke)
        shapes.append((rounded_rectangle(knob_x - 2.5, 387, knob_x + 2.5, 400, 2.5), LED))
    if tag:
        small = Display(28, thickness_ratio=0.14, spacing_ratio=0.24)
        panel_left = right - (small.width(tag) + 28)
        shapes += frame(panel_left, 380, right, 424, 10, detail.screen_stroke)
        shapes += small.shapes(tag, panel_left + 14, 388)
    else:
        shapes += [(rounded_rectangle(300 + index * 17.4, 386, 308 + index * 17.4, 418, 4), LED)
                   for index in range(detail.vents)]
    return shapes


def open_screen(detail, tag):
    """The simplified front: ZAP7 fills the inside of the body, over a few vents or with the tag beneath."""
    margin = detail.body_stroke + 18
    left, top, right, bottom = BODY[0] + margin, BODY[1] + margin, BODY[2] - margin, BODY[3] - margin
    shapes = []
    if detail.vents and not tag:
        vent_top = bottom - 34
        shapes += [(rounded_rectangle(right - 14 - index * 30, vent_top, right - index * 30, bottom, 7), LED)
                   for index in range(detail.vents)]
        bottom = vent_top - 18
    ratios = {"width_ratio": detail.segment_width, "thickness_ratio": detail.segment_thickness,
              "spacing_ratio": 0.14}
    # The tag is half the cell height here, not a third: the screen is small at icon sizes.
    tag_share = 1 / 2
    unit_small, unit_gap = tag_display(Display(1), share=tag_share)
    block_ratio = 1 + (unit_gap + unit_small.height if tag else 0)
    main = Display.fitted("ZAP7", right - left, **ratios)
    if main.height * block_ratio > bottom - top:
        main = Display((bottom - top) / block_ratio, **ratios)
    x = left + (right - left - main.width("ZAP7")) / 2
    y = top + (bottom - top - main.height * block_ratio) / 2
    ghost = GHOST if detail.ghosts else None
    shapes += main.shapes("ZAP7", x, y, ghost=ghost)
    if tag:
        small, gap = tag_display(main, share=tag_share)
        shapes += small.shapes(tag, x + main.width("ZAP7") - small.width(tag), y + main.height + gap, ghost=ghost)
    return shapes


def television_shapes(detail, tag):
    """The rabbit-ear CRT as red line art on black, ZAP7 on its screen, in TV units and drawing order."""
    shapes = []
    base_x, base_y = EAR[0]
    reached = [(base_x + (x - base_x) * detail.ear_reach, base_y + (y - base_y) * detail.ear_reach) for x, y in EAR]
    for ear in (reached, mirrored(reached)):
        shapes += [(thick_line(ear, detail.ear_width), LED), (disc(*ear[0], detail.ear_width / 2), LED),
                   (disc(*ear[-1], detail.ball_radius), LED)]
    shapes.append((arc(256, 192, 38, 180, 360, 24), LED))
    shapes += [(list(LEG), LED), (mirrored(LEG), LED)]
    shapes += frame(BODY[0] + detail.body_stroke / 2, BODY[1] + detail.body_stroke / 2,
                    BODY[2] - detail.body_stroke / 2, BODY[3] - detail.body_stroke / 2,
                    BODY_RADIUS - detail.body_stroke / 2, detail.body_stroke)
    return shapes + (framed_screen(detail, tag) if detail.screen_stroke else open_screen(detail, tag))


def icon_shapes(size, tag):
    """The line-art TV centred in a square; bolder and plainer as `size` shrinks."""
    shapes = television_shapes(detail_for(size), tag)
    xs = [x for points, _ in shapes for x, _ in points]
    ys = [y for points, _ in shapes for _, y in points]
    scale = size * (1 - 2 * ICON_MARGIN) / max(max(xs) - min(xs), max(ys) - min(ys))
    offset_x = size / 2 - (min(xs) + max(xs)) / 2 * scale
    offset_y = size / 2 - (min(ys) + max(ys)) / 2 * scale
    return [([(offset_x + x * scale, offset_y + y * scale) for x, y in points], colour) for points, colour in shapes]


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
    parser.add_argument("--tag", metavar="TEXT", help="short text drawn small beneath ZAP7, in capitals")
    arguments = parser.parse_args()
    missing = set(arguments.tag or "") - LIT.keys()
    if missing:
        parser.error(f"--tag has characters with no segment glyph: {''.join(sorted(missing))}")
    outputs = {
        "drawable-nodpi/banner.png": render(BANNER_SIZE, banner_shapes(arguments.tag)),
        "mipmap-xhdpi/ic_launcher.png": render((LAUNCHER_ICON, LAUNCHER_ICON),
                                               icon_shapes(LAUNCHER_ICON, arguments.tag)),
    }
    for relative, image in outputs.items():
        path = arguments.res / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        image.save(path, optimize=True)
        print(f"wrote {path}")


if __name__ == "__main__":
    main()

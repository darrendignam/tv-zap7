#!/usr/bin/env python3
"""Zap7's launcher banner and icon: "Zap7" on black, where the 7 is the Z without its bottom bar.

Usage: make_art.py <app res dir>
Writes drawable-nodpi/banner.png (320x180) and mipmap-xhdpi/ic_launcher.png (96x96).
"""
import math
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

FONT = "/usr/share/fonts/truetype/lato/Lato-Bold.ttf"
WHITE = (240, 240, 240)
ZAP = (255, 212, 0)
BLACK = (0, 0, 0)
# Drawn this many times larger, then scaled down: Pillow's polygons have no antialiasing.
OVERSAMPLE = 4


class Glyphs:
    """The Z and 7 share their top bar and diagonal, sized to the font's capitals."""

    def __init__(self, font):
        self.font = font
        self.height = self.ink("H")[3] - self.ink("H")[1]
        self.stroke = self.ink("I")[2] - self.ink("I")[0]
        self.width = round(self.height * 0.78)
        self.gap = round(self.stroke * 0.55)

    def diagonal(self, x, y):
        # Horizontal width that gives the slanted stroke the same thickness as the bars.
        across = self.stroke * math.hypot(self.width, self.height) / self.height
        return [(x + self.width - across, y), (x + self.width, y),
                (x + across, y + self.height), (x, y + self.height)]

    def draw_seven(self, draw, x, y):
        draw.rectangle((x, y, x + self.width, y + self.stroke), fill=ZAP)
        draw.polygon(self.diagonal(x, y), fill=ZAP)

    def draw_z(self, draw, x, y):
        self.draw_seven(draw, x, y)
        draw.rectangle((x, y + self.height - self.stroke, x + self.width, y + self.height), fill=ZAP)

    def ink(self, text):
        """The text's inked box, where the font's own box also counts the side bearings."""
        left, top, _, _ = self.font.getbbox(text)
        ink_left, ink_top, ink_right, ink_bottom = self.font.getmask(text).getbbox()
        return left + ink_left, top + ink_top, left + ink_right, top + ink_bottom


def render(size, font_px, middle):
    """Z, then `middle` in the font (may be empty), then 7, centred on black."""
    big = (size[0] * OVERSAMPLE, size[1] * OVERSAMPLE)
    image = Image.new("RGB", big, BLACK)
    draw = ImageDraw.Draw(image)
    glyphs = Glyphs(ImageFont.truetype(FONT, font_px * OVERSAMPLE))
    middle_width = glyphs.ink(middle)[2] - glyphs.ink(middle)[0] if middle else 0
    total = 2 * glyphs.width + glyphs.gap + (middle_width + glyphs.gap if middle else 0)
    x = (big[0] - total) / 2
    y = (big[1] - glyphs.height) / 2
    glyphs.draw_z(draw, x, y)
    x += glyphs.width + glyphs.gap
    if middle:
        left = glyphs.ink(middle)[0]
        # Puts the baseline, where the capital H ends, on the bottom of the Z.
        text_top = y + glyphs.height - glyphs.font.getbbox("H")[3]
        draw.text((x - left, text_top), middle, font=glyphs.font, fill=WHITE)
        x += middle_width + glyphs.gap
    glyphs.draw_seven(draw, x, y)
    return image.resize(size, Image.LANCZOS)


def main(argv):
    if len(argv) != 2:
        print(__doc__.strip(), file=sys.stderr)
        return 2
    res = Path(argv[1])
    (res / "drawable-nodpi").mkdir(parents=True, exist_ok=True)
    (res / "mipmap-xhdpi").mkdir(parents=True, exist_ok=True)
    render((320, 180), 84, "ap").save(res / "drawable-nodpi/banner.png", optimize=True)
    render((96, 96), 60, "").save(res / "mipmap-xhdpi/ic_launcher.png", optimize=True)
    print(f"wrote banner.png and ic_launcher.png under {res}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))

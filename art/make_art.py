#!/usr/bin/env python3
"""The TV7 app's launcher banner and icon: white "TV7" on black.

Usage: make_art.py <app res dir>
Writes drawable-nodpi/banner.png (320x180) and mipmap-xhdpi/ic_launcher.png (96x96).
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

FONT = "/usr/share/fonts/truetype/lato/Lato-Bold.ttf"
WHITE = (240, 240, 240)
BLACK = (0, 0, 0)


def centred_text(size, text, font_px):
    image = Image.new("RGB", size, BLACK)
    draw = ImageDraw.Draw(image)
    font = ImageFont.truetype(FONT, font_px)
    left, top, right, bottom = draw.textbbox((0, 0), text, font=font)
    position = ((size[0] - (right - left)) / 2 - left, (size[1] - (bottom - top)) / 2 - top)
    draw.text(position, text, font=font, fill=WHITE)
    return image


def main(argv):
    if len(argv) != 2:
        print(__doc__.strip(), file=sys.stderr)
        return 2
    res = Path(argv[1])
    (res / "drawable-nodpi").mkdir(parents=True, exist_ok=True)
    (res / "mipmap-xhdpi").mkdir(parents=True, exist_ok=True)
    centred_text((320, 180), "TV7", 88).save(res / "drawable-nodpi/banner.png", optimize=True)
    centred_text((96, 96), "TV7", 34).save(res / "mipmap-xhdpi/ic_launcher.png", optimize=True)
    print(f"wrote banner.png and ic_launcher.png under {res}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))

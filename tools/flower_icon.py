"""Draws the icon of the program itself (app/icons/echo.ico) from the logo, docs/images/logo.svg.

Each size is drawn on its own, at 8 times its side, then reduced: the same picture as FlowerArt.frame, which
makes the icons of the window and of the shortcuts.
Usage: python3 tools/flower_icon.py
"""
import re
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
SMOOTH = 8
SIZES = (16, 20, 24, 32, 40, 48, 64, 128, 256)
SHAPES = [
    (colour, [(float(x), float(y)) for x, y in re.findall(r"([\d.]+) ([\d.]+)", path)])
    for colour, path in re.findall(r'<path fill="(#\w+)" d="M([^"]+)z"', (ROOT / "docs/images/logo.svg").read_text())
]


def draw(size: int) -> Image.Image:
    side = size * SMOOTH
    img = Image.new("RGBA", (side, side), (*bytes.fromhex(SHAPES[0][0][1:]), 0))
    for colour, points in SHAPES:
        ImageDraw.Draw(img).polygon([(x * side / 100, y * side / 100) for x, y in points], fill=colour)
    return img.resize((size, size), Image.BOX)


images = [draw(s) for s in SIZES]
images[-1].save(ROOT / "app/icons/echo.ico", sizes=[i.size for i in images], append_images=images[:-1])

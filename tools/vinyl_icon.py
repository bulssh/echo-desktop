"""Draws the vinyl logo (app/icons/echo.ico, app/src/main/resources/echo.png).

Same geometry as dev.echodesktop.app.ui.components.VinylArt (taskbar animation):
drawn once at 1024 px, then reduced with a Lanczos filter for each icon size.
Usage: python3 tools/vinyl_icon.py
"""
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
BIG = 1024


def circle(d, r, **kw):
    c = BIG / 2
    d.ellipse((c - r * c, c - r * c, c + r * c, c + r * c), **kw)


def draw() -> Image.Image:
    img = Image.new("RGBA", (BIG, BIG), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    u = BIG / 2
    circle(d, 0.96, fill=(14, 15, 17, 255), outline=(74, 78, 87, 255), width=int(0.03 * u))
    r = 0.42
    while r < 0.91:
        circle(d, r, outline=(36, 38, 43, 255), width=max(1, int(0.012 * u)))
        r += 0.06
    sheen = Image.new("RGBA", (BIG, BIG), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sheen)
    c = BIG / 2
    sd.pieslice((c - 0.93 * c, c - 0.93 * c, c + 0.93 * c, c + 0.93 * c), 300, 335, fill=(200, 210, 225, 40))
    hole = Image.new("L", (BIG, BIG), 0)
    ImageDraw.Draw(hole).ellipse((c - 0.36 * c, c - 0.36 * c, c + 0.36 * c, c + 0.36 * c), fill=255)
    sheen.putalpha(Image.composite(Image.new("L", (BIG, BIG), 0), sheen.getchannel("A"), hole))
    img = Image.alpha_composite(img, sheen)
    d = ImageDraw.Draw(img)
    circle(d, 0.34, fill=(20, 21, 24, 255), outline=(66, 70, 78, 255), width=int(0.02 * u))
    a = 0.25 * c
    d.arc((c - a, c - a, c + a, c + a), 200, 290, fill=(167, 203, 255, 255), width=int(0.05 * u))
    circle(d, 0.07, fill=(241, 242, 244, 255))
    return img


def main() -> None:
    art = draw()
    art.resize((256, 256), Image.LANCZOS).save(ROOT / "app/src/main/resources/echo.png")
    sizes = [(s, s) for s in (16, 24, 32, 48, 64, 128, 256)]
    art.resize((256, 256), Image.LANCZOS).save(ROOT / "app/icons/echo.ico", sizes=sizes)


if __name__ == "__main__":
    main()

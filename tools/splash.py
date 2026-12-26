"""Draws the start-up picture (app/resources/windows/splash*.png) that the launcher shows before Java
has loaded anything: only the point of the logo, on a transparent square. StartupSplash.kt then draws
the rest over it, so the sizes here are those of StartupSplash.PICTURE and StartupSplash.POINT.
Usage: python3 tools/splash.py
"""
from pathlib import Path

from PIL import Image, ImageDraw

PICTURE = 288
POINT = 144 / 2 * 0.2 * 0.75
BLUE = (72, 165, 255)  # FlowerColours.Echo
SMOOTH = 8

out_dir = Path(__file__).resolve().parent.parent / "app/resources/windows"
# Java picks splash@125pct... by the zoom of the main screen, and splash.png at 100 % or when none fits.
for percent in (100, 125, 150, 175, 200, 225, 250, 300):
    size = PICTURE * percent // 100
    centre, radius = size * SMOOTH / 2, POINT * percent / 100 * SMOOTH
    mask = Image.new("L", (size * SMOOTH, size * SMOOTH))
    ImageDraw.Draw(mask).ellipse([centre - radius, centre - radius, centre + radius - 1, centre + radius - 1], fill=255)
    img = Image.new("RGBA", (size, size), (*BLUE, 0))
    img.putalpha(mask.resize((size, size), Image.BOX))
    img.save(out_dir / f"splash{'' if percent == 100 else f'@{percent}pct'}.png")
print(out_dir)

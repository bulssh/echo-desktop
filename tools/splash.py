"""Draws the start-up splash (app/resources/windows/splash.png), shown by the JVM launcher
before the window: dark card with the vinyl logo and the app name, at 2x for HiDPI.
Usage: python3 tools/splash.py
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, str(Path(__file__).resolve().parent))
from vinyl_icon import draw  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
W, H = 760, 440  # shown at 380x220 on a 200 % screen, 760x440 at 100 %

img = Image.new("RGBA", (W, H), (21, 24, 28, 255))
d = ImageDraw.Draw(img)
d.rectangle((0, 0, W - 1, H - 1), outline=(52, 56, 64, 255), width=2)
logo = draw().resize((190, 190), Image.LANCZOS)
img.alpha_composite(logo, ((W - 190) // 2, 70))
font_dir = Path("/usr/share/fonts/opentype/inter")
title = ImageFont.truetype(str(font_dir / "Inter-Bold.otf"), 64)
small = ImageFont.truetype(str(font_dir / "Inter-Regular.otf"), 26)
for text, font, y, fill in (("Echo", title, 286, (242, 244, 247)), ("Desktop", small, 364, (150, 156, 168))):
    w = d.textlength(text, font=font)
    d.text(((W - w) / 2, y), text, font=font, fill=fill)
# Java picks splash@125pct / @150pct / @200pct on scaled screens, splash.png at 100 %.
out_dir = ROOT / "app/resources/windows"
for suffix, scale in (("", 1.0), ("@125pct", 1.25), ("@150pct", 1.5), ("@200pct", 2.0)):
    size = (int(380 * scale), int(220 * scale))
    img.convert("RGB").resize(size, Image.LANCZOS).save(out_dir / f"splash{suffix}.png")
print(out_dir)

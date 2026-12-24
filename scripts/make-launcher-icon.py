"""Builds the Android launcher icon from the iPhone app's icon.
Usage: python scripts/make-launcher-icon.py <AppIcon.png>"""
import sys
from pathlib import Path

from PIL import Image, ImageFilter

RES = Path(__file__).resolve().parent.parent / "app/src/main/res"
art = Image.open(sys.argv[1]).convert("RGB")
# Launchers crop adaptive icons to the middle two thirds, so the art sits there on an extended background.
for density, size in {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}.items():
    inner = round(size * 2 / 3)
    pad = (size - inner) // 2
    small = art.resize((inner, inner), Image.LANCZOS)
    canvas = Image.new("RGB", (size, size))
    canvas.paste(small.resize((size, pad), Image.BOX, (0, 0, inner, 1)), (0, 0))
    canvas.paste(small.resize((size, pad), Image.BOX, (0, inner - 1, inner, inner)), (0, size - pad))
    canvas.paste(small.resize((pad, inner), Image.BOX, (0, 0, 1, inner)), (0, pad))
    canvas.paste(small.resize((pad, inner), Image.BOX, (inner - 1, 0, inner, inner)), (size - pad, pad))
    canvas = canvas.filter(ImageFilter.GaussianBlur(size / 60))
    canvas.paste(small, (pad, pad))
    out = RES / f"mipmap-{density}"
    out.mkdir(parents=True, exist_ok=True)
    canvas.save(out / "ic_launcher_art.png")

"""
Normalises the captured screenshots for the report.

The browser pane renders a scrollbar on the right edge, which ends up inside every capture and
looks like a defect once the image is placed in Word. This script keeps the untouched captures in
docs/screenshots/raw/ and writes trimmed copies to docs/screenshots/, so it is safe to re-run.

Usage:
    E:\\tools\\docx-venv\\Scripts\\python.exe docs\\crop_screenshots.py
"""
from pathlib import Path

from PIL import Image

SHOTS = Path(__file__).resolve().parent / "screenshots"
RAW = SHOTS / "raw"
SCROLLBAR_PX = 14

RAW.mkdir(exist_ok=True)

# First run: move the originals aside.
for img in sorted(SHOTS.glob("*.jpg")):
    target = RAW / img.name
    if not target.exists():
        img.replace(target)

count = 0
for img in sorted(RAW.glob("*.jpg")):
    with Image.open(img) as im:
        width, height = im.size
        cropped = im.crop((0, 0, max(1, width - SCROLLBAR_PX), height))
        cropped.save(SHOTS / img.name, quality=92, subsampling=0)
    count += 1
    print(f"{img.name}: {width}x{height} -> {cropped.size[0]}x{cropped.size[1]}")

print(f"\nTrimmed {count} screenshots ({SCROLLBAR_PX}px off the right edge).")

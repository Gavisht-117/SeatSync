"""
Independent check that the ticket barcodes are real, scannable Code 39.

Fetches a ticket page from the running server, takes each barcode's SVG path exactly as served,
rasterises it the way a printer would, and decodes it with ZXing, the open-source engine used by
most phone barcode scanners. If our encoding table had a single wrong pattern, ZXing would refuse
to decode or return different text.

Usage:
    E:\\tools\\docx-venv\\Scripts\\python.exe docs\\verify_barcode.py http://localhost:8080/bookings/SSYQVHWR
"""
import re
import sys
import urllib.request

import zxingcpp
from PIL import Image, ImageDraw

BAR = re.compile(r"M(\d+) 0h(\d+)v1h-\d+z")
TICKET = re.compile(
    r'viewBox="0 0 (\d+) 1".*?<path d="([^"]+)".*?class="t-code">([^<]+)<', re.S | re.I)
MODULE_PX = 4        # pixels per narrow element
HEIGHT_PX = 160


def rasterise(path_d: str, width_units: int) -> Image.Image:
    img = Image.new("L", (width_units * MODULE_PX, HEIGHT_PX), 255)
    draw = ImageDraw.Draw(img)
    for x, w in BAR.findall(path_d):
        x0 = int(x) * MODULE_PX
        draw.rectangle([x0, 0, x0 + int(w) * MODULE_PX - 1, HEIGHT_PX - 1], fill=0)
    return img


def main(url: str) -> int:
    html = urllib.request.urlopen(url).read().decode("utf-8")
    tickets = TICKET.findall(html)
    if not tickets:
        print("no tickets found on", url)
        return 1
    failures = 0
    for width, path_d, code in tickets:
        code = code.strip()
        results = zxingcpp.read_barcodes(rasterise(path_d, int(width)))
        decoded = [(r.text, r.format.name) for r in results]
        ok = any(text == code for text, _ in decoded)
        failures += 0 if ok else 1
        print(f"{'PASS' if ok else 'FAIL'}  expected {code:<16} decoded {decoded}")
    print(f"\n{len(tickets) - failures}/{len(tickets)} barcodes decoded to the printed ticket code")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))

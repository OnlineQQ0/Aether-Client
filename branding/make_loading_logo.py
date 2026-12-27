"""The mark and wordmark for the loading screen, drawn ahead of time: while the game loads, its fonts aren't there yet.

python branding/make_loading_logo.py  ->  src/main/resources/assets/aether/textures/gui/loading_logo.png
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
FONT = ROOT / "src/main/resources/assets/aether/font/space_grotesk_bold.ttf"
OUT = ROOT / "src/main/resources/assets/aether/textures/gui/loading_logo.png"

SS = 4                      # drawn larger, then scaled down for smooth edges
MARK = 104                  # mark size in the final picture; the menu uses 26 at its own scale
GAP = 36
# white like the menu's wordmark it turns into, with the accent of config/Theme.java
TEXT = (255, 255, 255, 255)
ACCENT = (142, 128, 198, 255)
OUTER = [(12, 0.4), (23.8, 22.4), (18.6, 22.4), (12, 10), (5.4, 22.4), (0.2, 22.4)]
INNER = [(9.9, 18.7), (14.1, 18.7), (16.6, 24), (7.4, 24)]

font = ImageFont.truetype(str(FONT), int(MARK * 1.18 * SS))
left, top, right, bottom = font.getbbox("AETHER")
text_w, text_h = right - left, bottom - top
mark = MARK * SS
width = mark + GAP * SS + text_w
height = max(mark, text_h)

image = Image.new("RGBA", (width, height), (0, 0, 0, 0))
draw = ImageDraw.Draw(image)
scale = mark / 24
mark_top = (height - mark) // 2
draw.polygon([(x * scale, mark_top + y * scale) for x, y in OUTER], fill=TEXT)
draw.polygon([(x * scale, mark_top + y * scale) for x, y in INNER], fill=ACCENT)
draw.text((mark + GAP * SS - left, (height - text_h) // 2 - top), "AETHER", font=font, fill=TEXT)

final = image.resize((width // SS, height // SS), Image.LANCZOS)
pad = Image.new("RGBA", (final.width + 8, final.height + 8), (0, 0, 0, 0))
pad.alpha_composite(final, (4, 4))
OUT.parent.mkdir(parents=True, exist_ok=True)
pad.save(OUT)
print(OUT, pad.size)

"""Draws glow.png, the one picture behind the client's lights in the world: a round light on the left, then the cross
sections of a soft line and of a wave with a sharp front, each repeated along the texture, and two leaves.

    python branding/make_glow.py
"""
from pathlib import Path

import numpy as np
from PIL import Image

OUT = Path(__file__).resolve().parent.parent / 'src/main/resources/assets/aether/textures/effect/glow.png'
SIZE = 64


def smooth(t):
    t = np.clip(t, 0, 1)
    return t * t * (3 - 2 * t)


# the outermost row and column are empty, so nothing shows where a quad ends
at = np.clip((np.arange(SIZE) - (SIZE - 1) / 2) / (SIZE / 2 - 1), -1, 1)
x, y = np.meshgrid(at, at)
far = np.sqrt(x * x + y * y)
light = 0.6 * smooth(1 - far) ** 1.4 + 0.4 * smooth(1 - far / 0.55)

line = 0.7 * np.exp(-(at / 0.26) ** 2) * (1 - at ** 8) + 0.3 * np.clip(1 - at * at, 0, 1) ** 2
along = (at + 1) / 2
wave = np.where(along < 0.84, np.clip(along / 0.84, 0, 1) ** 2.6, smooth((1 - along) / 0.16))


def leaf(wide, belly, point):
    """Tip up, stem down: the outline, darker toward it and along the veins; drawn large and scaled down."""
    big = SIZE * 4
    across, down = np.meshgrid((np.arange(big) + 0.5) / big * 2 - 1, (np.arange(big) + 0.5) / big)
    t = np.clip((down - 0.06) / 0.76, 0, 1)
    half = wide * np.sin(np.pi * t ** belly) ** point
    inside = (np.abs(across) < half) & (down > 0.06) & (down < 0.82)
    stem = (np.abs(across) < 0.045) & (down >= 0.78) & (down < 0.95)
    edge = np.clip((half - np.abs(across)) / 0.16, 0, 1)
    shade = 0.74 + 0.22 * edge + 0.04 * np.sign(across)
    veins = np.abs(((down + np.abs(across) * 0.55) * 7) % 1 - 0.5) < 0.09
    shade = np.where(veins & inside, shade * 0.9, shade)
    shade = np.where(np.abs(across) < 0.04, 0.68, shade)
    alpha = np.where(inside | stem, 1.0, 0.0)
    return [np.asarray(Image.fromarray(part.astype(np.float32)).resize((SIZE, SIZE), Image.BOX)) for part in (shade * alpha, alpha)]


value = np.zeros((SIZE, SIZE * 4))
value[:, :SIZE] = light
value[:, SIZE:SIZE * 3 // 2] = line[:, None]
value[:, SIZE * 3 // 2:SIZE * 2] = wave[:, None]
cover = value.copy()
for place, outline in enumerate((leaf(0.6, 1.25, 0.85), leaf(0.38, 1.15, 0.95))):
    value[:, SIZE * (2 + place):SIZE * (3 + place)], cover[:, SIZE * (2 + place):SIZE * (3 + place)] = outline
# the colours are premultiplied: light has the same in all four channels
pixels, cover = (np.round(part * 255).astype(np.uint8) for part in (value, cover))
Image.fromarray(np.dstack([pixels, pixels, pixels, cover]), 'RGBA').save(OUT, optimize=True)

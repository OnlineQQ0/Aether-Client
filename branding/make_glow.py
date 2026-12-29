"""Draws glow.png, the one picture behind the client's lights in the world: a round light on the left, then the cross
sections of a soft line and of a wave with a sharp front, each repeated along the texture.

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

value = np.zeros((SIZE, SIZE * 2))
value[:, :SIZE] = light
value[:, SIZE:SIZE * 3 // 2] = line[:, None]
value[:, SIZE * 3 // 2:] = wave[:, None]
# the colours are premultiplied, so all four channels are the same
pixels = np.round(value * 255).astype(np.uint8)
Image.fromarray(np.dstack([pixels] * 4), 'RGBA').save(OUT, optimize=True)

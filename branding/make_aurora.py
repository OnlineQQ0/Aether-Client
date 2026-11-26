"""Draws the aurora band that drifts over the menu sky: curtains of light along a wavy line, teal at their foot and
violet above, transparent elsewhere. Seamless left to right, so it can scroll without a seam.

    python branding/make_aurora.py
"""

import math
from pathlib import Path

import numpy as np
from PIL import Image

WIDTH, HEIGHT = 2048, 512
OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/aether/textures/menu/aurora_band.png"

TEAL = np.array([95, 224, 184], dtype=np.float32)
VIOLET = np.array([138, 92, 255], dtype=np.float32)


def periodic(x, terms, seed):
    """A smooth curve over one turn made of whole-number frequencies, so it meets itself at the edges."""
    rng = np.random.default_rng(seed)
    out = np.zeros_like(x)
    for frequency, weight in terms:
        out += weight * np.sin(frequency * x + rng.uniform(0, 2 * math.pi))
    return out


def main():
    turn = np.linspace(0, 2 * math.pi, WIDTH, endpoint=False)
    # where the curtains stand: a slow wave and a quicker ripple
    foot = HEIGHT * 0.62 + HEIGHT * 0.09 * periodic(turn, [(2, 1.0), (5, 0.45), (9, 0.15)], 7)
    # how bright each column is: many thin curtains, brighter in a few broad stretches
    streaks = periodic(turn, [(f, 1.0 / (1 + 0.05 * f)) for f in range(16, 100, 5)], 11)
    streaks = (streaks - streaks.min()) / (streaks.max() - streaks.min())
    broad = (periodic(turn, [(3, 1.0), (7, 0.5)], 23) + 1.5) / 3.0
    strength = np.clip(streaks ** 1.5 * broad * 2.4, 0, 1)
    # how tall each curtain rises above its foot
    reach = HEIGHT * (0.30 + 0.20 * (periodic(turn, [(4, 1.0), (11, 0.4)], 31) + 1.4) / 2.8)

    y = np.arange(HEIGHT, dtype=np.float32)[:, None]
    above = foot[None, :] - y
    rise = np.clip(above / reach[None, :], 0, None)
    # a sharp foot, then the light fading as the curtain rises; a short soft fall below the foot
    glow = np.where(above >= 0, np.exp(-rise * 2.2) * (1 - 0.6 * np.exp(-np.maximum(above, 0) / 10.0)), 0.4 * np.exp(above / 16.0))
    alpha = np.clip(glow * strength[None, :], 0, 1)

    mix = np.clip(rise, 0, 1)[..., None] ** 0.7
    color = TEAL * (1 - mix) + VIOLET * mix
    rgba = np.dstack([color, (alpha * 255)[..., None]]).astype(np.uint8)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    Image.fromarray(rgba, "RGBA").save(OUT, optimize=True)
    print(OUT, OUT.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main()

"""Draws the winter cover of the menu's mountains: snow_far.png, snow_mid.png and snow_near.png, laid over the ranges
from December to the middle of January. Only the lowest part of the picture is kept, above it there are no mountains.

    python branding/make_snow.py
"""
from pathlib import Path

import numpy as np
from PIL import Image

MENU = Path(__file__).resolve().parent.parent / 'src/main/resources/assets/aether/textures/menu'
TOP = 640
# how deep the snow reaches below the ridge, how much of it shows, its lit and shaded colours, how torn its lower edge is
RANGES = {
    'far': dict(deep=150, strong=0.8, lit=(214, 222, 255), shade=(120, 118, 190), torn=0.62, seed=5),
    'mid': dict(deep=105, strong=0.62, lit=(176, 184, 238), shade=(84, 80, 150), torn=0.70, seed=11),
    'near': dict(deep=30, strong=0.42, lit=(140, 148, 206), shade=(60, 58, 112), torn=0.80, seed=23),
}


def smooth(t):
    t = np.clip(t, 0, 1)
    return t * t * (3 - 2 * t)


def noise(random, height, width, cell_y, cell_x):
    """Value noise, 0 to 1."""
    grid = random.random((height // cell_y + 3, width // cell_x + 3))
    y, x = np.arange(height) / cell_y, np.arange(width) / cell_x
    yi, xi = y.astype(int), x.astype(int)
    fy, fx = smooth(y - yi)[:, None], smooth(x - xi)[None, :]
    top = grid[yi][:, xi] * (1 - fx) + grid[yi][:, xi + 1] * fx
    bottom = grid[yi + 1][:, xi] * (1 - fx) + grid[yi + 1][:, xi + 1] * fx
    return top * (1 - fy) + bottom * fy


for name, look in RANGES.items():
    mountain = np.asarray(Image.open(MENU / f'mountains_{name}.png').convert('RGBA')).astype(float)
    height, width = mountain.shape[:2]
    cover = mountain[..., 3] / 255
    random = np.random.default_rng(look['seed'])
    ridge = np.argmax(cover > 0.5, axis=0).astype(float)
    below = np.arange(height)[:, None] - ridge[None, :]

    # gullies run down the slope away from the ridge, so the noise is read along the slope and not straight down
    wide = np.convolve(np.pad(ridge, 24, 'edge'), np.ones(49) / 49, 'valid')
    slope = np.gradient(wide)
    column = np.arange(width)[None, :] - below * slope[None, :] * 0.55
    flat = noise(random, height, width * 2, 46, 13) * 0.55 + noise(random, height, width * 2, 20, 5) * 0.3 + noise(random, height, width * 2, 90, 60) * 0.15
    at = np.clip(column + width / 2, 0, width * 2 - 1).astype(int)
    rows = np.clip(below, 0, height - 1).astype(int)
    gully = flat[rows, at]

    # higher ground keeps more snow
    altitude = 1 - (ridge - ridge.min()) / max(1, np.ptp(ridge))
    deep = look['deep'] * (0.35 + 0.65 * altitude)[None, :]
    share = below / deep
    snow = smooth((1 - share - (gully - 0.35) * 2 * look['torn']) * 2.2) * (below >= 0)
    snow *= smooth(1.25 - share)
    # a thin unbroken line on the ridge itself
    snow = np.maximum(snow, smooth(1 - below / (3 + 5 * altitude[None, :])) * (below >= 0) * 0.9)

    # the moon stands on the left: slopes that rise to the right face it
    light = smooth(0.5 - slope[None, :] * 0.55 - (gully - 0.5) * 0.9 - share * 0.25)
    colour = np.array(look['shade'])[None, None] * (1 - light[..., None]) + np.array(look['lit'])[None, None] * light[..., None]
    out = np.dstack([np.broadcast_to(colour, (height, width, 3)), snow * cover * look['strong'] * 255])
    out[out[..., 3] < 1] = 0
    Image.fromarray(out[TOP:].round().clip(0, 255).astype('uint8'), 'RGBA').save(MENU / f'snow_{name}.png', optimize=True)

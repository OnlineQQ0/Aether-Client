"""Draws the game window's icon from the launcher's: the same rounded square and mark with the colours swapped, the
square in the violet to teal gradient and the mark cut out in the dark of the launcher's square. The two sit side by
side in the taskbar, so they share the shape and differ at a glance.

    python branding/make_game_icon.py
"""

from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "launcher/icon.ico"
OUT = ROOT / "src/main/resources/assets/aether/textures/window"
SIZES = (16, 32, 48, 128, 256)

DARK = np.array([17, 20, 29], dtype=np.float32)
VIOLET = np.array([138, 92, 255], dtype=np.float32)
TEAL = np.array([76, 201, 240], dtype=np.float32)


def frame(ico, size):
    ico.size = (size, size)
    ico.load()
    return np.asarray(ico.convert("RGBA"), dtype=np.float32)


def recolor(rgba):
    size = rgba.shape[0]
    # how much of each pixel is the mark: the launcher's mark is violet on the dark square, so the green channel says
    mark = np.clip((rgba[..., 1] - DARK[1]) / (VIOLET[1] - DARK[1]), 0, 1)[..., None]
    y, x = np.mgrid[0:size, 0:size].astype(np.float32) / max(1, size - 1)
    along = np.clip((x + (1 - y)) / 2, 0, 1)[..., None]
    square = VIOLET * (1 - along) + TEAL * along
    rgb = square * (1 - mark) + DARK * mark
    return np.dstack([rgb, rgba[..., 3:]]).round().astype(np.uint8)


def main():
    ico = Image.open(SOURCE)
    OUT.mkdir(parents=True, exist_ok=True)
    for size in SIZES:
        Image.fromarray(recolor(frame(ico, size)), "RGBA").save(OUT / f"icon_{size}.png", optimize=True)
    print(OUT)


if __name__ == "__main__":
    main()

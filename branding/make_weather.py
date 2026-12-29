"""Draws the sky's moving pictures: rain.png and snow.png (columns of soft streaks and flakes, four variants side by
side, seamless from top to bottom), meteor.png (a falling star with its tail) and rainbow.png (the band of colours from
its inner to its outer edge, fading out upwards in the picture; its colours are already multiplied by the alpha).

    python branding/make_weather.py
"""
import colorsys
from pathlib import Path

import numpy as np
from PIL import Image

SKY = Path(__file__).resolve().parent.parent / 'src/main/resources/assets/aether/textures/sky'
CELL, HEIGHT, CELLS = 64, 256, 4


def smooth(t):
    t = np.clip(t, 0, 1)
    return t * t * (3 - 2 * t)


def white(alpha):
    """Only the alpha differs: the filter between two pixels never meets a dark one."""
    image = np.full(alpha.shape + (4,), 255, np.uint8)
    image[..., 3] = np.round(np.clip(alpha, 0, 1) * 255)
    return Image.fromarray(image)


def rain(random):
    alpha = np.zeros((HEIGHT, CELL * CELLS))
    y, x = np.mgrid[0:HEIGHT, 0:CELL] + 0.5
    for cell in range(CELLS):
        part = alpha[:, cell * CELL:(cell + 1) * CELL]
        for drop in range(5):
            # one drop in each fifth of the width, so that they never stand in pairs
            at = 5 + (CELL - 10) * (drop + random.uniform(0.15, 0.85)) / 5
            head, length = random.uniform(0, HEIGHT), random.uniform(34, 78)
            above = (head - y) % HEIGHT / length
            along = np.where(above < 1, smooth(above / 0.12) * smooth((1 - above) / 0.75), 0)
            part[:] = np.maximum(part, random.uniform(0.45, 1) * along * np.exp(-((x - at) / random.uniform(0.75, 1.15)) ** 2))
    return white(alpha)


def snow(random):
    alpha = np.zeros((HEIGHT, CELL * CELLS))
    y, x = np.mgrid[0:HEIGHT, 0:CELL] + 0.5
    for cell in range(CELLS):
        part = alpha[:, cell * CELL:(cell + 1) * CELL]
        for flake in range(9):
            radius = random.choice([1.5, 1.9, 2.4, 3.1], p=[0.3, 0.35, 0.25, 0.1])
            at_x = random.uniform(radius + 2, CELL - radius - 2)
            at_y = HEIGHT * (flake + random.uniform(0.1, 0.9)) / 9
            down = np.abs(y - at_y)
            distance = np.hypot(x - at_x, np.minimum(down, HEIGHT - down)) / radius
            part[:] = np.maximum(part, random.uniform(0.65, 1) * smooth(1.35 - distance))
    return white(alpha)


def meteor():
    height, width = 32, 256
    y, x = np.mgrid[0:height, 0:width] + 0.5
    along, across = x / width, (y - height / 2) / (height / 2)
    head = 0.95
    tail = np.where(along < head, np.clip(along / head, 0, 1) ** 2.6, smooth((1 - along) / (1 - head)))
    thick = 0.10 + 0.22 * np.clip(along / head, 0, 1)
    light = tail * np.exp(-(across / thick) ** 2)
    light[:, 0] = light[:, -1] = 0
    cool = np.clip(along / head, 0, 1)[..., None]
    colour = np.array([150, 185, 255]) * (1 - cool) + np.array([255, 250, 240]) * cool
    return Image.fromarray(np.round(np.clip(light[..., None] * colour, 0, 255)).astype(np.uint8))


def rainbow():
    height, width = 32, 256
    u = (np.arange(width) + 0.5) / width
    band = np.zeros((width, 3))
    # violet inside, red outside; the hues are spaced the way the eye sees the bow, with little of the green
    hues = np.interp(u, [0.34, 0.42, 0.50, 0.57, 0.64, 0.70, 0.78], [0.76, 0.66, 0.52, 0.36, 0.17, 0.09, 0.0])
    for i, hue in enumerate(hues):
        band[i] = colorsys.hsv_to_rgb(hue, 0.9, 1)
    shown = smooth((u - 0.28) / 0.16) * smooth((0.86 - u) / 0.17)
    # the sky inside a bow is a little lighter than outside
    inside = 0.12 * smooth(u / 0.30) * smooth((0.62 - u) / 0.3)
    colours = np.concatenate([band * shown[:, None] + inside[:, None], (0.82 * shown)[:, None]], axis=1)
    picture = np.round(np.clip(colours[None] * np.linspace(0, 1, height)[:, None, None], 0, 1) * 255).astype(np.uint8)
    picture[:, 0] = picture[:, -1] = 0
    return Image.fromarray(picture)


for name, picture in {'rain': rain(np.random.default_rng(4)), 'snow': snow(np.random.default_rng(9)), 'meteor': meteor(), 'rainbow': rainbow()}.items():
    picture.save(SKY / f'{name}.png', optimize=True)
    (SKY / f'{name}.png.mcmeta').write_text('{"texture": {"blur": true}}', encoding='utf-8')

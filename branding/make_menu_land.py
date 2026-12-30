"""Draws what the living backdrops of the main menu are made of.

textures/menu/land.png    the valley seen from above, one pixel a column: ground, lowest and highest leaf, trunk
textures/menu/island.png  the blocks of the island the player stands on: top, side, dirt, stone, lamp, grass, shadow
"""
import math
from pathlib import Path

import numpy as np
from PIL import Image

OUT = Path(__file__).parent.parent / "src/main/resources/assets/aether/textures/menu"
SIZE = 512
U32 = 0xFFFFFFFF


def random(seed):
    def imul(a, b):
        return (a * b) & U32

    while True:
        seed = (seed + 0x6D2B79F5) & U32
        t = imul(seed ^ seed >> 15, 1 | seed)
        t = ((t + imul(t ^ t >> 7, 61 | t)) & U32) ^ t
        yield ((t ^ t >> 14) & U32) / 4294967296


numbers = random(20261229)
rnd = lambda: next(numbers)
for _ in range(65536):
    rnd()
GRID = np.array([rnd() for _ in range(65536)], dtype=np.float32)


def smooth(a, b, x):
    x = np.clip((x - a) / (b - a), 0, 1)
    return x * x * (3 - 2 * x)


def noise(x, y):
    X, Y = np.floor(x).astype(int), np.floor(y).astype(int)
    f, g = x - X, y - Y
    f, g = f * f * (3 - 2 * f), g * g * (3 - 2 * g)
    at = lambda a, b: GRID[(b & 255) * 256 + (a & 255)]
    top, low = at(X, Y) * (1 - f) + at(X + 1, Y) * f, at(X, Y + 1) * (1 - f) + at(X + 1, Y + 1) * f
    return top * (1 - g) + low * g


def fbm(x, y, octaves):
    size, total = 0.5, 0
    for _ in range(octaves):
        total = total + size * noise(x, y)
        size, x, y = size / 2, x * 2.03 + 11, y * 2.03 + 7
    return total


def valley():
    z, x = np.mgrid[0:SIZE, 0:SIZE].astype(float)
    river = 256 + 15 * np.sin(z * .031 + 1) + 9 * np.sin(z * .073)
    away = np.abs(x - river)
    wide = 9 + 9 * noise(z * .04, np.full_like(z, 9)) + smooth(95, 130, z) * smooth(210, 150, z) * 26
    ridge = 1 - np.abs(2 * fbm(x * .012, z * .012, 5) - .95)
    height = 7 + 6.5 * smooth(wide - 6, wide + 5, away) + smooth(wide + 2, 85, away) * (fbm(x * .03, z * .03, 4) * 26 + 2) \
        + smooth(120, 215, z) * smooth(8, 75, away) * ridge * ridge * 46 + (noise(x * .16, z * .16) - .5) * 2.4
    ground = np.clip(np.floor(height), 2, 70).astype(int)
    wood = noise(x * .045, z * .045)
    land = np.zeros((SIZE, SIZE, 4), dtype=np.uint8)
    land[..., 0] = ground
    for gz in range(0, SIZE, 7):
        for gx in range(0, SIZE, 7):
            tx, tz = gx + int(rnd() * 5), gz + int(rnd() * 5)
            h = int(ground[tz & 511, tx & 511])
            if h < 14 or h > 35 or rnd() > noise(np.float64(tx * .045), np.float64(tz * .045)) * 1.15 or tz < 52 and abs(tx - 256) < 26:
                continue
            tall, r = 5 + int(rnd() * 3), 3 if rnd() > .45 else 2
            for a in range(-r, r + 1):
                for b in range(-r, r + 1):
                    q = a * a + b * b
                    if q > r * r + .5 or q > r * r - 1 and rnd() > .6:
                        continue
                    column = land[(tz + b) & 511, (tx + a) & 511]
                    top = h + tall + (2 if q <= 1 else 1 if q <= 4 else 0)
                    if column[2] >= top:
                        continue
                    column[1], column[2] = h + tall - (3 if q <= 5 else 2) + 1, top
            land[tz & 511, tx & 511, 3] = 255
    return Image.fromarray(land, "RGBA")


def island():
    picture = Image.new("RGBA", (128, 16))

    def put(tile, x, y, r, g, b, k, a=255):
        picture.putpixel((tile * 16 + x, y), (*(min(255, round(c * k)) for c in (r, g, b)), round(a)))

    for y in range(16):
        for x in range(16):
            k, k2 = .8 + .36 * rnd(), .74 + .42 * rnd()
            put(0, x, y, 92, 124, 66, k)
            put(2, x, y, 128, 94, 66, k2)
            put(3, x, y, 124, 126, 132, .82 + .26 * rnd())
            if y < 3 + int(rnd() * 2):
                put(1, x, y, 88, 118, 62, k)
            else:
                put(1, x, y, 128, 94, 66, k2)
            if x in (0, 15) or y in (0, 15) or x in (7, 8) and (y < 2 or y > 13):
                put(4, x, y, 70, 60, 52, .8 + .3 * rnd())
            else:
                put(4, x, y, 255, 206 - 6 * math.hypot(x - 7.5, y - 7.5), 128, 1, 230)
            r = math.hypot(x - 7.5, y - 7.5) / 8
            put(6, x, y, 0, 0, 0, 1, max(0, 1 - r * r) * 255)
            # the float: red above, white below, in pixels as large as the others
            shade = 1 - .1 * ((x // 5 + y // 5) % 2)
            put(7, x, y, *((206, 62, 58) if y < 8 else (232, 232, 236)), shade)
    for _ in range(9):
        x, tall, lean = 1 + rnd() * 14, 5 + rnd() * 9, rnd() * .5 - .25
        y = 0
        while y < tall:
            x += lean
            if 0 <= x < 16:
                put(5, int(x), 15 - y, 98, 132, 68, .6 + .04 * y + .1 * rnd())
            y += 1
    # smooth sampling mixes a blade with the clear pixels beside it: they take its colour
    clear = [(x, y) for x in range(80, 96) for y in range(16) if picture.getpixel((x, y))[3] == 0]
    blades = [(x, y) for x in range(80, 96) for y in range(16) if picture.getpixel((x, y))[3]]
    colors = {at: picture.getpixel(min(blades, key=lambda b: abs(b[0] - at[0]) + abs(b[1] - at[1])))[:3] for at in clear}
    for at, color in colors.items():
        picture.putpixel(at, (*color, 0))
    return picture


def rod():
    """The fishing rod from the butt to the tip, a pixel for a unit of its length; under it the colours of the reel."""
    picture = Image.new("RGBA", (33, 4))

    def put(x, y, color, k):
        picture.putpixel((x, y), (*(min(255, round(c * k)) for c in color), 255))

    for x in range(33):
        for y in range(2):
            if x == 0 or x == 8:
                color = (58, 60, 70)
            elif x < 8:
                color = (201, 163, 116)
            elif x in (12, 18, 25):
                color = (176, 182, 196)
            elif x == 32:
                color = (226, 228, 236)
            else:
                color = (134, 86, 54)
            put(x, y, color, .86 + .24 * rnd())
    for x, color in enumerate(((52, 54, 64), (176, 180, 192), (201, 163, 116))):
        for y in (2, 3):
            put(x, y, color, 1)
    return picture


if __name__ == "__main__":
    # a transparent column keeps its numbers: no optimisation may drop the colour under alpha 0
    valley().save(OUT / "land.png")
    island().save(OUT / "island.png")
    rod().save(OUT / "rod.png")

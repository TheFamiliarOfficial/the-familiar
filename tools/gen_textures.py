"""Generates every texture FAMILIAR ships. Run with: python tools/gen_textures.py"""

from pathlib import Path
import math
import random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src" / "main" / "resources" / "assets"
GUI = ASSETS / "familiar" / "textures" / "gui"
GUI.mkdir(parents=True, exist_ok=True)
SKIN = ASSETS / "familiar" / "textures" / "entity"
SKIN.mkdir(parents=True, exist_ok=True)
XAERO = ASSETS / "xaerominimap" / "entity" / "icon" / "sprite"
XAERO.mkdir(parents=True, exist_ok=True)

random.seed(1313)
np.random.seed(1313)


def smoothstep(edge0, edge1, x):
    t = np.clip((x - edge0) / (edge1 - edge0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def add_grain(image, amount=14, alpha=255):
    array = np.array(image).astype(np.int16)
    noise = np.random.normal(0, amount, array.shape[:2])
    for channel in range(3):
        array[:, :, channel] = np.clip(array[:, :, channel] + noise, 0, 255)
    array[:, :, 3] = np.clip(array[:, :, 3], 0, alpha)
    return Image.fromarray(array.astype(np.uint8), "RGBA")


def make_vignette():
    size = 512
    yy, xx = np.mgrid[0:size, 0:size]
    cx = cy = (size - 1) / 2.0
    distance = np.sqrt(((xx - cx) / cx) ** 2 + ((yy - cy) / cy) ** 2)
    falloff = smoothstep(0.30, 1.02, distance)
    grain = np.random.normal(0, 9, (size, size))
    alpha = np.clip(falloff * 235.0 + grain, 0, 255)
    red = np.clip(48.0 + falloff * 46.0, 0, 255)
    green = np.clip(4.0 + falloff * 7.0, 0, 255)
    blue = np.clip(4.0 + falloff * 5.0, 0, 255)
    array = np.dstack([red, green, blue, alpha]).astype(np.uint8)
    image = Image.fromarray(array, "RGBA")
    return image.filter(ImageFilter.GaussianBlur(0.6))


def make_static():
    size = 256
    values = np.random.randint(0, 256, (size, size), dtype=np.uint8)
    values = np.where(np.random.random((size, size)) < 0.10, 0, values)
    values = np.clip(values.astype(np.int16) + 18, 0, 255).astype(np.uint8)
    alpha = np.full((size, size), 255, dtype=np.uint8)
    array = np.dstack([values, values, values, alpha])
    image = Image.fromarray(array, "RGBA")
    draw = ImageDraw.Draw(image)
    for y in range(0, size, 4):
        draw.line([(0, y), (size, y)], fill=(0, 0, 0, 40), width=1)
    return image


def make_face():
    size = 1024
    image = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)

    # Hair and neck behind the face.
    draw.ellipse((150, 62, 874, 1000), fill=(8, 7, 9, 255))
    draw.polygon([(410, 790), (614, 790), (676, 1024), (348, 1024)], fill=(112, 103, 96, 255))
    draw.ellipse((196, 400, 270, 600), fill=(150, 141, 133, 255))
    draw.ellipse((754, 400, 828, 600), fill=(150, 141, 133, 255))

    # Skin gradient masked to a gaunt head shape.
    yy, xx = np.mgrid[0:size, 0:size]
    nx = (xx - size / 2.0) / (size / 2.0)
    ny = (yy - size / 2.0) / (size / 2.0)
    light = np.clip(1.0 - (nx * nx * 0.55 + ny * ny * 0.42), 0.0, 1.0)
    blotch = np.random.normal(0, 0.045, (size, size))
    light = np.clip(light * 0.82 + 0.24 + blotch, 0.0, 1.0)
    skin = np.dstack([
        190 * light + 16,
        178 * light + 13,
        168 * light + 11,
        np.full((size, size), 255.0),
    ]).astype(np.uint8)
    skin_image = Image.fromarray(skin, "RGBA")
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse((238, 118, 786, 852), fill=255)
    image.paste(skin_image, (0, 0), mask)

    # Cheek hollows.
    draw.ellipse((292, 560, 436, 760), fill=(120, 108, 101, 90))
    draw.ellipse((588, 560, 732, 760), fill=(120, 108, 101, 90))

    # Eye sockets, sunken and wrong.
    for cx in (390, 634):
        draw.ellipse((cx - 100, 352, cx + 100, 526), fill=(44, 34, 34, 255))
        draw.ellipse((cx - 88, 364, cx + 88, 514), fill=(8, 7, 8, 255))
        draw.ellipse((cx - 66, 388, cx + 66, 496), fill=(0, 0, 0, 255))
        # A tiny, wet highlight that never quite looks at you.
        draw.ellipse((cx - 17, 426, cx + 5, 448), fill=(226, 224, 216, 235))
        draw.ellipse((cx - 8, 434, cx + 1, 443), fill=(0, 0, 0, 255))
        # Bruised lower lids.
        draw.arc((cx - 104, 360, cx + 104, 540), 20, 160, fill=(66, 24, 30, 190), width=9)

    # Brow ridges.
    draw.polygon([(292, 330), (478, 356), (458, 392), (300, 372)], fill=(86, 72, 68, 200))
    draw.polygon([(732, 330), (546, 356), (566, 392), (724, 372)], fill=(86, 72, 68, 200))

    # Nose: a thin, broken wedge.
    draw.polygon([(512, 470), (476, 632), (512, 658), (548, 632)], fill=(156, 142, 132, 170))
    draw.polygon([(512, 492), (490, 616), (512, 634)], fill=(118, 104, 98, 130))
    draw.ellipse((468, 610, 504, 642), fill=(26, 20, 20, 230))
    draw.ellipse((520, 610, 556, 642), fill=(26, 20, 20, 230))

    # The smile. Too wide. Too many teeth.
    mouth = [(292, 700), (372, 770), (512, 800), (652, 770), (732, 700),
             (700, 812), (618, 874), (512, 890), (406, 874), (324, 812)]
    draw.polygon(mouth, fill=(16, 5, 7, 255))
    draw.line(mouth + [mouth[0]], fill=(88, 34, 38, 220), width=10)

    # Upper teeth.
    x = 330
    while x < 690:
        width = random.randint(16, 28)
        top = 716 + int(12 * math.sin((x - 330) / 360.0 * math.pi))
        bottom = top + random.randint(28, 54)
        draw.polygon([(x, top), (x + width, top + 2), (x + width - 3, bottom), (x + 2, bottom - 4)],
                     fill=(198, 190, 170, 255))
        draw.line([(x + 2, top + 2), (x + 2, bottom - 5)], fill=(118, 108, 92, 170), width=2)
        x += width + random.randint(2, 7)
    # Lower teeth.
    x = 348
    while x < 674:
        width = random.randint(14, 24)
        bottom = 854 - int(10 * math.sin((x - 340) / 340.0 * math.pi))
        top = bottom - random.randint(24, 42)
        draw.polygon([(x, bottom), (x + width, bottom - 2), (x + width - 2, top), (x + 3, top + 3)],
                     fill=(188, 180, 158, 255))
        draw.line([(x + 2, top + 3), (x + 2, bottom - 2)], fill=(108, 98, 82, 170), width=2)
        x += width + random.randint(2, 8)

    # Blood at the corners and running down the chin.
    for cx, direction in ((300, -1), (724, 1)):
        for _ in range(4):
            sx = cx + random.randint(-12, 12)
            sy = 790 + random.randint(-8, 14)
            length = random.randint(40, 150)
            draw.line([(sx, sy), (sx + direction * random.randint(0, 10), sy + length)],
                      fill=(96, 8, 12, 210), width=random.randint(3, 8))
    draw.ellipse((486, 874, 538, 900), fill=(96, 8, 12, 160))

    # Cracks and stringy hair.
    for _ in range(22):
        sx = random.randint(260, 760)
        sy = random.randint(150, 820)
        points = [(sx, sy)]
        for _ in range(random.randint(2, 5)):
            sx += random.randint(-34, 34)
            sy += random.randint(8, 42)
            points.append((sx, sy))
        draw.line(points, fill=(82, 70, 66, random.randint(70, 150)), width=random.randint(1, 3))
    for _ in range(34):
        sx = random.randint(220, 804)
        sy = random.randint(90, 330)
        draw.line([(sx, sy), (sx + random.randint(-18, 18), sy + random.randint(60, 220))],
                  fill=(5, 4, 6, random.randint(120, 220)), width=random.randint(1, 4))

    image = add_grain(image, 8, 255)
    image = image.filter(ImageFilter.GaussianBlur(1.0))

    # Chromatic aberration, because it is not quite made of the same light as you.
    array = np.array(image)
    red = np.roll(array[:, :, 0], 2, axis=1)
    blue = np.roll(array[:, :, 2], -2, axis=1)
    array[:, :, 0] = red
    array[:, :, 2] = blue
    image = Image.fromarray(array, "RGBA")

    # Scanlines.
    scan = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    scan_draw = ImageDraw.Draw(scan)
    for y in range(0, size, 3):
        scan_draw.line([(0, y), (size, y)], fill=(0, 0, 0, 26), width=1)
    image = Image.alpha_composite(image, scan)

    return image.resize((512, 512), Image.LANCZOS)


def make_icon(face):
    size = 256
    background = Image.new("RGBA", (size, size), (0, 0, 0, 255))
    glow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    glow_draw = ImageDraw.Draw(glow)
    for radius in range(110, 10, -8):
        alpha = int(6 + (110 - radius) * 0.7)
        glow_draw.ellipse((128 - radius, 128 - radius, 128 + radius, 128 + radius),
                          fill=(80, 0, 0, alpha))
    background = Image.alpha_composite(background, glow.filter(ImageFilter.GaussianBlur(8)))
    portrait = face.resize((230, 230), Image.LANCZOS)
    background.alpha_composite(portrait, (13, 10))
    vignette = make_vignette().resize((size, size), Image.LANCZOS)
    background = Image.alpha_composite(background, vignette)
    background = add_grain(background, 9, 255)
    return background


# Previous humanoid Familiar skin/model texture generator removed.
# The Familiar now uses the hollowhorn_deer Blockbench model; its embedded
# 128x128 texture is extracted by tools/gen_model_from_bbmodel.py.


def make_player_sprite():
    size = 64
    image = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)
    skin = (196, 156, 121, 255)
    skin_shadow = (166, 128, 96, 255)
    hair = (44, 30, 22, 255)
    shirt = (0, 150, 170, 255)
    shirt_shadow = (0, 112, 132, 255)
    pants = (44, 62, 138, 255)
    pants_shadow = (32, 46, 108, 255)
    shoes = (42, 42, 44, 255)

    # Head.
    draw.rectangle((24, 9, 39, 24), fill=skin)
    draw.rectangle((24, 9, 39, 13), fill=hair)
    draw.rectangle((24, 9, 25, 20), fill=hair)
    draw.rectangle((38, 9, 39, 20), fill=hair)
    draw.rectangle((27, 16, 29, 18), fill=(20, 18, 20, 255))
    draw.rectangle((34, 16, 36, 18), fill=(20, 18, 20, 255))
    draw.rectangle((30, 21, 34, 22), fill=(120, 78, 70, 255))

    # Body and arms.
    draw.rectangle((25, 25, 38, 43), fill=shirt)
    draw.rectangle((25, 39, 38, 43), fill=shirt_shadow)
    draw.rectangle((20, 26, 24, 42), fill=skin_shadow)
    draw.rectangle((39, 26, 43, 42), fill=skin)
    draw.rectangle((20, 26, 23, 34), fill=shirt)
    draw.rectangle((40, 26, 43, 34), fill=shirt)

    # Legs.
    draw.rectangle((25, 44, 31, 56), fill=pants)
    draw.rectangle((32, 44, 38, 56), fill=pants_shadow)
    draw.rectangle((25, 56, 31, 59), fill=shoes)
    draw.rectangle((32, 56, 38, 59), fill=shoes)
    return image


face = make_face()
make_vignette().save(GUI / "vignette.png")
make_static().save(GUI / "static.png")
make_icon(face).save(ASSETS / "familiar" / "icon.png")
make_player_sprite().save(XAERO / "familiar_player.png")
# legacy humanoid familiar skin removed (replaced by hollowhorn_deer)

print("textures written")

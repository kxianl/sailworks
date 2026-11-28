"""Compose a Create-addon style blueprint thumbnail from local art.

No AI, no external assets: the blueprint grid and technical drawing are
drawn with Pillow, the foreground is one of the mod's own item textures,
and the wordmark is the sailor's own render (the "SAILWORKS" half only).

Usage:
    python scripts/gen_thumbnail.py
    python scripts/gen_thumbnail.py --item src/main/resources/assets/sailworks/textures/item/sail_link.png

The master is 1024x1024 for CurseForge/Modrinth; a 512x512 copy is also
written. The item is a temporary hero until the 3D rig render is ready:
swap --item and re-run without touching the layout.
"""

from __future__ import annotations

import argparse
import math
import random
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
ART = ROOT / "art"

# Blueprint palette; the brass accent is the only warm colour.
NAVY = (7, 26, 43)
NAVY_LIGHT = (18, 62, 92)
GRID_MINOR = (46, 110, 146)
GRID_MAJOR = (74, 154, 194)
CYAN = (79, 163, 199)
CYAN_BRIGHT = (111, 208, 255)
CREAM = (235, 226, 205)
BRASS = (184, 134, 59)

WORDMARK = ART / "title_sailworks_word.png"
DEFAULT_ITEM = ROOT / "src/main/resources/assets/sailworks/textures/item/sail_link.png"
OUT_MASTER = ART / "sailworks_thumbnail_1024.png"
OUT_SMALL = ART / "sailworks_thumbnail_512.png"


def _font(paths: list[str], size: int) -> ImageFont.FreeTypeFont:
    for path in paths:
        try:
            return ImageFont.truetype(path, size)
        except OSError:
            continue
    return ImageFont.load_default()


def _mono(size: int) -> ImageFont.FreeTypeFont:
    return _font(["C:/Windows/Fonts/consola.ttf", "C:/Windows/Fonts/cour.ttf"], size)


def _sans(size: int) -> ImageFont.FreeTypeFont:
    return _font(["C:/Windows/Fonts/bahnschrift.ttf", "C:/Windows/Fonts/arialbd.ttf"], size)


def _spaced(draw: ImageDraw.ImageDraw, xy: tuple[int, int], text: str,
            font: ImageFont.FreeTypeFont, fill, spacing: int = 3) -> None:
    x, y = xy
    for char in text:
        draw.text((x, y), char, font=font, fill=fill)
        x += draw.textlength(char, font=font) + spacing


def _radial_background(size: int) -> Image.Image:
    """Soft navy vignette-ish gradient, lighter where the subject sits."""
    base = Image.new("RGBA", (size, size), NAVY + (255,))
    # Pillow has no radial gradient; a big blurred ellipse is cheap and smooth.
    glow = Image.new("L", (size, size), 0)
    gd = ImageDraw.Draw(glow)
    gd.ellipse((-size * 0.15, -size * 0.2, size * 1.15, size * 1.1), fill=255)
    glow = glow.filter(ImageFilter.GaussianBlur(size // 7))
    tint = Image.new("RGBA", (size, size), NAVY_LIGHT + (255,))
    tint.putalpha(glow.point(lambda v: int(v * 0.55)))
    return Image.alpha_composite(base, tint)


def _grid(layer: Image.Image, size: int) -> None:
    d = ImageDraw.Draw(layer)
    for x in range(0, size + 1, 32):
        colour = GRID_MAJOR if x % 128 == 0 else GRID_MINOR
        alpha = 95 if x % 128 == 0 else 55
        d.line([(x, 0), (x, size)], fill=colour + (alpha,), width=1)
    for y in range(0, size + 1, 32):
        colour = GRID_MAJOR if y % 128 == 0 else GRID_MINOR
        alpha = 95 if y % 128 == 0 else 55
        d.line([(0, y), (size, y)], fill=colour + (alpha,), width=1)


def _bezier(p0, p1, p2, p3, steps=36):
    out = []
    for i in range(steps + 1):
        t = i / steps
        u = 1 - t
        x = u**3 * p0[0] + 3 * u * u * t * p1[0] + 3 * u * t * t * p2[0] + t**3 * p3[0]
        y = u**3 * p0[1] + 3 * u * u * t * p1[1] + 3 * u * t * t * p2[1] + t**3 * p3[1]
        out.append((x, y))
    return out


def _schematic(layer: Image.Image, size: int) -> None:
    """Faint sail-rig elevation, dimension marks and a large ghost gear."""
    d = ImageDraw.Draw(layer)
    cx = size // 2
    # Ghost gear behind the subject.
    gear_c = (cx, int(size * 0.63))
    gear_r = int(size * 0.24)
    for i in range(16):
        angle = math.tau * i / 16
        x0 = gear_c[0] + math.cos(angle) * gear_r
        y0 = gear_c[1] + math.sin(angle) * gear_r
        x1 = gear_c[0] + math.cos(angle) * (gear_r + 18)
        y1 = gear_c[1] + math.sin(angle) * (gear_r + 18)
        d.line([(x0, y0), (x1, y1)], fill=CYAN + (38,), width=8)
    d.ellipse((gear_c[0] - gear_r, gear_c[1] - gear_r,
               gear_c[0] + gear_r, gear_c[1] + gear_r),
              outline=CYAN + (45,), width=3)
    d.ellipse((gear_c[0] - 46, gear_c[1] - 46,
               gear_c[0] + 46, gear_c[1] + 46),
              outline=CYAN + (55,), width=2)

    # Sail elevation: yard at y=0.37, anchors at y=0.57.
    yard_y = int(size * 0.36)
    foot_y = int(size * 0.57)
    left, right = int(size * 0.32), int(size * 0.68)
    mast_top, mast_bottom = int(size * 0.32), int(size * 0.74)

    def line(points, colour=CYAN, alpha=120, width=2):
        d.line(points, fill=colour + (alpha,), width=width, joint="curve")

    line([(cx, mast_top), (cx, mast_bottom)], width=3, alpha=150)
    line([(left - 20, yard_y), (right + 20, yard_y)], width=3, alpha=150)
    line([(left, foot_y), (right, foot_y)], width=2, alpha=110)

    # Sail outline: straight head, curved leeches and foot.
    left_curve = _bezier((left, yard_y), (left - 34, yard_y + 90),
                         (left - 10, foot_y - 30), (left, foot_y))
    right_curve = _bezier((right, yard_y), (right + 34, yard_y + 90),
                          (right + 10, foot_y - 30), (right, foot_y))
    foot_curve = _bezier((left, foot_y), (cx - 70, foot_y + 34),
                         (cx + 70, foot_y + 34), (right, foot_y))
    line([(left, yard_y), (right, yard_y)], alpha=100)
    line(left_curve, width=3, alpha=130)
    line(right_curve, width=3, alpha=130)
    line(foot_curve, width=3, alpha=130)

    # Anchors and mast-head markers.
    for x in (left, right):
        d.ellipse((x - 7, foot_y - 7, x + 7, foot_y + 7),
                  outline=CYAN_BRIGHT + (170,), width=2)
        d.line([(x - 12, foot_y), (x + 12, foot_y)], fill=CYAN + (110,), width=1)
        d.line([(x, foot_y - 12), (x, foot_y + 12)], fill=CYAN + (110,), width=1)
    for x in (left, right):
        d.rectangle((x - 6, yard_y - 6, x + 6, yard_y + 6),
                    outline=CYAN_BRIGHT + (170,), width=2)

    # Small annotations with leader lines.
    annotations = [
        ((cx + 14, mast_top + 80), (cx + 100, mast_top + 54), "MAST"),
        ((left - 4, foot_y + 10), (left - 92, foot_y + 48), "ANCHOR"),
        ((cx + 10, foot_y - 70), (right + 46, foot_y - 96), "SAIL"),
    ]
    for start, label_pos, text in annotations:
        d.line([start, label_pos], fill=CYAN + (80,), width=1)
        _spaced(d, label_pos, text, _mono(14), CYAN + (135,), 1)

    # Corner brackets and a compass cross.
    for x, y, sx, sy in ((36, 36, 1, 1), (size - 36, 36, -1, 1),
                         (36, size - 36, 1, -1), (size - 36, size - 36, -1, -1)):
        d.line([(x, y), (x + sx * 54, y)], fill=CYAN + (120,), width=2)
        d.line([(x, y), (x, y + sy * 54)], fill=CYAN + (120,), width=2)
    d.ellipse((size - 132, 58, size - 58, 132), outline=CYAN + (70,), width=1)
    d.line([(size - 95, 58), (size - 95, 132)], fill=CYAN + (55,), width=1)
    d.line([(size - 132, 95), (size - 58, 95)], fill=CYAN + (55,), width=1)


def _title(layer: Image.Image, size: int) -> None:
    if not WORDMARK.exists():
        # Fallback if the wordmark render is missing: plain but legible.
        d = ImageDraw.Draw(layer)
        f = _sans(96)
        text = "SAILWORKS"
        tw = d.textlength(text, font=f)
        d.text(((size - tw) / 2, 92), text, font=f, fill=CREAM + (235,))
    else:
        word = Image.open(WORDMARK).convert("RGBA")
        # The wordmark was cut out of a larger title render. Remove any
        # leftover maroon/orange pixels from the word above it; the silver
        # letters and their black extrusion are unaffected.
        px = word.load()
        for wy in range(word.height):
            for wx in range(word.width):
                r, g, b, a = px[wx, wy]
                if a == 0:
                    continue
                if (r > 32 and g < 50 and b < 75) or (r > 110 and r - b > 65 and g > 45):
                    px[wx, wy] = (0, 0, 0, 0)
        width = int(size * 0.76)
        word = word.resize((width, int(word.height * width / word.width)), Image.LANCZOS)
        x = (size - word.width) // 2
        y = int(size * 0.075)
        alpha = word.getchannel("A")
        shadow = Image.new("RGBA", word.size, (0, 0, 0, 0))
        shadow.putalpha(alpha.point(lambda v: int(v * 0.55)))
        shadow = shadow.filter(ImageFilter.GaussianBlur(14))
        layer.alpha_composite(shadow, (x, y + 10))
        glow = Image.new("RGBA", word.size, CYAN_BRIGHT + (0,))
        glow.putalpha(alpha.point(lambda v: int(v * 0.30)))
        glow = glow.filter(ImageFilter.GaussianBlur(24))
        layer.alpha_composite(glow, (x, y))
        layer.alpha_composite(word, (x, y))

    d = ImageDraw.Draw(layer)
    subtitle = "FOR CREATE: AERONAUTICS"
    f = _sans(25)
    tw = sum(d.textlength(ch, font=f) + 3 for ch in subtitle) - 3
    _spaced(d, (int((size - tw) / 2), int(size * 0.245)), subtitle,
            f, CREAM + (215,), 3)
    small = "1.21.1  •  NEOFORGE  •  ADDON"
    f2 = _mono(15)
    tw2 = sum(d.textlength(ch, font=f2) + 2 for ch in small) - 2
    _spaced(d, (int((size - tw2) / 2), int(size * 0.285)), small,
            f2, CYAN + (175,), 2)


def _subject(layer: Image.Image, size: int, item_path: Path,
             scale: float, resample: str, label_text: str) -> None:
    item = Image.open(item_path).convert("RGBA")
    bbox = item.getbbox()
    if bbox:
        item = item.crop(bbox)
    target = int(size * scale)
    resample_filter = Image.NEAREST if resample == "nearest" else Image.LANCZOS
    item = item.resize((target, int(target * item.height / item.width)), resample_filter)

    cx, cy = size // 2, int(size * 0.635)
    r = int(size * 0.175)
    d = ImageDraw.Draw(layer)

    # Backing plate: blueprint specimen circle with a brass inner ring.
    d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=(9, 37, 58, 225),
              outline=CYAN + (210,), width=3)
    d.ellipse((cx - r + 12, cy - r + 12, cx + r - 12, cy + r - 12),
              outline=BRASS + (150,), width=1)
    for angle in range(0, 360, 15):
        a = math.radians(angle)
        d.line([(cx + math.cos(a) * (r + 8), cy + math.sin(a) * (r + 8)),
                (cx + math.cos(a) * (r + 16), cy + math.sin(a) * (r + 16))],
               fill=CYAN + (110,), width=1)
    d.line([(cx - r - 26, cy), (cx + r + 26, cy)], fill=CYAN + (70,), width=1)
    d.line([(cx, cy - r - 26), (cx, cy + r + 26)], fill=CYAN + (70,), width=1)

    # Shadow and cyan rim glow, then the item.
    alpha = item.getchannel("A")
    shadow = Image.new("RGBA", item.size, (0, 0, 0, 0))
    shadow.putalpha(alpha.point(lambda v: int(v * 0.55)))
    shadow = shadow.filter(ImageFilter.GaussianBlur(14))
    layer.alpha_composite(shadow, (cx - item.width // 2 + 6, cy - item.height // 2 + 18))
    glow = Image.new("RGBA", item.size, CYAN_BRIGHT + (0,))
    glow.putalpha(alpha.point(lambda v: int(v * 0.30)))
    glow = glow.filter(ImageFilter.GaussianBlur(22))
    layer.alpha_composite(glow, (cx - item.width // 2, cy - item.height // 2))
    layer.alpha_composite(item, (cx - item.width // 2, cy - item.height // 2))

    # Leader line and label under the specimen.
    label_y = cy + r + 6
    d.line([(cx, cy + r + 2), (cx, label_y)], fill=CYAN + (150,), width=1)
    d.ellipse((cx - 4, label_y - 4, cx + 4, label_y + 4),
              fill=CYAN_BRIGHT + (200,))
    label = label_text
    f = _mono(17)
    tw = sum(d.textlength(ch, font=f) + 2 for ch in label) - 2
    _spaced(d, (int((size - tw) / 2), label_y + 6), label,
            f, CREAM + (200,), 2)


def _title_block(layer: Image.Image, size: int, subject: str) -> None:
    d = ImageDraw.Draw(layer)
    x0, x1 = int(size * 0.06), int(size * 0.94)
    y0, y1 = int(size * 0.855), int(size * 0.945)
    d.rectangle((x0, y0, x1, y1), outline=CYAN + (150,), width=2)
    d.line([(x0, y0 + 30), (x1, y0 + 30)], fill=CYAN + (90,), width=1)
    d.line([(x0 + (x1 - x0) // 2, y0), (x0 + (x1 - x0) // 2, y1)],
           fill=CYAN + (60,), width=1)
    d.line([(x0, y0 - 5), (x1, y0 - 5)], fill=BRASS + (170,), width=2)
    for x in (x0, x1):
        d.rectangle((x - 4, y0 - 9, x + 4, y0 - 1), fill=BRASS + (190,))

    f = _mono(19)
    d.text((x0 + 14, y0 + 6), "SAILWORKS", font=f, fill=CREAM + (225,))
    d.text((x0 + 14, y0 + 42), "BLUEPRINT  /  REV A", font=f, fill=CYAN + (175,))
    right = f"SCHEMATIC 01  /  {subject}"
    d.text((x0 + (x1 - x0) // 2 + 14, y0 + 6), right, font=f, fill=CREAM + (210,))
    d.text((x0 + (x1 - x0) // 2 + 14, y0 + 42), "1.21.1  NEOFORGE",
           font=f, fill=CYAN + (175,))


def _finish(layer: Image.Image, size: int) -> Image.Image:
    """Noise, vignette and a thin inner frame."""
    noise = Image.effect_noise((size, size), 22).convert("L")
    noise_layer = Image.new("RGBA", (size, size), (255, 255, 255, 0))
    noise_layer.putalpha(noise.point(lambda v: int(v * 0.07)))
    layer = Image.alpha_composite(layer, noise_layer)

    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse((size * 0.02, size * 0.02, size * 0.98, size * 0.98),
                                 fill=255)
    mask = mask.filter(ImageFilter.GaussianBlur(size // 9))
    mask = ImageChops.invert(mask)
    vig = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    vig.putalpha(mask.point(lambda v: int(v * 0.55)))
    layer = Image.alpha_composite(layer, vig)

    d = ImageDraw.Draw(layer)
    d.rectangle((22, 22, size - 22, size - 22), outline=CYAN + (80,), width=1)
    return layer


def build(item_path: Path, scale: float, resample: str,
          label_text: str, subject: str) -> Image.Image:
    size = 1024
    canvas = _radial_background(size)
    grid = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    _grid(grid, size)
    canvas = Image.alpha_composite(canvas, grid)
    schematic = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    _schematic(schematic, size)
    canvas = Image.alpha_composite(canvas, schematic)
    title = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    _title(title, size)
    canvas = Image.alpha_composite(canvas, title)
    subject_layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    _subject(subject_layer, size, item_path, scale, resample, label_text)
    canvas = Image.alpha_composite(canvas, subject_layer)
    block = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    _title_block(block, size, subject)
    canvas = Image.alpha_composite(canvas, block)
    return _finish(canvas, size)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--item", type=Path, default=DEFAULT_ITEM,
                        help="16x16 item texture used as the temporary hero")
    parser.add_argument("--out", type=Path, default=ART,
                        help="output directory")
    parser.add_argument("--scale", type=float, default=0.30,
                        help="hero width as a fraction of the canvas (0.30 item, 0.45 rig)")
    parser.add_argument("--resample", choices=("auto", "nearest", "lanczos"), default="auto",
                        help="auto = nearest for pixel art, lanczos for a 3D render")
    parser.add_argument("--label", default="SAIL LINK  /  ITEM STUDY 01",
                        help="text under the specimen")
    parser.add_argument("--subject", default="SAIL LINK",
                        help="subject name in the title block")
    args = parser.parse_args()
    random.seed(7)

    resample = args.resample
    if resample == "auto":
        resample = "nearest" if Image.open(args.item).width <= 64 else "lanczos"

    args.out.mkdir(parents=True, exist_ok=True)
    master = build(args.item, args.scale, resample, args.label, args.subject)
    master.save(args.out / OUT_MASTER.name)
    small = master.resize((512, 512), Image.LANCZOS)
    small.save(args.out / OUT_SMALL.name)
    print(f"wrote {args.out / OUT_MASTER.name} and {args.out / OUT_SMALL.name}")


if __name__ == "__main__":
    main()

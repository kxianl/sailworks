"""Render the project icon as a plain blueprint plate.

The look the project wants to keep from the earlier draft is the
blueprint itself: graph-paper grid, a drafting frame with ruler ticks,
deep navy paper, one object on top. Everything that made the first
version busy (ghost gear, sail elevation, labels, specimen circle,
title block, wordmark) is gone, so the object still reads at 256 px --
which is the size the store list actually shows.

No AI, no external assets: the grid and frame are drawn with Pillow and
the hero is the mod's own texture (or a transparent 3D render later).

The icon is generated at each output size natively rather than downscaled
from 1024: a 1 px grid line drawn at 1024 and resampled to 256 fades to
roughly a quarter of a pixel and disappears. Native sizes keep the grid
crisp.

Usage:
    python scripts/gen_thumbnail.py
    python scripts/gen_thumbnail.py --item art/rig_render.png --scale 0.5 --resample lanczos

Units: all geometry is a fraction of the square canvas edge, so the same
numbers hold at 1024, 512 and 256. The grid step is size/32 (32 px at
1024) with a major line every fourth step (128 px at 1024); those are
uncalibrated drafting-paper proportions, tuned only by eye.
"""

from __future__ import annotations

import argparse
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
ART = ROOT / "art"
DEFAULT_ITEM = ROOT / "src/main/resources/assets/sailworks/textures/item/sail_link.png"

# Blueprint palette. The paper stays dark navy so the icon also sits on
# light store themes; the grid carries the "blueprint" reading.
NAVY = (7, 26, 43)
NAVY_LIGHT = (18, 62, 92)
GRID_MINOR = (46, 110, 146)
GRID_MAJOR = (74, 154, 194)
CYAN = (79, 163, 199)
CYAN_BRIGHT = (111, 208, 255)
BRASS_SHADOW = (92, 58, 24, 255)

# Grid proportions: 32 squares across, majors every 4th line.
GRID_CELLS = 32
GRID_MAJOR_EVERY = 4


def _radial_background(size: int) -> Image.Image:
    """Navy paper, lighter in the middle so the hero has a light pool."""
    base = Image.new("RGBA", (size, size), NAVY + (255,))
    # Pillow has no radial gradient; a big blurred ellipse is cheap and smooth.
    glow = Image.new("L", (size, size), 0)
    ImageDraw.Draw(glow).ellipse(
        (-size * 0.12, -size * 0.18, size * 1.12, size * 1.08), fill=255)
    glow = glow.filter(ImageFilter.GaussianBlur(max(8, size // 7)))
    tint = Image.new("RGBA", (size, size), NAVY_LIGHT + (255,))
    tint.putalpha(glow.point(lambda v: int(v * 0.60)))
    return Image.alpha_composite(base, tint)


def _grid(layer: Image.Image, size: int) -> None:
    """Graph-paper grid; alpha rises as the canvas shrinks so it survives."""
    d = ImageDraw.Draw(layer)
    step = max(6, size // GRID_CELLS)
    # At 256 the minor lines are 8 px apart, so they need more contrast
    # than at 1024 to stay visible without turning into a solid tint.
    # The grid is the point of this icon, so it is deliberately stronger
    # than drafting-paper realism would be.
    minor_alpha = 95 if size <= 320 else (85 if size <= 640 else 72)
    major_alpha = 150 if size <= 320 else (135 if size <= 640 else 112)
    for pos in range(0, size + 1, step):
        major = (pos // step) % GRID_MAJOR_EVERY == 0
        colour = GRID_MAJOR if major else GRID_MINOR
        alpha = major_alpha if major else minor_alpha
        d.line([(pos, 0), (pos, size)], fill=colour + (alpha,), width=1)
        d.line([(0, pos), (size, pos)], fill=colour + (alpha,), width=1)


def _frame(layer: Image.Image, size: int) -> None:
    """Drafting-sheet frame, corner brackets and ruler ticks on all edges."""
    d = ImageDraw.Draw(layer)
    inset = int(size * 0.045)
    x0, y0, x1, y1 = inset, inset, size - inset, size - inset
    d.rectangle((x0, y0, x1, y1), outline=CYAN + (130,), width=1)

    # Corner brackets: 7% of the edge, never thinner than 2 px.
    arm = int(size * 0.07)
    w = max(2, size // 400)
    for cx, cy, sx, sy in ((x0, y0, 1, 1), (x1, y0, -1, 1),
                           (x0, y1, 1, -1), (x1, y1, -1, -1)):
        d.line([(cx, cy), (cx + sx * arm, cy)], fill=CYAN + (170,), width=w)
        d.line([(cx, cy), (cx, cy + sy * arm)], fill=CYAN + (170,), width=w)

    # Ruler ticks at every major grid line, pointing into the sheet.
    step = max(6, size // GRID_CELLS)
    tick = max(3, size // 110)
    for pos in range(0, size + 1, step * GRID_MAJOR_EVERY):
        d.line([(pos, y0), (pos, y0 + tick)], fill=CYAN + (105,), width=1)
        d.line([(pos, y1), (pos, y1 - tick)], fill=CYAN + (105,), width=1)
        d.line([(x0, pos), (x0 + tick, pos)], fill=CYAN + (105,), width=1)
        d.line([(x1, pos), (x1 - tick, pos)], fill=CYAN + (105,), width=1)


def _extrude(item: Image.Image, depth: int) -> Image.Image:
    """A small pixel extrusion so a flat item still reads as a 3D object."""
    if depth <= 0:
        return item
    out = Image.new("RGBA", (item.width + depth, item.height + depth), (0, 0, 0, 0))
    alpha = item.getchannel("A")
    side = Image.new("RGBA", item.size, BRASS_SHADOW)
    side.putalpha(alpha.point(lambda v: int(v * 0.92)))
    for offset in range(depth, 0, -1):
        out.alpha_composite(side, (offset, offset))
    out.alpha_composite(item, (0, 0))
    return out


def _hero(layer: Image.Image, size: int, item_path: Path, scale: float,
          resample: str) -> None:
    item = Image.open(item_path).convert("RGBA")
    bbox = item.getbbox()
    if bbox:
        item = item.crop(bbox)
    target = int(size * scale)
    resample_filter = Image.NEAREST if resample == "nearest" else Image.LANCZOS
    item = item.resize((target, int(target * item.height / item.width)), resample_filter)
    item = _extrude(item, max(3, target // 40))

    cx, cy = size // 2, size // 2
    ox, oy = cx - item.width // 2, cy - item.height // 2

    alpha = item.getchannel("A")
    shadow = Image.new("RGBA", item.size, (0, 0, 0, 0))
    shadow.putalpha(alpha.point(lambda v: int(v * 0.60)))
    shadow = shadow.filter(ImageFilter.GaussianBlur(max(8, size // 45)))
    layer.alpha_composite(shadow, (ox, oy + int(size * 0.03)))

    glow = Image.new("RGBA", item.size, CYAN_BRIGHT + (0,))
    glow.putalpha(alpha.point(lambda v: int(v * 0.28)))
    glow = glow.filter(ImageFilter.GaussianBlur(max(10, size // 30)))
    layer.alpha_composite(glow, (ox, oy))

    layer.alpha_composite(item, (ox, oy))


def _finish(img: Image.Image, size: int) -> Image.Image:
    """Grain, vignette and a hairline inner border."""
    noise = Image.effect_noise((size, size), 20).convert("L")
    grain = Image.new("RGBA", (size, size), (255, 255, 255, 0))
    grain.putalpha(noise.point(lambda v: int(v * 0.06)))
    img = Image.alpha_composite(img, grain)

    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse((size * 0.02, size * 0.02,
                                  size * 0.98, size * 0.98), fill=255)
    mask = mask.filter(ImageFilter.GaussianBlur(size // 9))
    mask = ImageChops.invert(mask)
    vig = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    vig.putalpha(mask.point(lambda v: int(v * 0.38)))
    return Image.alpha_composite(img, vig)


def build(item_path: Path, size: int, scale: float, resample: str) -> Image.Image:
    canvas = _radial_background(size)
    overlay = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    _grid(overlay, size)
    _frame(overlay, size)
    canvas = Image.alpha_composite(canvas, overlay)

    hero = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    _hero(hero, size, item_path, scale, resample)
    canvas = Image.alpha_composite(canvas, hero)
    return _finish(canvas, size)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--item", type=Path, default=DEFAULT_ITEM,
                        help="hero texture or transparent render")
    parser.add_argument("--out", type=Path, default=ART,
                        help="output directory")
    parser.add_argument("--scale", type=float, default=0.50,
                        help="hero width as a fraction of the canvas")
    parser.add_argument("--resample", choices=("auto", "nearest", "lanczos"), default="auto",
                        help="auto = nearest for pixel art, lanczos for a 3D render")
    args = parser.parse_args()

    resample = args.resample
    if resample == "auto":
        resample = "nearest" if Image.open(args.item).width <= 64 else "lanczos"

    args.out.mkdir(parents=True, exist_ok=True)
    for size in (1024, 512, 256):
        icon = build(args.item, size, args.scale, resample)
        path = args.out / f"sailworks_icon_{size}.png"
        icon.save(path)
        print(f"wrote {path}")


if __name__ == "__main__":
    main()

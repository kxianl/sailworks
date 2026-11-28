"""Render a Create-addon style medallion icon from a local item texture.

The popular Create addon icons are simple: one hero object on a blue
radial medallion with a steel rim, no text, transparent outside the
circle. The name lives on the store page, not in the icon.

This script draws that medallion with Pillow. The default hero is the
mod's own 16x16 Sail Link texture, extruded a little so it reads as an
object instead of a flat sprite; once the 3D rig render exists, pass
--item and, if it is a render, --resample lanczos.

Usage:
    python scripts/gen_thumbnail.py
    python scripts/gen_thumbnail.py --item art/rig_render.png --resample lanczos --scale 0.58
"""

from __future__ import annotations

import argparse
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
ART = ROOT / "art"
DEFAULT_ITEM = ROOT / "src/main/resources/assets/sailworks/textures/item/sail_link.png"

# Medallion palette: deep blue disc, steel rim, brass hero.
DISC_LIGHT = (43, 108, 147)
DISC_DARK = (8, 30, 47)
RIM_LIGHT = (215, 225, 232)
RIM_DARK = (18, 29, 39)
RIM_INNER = (122, 154, 176)
BRASS_SHADOW = (92, 58, 24, 255)


def _lerp(a, b, t: float):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def _disc(size: int) -> tuple[Image.Image, Image.Image]:
    """Blue radial disc with a top-left highlight; returns (disc, mask)."""
    cx = cy = size // 2
    radius = int(size * 0.42)
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).ellipse((cx - radius, cy - radius, cx + radius, cy + radius),
                                 fill=255)

    disc = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(disc)
    for r in range(radius, 0, -1):
        t = r / radius
        colour = _lerp(DISC_LIGHT, DISC_DARK, t ** 0.85)
        d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=colour + (255,))

    # Soft highlight near the upper-left, clipped by the disc mask.
    highlight = Image.new("L", (size, size), 0)
    hd = ImageDraw.Draw(highlight)
    hd.ellipse((cx - int(size * 0.30), cy - int(size * 0.38),
                cx + int(size * 0.12), cy + int(size * 0.04)), fill=150)
    highlight = highlight.filter(ImageFilter.GaussianBlur(size // 12))
    glow = Image.new("RGBA", (size, size), (160, 220, 245, 0))
    glow.putalpha(highlight)
    disc = Image.alpha_composite(disc, glow)

    # Inner vignette at the lower edge.
    shade = Image.new("L", (size, size), 0)
    ImageDraw.Draw(shade).ellipse(
        (cx - radius, cy - radius + int(size * 0.04),
         cx + radius, cy + radius + int(size * 0.04)), fill=255)
    shade = shade.filter(ImageFilter.GaussianBlur(size // 10))
    shade = Image.eval(shade, lambda v: 255 - v)
    edge = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    edge.putalpha(shade.point(lambda v: int(v * 0.35)))
    disc = Image.alpha_composite(disc, edge)

    # Keep only the disc.
    clipped = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    clipped.paste(disc, (0, 0), mask)
    return clipped, mask


def _rim(layer: Image.Image, size: int) -> None:
    cx = cy = size // 2
    radius = int(size * 0.42)
    d = ImageDraw.Draw(layer)
    d.ellipse((cx - radius - 10, cy - radius - 10,
               cx + radius + 10, cy + radius + 10),
              outline=RIM_DARK + (255,), width=4)
    d.ellipse((cx - radius - 6, cy - radius - 6,
               cx + radius + 6, cy + radius + 6),
              outline=RIM_LIGHT + (255,), width=7)
    d.ellipse((cx - radius - 2, cy - radius - 2,
               cx + radius + 2, cy + radius + 2),
              outline=RIM_INNER + (255,), width=2)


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
    item = _extrude(item, max(4, int(target * 0.025)))

    cx, cy = size // 2, int(size * 0.50)
    ox, oy = cx - item.width // 2, cy - item.height // 2

    alpha = item.getchannel("A")
    shadow = Image.new("RGBA", item.size, (0, 0, 0, 0))
    shadow.putalpha(alpha.point(lambda v: int(v * 0.60)))
    shadow = shadow.filter(ImageFilter.GaussianBlur(max(10, size // 45)))
    layer.alpha_composite(shadow, (ox, oy + int(size * 0.035)))

    glow = Image.new("RGBA", item.size, (150, 220, 255, 0))
    glow.putalpha(alpha.point(lambda v: int(v * 0.28)))
    glow = glow.filter(ImageFilter.GaussianBlur(max(14, size // 30)))
    layer.alpha_composite(glow, (ox, oy))

    layer.alpha_composite(item, (ox, oy))


def build(item_path: Path, size: int, scale: float, resample: str) -> Image.Image:
    disc, _mask = _disc(size)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.alpha_composite(disc)
    _rim(canvas, size)
    hero = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    _hero(hero, size, item_path, scale, resample)
    # Clip the hero to the disc so a large item cannot spill over the rim.
    cx = cy = size // 2
    radius = int(size * 0.42) - 6
    clip = Image.new("L", (size, size), 0)
    ImageDraw.Draw(clip).ellipse((cx - radius, cy - radius, cx + radius, cy + radius),
                                 fill=255)
    clipped = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    clipped.paste(hero, (0, 0), clip)
    # Keep the rim above the clipped hero.
    canvas.alpha_composite(clipped)
    _rim(canvas, size)
    return canvas


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--item", type=Path, default=DEFAULT_ITEM,
                        help="hero texture or transparent render")
    parser.add_argument("--out", type=Path, default=ART,
                        help="output directory")
    parser.add_argument("--scale", type=float, default=0.54,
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

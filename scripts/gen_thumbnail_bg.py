"""Render the icon background alone, modelled on published Create addon icons.

This is the "background first" step: no subject, no text. It reproduces the
structure shared by the Modrinth icons of Create: Steam 'n' Rails, Create:
Connected, Create: Big Cannons, Create: Aeronautics, Create: Deco and
Create: Crafts & Additions:

  * one circular disc that fills the icon, transparent outside;
  * a soft blue gradient, bright near the middle and deeper toward the rim,
    with the upper half a touch lighter;
  * a very low-contrast grid as the only "blueprint" cue -- in the reference
    icons it reads as a wide faint light band with a thin darker seam on the
    cell boundary, not as fine graph paper;
  * no frame, no corner marks, no text.

What was measured from the references (Steam 'n' Rails 1080x1080 upload and
Create: Connected 500x500 upload -- the full-size icons behind the 96 px
store thumbnails):

  * disc radius ~0.49 of the canvas (Steam 'n' Rails: 527.5 px at 1080);
  * paper runs from about #2C5C8C at the rim to #6CB2E2 in the bright band
    for Steam 'n' Rails; Create: Connected uses a lighter periwinkle variant
    around #7594EE. This script uses the Steam 'n' Rails family; the palette
    constants are the only thing to change for the other;
  * the cell boundary sits ~0.3-0.33 of the canvas in from the edge, so the
    grid is 3 cells across, the seam is ~1-2 % of the canvas wide and the
    contrast is under ~10 luminance steps: it is texture, not structure.

The gradient is computed with numpy instead of nested Pillow ellipses: a
filled-ellipse loop is O(radius^3) in pixel work and takes minutes at 2048,
while the same formula on a coordinate grid is a handful of array ops and
gives an antialiased rim for free.

Usage:
    python scripts/gen_thumbnail_bg.py
    python scripts/gen_thumbnail_bg.py --out art --sizes 1024 512 256

Output: art/thumbnail_bg_{size}.png. The subject is added later by the icon
composer; this file only decides the paper.
"""

from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
ART = ROOT / "art"

# Disc geometry: radius as a fraction of the canvas edge (reference: 0.488).
DISC_RADIUS = 0.488

# Paper palette, Steam 'n' Rails family.
CENTRE = (108, 178, 226)
RIM = (44, 92, 140)
# Vertical falloff toward the bottom of the disc (fraction of brightness).
BOTTOM_FALLOFF = 0.14

# Grid: 3 cells across the disc, a wide faint light band plus a thin seam.
GRID_CELLS = 3
BAND_HALF_WIDTH = 0.055   # half width of the light band, fraction of size
BAND_ALPHA = 42           # light band peak, 0-255
SEAM_WIDTH = 0.004        # dark seam, fraction of size
SEAM_ALPHA = 34

# Rim shading: a few dark rings just inside the edge, then blurred.
RIM_RINGS = 10
RIM_RING_STEP = 0.004     # fraction of size between rings
RIM_ALPHA = 34


def _disc(size: int) -> Image.Image:
    """Radial gradient with an antialiased edge, transparent outside."""
    yy, xx = np.mgrid[0:size, 0:size].astype(np.float32)
    c = size / 2.0
    radius = size * DISC_RADIUS
    r = np.hypot(xx + 0.5 - c, yy + 0.5 - c) / radius

    t = np.clip(r, 0.0, 1.0)
    f = (t * t * (3.0 - 2.0 * t)) ** 0.85
    centre = np.array(CENTRE, np.float32)
    rim = np.array(RIM, np.float32)
    rgb = centre[None, None, :] + (rim - centre)[None, None, :] * f[..., None]

    # Upper half stays lighter, matching the reference light source.
    rgb *= (1.0 - BOTTOM_FALLOFF * (yy / max(1, size - 1)))[..., None]

    # One-pixel antialiased rim.
    edge = np.clip((1.0 - r) * radius + 0.5, 0.0, 1.0)
    rgba = np.dstack([np.clip(rgb, 0, 255).astype(np.uint8),
                      (edge * 255.0).astype(np.uint8)])
    return Image.fromarray(rgba, "RGBA")


def _band(size: int) -> Image.Image:
    """Wide faint light band with a thin dark seam, as a tileable strip."""
    half = max(2, int(size * BAND_HALF_WIDTH))
    width = half * 2 + 1
    prof = np.zeros(width, np.float32)
    xs = np.arange(width, dtype=np.float32)
    dist = np.abs(xs - half) / half
    prof[:] = np.clip(1.0 - dist, 0.0, 1.0) ** 1.4
    strip = Image.new("RGBA", (width, 1), (210, 240, 255, 255))
    alpha = (prof * BAND_ALPHA).astype(np.uint8)[None, :]
    strip.putalpha(Image.fromarray(alpha, "L"))
    return strip.resize((width, size), Image.BILINEAR)


def _grid(size: int) -> Image.Image:
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    strip_v = _band(size)
    strip_h = strip_v.rotate(90, expand=True)
    half = strip_v.width // 2
    seam = max(1, int(size * SEAM_WIDTH))
    d = ImageDraw.Draw(layer)
    for i in range(1, GRID_CELLS):
        p = int(size * i / GRID_CELLS)
        layer.alpha_composite(strip_v, (p - half, 0))
        layer.alpha_composite(strip_h, (0, p - half))
        left = p - seam // 2
        d.rectangle((left, 0, left + seam - 1, size - 1),
                    fill=(14, 42, 70, SEAM_ALPHA))
        d.rectangle((0, left, size - 1, left + seam - 1),
                    fill=(14, 42, 70, SEAM_ALPHA))
    return layer


def _rim(size: int) -> Image.Image:
    """Soft dark edge so the disc reads as a lit sphere, like the references."""
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    c = size / 2.0
    radius = size * DISC_RADIUS
    d = ImageDraw.Draw(layer)
    for i in range(RIM_RINGS):
        r = radius - i * (size * RIM_RING_STEP)
        a = int(RIM_ALPHA * (1 - i / RIM_RINGS) ** 1.5)
        d.ellipse((c - r, c - r, c + r, c + r),
                  outline=(8, 26, 44, a), width=max(1, int(size * 0.006)))
    return layer.filter(ImageFilter.GaussianBlur(size * 0.004))


def render(size: int) -> Image.Image:
    disc = _disc(size)
    mask = disc.getchannel("A")

    ink = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ink.alpha_composite(_grid(size))
    ink.alpha_composite(_rim(size))

    clipped = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    clipped.paste(ink, (0, 0), mask)

    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.alpha_composite(disc)
    canvas.alpha_composite(clipped)
    return canvas


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=ART, help="output directory")
    parser.add_argument("--sizes", type=int, nargs="+", default=[1024, 512, 256],
                        help="output sizes; each is rendered natively")
    args = parser.parse_args()

    args.out.mkdir(parents=True, exist_ok=True)
    for size in args.sizes:
        img = render(size)
        path = args.out / f"thumbnail_bg_{size}.png"
        img.save(path)
        print(f"wrote {path}")


if __name__ == "__main__":
    main()

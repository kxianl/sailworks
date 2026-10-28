"""Generate the sail cloth texture.

Pure standard library so it runs anywhere Python 3 does; the output is
deterministic, so regenerating the PNG never produces a diff unless the
generator itself changed.

Usage: python scripts/gen_sail_texture.py
Writes: src/main/resources/assets/sailworks/textures/block/sail_cloth.png

The renderer repeats this texture once per block along the yard and once per
block away from it, so one 32x32 tile has to read as cloth at 1/16 block per
pixel and still tile seamlessly: every pattern below is periodic in 32.
"""

import struct
import zlib
from pathlib import Path

SIZE = 32

BASE = (232, 224, 202)
SEAM = 34          # how much darker the panel seam is
SEAM_WIDTH = 1
SEAM_PERIOD = 16   # one seam every half tile, i.e. every half block
WEAVE = 6          # +/- per-pixel weave, in colour steps


def noise(x: int, y: int) -> int:
    """Cheap deterministic hash in [-4, 4]; stable across runs and platforms."""
    h = (x * 374761393 + y * 668265263) & 0xFFFFFFFF
    h = (h ^ (h >> 13)) * 1274126177 & 0xFFFFFFFF
    return (h >> 16) % 9 - 4


def weave(x: int, y: int) -> int:
    """Plain weave: raised warp threads on even columns, weft on even rows.

    Two-pixel period in both directions, so the pattern is periodic in 32 and
    the tile repeats without a visible break. The contrast is deliberately
    modest per step but large enough to survive the small on-screen size.
    """
    warp = WEAVE if (x % 2) == 0 else -WEAVE
    # The weft is mostly hidden behind the warp, so it gets a much smaller
    # swing: equal swings read as a picnic check, not as canvas.
    weft = 2 if (y % 2) == 0 else -2
    return warp + weft


def is_seam(x: int) -> bool:
    return (x % SEAM_PERIOD) < SEAM_WIDTH


def pixel(x: int, y: int) -> tuple[int, int, int]:
    value = BASE
    # Per-thread variation, not per-pixel: per-pixel noise reads as static
    # rather than as fibre.
    shade = noise(x // 2, y // 2) + weave(x, y)
    # Seams also get a one-pixel highlight on their right, which is what makes
    # a flat stripe read as a fold rather than a stain.
    if is_seam(x):
        shade -= SEAM
    elif is_seam(x - 1):
        shade += 10
    # A gentle vertical gradient keeps large sails from looking like a solid
    # colour under flat lighting.
    shade += (y * 6) // SIZE - 3
    return tuple(max(0, min(255, c + shade)) for c in value)


def chunk(kind: bytes, data: bytes) -> bytes:
    return (struct.pack(">I", len(data)) + kind + data
            + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF))


def main() -> None:
    rows = bytearray()
    for y in range(SIZE):
        rows.append(0)  # filter type 0 (None)
        for x in range(SIZE):
            rows.extend(pixel(x, y))

    header = struct.pack(">IIBBBBB", SIZE, SIZE, 8, 2, 0, 0, 0)
    png = (b"\x89PNG\r\n\x1a\n"
           + chunk(b"IHDR", header)
           + chunk(b"IDAT", zlib.compress(bytes(rows), 9))
           + chunk(b"IEND", b""))

    out = Path(__file__).resolve().parent.parent / (
        "src/main/resources/assets/sailworks/textures/block/sail_cloth.png")
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(png)
    print(f"wrote {out} ({len(png)} bytes)")


if __name__ == "__main__":
    main()

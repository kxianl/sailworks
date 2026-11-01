"""Generate every texture this mod ships.

Pure standard library so it runs anywhere Python 3 does; the output is
deterministic, so regenerating the PNGs never produces a diff unless this
generator itself changed.

Usage: python scripts/gen_textures.py
Writes:
  src/main/resources/assets/sailworks/textures/block/sail_cloth.png
  src/main/resources/assets/sailworks/textures/block/sail_controller_side.png
  src/main/resources/assets/sailworks/textures/block/sail_controller_face.png
  src/main/resources/assets/sailworks/textures/block/sail_controller_arrow.png
  src/main/resources/assets/sailworks/textures/block/sail_controller_decor_side.png
  src/main/resources/assets/sailworks/textures/block/sail_controller_decor_face.png
  src/main/resources/assets/sailworks/textures/block/sail_mast.png
  src/main/resources/assets/sailworks/textures/item/sail_link.png

The cloth tile is 32x32 and repeats once per two blocks in both directions, so
every pattern in it must be periodic in 32. The rest are ordinary 16x16
block/item textures.
"""

import math
import struct
import zlib
from pathlib import Path

ASSETS = Path(__file__).resolve().parent.parent / "src/main/resources/assets/sailworks/textures"

# ---------------------------------------------------------------------------
# Cloth
# ---------------------------------------------------------------------------

CLOTH_SIZE = 32

CLOTH_BASE = (232, 224, 202)
CLOTH_SEAM = 34          # how much darker the panel seam is
CLOTH_SEAM_WIDTH = 1
CLOTH_SEAM_PERIOD = 16   # one seam every half tile, i.e. every half block
CLOTH_WEAVE = 6          # +/- per-pixel weave, in colour steps


def noise(x: int, y: int) -> int:
    """Cheap deterministic hash in [-4, 4]; stable across runs and platforms."""
    h = (x * 374761393 + y * 668265263) & 0xFFFFFFFF
    h = (h ^ (h >> 13)) * 1274126177 & 0xFFFFFFFF
    return (h >> 16) % 9 - 4


def cloth_weave(x: int, y: int) -> int:
    """Plain weave: raised warp threads on even columns, weft on even rows.

    Two-pixel period in both directions, so the pattern is periodic in 32 and
    the tile repeats without a visible break. The contrast is deliberately
    modest per step but large enough to survive the small on-screen size.
    """
    warp = CLOTH_WEAVE if (x % 2) == 0 else -CLOTH_WEAVE
    # The weft is mostly hidden behind the warp, so it gets a much smaller
    # swing: equal swings read as a picnic check, not as canvas.
    weft = 2 if (y % 2) == 0 else -2
    return warp + weft


def cloth_seam(x: int) -> bool:
    return (x % CLOTH_SEAM_PERIOD) < CLOTH_SEAM_WIDTH


def cloth_pixel(x: int, y: int) -> tuple[int, int, int]:
    # Per-thread variation, not per-pixel: per-pixel noise reads as static
    # rather than as fibre.
    shade = noise(x // 2, y // 2) + cloth_weave(x, y)
    # Seams also get a one-pixel highlight on their right, which is what makes
    # a flat stripe read as a fold rather than a stain.
    if cloth_seam(x):
        shade -= CLOTH_SEAM
    elif cloth_seam(x - 1):
        shade += 10
    # A gentle vertical gradient keeps large sails from looking like a solid
    # colour under flat lighting.
    shade += (y * 6) // CLOTH_SIZE - 3
    return clamp(CLOTH_BASE, shade)


# ---------------------------------------------------------------------------
# Controller and link
# ---------------------------------------------------------------------------

WOOD = ((122, 92, 56), (130, 98, 60), (114, 86, 52), (126, 95, 58))
WOOD_SEAM = 38

IRON_LIGHT = (168, 170, 176)
IRON = (128, 130, 136)
IRON_DARK = (86, 88, 94)

BRASS_LIGHT = (232, 196, 104)
BRASS = (198, 156, 62)
BRASS_DARK = (140, 104, 34)

ROPE = (196, 170, 120)
ROPE_DARK = (150, 126, 84)

SOCKET = (36, 28, 20)


def clamp(rgb: tuple[int, int, int], shade: int = 0) -> tuple[int, int, int]:
    return tuple(max(0, min(255, channel + shade)) for channel in rgb)


def plank_pixel(x: int, y: int) -> tuple[int, int, int]:
    shade = noise(x // 2, y // 2)
    if x % 4 == 0:
        shade -= WOOD_SEAM
    return clamp(WOOD[(x // 4) % len(WOOD)], shade)


def controller_side_pixel(x: int, y: int) -> tuple[int, int, int]:
    # An iron collar across the block: it reads as a mast fitting from any
    # angle and makes the block distinguishable from plain planks.
    if 6 <= y <= 9:
        row = (IRON_LIGHT, IRON, IRON, IRON_DARK)[y - 6]
        return clamp(row, noise(x, y))
    return plank_pixel(x, y)


def controller_face_pixel(x: int, y: int) -> tuple[int, int, int]:
    """The shaft face: brass flange with a dark socket and four corner bolts.

    Used on both ends of the rotation axis, because the block accepts a shaft
    on either end. It marks "power goes in here", not a front: which way the
    sail bellies is shown by the arrows the block entity renderer draws on the
    other faces.
    """
    dx = x - 7.5
    dy = y - 7.5
    radius = math.hypot(dx, dy)

    if x in (1, 2, 13, 14) and y in (1, 2, 13, 14):
        return IRON_LIGHT if (x + y) % 2 == 0 else IRON_DARK

    # Concentric: socket, brass hub, wood, brass flange, wood.
    if radius < 2.0:
        return clamp(SOCKET, noise(x, y))
    if radius < 3.4:
        return clamp(BRASS if radius < 3.0 else BRASS_DARK, noise(x, y))
    if 5.4 <= radius < 6.9:
        return clamp(BRASS_LIGHT if radius >= 6.3 else BRASS, noise(x, y))

    return plank_pixel(x, y)


def controller_decor_side_pixel(x: int, y: int) -> tuple[int, int, int]:
    """Decorative controller side: planks lashed with rope, not an iron collar.

    The powered controller's iron band reads as a mast fitting with a shaft
    behind it. The rope lashing reads as "tied on", which is the distinction a
    player needs before placing the thing: this one is scenery.
    """
    if 6 <= y <= 9:
        row = (ROPE, ROPE, ROPE_DARK, ROPE_DARK)[y - 6]
        return clamp(row, noise(x, y))
    return plank_pixel(x, y)


def controller_decor_face_pixel(x: int, y: int) -> tuple[int, int, int]:
    """Decorative medallion: a closed brass boss, with no shaft socket.

    The powered face is a flange around a dark socket because a shaft goes in
    there. This one keeps the flange ring and the corner bolts but fills the hub
    solid, so it reads as ornament rather than as a place to attach power.
    """
    dx = x - 7.5
    dy = y - 7.5
    radius = math.hypot(dx, dy)

    if x in (1, 2, 13, 14) and y in (1, 2, 13, 14):
        return IRON_LIGHT if (x + y) % 2 == 0 else IRON_DARK

    if radius < 2.0:
        return clamp(BRASS_LIGHT, noise(x, y))
    if radius < 3.4:
        return clamp(BRASS if radius < 3.0 else BRASS_DARK, noise(x, y))
    if 5.4 <= radius < 6.9:
        return clamp(BRASS_LIGHT if radius >= 6.3 else BRASS, noise(x, y))

    return plank_pixel(x, y)


def marker_pixel(x: int, y: int) -> tuple[int, int, int]:
    """Flat brass swatch for the facing arrows.

    Every arrow vertex samples the centre of this tile (the arrow's shape is
    geometry, not texture), so the only job here is to be one brass colour with
    a little grain, matching the hub and bolts on the controller faces.
    """
    return clamp(BRASS, noise(x // 2, y // 2))


def mast_pixel(x: int, y: int) -> tuple[int, int, int]:
    """Mast head seen from above: a plank cap with a brass sheave and a slot.

    The slot is drawn as a dark band across the middle, the same axis the yard
    crosses on, so placing two mast heads in a row already reads as a topmast.
    """
    radius = math.hypot(x - 7.5, y - 7.5)
    if radius < 1.7:
        return clamp(SOCKET, noise(x, y))
    if radius < 2.5:
        return clamp(BRASS_DARK, noise(x, y))
    if radius < 4.1:
        # Highlight the upper-left arc so the sheave reads as a rounded drum
        # under the game's flat block lighting.
        return clamp(BRASS_LIGHT if x + y < 13 else BRASS, noise(x, y))
    if radius < 5.3:
        return clamp(IRON_DARK, noise(x, y))
    return plank_pixel(x, y)


def link_pixel(x: int, y: int):
    """A rope with a brass ring; returns None for transparent pixels."""
    # Rope runs corner to corner.
    if abs((x + y) - 15) < 0.7 and 2 <= x <= 12:
        return clamp(ROPE if (x + y) % 3 else ROPE_DARK) + (255,)

    # Ring at the top end.
    radius = math.hypot(x - 11.5, y - 4.5)
    if 2.2 <= radius < 3.7:
        return clamp(BRASS_LIGHT if radius > 3.2 else BRASS) + (255,)

    return None


# ---------------------------------------------------------------------------
# PNG output
# ---------------------------------------------------------------------------


def chunk(kind: bytes, data: bytes) -> bytes:
    return (struct.pack(">I", len(data)) + kind + data
            + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF))


def write_png(path: Path, rows: list[list[tuple[int, ...]]]) -> None:
    height = len(rows)
    width = len(rows[0])
    body = bytearray()
    for row in rows:
        body.append(0)  # filter type 0 (None)
        for pixel in row:
            body.extend(pixel)
    header = struct.pack(">IIBBBBB", width, height, 8, 6 if len(rows[0][0]) == 4 else 2, 0, 0, 0)
    png = (b"\x89PNG\r\n\x1a\n"
           + chunk(b"IHDR", header)
           + chunk(b"IDAT", zlib.compress(bytes(body), 9))
           + chunk(b"IEND", b""))
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(png)
    print(f"wrote {path} ({len(png)} bytes)")


def opaque(rows: list[list[tuple[int, int, int]]]) -> list[list[tuple[int, ...]]]:
    return [[pixel + (255,) for pixel in row] for row in rows]


def grid(size: int, pixel) -> list[list[tuple[int, int, int]]]:
    return [[pixel(x, y) for x in range(size)] for y in range(size)]


def main() -> None:
    write_png(ASSETS / "block/sail_cloth.png",
              opaque(grid(CLOTH_SIZE, cloth_pixel)))

    write_png(ASSETS / "block/sail_controller_side.png",
              opaque(grid(16, controller_side_pixel)))

    write_png(ASSETS / "block/sail_controller_face.png",
              opaque(grid(16, controller_face_pixel)))

    write_png(ASSETS / "block/sail_controller_arrow.png",
              opaque(grid(16, marker_pixel)))

    write_png(ASSETS / "block/sail_controller_decor_side.png",
              opaque(grid(16, controller_decor_side_pixel)))

    write_png(ASSETS / "block/sail_controller_decor_face.png",
              opaque(grid(16, controller_decor_face_pixel)))

    write_png(ASSETS / "block/sail_mast.png",
              opaque(grid(16, mast_pixel)))

    link = grid(16, lambda x, y: link_pixel(x, y) or (0, 0, 0, 0))
    write_png(ASSETS / "item/sail_link.png", link)


if __name__ == "__main__":
    main()

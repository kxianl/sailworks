"""Generate the Ponder schematic for Sailworks.

Ponder loads scenes from ``assets/<namespace>/ponder/<path>.nbt`` as a vanilla
structure template (see PonderSceneRegistry.loadSchematic). This script writes
that file from a small declarative block list, so the scene layout is diffable
instead of being a binary blob nobody can review.

Coordinates are structure-local and placed at the world origin by Ponder.
The scene is a 5x5 plank sampan with a stern mast in the x-y plane at z=0:

    deck      5x5 oak planks, y=0, x=0..4 and z=0..4
    mast      one vertical post at (2,1..4,0), two crossbars at y=5 and y=3
    controller (2,1,1) facing south, so the cloth bellies towards +z
    mast heads (0,5,0) and (4,5,0)      -> yard, length 4
    anchors    (0,3,0) and (4,3,0)
    controller block-entity data binds all four, at unfurl 1.0

The vertical post and the middle of both crossbars are decorative rigging
blocks (sail_mast / sail_anchor), not bound points. The sail's solid query
ignores every Sailworks rigging block, so the cloth is laced to the spar
instead of being routed around it.

The deck is scenery, not a physics body: Ponder renders a virtual static
level and cannot run Sable's simulation, so the deck only gives the sail the
context of a boat and makes the yard/anchor geometry easier to read.

The controller block entity is written with the same tags
SailControllerBlockEntity#write uses. Unfurl only affects the server value;
the scene also calls setPreviewUnfurl because the client's lerped value starts
at zero and Ponder does not run the server tick.

Usage: python scripts/gen_ponder_schematic.py [output.nbt]
"""

import gzip
import struct
import sys
from pathlib import Path

# Vanilla's 1.21.1 data version (1.21 = 3953, 1.21.1 = 3955). Structure
# templates use it for datafixing; an exact value keeps the file stable.
DATA_VERSION = 3955

TAG_END = 0
TAG_BYTE = 1
TAG_SHORT = 2
TAG_INT = 3
TAG_LONG = 4
TAG_FLOAT = 5
TAG_DOUBLE = 6
TAG_BYTE_ARRAY = 7
TAG_STRING = 8
TAG_LIST = 9
TAG_COMPOUND = 10


def _string(value):
    raw = value.encode("utf-8")
    return struct.pack(">H", len(raw)) + raw


def _payload(tag_type, value):
    if tag_type == TAG_BYTE:
        return struct.pack(">b", value)
    if tag_type == TAG_SHORT:
        return struct.pack(">h", value)
    if tag_type == TAG_INT:
        return struct.pack(">i", value)
    if tag_type == TAG_LONG:
        return struct.pack(">q", value)
    if tag_type == TAG_FLOAT:
        return struct.pack(">f", value)
    if tag_type == TAG_DOUBLE:
        return struct.pack(">d", value)
    if tag_type == TAG_STRING:
        return _string(value)
    if tag_type == TAG_BYTE_ARRAY:
        return struct.pack(">i", len(value)) + bytes(value)
    if tag_type == TAG_LIST:
        element_type, elements = value
        if not elements:
            return struct.pack(">bi", TAG_END, 0)
        return struct.pack(">bi", element_type, len(elements)) + b"".join(
            _payload(element_type, element) for element in elements
        )
    if tag_type == TAG_COMPOUND:
        out = b""
        for name, (child_type, child_value) in value.items():
            out += struct.pack(">b", child_type) + _string(name)
            out += _payload(child_type, child_value)
        return out + struct.pack(">b", TAG_END)
    raise ValueError(f"unsupported tag type {tag_type}")


def write_root(compound, path):
    body = _payload(TAG_COMPOUND, compound)
    raw = struct.pack(">b", TAG_COMPOUND) + _string("") + body
    with gzip.open(path, "wb") as handle:
        handle.write(raw)


def block_pos_long(x, y, z):
    """BlockPos.asLong: x and z are 26-bit signed-ish, y is 12-bit."""
    return ((x & 0x3FFFFFF) << 38) | ((z & 0x3FFFFFF) << 12) | (y & 0xFFF)


def int_list(*values):
    return (TAG_LIST, (TAG_INT, list(values)))


def long_list(values):
    return (TAG_LIST, (TAG_LONG, list(values)))


CONTROLLER = (2, 1, 1)
MASTS = [(0, 5, 0), (4, 5, 0)]
ANCHORS = [(0, 3, 0), (4, 3, 0)]

DECK_SIZE = 5


def deck_blocks():
    """The 5x5 plank deck. Scenery: Ponder cannot host a Sable body."""
    return [
        ("minecraft:oak_planks", {}, (x, 0, z), None)
        for z in range(DECK_SIZE)
        for x in range(DECK_SIZE)
    ]


def rigging_blocks():
    """Stern mast: one vertical post and two crossbars.

    The bound mast heads and anchors are the crossbar ends; the rest is
    decorative rigging. It uses Sailworks' own blocks because the cloth's
    solid query treats every rigging block as part of the spar, not as an
    obstacle to route around.
    """
    blocks = []
    # Vertical post at the middle of the stern edge, below the upper yard.
    for y in range(1, 5):
        blocks.append(("sailworks:sail_mast", {}, (2, y, 0), None))
    # Upper yard: both ends are bound mast heads, the middle is the same
    # rigging block so the beam reads as one piece.
    for x in range(DECK_SIZE):
        blocks.append(("sailworks:sail_mast", {}, (x, 5, 0), None))
    # Middle crossbar: the ends are the bound anchors, the middle is rigging.
    # x=2 is already the vertical post, so it is not emitted twice.
    for x in range(DECK_SIZE):
        if x in (0, 4):
            blocks.append(("sailworks:sail_anchor", {}, (x, 3, 0), None))
        elif x != 2:
            blocks.append(("sailworks:sail_mast", {}, (x, 3, 0), None))
    return blocks


# (block id, properties, pos, block-entity nbt)
BLOCKS = [
    # facing=south points the shaft along +z, and the cloth bellies towards +z.
    ("sailworks:sail_controller", {"facing": "south"}, CONTROLLER, {
        "id": (TAG_STRING, "sailworks:sail_controller"),
        "Anchors": long_list([block_pos_long(*pos) for pos in ANCHORS]),
        "Masts": long_list([block_pos_long(*pos) for pos in MASTS]),
        "Unfurl": (TAG_FLOAT, 1.0),
        # Taut cloth: the scene is about construction, so the outline reads
        # clearest. 1.0 is SailGeometry's "exactly enough cloth".
        "Cloth": (TAG_FLOAT, 1.0),
        "Thickness": (TAG_FLOAT, 0.025),
    }),
    *rigging_blocks(),
    *deck_blocks(),
]


def build():
    palette = []
    palette_index = {}
    for block_id, properties, _pos, _nbt in BLOCKS:
        key = (block_id, tuple(sorted(properties.items())))
        if key not in palette_index:
            palette_index[key] = len(palette)
            entry = {"Name": (TAG_STRING, block_id)}
            if properties:
                entry["Properties"] = (
                    TAG_COMPOUND,
                    {name: (TAG_STRING, value) for name, value in properties.items()},
                )
            palette.append(entry)

    blocks = []
    for block_id, properties, pos, nbt in BLOCKS:
        entry = {
            "pos": int_list(*pos),
            "state": (TAG_INT, palette_index[(block_id, tuple(sorted(properties.items())))]),
        }
        if nbt is not None:
            entry["nbt"] = (TAG_COMPOUND, nbt)
        blocks.append((TAG_COMPOUND, entry))

    return {
        "DataVersion": (TAG_INT, DATA_VERSION),
        "size": int_list(5, 6, 5),
        "palette": (TAG_LIST, (TAG_COMPOUND, palette)),
        "blocks": (TAG_LIST, (TAG_COMPOUND, [value for _type, value in blocks])),
        "entities": (TAG_LIST, (TAG_COMPOUND, [])),
    }


def main():
    default = Path(__file__).resolve().parent.parent / (
        "src/main/resources/assets/sailworks/ponder/sail_rig.nbt"
    )
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else default
    output.parent.mkdir(parents=True, exist_ok=True)
    write_root(build(), output)
    print(f"wrote {output} ({output.stat().st_size} bytes)")


if __name__ == "__main__":
    main()

"""Generate the Ponder schematic for Sailworks.

Ponder loads scenes from ``assets/<namespace>/ponder/<path>.nbt`` as a vanilla
structure template (see PonderSceneRegistry.loadSchematic). This script writes
that file from a small declarative block list, so the scene layout is diffable
instead of being a binary blob nobody can review.

Coordinates are structure-local and placed at the world origin by Ponder.
The rig is a vertical sail in the x-y plane at z=2:

    controller (4,1,4)  facing north, so the cloth bellies towards z=1
    mast heads (1,5,2) and (7,5,2)      -> yard, length 6
    anchors    (1,1,2), (7,1,2), (1,3,2)
    controller block-entity data binds all five, at unfurl 1.0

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


CONTROLLER = (4, 1, 4)
MASTS = [(1, 5, 2), (7, 5, 2)]
ANCHORS = [(1, 1, 2), (7, 1, 2), (1, 3, 2)]

# (block id, properties, pos, block-entity nbt)
BLOCKS = [
    # facing=north points the shaft along z, and the cloth bellies towards -z.
    ("sailworks:sail_controller", {"facing": "north"}, CONTROLLER, {
        "id": (TAG_STRING, "sailworks:sail_controller"),
        "Anchors": long_list([block_pos_long(*pos) for pos in ANCHORS]),
        "Masts": long_list([block_pos_long(*pos) for pos in MASTS]),
        "Unfurl": (TAG_FLOAT, 1.0),
        # Taut cloth: the scene is about construction, so the outline reads
        # clearest. 1.0 is SailGeometry's "exactly enough cloth".
        "Cloth": (TAG_FLOAT, 1.0),
        "Thickness": (TAG_FLOAT, 0.025),
    }),
    *[("sailworks:sail_mast", {}, pos, None) for pos in MASTS],
    *[("sailworks:sail_anchor", {}, pos, None) for pos in ANCHORS],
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
        "size": int_list(9, 6, 7),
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

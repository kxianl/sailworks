"""Compose the 1280x720 project cover from the medallion icon and wordmark.

The reference Create addon pages keep their covers simple: a dark
backdrop, the project name, and one rendered object. This script keeps
that shape: wordmark + subtitle on the left, the round medallion on the
right, no grid or technical clutter.

Usage:
    python scripts/gen_cover.py
"""

from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
ART = ROOT / "art"
ICON = ART / "sailworks_icon_1024.png"
WORDMARK = ART / "title_sailworks_word.png"
OUT = ART / "sailworks_cover_1280x720.png"

W, H = 1280, 720
NAVY = (6, 22, 37)
NAVY_LIGHT = (20, 67, 96)
CREAM = (235, 226, 205)
CYAN = (111, 208, 255)
BRASS = (184, 134, 59)


def _font(paths, size):
    for path in paths:
        try:
            return ImageFont.truetype(path, size)
        except OSError:
            continue
    return ImageFont.load_default()


def _sans(size):
    return _font(["C:/Windows/Fonts/bahnschrift.ttf", "C:/Windows/Fonts/arialbd.ttf"], size)


def _mono(size):
    return _font(["C:/Windows/Fonts/consola.ttf", "C:/Windows/Fonts/cour.ttf"], size)


def _spaced(draw, xy, text, font, fill, spacing=3):
    x, y = xy
    for char in text:
        draw.text((x, y), char, font=font, fill=fill)
        x += draw.textlength(char, font=font) + spacing


def _background() -> Image.Image:
    # Vertical gradient plus a soft light pool behind the medallion.
    img = Image.new("RGBA", (W, H), NAVY + (255,))
    d = ImageDraw.Draw(img)
    for y in range(H):
        t = y / (H - 1)
        col = tuple(int(NAVY[i] + (NAVY_LIGHT[i] - NAVY[i]) * (0.35 + 0.65 * (1 - t)))
                    for i in range(3))
        d.line([(0, y), (W, y)], fill=col + (255,))

    glow = Image.new("L", (W, H), 0)
    ImageDraw.Draw(glow).ellipse((650, 60, 1320, 700), fill=200)
    glow = glow.filter(ImageFilter.GaussianBlur(160))
    pool = Image.new("RGBA", (W, H), (72, 152, 190, 0))
    pool.putalpha(glow.point(lambda v: int(v * 0.35)))
    return Image.alpha_composite(img, pool)


def _place_wordmark(layer: Image.Image) -> None:
    word = Image.open(WORDMARK).convert("RGBA")
    # The wordmark was cut from a larger render; drop the maroon/orange
    # pixels left over from the word above it (same rule as the icon).
    px = word.load()
    for wy in range(word.height):
        for wx in range(word.width):
            r, g, b, a = px[wx, wy]
            if a == 0:
                continue
            if (r > 32 and g < 50 and b < 75) or (r > 110 and r - b > 65 and g > 45):
                px[wx, wy] = (0, 0, 0, 0)
    width = 620
    word = word.resize((width, int(word.height * width / word.width)), Image.LANCZOS)
    x, y = 80, 186
    alpha = word.getchannel("A")
    shadow = Image.new("RGBA", word.size, (0, 0, 0, 0))
    shadow.putalpha(alpha.point(lambda v: int(v * 0.6)))
    shadow = shadow.filter(ImageFilter.GaussianBlur(16))
    layer.alpha_composite(shadow, (x, y + 12))
    glow = Image.new("RGBA", word.size, CYAN + (0,))
    glow.putalpha(alpha.point(lambda v: int(v * 0.22)))
    glow = glow.filter(ImageFilter.GaussianBlur(26))
    layer.alpha_composite(glow, (x, y))
    layer.alpha_composite(word, (x, y))

    d = ImageDraw.Draw(layer)
    _spaced(d, (x + 4, 376), "FOR CREATE: AERONAUTICS", _sans(28), CREAM + (225,), 3)
    _spaced(d, (x + 4, 424), "MULTI-ANCHOR FURLING SAILS  •  1.21.1 NEOFORGE",
            _mono(15), (150, 195, 215, 190), 2)

    d.line([(x + 4, 468), (x + 580, 468)], fill=BRASS + (200,), width=2)
    d.rectangle((x, 462, x + 8, 474), fill=BRASS + (220,))
    d.rectangle((x + 576, 462, x + 584, 474), fill=BRASS + (220,))


def _place_icon(layer: Image.Image) -> None:
    icon = Image.open(ICON).convert("RGBA")
    size = 470
    icon = icon.resize((size, size), Image.LANCZOS)
    x, y = 760, 140

    alpha = icon.getchannel("A")
    shadow = Image.new("RGBA", icon.size, (0, 0, 0, 0))
    shadow.putalpha(alpha.point(lambda v: int(v * 0.65)))
    shadow = shadow.filter(ImageFilter.GaussianBlur(28))
    layer.alpha_composite(shadow, (x, y + 24))

    glow = Image.new("RGBA", icon.size, CYAN + (0,))
    glow.putalpha(alpha.point(lambda v: int(v * 0.22)))
    glow = glow.filter(ImageFilter.GaussianBlur(38))
    layer.alpha_composite(glow, (x, y))

    layer.alpha_composite(icon, (x, y))


def _finish(img: Image.Image) -> Image.Image:
    # Subtle grain, then a soft vignette.
    noise = Image.effect_noise((W, H), 20).convert("L")
    grain = Image.new("RGBA", (W, H), (255, 255, 255, 0))
    grain.putalpha(noise.point(lambda v: int(v * 0.05)))
    img = Image.alpha_composite(img, grain)

    mask = Image.new("L", (W, H), 0)
    ImageDraw.Draw(mask).ellipse((-W * 0.15, -H * 0.2, W * 1.15, H * 1.2), fill=255)
    mask = mask.filter(ImageFilter.GaussianBlur(180))
    mask = ImageChops.invert(mask)
    vig = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    vig.putalpha(mask.point(lambda v: int(v * 0.5)))
    img = Image.alpha_composite(img, vig)

    d = ImageDraw.Draw(img)
    d.rectangle((28, 28, W - 28, H - 28), outline=(150, 195, 215, 70), width=1)
    _spaced(d, (W - 214, H - 52), "SAILWORKS 0.1.0", _mono(14), (170, 200, 215, 170), 2)
    return img


def main() -> None:
    canvas = _background()
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    _place_wordmark(layer)
    _place_icon(layer)
    canvas = Image.alpha_composite(canvas, layer)
    canvas = _finish(canvas)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(OUT)
    print(f"wrote {OUT}")


if __name__ == "__main__":
    main()

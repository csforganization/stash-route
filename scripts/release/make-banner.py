#!/usr/bin/env python3
"""Generate StashRoute release banners from the mod icon.

No image model and no network: everything is drawn locally with Pillow, using
the palette of the mod icon plus the Noto Sans CJK (SC) family.

Usage:
    python3 scripts/release/make-banner.py            # both banners
    python3 scripts/release/make-banner.py --out-dir docs/images

Outputs:
    banner-3x2.png    1200x800  (MC百科 cover, 3:2)
    banner-16x9.png   1920x1080 (store gallery banner)
    banner-readme.png 1600x480  (README hero, 10:3)
"""

from __future__ import annotations

import argparse
import random
import re
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[2]
ICON = ROOT / "src/main/resources/assets/stashroute/icon.png"
GRADLE = ROOT / "gradle.properties"

FONT_DIR = Path("/usr/share/fonts/noto-cjk")
FONT_BOLD = FONT_DIR / "NotoSansCJK-Bold.ttc"
FONT_REGULAR = FONT_DIR / "NotoSansCJK-Regular.ttc"
FONT_INDEX_SC = 2  # the .ttc bundles JP/KR/SC/TC/HK faces; SC keeps 仓库 glyphs right

BG_TOP = (29, 36, 46)
BG_BOTTOM = (16, 20, 25)
WOOD = (184, 137, 77)
WOOD_SOFT = (216, 163, 90)
INK = (245, 241, 232)
MUTED = (154, 164, 176)
FAINT = (111, 120, 133)
SLOT_LINE = (42, 51, 64)

EYEBROW = "MINECRAFT 26.2  ·  FABRIC  ·  CLIENT-SIDE"
TITLE = "StashRoute"
SUBTITLE = "聚合仓储"
TAGLINE = "容器分类 · 区域仓库 · 库存缓存 · 排队存取"
FOOTER = "github.com/csforganization/stash-route"


def read_version() -> str:
    try:
        text = GRADLE.read_text(encoding="utf-8")
    except OSError:
        return ""
    match = re.search(r"^version=(.+)$", text, re.M)
    return match.group(1).strip() if match else ""


def font(size: int, bold: bool = False):
    path = FONT_BOLD if bold else FONT_REGULAR
    try:
        return ImageFont.truetype(str(path), size, index=FONT_INDEX_SC)
    except OSError:
        return ImageFont.load_default(size=size)


def vertical_gradient(size: tuple[int, int]) -> Image.Image:
    width, height = size
    img = Image.new("RGB", size)
    draw = ImageDraw.Draw(img)
    for y in range(height):
        t = y / max(height - 1, 1)
        # ease the blend so the top stays dark a little longer
        t = t ** 1.25
        color = tuple(round(a + (b - a) * t) for a, b in zip(BG_TOP, BG_BOTTOM))
        draw.line([(0, y), (width, y)], fill=color)
    return img


def radial_glow(size: tuple[int, int], center: tuple[int, int], radius: int,
                color: tuple[int, int, int], alpha: int) -> Image.Image:
    layer = Image.new("L", size, 0)
    draw = ImageDraw.Draw(layer)
    steps = 48
    for i in range(steps, 0, -1):
        r = radius * i / steps
        a = round(alpha * (1 - i / steps) ** 1.6)
        if a <= 0:
            continue
        draw.ellipse(
            [center[0] - r * 1.35, center[1] - r, center[0] + r * 1.35, center[1] + r],
            fill=a,
        )
    glow = Image.new("RGB", size, color)
    out = Image.new("RGBA", size, (0, 0, 0, 0))
    out.paste(glow, (0, 0), layer)
    return out


def grain(size: tuple[int, int], strength: int = 7) -> Image.Image:
    rng = random.Random(20261201)
    width, height = size
    noise = Image.new("L", (width // 2, height // 2))
    noise.putdata([rng.randint(128 - strength, 128 + strength) for _ in range(noise.width * noise.height)])
    noise = noise.resize(size, Image.BILINEAR).filter(ImageFilter.GaussianBlur(0.4))
    return noise


def draw_brackets(draw: ImageDraw.ImageDraw, box: tuple[int, int, int, int],
                  length: int, width: int, color: tuple[int, int, int, int]) -> None:
    """Corner ticks: the mod outlines containers, so the icon gets an outline too."""
    left, top, right, bottom = box
    for (x, y, dx, dy) in (
        (left, top, 1, 1),
        (right, top, -1, 1),
        (left, bottom, 1, -1),
        (right, bottom, -1, -1),
    ):
        draw.line([(x, y), (x + dx * length, y)], fill=color, width=width)
        draw.line([(x, y), (x, y + dy * length)], fill=color, width=width)


def tracked_text(draw: ImageDraw.ImageDraw, xy: tuple[int, int], text: str, fnt,
                 fill, tracking: int) -> int:
    x, y = xy
    for ch in text:
        draw.text((x, y), ch, font=fnt, fill=fill)
        x += draw.textlength(ch, font=fnt) + tracking
    return x - xy[0] - tracking


def line_bitmap(text: str, fnt, fill, tracking: int = 0) -> Image.Image:
    """Render one line and crop it to its ink, so lines stack with exact gaps.

    Noto CJK has a tall ascent, so laying out by draw coordinates leaves a
    different-sized hole under every font size; cropping makes the gaps the
    numbers we actually pass in.
    """
    probe = ImageDraw.Draw(Image.new("RGBA", (1, 1)))
    width = int(sum(probe.textlength(ch, font=fnt) + tracking for ch in text)) + 8
    height = int(fnt.size * 1.6) + 8
    layer = Image.new("RGBA", (max(width, 1), height), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    x = 4
    for ch in text:
        draw.text((x, 4), ch, font=fnt, fill=fill)
        x += draw.textlength(ch, font=fnt) + tracking
    return layer.crop(layer.getbbox())


def finish(base: Image.Image) -> Image.Image:
    width, height = base.size
    vignette = Image.new("L", (width, height), 0)
    vdraw = ImageDraw.Draw(vignette)
    vdraw.ellipse([-width * 0.25, -height * 0.35, width * 1.25, height * 1.35], fill=255)
    vignette = vignette.filter(ImageFilter.GaussianBlur(width * 0.09))
    dark = Image.new("RGBA", (width, height), (0, 0, 0, 110))
    base = Image.composite(base, Image.alpha_composite(base, dark), vignette)

    noise = grain((width, height)).convert("L")
    base = Image.composite(base, Image.alpha_composite(base, Image.new("RGBA", (width, height), (255, 255, 255, 10))), noise)
    return base.convert("RGB")


def place_icon_card(base: Image.Image, icon_box: tuple[int, int, int, int]) -> None:
    """Paste the icon as a rounded card with border, shadow and corner ticks.

    The icon ships with its own dark plate, so round it and give it a border
    instead of pasting a hard-edged square into the gradient.
    """
    width, height = base.size
    left, top, right, bottom = icon_box
    icon_side = right - left
    icon = Image.open(ICON).convert("RGBA").resize((icon_side, icon_side), Image.LANCZOS)
    radius = round(icon_side * 0.055)
    mask = Image.new("L", (icon_side * 4, icon_side * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, icon_side * 4 - 1, icon_side * 4 - 1], radius=radius * 4, fill=255)
    mask = mask.resize((icon_side, icon_side), Image.LANCZOS)

    card = Image.new("RGBA", (icon_side, icon_side), (0, 0, 0, 0))
    card.paste(icon, (0, 0), mask)

    shadow = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    shade = Image.new("RGBA", (icon_side, icon_side), (0, 0, 0, 140))
    shadow.paste(shade, (left + round(icon_side * 0.01), top + round(icon_side * 0.03)), mask)
    shadow = shadow.filter(ImageFilter.GaussianBlur(height * 0.022))
    base.alpha_composite(shadow)
    base.alpha_composite(card, (left, top))

    draw = ImageDraw.Draw(base)
    inset = round(height * 0.008)
    draw.rounded_rectangle(
        [left + inset, top + inset, right - inset, bottom - inset],
        radius=radius - inset, outline=SLOT_LINE + (170,), width=max(1, round(height * 0.0025)))
    draw_brackets(draw, (left - round(height * 0.035), top - round(height * 0.035),
                         right + round(height * 0.035), bottom + round(height * 0.035)),
                  round(height * 0.055), max(2, round(height * 0.005)), WOOD + (205,))


def compose(width: int, height: int, version: str) -> Image.Image:
    base = vertical_gradient((width, height)).convert("RGBA")

    icon_side = round(height * 0.55)
    icon_cx = round(width * 0.735)
    icon_cy = round(height * 0.44)
    icon_box = (icon_cx - icon_side // 2, icon_cy - icon_side // 2,
                icon_cx + icon_side // 2, icon_cy + icon_side // 2)

    # wood glow behind the icon
    base.alpha_composite(radial_glow((width, height), (icon_cx, icon_cy),
                                     round(height * 0.46), WOOD, 62))

    # faint slot grid on the right edge, like warehouse shelving
    grid = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    gdraw = ImageDraw.Draw(grid)
    cell = round(height * 0.09)
    for gx in range(round(width * 0.55), width + cell, cell):
        for gy in range(-cell, height + cell, cell):
            gdraw.rectangle([gx, gy, gx + cell - round(cell * 0.18), gy + cell - round(cell * 0.18)],
                            outline=SLOT_LINE + (70,), width=max(1, height // 720))
    base.alpha_composite(grid)

    # icon card: the icon ships with its own dark plate, so round it and give it
    # a border + shadow instead of pasting a hard-edged square into the gradient
    place_icon_card(base, icon_box)

    # text column: draw on its own layer, then centre the measured block vertically
    left = round(width * 0.075)
    group = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    gdraw = ImageDraw.Draw(group)
    eyebrow_font = font(round(height * 0.026), bold=False)
    title_font = font(round(height * 0.120), bold=True)
    subtitle_font = font(round(height * 0.052), bold=True)
    tagline_font = font(round(height * 0.029), bold=False)
    footer_font = font(round(height * 0.022), bold=False)

    y = 0
    tracked_text(gdraw, (left, y), EYEBROW, eyebrow_font, WOOD_SOFT, round(height * 0.004))
    y += round(height * 0.058)
    gdraw.text((left, y), TITLE, font=title_font, fill=INK)
    y += round(height * 0.150)
    gdraw.text((left, y), SUBTITLE, font=subtitle_font, fill=WOOD_SOFT)
    y += round(height * 0.078)
    gdraw.text((left, y), TAGLINE, font=tagline_font, fill=MUTED)

    bbox = group.getbbox()
    group_h = bbox[3] - bbox[1]
    target_center = round(height * 0.44)
    base.alpha_composite(group, (0, target_center - group_h // 2 - bbox[1]))

    draw = ImageDraw.Draw(base)
    rule_y = round(height * 0.86)
    draw.line([(left, rule_y), (round(width * 0.52), rule_y)], fill=SLOT_LINE, width=max(1, height // 900))
    draw.text((left, rule_y + round(height * 0.026)), FOOTER, font=footer_font, fill=FAINT)
    if version:
        label = f"v{version}"
        tw = draw.textlength(label, font=footer_font)
        draw.text((round(width * 0.925) - tw, rule_y + round(height * 0.026)), label,
                  font=footer_font, fill=FAINT)

    return finish(base)


def compose_strip(width: int, height: int, version: str) -> Image.Image:
    """Wide hero for the README, where a 16:9 cover would fill the first screen.

    Same palette, icon card and corner brackets as the store covers, but the
    text block and the icon share one horizontal band.
    """
    base = vertical_gradient((width, height)).convert("RGBA")

    icon_side = round(height * 0.62)
    icon_cx = width - round(height * 0.20) - icon_side // 2
    icon_cy = height // 2
    icon_box = (icon_cx - icon_side // 2, icon_cy - icon_side // 2,
                icon_cx + icon_side // 2, icon_cy + icon_side // 2)

    # wood glow behind the icon
    base.alpha_composite(radial_glow((width, height), (icon_cx, icon_cy),
                                     round(height * 0.80), WOOD, 54))

    # faint slot grid on the right edge, like warehouse shelving
    grid = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    gdraw = ImageDraw.Draw(grid)
    cell = round(height * 0.11)
    for gx in range(round(width * 0.60), width + cell, cell):
        for gy in range(-cell, height + cell, cell):
            gdraw.rectangle([gx, gy, gx + cell - round(cell * 0.18), gy + cell - round(cell * 0.18)],
                            outline=SLOT_LINE + (60,), width=max(1, height // 640))
    base.alpha_composite(grid)

    place_icon_card(base, icon_box)

    left = round(height * 0.24)
    eyebrow_font = font(round(height * 0.044), bold=False)
    title_font = font(round(height * 0.215), bold=True)
    subtitle_font = font(round(height * 0.095), bold=True)
    tagline_font = font(round(height * 0.049), bold=False)

    lines = [
        (line_bitmap(EYEBROW, eyebrow_font, WOOD_SOFT, round(height * 0.0075)), round(height * 0.030)),
        (line_bitmap(TITLE, title_font, INK), round(height * 0.010)),
        (line_bitmap(SUBTITLE, subtitle_font, WOOD_SOFT), round(height * 0.026)),
        (line_bitmap(TAGLINE, tagline_font, MUTED), 0),
    ]
    block_h = sum(img.height for img, _ in lines) + sum(gap for _, gap in lines)
    block_top = round((height - block_h) / 2)

    # slim wood rule to the left of the block, echoing the container outline
    draw = ImageDraw.Draw(base)
    bar_w = max(2, round(height * 0.009))
    draw.rounded_rectangle(
        [left - round(height * 0.06), block_top + round(height * 0.004),
         left - round(height * 0.06) + bar_w, block_top + block_h - round(height * 0.004)],
        radius=bar_w // 2, fill=WOOD + (190,))

    y = block_top
    for img, gap in lines:
        base.alpha_composite(img, (left, y))
        y += img.height + gap

    return finish(base)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out-dir", default="docs/images")
    parser.add_argument("--no-version", action="store_true")
    args = parser.parse_args()

    out_dir = (ROOT / args.out_dir).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)
    version = "" if args.no_version else read_version()

    for name, size, draw_fn in (
        ("banner-3x2.png", (1200, 800), compose),
        ("banner-16x9.png", (1920, 1080), compose),
        ("banner-readme.png", (1600, 480), compose_strip),
    ):
        img = draw_fn(*size, version)
        path = out_dir / name
        img.save(path, optimize=True)
        print(f"{path.relative_to(ROOT)}  {img.width}x{img.height}  {path.stat().st_size / 1024:.0f} KB")


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Nanbin editor GUI icon atlas - hand-placed pixel art (no anti-aliasing).

Outputs
-------
1. common/src/main/resources/assets/nanbin/textures/gui/editor_icons.png
   512x512 RGBA, 32x32 cells of 16x16 px, no gaps/borders, background fully
   transparent.  cellIndex = iconIndex * 8 + variantIndex
   col = cellIndex % 32, row = cellIndex // 32.
2. docs/editor_icons_preview.png
   Two side-by-side panels, both 4x nearest-neighbour (pixel-honest):
     left  : white background, light-normal variant
     right : #2C3440 (dark button) background, dark-normal variant
   Each panel shows all 32 icons, 4 columns x 8 rows, labelled with the index.

Style rules enforced here (see gen_editor_icons self-check):
  * every glyph is drawn directly on 16x16 integer pixels - no supersampling,
    no resize, no anti-aliasing -> alpha is strictly 0 or 255;
  * strokes are 1 px (2 px for main outlines, 3 px for bold shafts);
  * every glyph art bbox is 8..12 px in both axes and centred in the cell, so
    there is always >= 2 px of transparent margin;
  * each icon is rendered once and recoloured per variant, so all 8 variants
    are pixel-identical apart from RGB.

Pure Pillow.  Re-runnable / deterministic.

Usage:
    python tools/gen_editor_icons.py
"""

from __future__ import annotations

import hashlib
import io
import time
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont, ImageOps

# ---------------------------------------------------------------------------
# Layout constants
# ---------------------------------------------------------------------------
TILE = 16
GRID = 32
ATLAS_SIZE = TILE * GRID          # 512
MIN_BBOX, MAX_BBOX = 8, 12        # art bbox range (px)

VARIANTS = [
    ("light-normal", (0x6B, 0x76, 0x84)),
    ("light-active", (0x25, 0x63, 0xEB)),
    ("light-disabled", (0xB4, 0xBC, 0xC7)),
    ("light-danger", (0xDC, 0x26, 0x26)),
    ("dark-normal", (0x9B, 0xA6, 0xB5)),
    ("dark-active", (0x3B, 0x82, 0xF6)),
    ("dark-disabled", (0x6B, 0x76, 0x84)),
    ("dark-danger", (0xEF, 0x44, 0x44)),
]

ROOT = Path(__file__).resolve().parent.parent
ATLAS_PATH = ROOT / "common/src/main/resources/assets/nanbin/textures/gui/editor_icons.png"
PREVIEW_PATH = ROOT / "docs/editor_icons_preview.png"

WHITE_BG = (0xFF, 0xFF, 0xFF, 0xFF)
DARK_BG = (0x2C, 0x34, 0x40, 0xFF)

# ---------------------------------------------------------------------------
# Pixel primitives - integer coordinates on the 16x16 design grid.
# ImageDraw on "L" images is hard-edged: no anti-aliasing anywhere.
# ---------------------------------------------------------------------------


def px(d, x, y):
    d.rectangle([x, y, x, y], fill=255)


def fill(d, x0, y0, x1, y1):
    d.rectangle([x0, y0, x1, y1], fill=255)


def clear(d, x0, y0, x1, y1):
    d.rectangle([x0, y0, x1, y1], fill=0)


def hline(d, y, x0, x1):
    fill(d, x0, y, x1, y)


def vline(d, x, y0, y1):
    fill(d, x, y0, x, y1)


def rect1(d, x0, y0, x1, y1):
    """1 px outline rectangle (corners included)."""
    hline(d, y0, x0, x1)
    hline(d, y1, x0, x1)
    vline(d, x0, y0, y1)
    vline(d, x1, y0, y1)


def line1(d, x0, y0, x1, y1):
    """1 px Bresenham line - the only line primitive used for diagonals."""
    d.line([(x0, y0), (x1, y1)], fill=255, width=1)


def poly(d, pts):
    d.polygon([(int(x), int(y)) for x, y in pts], fill=255)


def diag2(d, x0, y0, x1, y1):
    """2 px thick 45 deg stroke: two 1 px lines offset by one pixel."""
    line1(d, x0, y0, x1, y1)
    line1(d, x0 + 1, y0, x1 + 1, y1)


def ring1(d, cx, cy, r_out=4.2, r_in=3.2):
    """One-pixel circular ring rasterised directly on the 16x16 grid."""
    for y in range(16):
        for x in range(16):
            d2 = (x - cx) ** 2 + (y - cy) ** 2
            if r_in * r_in < d2 <= r_out * r_out:
                px(d, x, y)


def ring2(d, cx, cy, r_out=4.8, r_in=2.8, exclude=None):
    """Two-pixel circular ring, optional angular notch (hard pixels only)."""
    for y in range(16):
        for x in range(16):
            dx, dy = x - cx, y - cy
            d2 = dx * dx + dy * dy
            if r_in * r_in <= d2 <= r_out * r_out:
                if exclude is not None and exclude(dx, dy):
                    continue
                px(d, x, y)


# ---------------------------------------------------------------------------
# Icons 0..31 - each draws white pixels on a 16x16 "L" canvas.
# The canvas is cropped to its art bbox and re-centred afterwards.
# ---------------------------------------------------------------------------

def i_undo(d):
    """curved arrow: 2 px arc (open upper-left) + triangular head pointing left."""
    ring2(d, 7, 8, r_out=4.2, r_in=2.2,
          exclude=lambda dx, dy: dx < 0 and dy < 0)   # open the upper-left quarter
    poly(d, [(1, 4), (5, 2), (5, 6)])                 # head


def i_redo(d):
    i_undo(d)


def i_close(d):
    """2 px X."""
    for y in range(2, 13):
        fill(d, y, y, y + 1, y)               # top-left -> bottom-right
        fill(d, 14 - y, y, 15 - y, y)         # top-right -> bottom-left


def i_chevron_left(d):
    """2 px chevron '<', 8 x 12 px."""
    rows = {
        2: (8, 9), 3: (7, 8), 4: (6, 7), 5: (5, 6), 6: (4, 5),
        7: (3, 4), 8: (2, 3), 9: (3, 4), 10: (4, 5), 11: (5, 6),
        12: (6, 7), 13: (7, 8),
    }
    for y, (x0, x1) in rows.items():
        hline(d, y, x0, x1)


def i_chevron_right(d):
    i_chevron_left(d)


def i_chevron_down(d):
    """2 px chevron 'v' drawn explicitly: 12 x 8 px, symmetric."""
    for i in range(6):
        vline(d, 2 + i, 2 + i, 3 + i)          # left arm
        vline(d, 13 - i, 2 + i, 3 + i)         # right arm
    vline(d, 7, 7, 9)                          # sharp tip
    vline(d, 8, 7, 9)


def i_zoom_in(d):
    """magnifier: 2 px 11x11 ring, 2 px handle, clear 5x5 '+' inside."""
    ring2(d, 5, 5, r_out=5.5, r_in=3.5)
    fill(d, 3, 4, 7, 5)                       # '+' horizontal (5 px)
    fill(d, 4, 3, 5, 7)                       # '+' vertical   (5 px)
    diag2(d, 9, 9, 10, 10)                    # handle, 2 px


def i_zoom_out(d):
    ring2(d, 5, 5, r_out=5.5, r_in=3.5)
    fill(d, 3, 4, 7, 5)                       # '-' only
    diag2(d, 9, 9, 10, 10)


def i_copy(d):
    """two offset 1 px rectangle outlines, back one up/right, overlap knocked out."""
    rect1(d, 5, 2, 11, 8)                     # back sheet
    clear(d, 1, 4, 9, 12)                     # knock out the overlap
    rect1(d, 2, 5, 8, 11)                     # front sheet


def i_cut(d):
    """scissors: two 3x3 rings + two crossing blades."""
    rect1(d, 2, 10, 4, 12)                    # handle ring
    rect1(d, 9, 10, 11, 12)                   # handle ring
    line1(d, 11, 2, 4, 9)                     # blades
    line1(d, 2, 2, 9, 9)


def i_paste(d):
    """clipboard: 8x10 hollow frame + top clip + two inner lines."""
    rect1(d, 2, 4, 9, 13)                     # board outline
    hline(d, 2, 4, 7)                         # clip top
    vline(d, 4, 2, 3)
    vline(d, 7, 2, 3)
    hline(d, 8, 4, 7)                         # inner lines
    hline(d, 10, 4, 7)


def i_trash(d):
    """trash can: lid, handle, body with two vertical ribs."""
    hline(d, 2, 4, 7)                         # handle top
    vline(d, 4, 2, 3)
    vline(d, 7, 2, 3)
    hline(d, 4, 2, 9)                         # lid
    vline(d, 2, 5, 12)                        # body sides + bottom
    vline(d, 9, 5, 12)
    hline(d, 12, 2, 9)
    vline(d, 4, 6, 11)                        # ribs
    vline(d, 7, 6, 11)


def i_move_left(d):
    """bold left arrow + 2 px vertical stop bar."""
    fill(d, 2, 3, 3, 12)                        # stop bar
    poly(d, [(4, 6), (10, 3), (10, 12), (4, 9)])  # bold trapezoid head
    fill(d, 10, 7, 12, 8)                       # 2 px shaft


def i_move_right(d):
    i_move_left(d)


def i_row_up(d):
    """bold up arrow: 3 px shaft + big triangular head."""
    poly(d, [(7, 2), (12, 6), (2, 6)])
    fill(d, 6, 6, 8, 13)


def i_row_down(d):
    i_row_up(d)


def i_row_color(d):
    """2x2 grid of 5x5 solid colour chips."""
    fill(d, 2, 2, 6, 6)
    fill(d, 8, 2, 12, 6)
    fill(d, 2, 8, 6, 12)
    fill(d, 8, 8, 12, 12)


def i_drag_handle(d):
    """2 columns x 3 rows of 2x2 dots."""
    for y in (3, 7, 11):
        fill(d, 4, y, 5, y + 1)
        fill(d, 10, y, 11, y + 1)


def i_select_all(d):
    """11x11 dashed box + 3x3 solid square inside."""
    rect1(d, 2, 2, 12, 12)
    for t in range(2, 13):                    # punch the dashes
        if (t - 2) % 3 == 2:
            clear(d, t, 2, t, 2)
            clear(d, t, 12, t, 12)
            clear(d, 2, t, 2, t)
            clear(d, 12, t, 12, t)
    fill(d, 6, 6, 8, 8)


def i_add_row(d):
    """2 px plus, 9x9."""
    fill(d, 3, 6, 11, 7)
    fill(d, 6, 3, 7, 11)


def i_board_copy(d):
    """two offset horizontal card outlines."""
    rect1(d, 4, 2, 11, 7)                     # back card
    clear(d, 1, 4, 9, 9)                      # knock out the overlap
    rect1(d, 2, 5, 9, 10)                     # front card


def i_board_paste(d):
    """card outline + downward arrow at the bottom right."""
    rect1(d, 2, 2, 8, 7)                      # card
    fill(d, 10, 4, 11, 9)                     # shaft (2 px)
    fill(d, 8, 10, 13, 10)                    # head
    fill(d, 9, 11, 12, 11)
    fill(d, 10, 12, 11, 12)


def i_board_clear(d):
    """hollow card + 2 px diagonal slash."""
    rect1(d, 2, 3, 12, 12)
    diag2(d, 2, 2, 11, 11)


def i_none(d):
    """9x9 1 px ring + 2 px diagonal slash across the whole ring."""
    ring1(d, 7, 7)
    diag2(d, 3, 3, 10, 10)


def i_arrow_up(d):
    """thin up arrow: 5-row triangular head + 2 px shaft."""
    poly(d, [(7, 2), (12, 6), (2, 6)])
    fill(d, 7, 6, 8, 13)


def i_arrow_down(d):
    i_arrow_up(d)


def i_arrow_left(d):
    i_arrow_up(d)


def i_arrow_right(d):
    i_arrow_up(d)


def i_arrow_left_up(d):
    """45 deg arrow to the upper left: 7x7 corner head + 2 px shaft."""
    poly(d, [(2, 2), (8, 2), (2, 8)])
    diag2(d, 5, 5, 12, 12)


def i_arrow_right_up(d):
    i_arrow_left_up(d)


def i_arrow_left_down(d):
    i_arrow_left_up(d)


def i_arrow_right_down(d):
    i_arrow_left_up(d)


# (name, draw fn, transform applied before centring)
ICONS = [
    ("UNDO", i_undo, None),
    ("REDO", i_redo, "mirror"),
    ("CLOSE", i_close, None),
    ("CHEVRON_LEFT", i_chevron_left, None),
    ("CHEVRON_RIGHT", i_chevron_right, "mirror"),
    ("CHEVRON_DOWN", i_chevron_down, None),
    ("ZOOM_IN", i_zoom_in, None),
    ("ZOOM_OUT", i_zoom_out, None),
    ("COPY", i_copy, None),
    ("CUT", i_cut, None),
    ("PASTE", i_paste, None),
    ("DELETE", i_trash, None),
    ("MOVE_LEFT", i_move_left, None),
    ("MOVE_RIGHT", i_move_right, "mirror"),
    ("ROW_UP", i_row_up, None),
    ("ROW_DOWN", i_row_down, "flip"),
    ("ROW_COLOR", i_row_color, None),
    ("DRAG_HANDLE", i_drag_handle, None),
    ("SELECT_ALL", i_select_all, None),
    ("ADD_ROW", i_add_row, None),
    ("BOARD_COPY", i_board_copy, None),
    ("BOARD_PASTE", i_board_paste, None),
    ("BOARD_CLEAR", i_board_clear, None),
    ("NONE", i_none, None),
    ("ARROW_UP", i_arrow_up, None),
    ("ARROW_DOWN", i_arrow_down, "flip"),
    ("ARROW_LEFT", i_arrow_left, "rot90"),
    ("ARROW_RIGHT", i_arrow_right, "rot270"),
    ("ARROW_LEFT_UP", i_arrow_left_up, None),
    ("ARROW_RIGHT_UP", i_arrow_right_up, "mirror"),
    ("ARROW_LEFT_DOWN", i_arrow_left_down, "flip"),
    ("ARROW_RIGHT_DOWN", i_arrow_right_down, "rot180"),
]

assert len(ICONS) == 32

# ---------------------------------------------------------------------------
# Rendering
# ---------------------------------------------------------------------------


def render_tile(draw_fn, op):
    """Draw at 16x16, optional flip/rotate, crop to bbox, centre in the cell."""
    canvas = Image.new("L", (TILE, TILE), 0)
    draw_fn(ImageDraw.Draw(canvas))
    if op == "mirror":
        canvas = ImageOps.mirror(canvas)
    elif op == "flip":
        canvas = ImageOps.flip(canvas)
    elif op == "rot90":
        canvas = canvas.transpose(Image.Transpose.ROTATE_90)
    elif op == "rot270":
        canvas = canvas.transpose(Image.Transpose.ROTATE_270)
    elif op == "rot180":
        canvas = canvas.transpose(Image.Transpose.ROTATE_180)
    elif op is not None:
        raise ValueError(op)

    bbox = canvas.getbbox()
    if bbox is None:
        raise AssertionError("empty glyph")
    art = canvas.crop(bbox)
    w, h = art.size
    if not (MIN_BBOX <= w <= MAX_BBOX and MIN_BBOX <= h <= MAX_BBOX):
        raise AssertionError(f"art bbox {w}x{h} outside {MIN_BBOX}..{MAX_BBOX}")

    tile = Image.new("L", (TILE, TILE), 0)
    tile.paste(art, ((TILE - w) // 2, (TILE - h) // 2))
    # hard binary alpha: no pixel may be partially opaque
    tile = tile.point(lambda v: 255 if v else 0)
    return tile, (w, h)


def colorize(mask, rgb):
    img = Image.new("RGBA", (TILE, TILE), rgb + (255,))
    img.putalpha(mask)
    return img


def build_atlas():
    tiles, bboxes = [], []
    for _name, fn, op in ICONS:
        tile, size = render_tile(fn, op)
        tiles.append(tile)
        bboxes.append(size)
    atlas = Image.new("RGBA", (ATLAS_SIZE, ATLAS_SIZE), (0, 0, 0, 0))
    for idx, tile in enumerate(tiles):
        for vi, (_vname, rgb) in enumerate(VARIANTS):
            cell = idx * 8 + vi
            col, row = cell % GRID, cell // GRID
            atlas.paste(colorize(tile, rgb), (col * TILE, row * TILE))
    return atlas, bboxes


# ---------------------------------------------------------------------------
# Preview: two panels (white / dark) x 4 columns x 8 rows, 4x nearest neighbour
# ---------------------------------------------------------------------------


def _font(size):
    try:
        return ImageFont.load_default(size=size)
    except TypeError:
        return ImageFont.load_default()


def build_preview(atlas, scale=4):
    cell = TILE * scale                       # 64
    cols, rows = 4, 8
    lab_w = 22
    gap = 10
    pad = 10
    title_h = 20
    panel_w = pad * 2 + cols * (lab_w + cell) + (cols - 1) * gap
    panel_h = title_h + pad * 2 + rows * cell + (rows - 1) * gap
    out = Image.new("RGBA", (panel_w * 2 + 14, panel_h), DARK_BG)
    font = _font(12)
    font_small = _font(11)

    panels = [
        (0, WHITE_BG, (0x22, 0x22, 0x22, 255), (0x99, 0x99, 0x99, 255),
         "light-normal  (#6B7684)  on white"),
        (4, DARK_BG, (0xE8, 0xEC, 0xF2, 255), (0x8A, 0x94, 0xA3, 255),
         "dark-normal  (#9BA6B5)  on #2C3440"),
    ]
    for panel_i, (variant, bg, fg, dim, title) in enumerate(panels):
        ox = panel_i * (panel_w + 14)
        panel = Image.new("RGBA", (panel_w, panel_h), bg)
        pd = ImageDraw.Draw(panel)
        pd.text((pad, 6), title, fill=fg, font=font_small)
        for idx in range(32):
            col, row = idx // rows, idx % rows
            x = pad + col * (lab_w + cell + gap)
            y = title_h + pad + row * (cell + gap)
            cell_index = idx * 8 + variant
            sx = (cell_index % GRID) * TILE
            sy = (cell_index // GRID) * TILE
            tile = atlas.crop((sx, sy, sx + TILE, sy + TILE))
            big = tile.resize((cell, cell), Image.Resampling.NEAREST)
            panel.paste(big, (x + lab_w, y), big)
            label = f"{idx:02d}"
            box = pd.textbbox((0, 0), label, font=font)
            pd.text((x + lab_w - 4 - (box[2] - box[0]),
                     y + cell // 2 - 7), label, fill=dim, font=font)
        out.paste(panel, (ox, 0))
    return out


# ---------------------------------------------------------------------------
# Self-checks
# ---------------------------------------------------------------------------


def _sha256(data: bytes):
    return hashlib.sha256(data).hexdigest()


def self_check(atlas, bboxes):
    problems = []

    def chk(cond, msg):
        if not cond:
            problems.append(msg)

    chk(atlas.size == (ATLAS_SIZE, ATLAS_SIZE), f"atlas size {atlas.size}")
    chk(atlas.mode == "RGBA", f"atlas mode {atlas.mode}")

    alpha_values = set(atlas.getchannel("A").tobytes())
    chk(alpha_values <= {0, 255}, f"alpha not binary: {sorted(alpha_values - {0, 255})[:8]}")

    empty_used, opaque_unused, colour_bad, margin_bad = [], [], [], []
    for ci in range(1024):
        x0, y0 = (ci % GRID) * TILE, (ci // GRID) * TILE
        tile = atlas.crop((x0, y0, x0 + TILE, y0 + TILE))
        a = tile.getchannel("A")
        n = sum(1 for v in a.tobytes() if v)
        if ci < 256:
            if n == 0:
                empty_used.append(ci)
            expect = VARIANTS[ci % 8][1]
            for x in range(TILE):
                for y in range(TILE):
                    r, g, b, aa = tile.getpixel((x, y))
                    if aa == 255 and (r, g, b) != expect:
                        colour_bad.append((ci, (r, g, b), expect))
                        break
                else:
                    continue
                break
            # >= 2 px transparent margin on every side
            am = a.load()
            if any(am[x, y] for x in range(TILE) for y in (0, 1)):
                margin_bad.append(ci)
            elif any(am[x, y] for x in range(TILE) for y in (TILE - 2, TILE - 1)):
                margin_bad.append(ci)
            elif any(am[x, y] for y in range(TILE) for x in (0, 1)):
                margin_bad.append(ci)
            elif any(am[x, y] for y in range(TILE) for x in (TILE - 2, TILE - 1)):
                margin_bad.append(ci)
        elif n:
            opaque_unused.append(ci)

    chk(not empty_used, f"empty used cells: {empty_used[:8]} (n={len(empty_used)})")
    chk(not opaque_unused, f"non-transparent unused cells: {opaque_unused[:8]} (n={len(opaque_unused)})")
    chk(not colour_bad, f"wrong variant colour: {colour_bad[:4]} (n={len(colour_bad)})")
    chk(not margin_bad, f"cells without 2 px margin: {margin_bad[:8]} (n={len(margin_bad)})")

    for idx, (w, h) in enumerate(bboxes):
        chk(MIN_BBOX <= w <= MAX_BBOX and MIN_BBOX <= h <= MAX_BBOX,
            f"icon {idx} {ICONS[idx][0]} bbox {w}x{h}")
        chk(w <= 12 and h <= 12, f"icon {idx} bbox above 12 px")

    return problems


def main():
    t0 = time.perf_counter()
    ATLAS_PATH.parent.mkdir(parents=True, exist_ok=True)
    PREVIEW_PATH.parent.mkdir(parents=True, exist_ok=True)

    atlas, bboxes = build_atlas()
    preview = build_preview(atlas)

    problems = self_check(atlas, bboxes)
    if problems:
        raise AssertionError("self-check failed:\n  - " + "\n  - ".join(problems))

    # determinism: two independent builds must produce identical bytes
    buf_a = io.BytesIO()
    atlas.save(buf_a, format="PNG", optimize=True)
    atlas_b, bboxes_b = build_atlas()
    buf_b = io.BytesIO()
    atlas_b.save(buf_b, format="PNG", optimize=True)
    if bboxes != bboxes_b:
        raise AssertionError("non deterministic bboxes")
    sha_a, sha_b = _sha256(buf_a.getvalue()), _sha256(buf_b.getvalue())
    if sha_a != sha_b:
        raise AssertionError(f"non deterministic output: {sha_a} != {sha_b}")

    png = buf_a.getvalue()
    ATLAS_PATH.write_bytes(png)
    preview.save(PREVIEW_PATH, format="PNG", optimize=True)

    elapsed = time.perf_counter() - t0
    if elapsed >= 1.0:
        raise AssertionError(f"generation too slow: {elapsed:.3f}s")

    print(f"atlas   : {ATLAS_PATH}  ({len(png)} bytes)")
    print(f"preview : {PREVIEW_PATH}  ({PREVIEW_PATH.stat().st_size} bytes)")
    print(f"atlas   : {atlas.size[0]}x{atlas.size[1]} {atlas.mode}, "
          f"alpha values {sorted(set(atlas.getchannel('A').tobytes()))}")
    print(f"preview : {preview.size[0]}x{preview.size[1]} {preview.mode}, "
          f"2 panels x 4 cols x 8 rows @4x")
    print(f"sha256  : {sha_a}  (identical across two builds)")
    print(f"elapsed : {elapsed * 1000:.1f} ms (< 1 s)")
    print("bbox per icon (w x h, centred with >= 2 px margin):")
    for idx, (w, h) in enumerate(bboxes):
        print(f"  {idx:02d} {ICONS[idx][0]:<14} bbox {w:2d} x {h:2d}   "
              f"cells {idx * 8:3d}..{idx * 8 + 7:3d}")
    print(f"max bbox: {max(max(w, h) for w, h in bboxes)} px")
    print("self-check: OK  (512x512 RGBA, alpha in {0,255}, 256/256 used cells "
          "non-empty, unused cells transparent, bbox 8..12 + >=2 px margin, "
          "8 variant colours correct, deterministic, <1 s)")


if __name__ == "__main__":
    main()

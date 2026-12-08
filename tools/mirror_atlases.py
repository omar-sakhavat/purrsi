"""Makes left-facing copies of Purrsi's atlases (atlas_<name>_m.webp) with the shirt text kept readable.
A plain horizontal flip turns the white "dex" on the black shirt into mirror writing. For every 192 px cell:
find the letters in the ORIGINAL cell (small white holes inside the dark shirt), flip the cell, paint the
mirrored letters (mask dilated by 1 px for the anti-aliased edge) with shirt black, then copy the original
letter pixels (same dilated mask, unflipped) back at the mirrored chest position. Only letter pixels change.
usage: mirror_atlases.py <res/drawable-nodpi> [debug_sheet.png]"""
import sys, os
import numpy as np
from PIL import Image, ImageDraw
from scipy import ndimage

SRC = sys.argv[1]
SKIP = {"walk_left", "walk_right", "drag_left", "drag_right"}
# frames (atlas, frame index) where the letters are half-hidden / at the shirt edge and can't be fixed cleanly:
# they stay un-mirrored (one quick frame in a fast motion reads better than mirror writing). Checked by eye
# on the debug sheet.
# Purrsi reskin: the shirt now has a paw (no lettering), so every frame is flipped normally. The old set was
# {drop 5, listen 2, reading 2/3, siu 1/4/12, sleep 11}; keeping them unflipped made the cat face the wrong way
# for one frame.
KEEP_UNMIRRORED = set()
CELL = 192

def letter_mask(cell):
    rgb = cell[..., :3].astype(int).mean(axis=2)
    alpha = cell[..., 3]
    dark = (rgb < 70) & (alpha > 200)
    lab, n = ndimage.label(dark)
    if n == 0: return None
    sizes = ndimage.sum(dark, lab, range(1, n + 1))
    shirt = lab == (int(np.argmax(sizes)) + 1)
    if shirt.sum() < 600: return None
    closed = ndimage.binary_closing(shirt, structure=np.ones((5, 5)))
    holes = ndimage.binary_fill_holes(closed) & ~shirt & (alpha > 200) & (rgb > 150)
    hl, hn = ndimage.label(holes)
    keep = np.zeros_like(holes)
    for i, sl in enumerate(ndimage.find_objects(hl), start=1):
        h = sl[0].stop - sl[0].start; w = sl[1].stop - sl[1].start
        comp = hl[sl] == i
        if 3 <= h <= 24 and w <= 20 and comp.sum() >= 6: keep |= hl == i
    if keep.sum() < 25: return None
    ys, xs = np.nonzero(keep)
    if xs.max() - xs.min() > 60 or ys.max() - ys.min() > 30: return None
    # every letter must sit on (dark) shirt: its 2 px ring must be mostly dark
    ring = ndimage.binary_dilation(keep, iterations=2) & ~ndimage.binary_dilation(keep, iterations=1)
    if dark[ring].mean() < 0.75: return None
    return ndimage.binary_dilation(keep, iterations=1)

def fix_cell(cell):
    m = cell[:, ::-1].copy()
    mask = letter_mask(cell)
    if mask is None: return m, False
    shirt_rgb = np.median(cell[..., :3][(cell[..., :3].mean(axis=2) < 40) & (cell[..., 3] > 240)], axis=0)
    flipped = mask[:, ::-1]
    m[flipped, :3] = shirt_rgb.astype(np.uint8)
    m[flipped, 3] = 255
    # original letters, unflipped, moved to the mirrored position of their bounding box
    ys, xs = np.nonzero(mask)
    x0, x1 = xs.min(), xs.max() + 1
    nx0 = CELL - x1
    sub = cell[:, x0:x1]; subm = mask[:, x0:x1]
    region = m[:, nx0:nx0 + (x1 - x0)]
    region[subm] = sub[subm]
    return m, True

# Purrsi 1.1: the shirt carries one symmetric paw in the centre (tools/dark_shirt.py), no lettering at all,
# so the left-facing copy is a plain horizontal flip. The old letter fixer would treat the paw as text.
PURE_FLIP = True

fixed = total = 0
debug = []
for f in sorted(os.listdir(SRC)):
    if not (f.startswith("atlas_") and f.endswith(".webp")) or f.endswith("_m.webp"): continue
    name = f[6:-5]
    if name in SKIP: continue
    im = np.array(Image.open(os.path.join(SRC, f)).convert("RGBA"))
    out = im.copy()
    k = -1
    for cy in range(0, im.shape[0], CELL):
        for cx in range(0, im.shape[1], CELL):
            cell = im[cy:cy + CELL, cx:cx + CELL]
            k += 1
            if cell[..., 3].max() == 0: continue
            total += 1
            if PURE_FLIP:
                m, ok = cell[:, ::-1].copy(), False
            elif (name, k) in KEEP_UNMIRRORED:
                m, ok = cell.copy(), True
            else:
                m, ok = fix_cell(cell)
            fixed += ok
            out[cy:cy + CELL, cx:cx + CELL] = m
            debug.append((name, m, ok))
    Image.fromarray(out).save(os.path.join(SRC, f"atlas_{name}_m.webp"), "WEBP", quality=92, method=6)
print(f"cells={total} text fixed={fixed}")

if len(sys.argv) > 2:
    cols, w, h = 14, 132, 100
    rows = (len(debug) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * w, rows * (h + 12)), "white"); d = ImageDraw.Draw(sheet)
    for i, (n, m, ok) in enumerate(debug):
        c = Image.fromarray(m); bg = Image.new("RGB", c.size, "white"); bg.paste(c, mask=c.split()[3])
        x, y = (i % cols) * w, (i // cols) * (h + 12)
        sheet.paste(bg.crop((30, 70, 162, 170)), (x, y + 12))
        d.text((x + 2, y), f"{i}:{n[:10]}", fill="green" if ok else "red")
    for k, y0 in enumerate(range(0, sheet.height, 9 * (h + 12))):
        sheet.crop((0, y0, sheet.width, min(sheet.height, y0 + 9 * (h + 12)))).save(sys.argv[2].replace(".png", f"{k}.png"))

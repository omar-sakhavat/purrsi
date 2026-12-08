#!/usr/bin/env python3
"""Finds (and optionally recolours) leftover BLACK shirt patches on the purple-shirt cat atlases.

The v1.0.0 reskin turned the black shirt purple, but a few frames kept dark blobs where the shirt was split by
an arm / held object. A patch = a THICK dark blob (survives a morphological opening, so thin outlines and fold
lines are ignored) whose centre lies at/below the top of the purple shirt (the sunglasses are always above it).

  python3 tools/fix_shirt_patches.py --preview out.jpg     # mark patches in red, change nothing
  python3 tools/fix_shirt_patches.py --apply               # recolour in place (WEBP q88), then run mirror_atlases.py
"""
import argparse, glob, os, sys
import numpy as np
from PIL import Image
from scipy import ndimage as ndi

RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res", "drawable-nodpi")
CELL = 192
PURPLE = np.array([92, 62, 214], float)


def purple_mask(a):
    r, g, b = a[..., 0].astype(int), a[..., 1].astype(int), a[..., 2].astype(int)
    return (b > 120) & (b - r > 60) & (b - g > 80) & (a[..., 3] > 128)


def dark_mask(a):
    rgb = a[..., :3].astype(int)
    lum = 0.299 * rgb[..., 0] + 0.587 * rgb[..., 1] + 0.114 * rgb[..., 2]
    sat = rgb.max(-1) - rgb.min(-1)
    return (lum < 70) & (sat < 45) & (a[..., 3] > 128)


def find_patches(cell, min_area=20):
    """Returns a bool mask of patch pixels in one 192×192 RGBA cell.

    A leftover patch is usually a raised SLEEVE, separated from the purple body by the white arm, so it does not
    touch purple at all. What tells it apart from the sunglasses is position: the lenses always sit ABOVE the top
    of the shirt, a sleeve patch starts at / below it and stays within the shirt's horizontal span (+ an arm)."""
    pm, dm = purple_mask(cell), dark_mask(cell)
    if pm.sum() < 150:
        return np.zeros(dm.shape, bool)
    ys, xs = np.nonzero(pm)
    top, bottom, left, right = ys.min(), ys.max(), xs.min() - 26, xs.max() + 26
    core = ndi.binary_opening(dm, structure=np.ones((3, 3)))   # drops 1–2 px outlines / fold lines
    lab, n = ndi.label(core)
    blobs = []
    for i in range(1, n + 1):
        blob = lab == i
        a = int(blob.sum())
        if a >= min_area:
            blobs.append((blob, a) + tuple(ndi.center_of_mass(blob)))
    # two similar blobs side by side = the pair of sunglasses lenses (also when the cat is crouched or tilted)
    lens = set()
    for i, (_, a1, y1, x1) in enumerate(blobs):
        for j, (_, a2, y2, x2) in enumerate(blobs):
            if i < j and 0.4 <= a1 / a2 <= 2.5 and abs(y1 - y2) < 16 and 14 < abs(x1 - x2) < 36 and min(a1, a2) > 90:
                lens.update((i, j))
    out = np.zeros(dm.shape, bool)
    for k, (blob, a, cy, cx) in enumerate(blobs):
        if k in lens:
            continue
        yy, xx = np.nonzero(blob)
        h, w = np.ptp(yy) + 1, np.ptp(xx) + 1
        if a >= 120 and a / (np.pi * w * h / 4) >= 0.85 and min(w, h) / max(w, h) >= 0.7:
            continue   # a single solid round disc = one visible lens (side view / tilted head)
        if not (top - 1 <= cy <= bottom and left <= cx <= right):
            continue
        out |= ndi.binary_dilation(blob, iterations=1) & dm   # restore the 1 px the opening shaved
    return out


def recolour(cell, mask):
    a = cell.astype(float)
    pm = purple_mask(cell)
    if pm.any():
        ref = np.median(a[pm][:, :3], axis=0)
    else:
        ref = PURPLE
    lum = (0.299 * a[..., 0] + 0.587 * a[..., 1] + 0.114 * a[..., 2]) / 70.0
    shade = 0.82 + 0.18 * np.clip(lum, 0, 1)
    for c in range(3):
        a[..., c] = np.where(mask, ref[c] * shade, a[..., c])
    return a.clip(0, 255).astype(np.uint8)


def fix_reskin_leftovers(cell, key=None):
    """Side/back-view frames where the old reskin painted the far lens / the glasses band PURPLE and left the
    original shirt lettering white. Purple islands above the shirt -> lens black; white holes inside the shirt
    outline (no paw in these views) -> shirt purple. Returns the number of pixels changed."""
    pm, dm = purple_mask(cell), dark_mask(cell)
    lab, n = ndi.label(pm)
    if n == 0:
        return 0
    sizes = ndi.sum(pm, lab, range(1, n + 1))
    body = np.argmax(sizes) + 1
    top = np.nonzero(lab == body)[0].min()
    changed = 0
    lens_rgb = np.median(cell[dm & (cell[..., 3] > 200)][:, :3], axis=0) if dm.any() else np.array([20, 20, 20])
    for i in range(1, n + 1):
        if i == body or sizes[i - 1] < 40:
            continue
        isl = lab == i
        if ndi.center_of_mass(isl)[0] < top - 8:
            m = ndi.binary_dilation(isl, iterations=1) & (cell[..., 3] > 0) & ~dm
            cell[m, :3] = lens_rgb
            changed += int(m.sum())
    shirt = lab == body
    a = cell[..., :3].astype(int)
    white = (a.min(axis=2) > 170) & (cell[..., 3] > 0)
    box = TEXT_BOXES.get(key)
    if box:   # leftover strip of the OLD black shirt with white lettering -> shirt purple
        y0, y1, x0, x1 = box
        sl = (slice(y0, y1), slice(x0, x1))
        m = cell[sl][..., 3] > 0
        cell[sl][m, :3] = np.median(cell[shirt][:, :3], axis=0)
        changed += int(m.sum())
    return changed


# frames (0-based) that get fix_reskin_leftovers(); found by eye on the visual-QA contact sheets
LEFTOVER_FRAMES = {("atlas_listen.webp", 3), ("atlas_siu.webp", 7), ("atlas_siu.webp", 12)}
# (y0, y1, x0, x1) inside the 192 px cell, read off a pixel map of the frame
TEXT_BOXES = {("atlas_siu.webp", 7): (110, 118, 100, 111), ("atlas_siu.webp", 12): (109, 117, 69, 74)}


def atlases():
    return sorted(f for f in glob.glob(os.path.join(RES, "atlas_*.webp")) if not f.endswith("_m.webp")
                  and os.path.basename(f) not in SKIP)


# the held / waved sunglasses ARE the dark object in this pose
SKIP = {"atlas_glasses.webp"}
# individual frames where the flagged dark area is a real object (coffee in the mug, portal debris)
SKIP_FRAMES = {("atlas_coffee.webp", 17), ("atlas_portal_out.webp", 5)}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--preview")
    ap.add_argument("--apply", action="store_true")
    args = ap.parse_args()
    rows, total = [], 0
    for f in atlases():
        im = np.array(Image.open(f).convert("RGBA"))
        h, w = im.shape[:2]
        changed = im.copy()
        mark = im.copy()
        hits = []
        for y in range(0, h, CELL):
            for x in range(0, w, CELL):
                cell = im[y:y + CELL, x:x + CELL]
                key = (os.path.basename(f), (y // CELL) * (w // CELL) + x // CELL)
                if key in LEFTOVER_FRAMES:
                    fixed = recolour(cell, find_patches(cell)) if key not in SKIP_FRAMES else cell.copy()
                    k = fix_reskin_leftovers(fixed, key)
                    hits.append((key[1], f"leftover {k}"))
                    changed[y:y + CELL, x:x + CELL] = fixed
                    continue
                if key in SKIP_FRAMES:
                    continue
                m = find_patches(cell)
                if m.sum():
                    hits.append(((y // CELL) * (w // CELL) + x // CELL, int(m.sum())))
                    changed[y:y + CELL, x:x + CELL] = recolour(cell, m)
                    mk = mark[y:y + CELL, x:x + CELL]
                    mk[m] = [255, 0, 0, 255]
        total += len(hits)
        print(f"{os.path.basename(f):28s} patches in frames: {hits}")
        if hits:
            rows.append((os.path.basename(f), mark, changed))
        if args.apply and hits:
            Image.fromarray(changed, "RGBA").save(f, "WEBP", quality=88, alpha_quality=100, method=6)
    print("frames with patches:", total)
    if args.preview and rows:
        W = max(r[1].shape[1] for r in rows)
        H = sum(r[1].shape[0] * 2 for r in rows)
        S = Image.new("RGBA", (W, H), (236, 180, 200, 255))
        y = 0
        for _, mk, ch in rows:
            S.alpha_composite(Image.fromarray(mk, "RGBA"), (0, y)); y += mk.shape[0]
            S.alpha_composite(Image.fromarray(ch, "RGBA"), (0, y)); y += ch.shape[0]
        S.convert("RGB").save(args.preview, quality=88)
        print("preview:", args.preview, S.size)


if __name__ == "__main__":
    sys.exit(main())

#!/usr/bin/env python3
"""
Purrsi 1.1: charcoal shirt + one big centred paw.

  python3 tools/dark_shirt.py preview   -> /home/user/scratch/shirt_preview_*.png (nothing written to res/)
  python3 tools/dark_shirt.py apply     -> rewrites the 26 base atlases + ic_purrsi_fg.png in place
  (then run: python3 tools/mirror_atlases.py app/src/main/res/drawable-nodpi  to rebuild the _m flips)

Per frame (192 px cells):
  1. shirt pixels are unmixed as  a*PURPLE + b*WHITE + c*BLACK  (least squares) and re-mixed with CHARCOAL,
     so anti-aliased edges against fur / outline stay smooth;
  2. the old small paw (white blobs whose surrounding ring is mostly shirt) and tiny dark specks inside the shirt
     are painted over with shirt colour;
  3. a new paw (pad + 4 toes), ~1.45x the old one, is drawn at the shirt centroid, clipped to the shirt.
Run ONCE with apply (it is not idempotent: a second run finds no purple shirt).
"""
import sys, glob, os
import numpy as np
from PIL import Image, ImageDraw
from scipy import ndimage as ndi

RES = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "drawable-nodpi")
CELL = 192
PURPLE = np.array([88, 60, 206], float)
WHITE = np.array([255, 255, 255], float)
BLACK = np.array([0, 0, 0], float)
CHARCOAL = np.array([30, 30, 36], float)
GROW = 1.45


def shirt_mask(rgb, a):
    r, g, b = rgb[..., 0], rgb[..., 1], rgb[..., 2]
    return (a > 60) & (b > r + 35) & (b > g + 55)


def unmix(px):
    """px: (N,3) -> weights (N,3) for PURPLE, WHITE, BLACK (clipped, sum 1)."""
    # p - K = a(P-K) + b(W-K)
    A = np.stack([PURPLE - BLACK, WHITE - BLACK], 1)  # 3x2
    sol, *_ = np.linalg.lstsq(A, (px - BLACK).T, rcond=None)
    ab = np.clip(sol.T, 0, 1)
    s = ab.sum(1, keepdims=True)
    ab = np.where(s > 1, ab / s, ab)
    c = 1 - ab.sum(1, keepdims=True)
    return np.concatenate([ab, c], 1)


def paw_mask(size, cx, cy, S, ss=4):
    W, H = size
    m = Image.new("L", (W * ss, H * ss), 0)
    d = ImageDraw.Draw(m)

    def ell(x, y, rx, ry):
        X, Y = (cx + x * S) * ss, (cy + y * S) * ss
        d.ellipse([X - rx * S * ss, Y - ry * S * ss, X + rx * S * ss, Y + ry * S * ss], fill=255)

    ell(0, 0.22, 0.30, 0.24)          # main pad   (paw spans x -0.52..0.52, y -0.57..0.46)
    ell(-0.40, -0.22, 0.12, 0.13)     # toes, each clearly separated from the pad
    ell(-0.14, -0.43, 0.115, 0.14)
    ell(0.14, -0.43, 0.115, 0.14)
    ell(0.40, -0.22, 0.12, 0.13)
    return np.array(m.resize((W, H), Image.LANCZOS)).astype(float) / 255.0


def process_cell(cell, stats, fixed_w=None):
    rgb = cell[..., :3].astype(float)
    a = cell[..., 3].astype(float)
    M = shirt_mask(cell[..., :3].astype(int), a)
    core = M & (a > 200)
    M = M & ndi.binary_dilation(core, iterations=2)   # drop faint purple glow (icon) far from the opaque shirt
    if M.sum() < 60:
        return cell
    filled = ndi.binary_fill_holes(ndi.binary_closing(M, iterations=2)) | M
    shirt_core = M & (a > 200)
    # --- old paw + specks ---------------------------------------------------------------------------------
    lum = rgb.mean(-1)
    white = (lum > 170) & (a > 120) & ~M
    dark = (lum < 90) & (a > 120) & ~M
    erase = np.zeros_like(M)
    paw_boxes = []
    for mask, kind in ((white, "w"), (dark, "d")):
        lab, n = ndi.label(mask)
        for i in range(1, n + 1):
            comp = lab == i
            area = comp.sum()
            ys_, xs_ = np.nonzero(comp)
            if kind == "w" and not (3 <= area <= 220 and max(xs_.ptp() if False else xs_.max() - xs_.min(), ys_.max() - ys_.min()) <= 20):
                continue
            if kind == "d" and area > 10:
                continue
            ring = ndi.binary_dilation(comp, iterations=2) & ~comp
            frac = (shirt_core[ring]).mean() if ring.any() else 0
            if frac >= (0.6 if kind == "w" else 0.75):
                erase |= comp
                if kind == "w":
                    paw_boxes.append((xs_.min(), ys_.min(), xs_.max(), ys_.max(), area))
    # include anti-aliased rim around erased blobs that is not outline-dark
    rim = ndi.binary_dilation(erase, iterations=2) & ~erase & (filled | M) & (a > 60)
    erase_all = erase | rim
    # --- recolour shirt ------------------------------------------------------------------------------------
    out = cell.astype(float).copy()
    zone = (M | ndi.binary_dilation(M, iterations=1)) & (a > 0) & ~erase_all
    if zone.any():
        w = unmix(rgb[zone])
        purple_w = w[:, 0:1]
        keep = (purple_w[:, 0] > 0.04)
        newc = w[:, 0:1] * CHARCOAL + w[:, 1:2] * WHITE + w[:, 2:3] * BLACK
        cur = rgb[zone]
        cur[keep] = newc[keep]
        out[..., :3][zone] = cur
    out[..., :3][erase_all] = CHARCOAL
    out[..., 3][erase_all] = np.maximum(out[..., 3][erase_all], 255 * (erase[erase_all] | (a[erase_all] > 200)))
    # --- new paw -----------------------------------------------------------------------------------------
    if paw_boxes:
        # keep only the cluster around the biggest blob (pad + toes); lone far blobs are just painted over
        big = max(paw_boxes, key=lambda b: b[4])
        bx, by = (big[0] + big[2]) / 2, (big[1] + big[3]) / 2
        paw_boxes = [b for b in paw_boxes if abs((b[0] + b[2]) / 2 - bx) <= 14 and abs((b[1] + b[3]) / 2 - by) <= 14]
    if paw_boxes:
        x0 = min(b[0] for b in paw_boxes); y0 = min(b[1] for b in paw_boxes)
        x1 = max(b[2] for b in paw_boxes); y1 = max(b[3] for b in paw_boxes)
        old_w = max(x1 - x0 + 1, y1 - y0 + 1)
        stats.setdefault("olds", []).append(old_w)
        if fixed_w:
            old_w = fixed_w
        shirt_full = filled | erase_all
        ys, xs = np.nonzero(shirt_full)
        cx, cy = xs.mean(), ys.mean()
        bw = xs.max() - xs.min() + 1; bh = ys.max() - ys.min() + 1
        target = min(old_w * GROW, bw * 0.50)
        S = target / 1.04  # paw is ~1.04 units wide, 1.03 tall
        col = shirt_full[:, int(round(min(max(cx, 0), cell.shape[1] - 1)))]
        cys = np.nonzero(col)[0]
        top_y, bot_y = (cys.min(), cys.max()) if len(cys) else (ys.min(), ys.max())
        avail = (bot_y - top_y) - 6
        if 1.03 * S > avail:
            S = max(avail, 4) / 1.03
            target = S * 1.04
        cy = cy + 0.06 * S
        cy = max(cy, top_y + 3 + 0.57 * S)
        cy = min(cy, bot_y - 3 - 0.46 * S)
        cov = paw_mask((cell.shape[1], cell.shape[0]), cx, cy, S)
        clip = ndi.binary_erosion(shirt_full, iterations=1).astype(float)
        clip = ndi.gaussian_filter(clip, 0.5)
        cov = np.clip(cov * clip, 0, 1)
        o = out[..., :3]
        out[..., :3] = o * (1 - cov[..., None]) + WHITE * cov[..., None]
        stats["paws"] += 1
        stats["sizes"].append((old_w, round(target, 1)))
    stats["cells"] += 1
    return np.clip(out, 0, 255).round().astype(np.uint8)


def process_image(arr, cell=CELL):
    H, W = arr.shape[:2]
    # pass 1: measure the old paw in every frame -> one paw size for the whole animation (no flicker)
    probe = {"cells": 0, "paws": 0, "sizes": []}
    for y in range(0, H, cell):
        for x in range(0, W, cell):
            process_cell(arr[y:y + cell, x:x + cell], probe)
    olds = probe.get("olds", [])
    fixed = float(np.median(olds)) if olds else None
    stats = {"cells": 0, "paws": 0, "sizes": [], "fixed": fixed}
    out = arr.copy()
    for y in range(0, H, cell):
        for x in range(0, W, cell):
            out[y:y + cell, x:x + cell] = process_cell(arr[y:y + cell, x:x + cell], stats, fixed)
    return out, stats


def bases():
    return sorted(p for p in glob.glob(os.path.join(RES, "atlas_*.webp")) if not p.endswith("_m.webp"))


def main():
    mode = sys.argv[1] if len(sys.argv) > 1 else "preview"
    os.makedirs("/home/user/scratch", exist_ok=True)
    sheets = []
    for p in bases():
        arr = np.array(Image.open(p).convert("RGBA"))
        out, st = process_image(arr)
        name = os.path.basename(p)
        print(f"{name:28s} cells={st['cells']:2d} paws={st['paws']:2d} sizes={st['sizes'][:3]}")
        if mode == "apply":
            Image.fromarray(out).save(p, "WEBP", lossless=True, quality=100, method=6)
        else:
            bg = Image.new("RGBA", (arr.shape[1], arr.shape[0]), (205, 205, 210, 255))
            bg.alpha_composite(Image.fromarray(out))
            sheets.append((name, bg.convert("RGB")))
    # icon (288 px, single image)
    ip = os.path.join(RES, "ic_purrsi_fg.png")
    ia = np.array(Image.open(ip).convert("RGBA"))
    io, st = process_image(ia, cell=ia.shape[0])
    print("ic_purrsi_fg.png", st)
    if mode == "apply":
        Image.fromarray(io).save(ip)
    else:
        bg = Image.new("RGBA", (ia.shape[1], ia.shape[0]), (205, 205, 210, 255)); bg.alpha_composite(Image.fromarray(io))
        bg.convert("RGB").save("/home/user/scratch/shirt_preview_icon.png")
        # 4 atlases per sheet, half size
        for k in range(0, len(sheets), 4):
            part = sheets[k:k + 4]
            w = part[0][1].width // 2; h = part[0][1].height // 2
            sheet = Image.new("RGB", (w, h * len(part)), "white")
            for j, (_, im) in enumerate(part):
                sheet.paste(im.resize((w, h), Image.LANCZOS), (0, j * h))
            sheet.save(f"/home/user/scratch/shirt_preview_{k // 4}.png")


if __name__ == "__main__":
    main()

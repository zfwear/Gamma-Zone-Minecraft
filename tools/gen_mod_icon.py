# -*- coding: utf-8 -*-
"""Generate the 64x64 pixel-art mod icon (icon.png) for Gamma Zone (pure Python, no deps).

Motif: one bold, glowing lowercase gamma (γ) as the single hero element on a dark rounded tile,
surrounded by four thin cyan zone corner brackets.
"""
import math
import os
import struct
import zlib

OUT = 64
N = 32          # logical pixel grid: one logical cell = 2x2 output pixels (crisp pixel-art edges)
S = OUT // N

HERE = os.path.dirname(os.path.abspath(__file__))
OUT_JAR = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources", "icon.png"))
OUT_ROOT = os.path.normpath(os.path.join(HERE, "..", "icon.png"))


def clamp(v, lo=0.0, hi=1.0):
    return lo if v < lo else hi if v > hi else v


def inside_tile(px, py):
    """Rounded-square tile mask in logical coordinates (0..N)."""
    cx = cy = N / 2.0
    hs = N / 2.0
    radius = 6.5
    qx = abs(px - cx) - hs + radius
    qy = abs(py - cy) - hs + radius
    d = math.hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - radius
    return d <= 0.0


def chaikin(pts, iters):
    for _ in range(iters):
        out = [pts[0]]
        for i in range(len(pts) - 1):
            p, q = pts[i], pts[i + 1]
            out.append((0.75 * p[0] + 0.25 * q[0], 0.75 * p[1] + 0.25 * q[1]))
            out.append((0.25 * p[0] + 0.75 * q[0], 0.25 * p[1] + 0.75 * q[1]))
        out.append(pts[-1])
        pts = out
    return pts


def seg_dist(px, py, a, b):
    vx, vy = b[0] - a[0], b[1] - a[1]
    wx, wy = px - a[0], py - a[1]
    l2 = vx * vx + vy * vy
    t = 0.0 if l2 == 0 else max(0.0, min(1.0, (wx * vx + wy * vy) / l2))
    return math.hypot(px - (a[0] + vx * t), py - (a[1] + vy * t))


def poly_sdf(px, py, strokes):
    d = 1e9
    for pts, r in strokes:
        for i in range(len(pts) - 1):
            d = min(d, seg_dist(px, py, pts[i], pts[i + 1]) - r)
    return d


# --- lowercase gamma glyph -------------------------------------------------------------------
LEFT_ARM = [(8.0, 5.9), (17.3, 15.5)]
DESCENDER = chaikin([(24.0, 5.9), (20.7, 10.6), (18.5, 14.9), (16.9, 18.9),
                     (15.8, 22.4), (14.1, 24.9), (11.4, 25.9), (8.7, 25.4), (7.2, 23.7)], 3)
STROKES = [(LEFT_ARM, 1.52), (DESCENDER, 1.52)]


def glyph_sdf(px, py):
    return poly_sdf(px, py, STROKES)


# --- colors ----------------------------------------------------------------------------------
BG_TOP = (13, 16, 30)
BG_BOTTOM = (22, 27, 50)
GLOW = (160, 255, 90)
CYAN = (79, 233, 255)
OUTLINE = (9, 13, 24)
G_TOP = (255, 247, 150)
G_MID = (200, 255, 60)
G_BOTTOM = (110, 214, 34)


def glyph_gradient(y):
    """y in logical units; returns (r,g,b) for the glyph fill."""
    t = clamp((y - 4.2) / (27.2 - 4.2))
    if t < 0.5:
        u = t / 0.5
        return [G_TOP[i] + (G_MID[i] - G_TOP[i]) * u for i in range(3)]
    u = (t - 0.5) / 0.5
    return [G_MID[i] + (G_BOTTOM[i] - G_MID[i]) * u for i in range(3)]


def bracket_cells(inset, arm, corner):
    """Cell coordinates of one L-shaped corner bracket (1 logical cell thick)."""
    lo = inset
    hi = N - 1 - inset
    cells = []
    if corner == 'TL':
        cells += [(lo + i, lo) for i in range(arm)] + [(lo, lo + i) for i in range(arm)]
    elif corner == 'TR':
        cells += [(hi - i, lo) for i in range(arm)] + [(hi, lo + i) for i in range(arm)]
    elif corner == 'BL':
        cells += [(lo + i, hi) for i in range(arm)] + [(lo, hi - i) for i in range(arm)]
    else:
        cells += [(hi - i, hi) for i in range(arm)] + [(hi, hi - i) for i in range(arm)]
    return cells


def build_icon():
    # logical masks
    glyph = [[False] * N for _ in range(N)]
    for y in range(N):
        for x in range(N):
            glyph[y][x] = glyph_sdf(x + 0.5, y + 0.5) <= 0.0

    def solid(x, y):
        return 0 <= x < N and 0 <= y < N and glyph[y][x]

    outline = [[False] * N for _ in range(N)]
    for y in range(N):
        for x in range(N):
            if glyph[y][x]:
                continue
            near = False
            for dy in (-1, 0, 1):
                for dx in (-1, 0, 1):
                    if (dx or dy) and solid(x + dx, y + dy):
                        near = True
            outline[y][x] = near

    brackets = [[False] * N for _ in range(N)]
    for corner in ('TL', 'TR', 'BL', 'BR'):
        for (cx, cy) in bracket_cells(2, 5, corner):
            if 0 <= cx < N and 0 <= cy < N and inside_tile(cx + 0.5, cy + 0.5):
                brackets[cy][cx] = True

    # per-cell bevel flags: +1 highlight (upper-left edge), -1 shade (lower-right edge)
    bevel = [[0] * N for _ in range(N)]
    for y in range(N):
        for x in range(N):
            if not glyph[y][x]:
                continue
            if not solid(x - 1, y - 1) and not solid(x - 1, y) and not solid(x, y - 1):
                bevel[y][x] = 1
            elif not solid(x + 1, y + 1) and not solid(x + 1, y) and not solid(x, y + 1):
                bevel[y][x] = -1

    # render 64x64 output
    img = [[(0, 0, 0, 0) for _ in range(OUT)] for _ in range(OUT)]
    for oy in range(OUT):
        for ox in range(OUT):
            lx = (ox + 0.5) / S
            ly = (oy + 0.5) / S
            if not inside_tile(lx, ly):
                continue
            cell_x = min(N - 1, int(lx))
            cell_y = min(N - 1, int(ly))
            t = ly / N
            # base tile gradient + vignette
            vig = 1.0 - 0.28 * clamp((math.hypot(lx - N / 2.0, ly - N / 2.0) / 22.0) ** 2)
            r = (BG_TOP[0] + (BG_BOTTOM[0] - BG_TOP[0]) * t) * vig
            g = (BG_TOP[1] + (BG_BOTTOM[1] - BG_TOP[1]) * t) * vig
            b = (BG_TOP[2] + (BG_BOTTOM[2] - BG_TOP[2]) * t) * vig

            if glyph[cell_y][cell_x]:
                gc = glyph_gradient(ly)
                r, g, b = gc[0], gc[1], gc[2]
                bv = bevel[cell_y][cell_x]
                if bv > 0:
                    r = r + (255 - r) * 0.45
                    g = g + (255 - g) * 0.45
                    b = b + (240 - b) * 0.45
                elif bv < 0:
                    r = r + (25 - r) * 0.32
                    g = g + (55 - g) * 0.32
                    b = b + (10 - b) * 0.32
            elif outline[cell_y][cell_x]:
                r, g, b = OUTLINE
            elif brackets[cell_y][cell_x]:
                r, g, b = CYAN
            else:
                # smooth glow behind the glyph
                d = glyph_sdf(lx, ly)
                if d > 0.0:
                    a = 0.40 * math.exp(-d / 2.7)
                    if a > 0.003:
                        r = GLOW[0] * a + r * (1.0 - a)
                        g = GLOW[1] * a + g * (1.0 - a)
                        b = GLOW[2] * a + b * (1.0 - a)

            img[oy][ox] = (int(round(clamp(r, 0, 255))), int(round(clamp(g, 0, 255))),
                           int(round(clamp(b, 0, 255))), 255)
    return img


def save_png(img, path):
    h = len(img)
    w = len(img[0])
    raw = bytearray()
    for y in range(h):
        raw.append(0)
        for x in range(w):
            raw.extend(img[y][x])

    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    png += chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


def main():
    img = build_icon()
    save_png(img, OUT_JAR)
    save_png(img, OUT_ROOT)
    print("wrote", OUT_JAR)
    print("wrote", OUT_ROOT)


if __name__ == "__main__":
    main()

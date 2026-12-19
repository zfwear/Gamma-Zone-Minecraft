# -*- coding: utf-8 -*-
"""Generate the 64x64 pixel-art mod icon (icon.png) for Gamma Zone (pure Python, no deps)."""
import math
import os
import struct
import zlib

W = H = 64
HERE = os.path.dirname(os.path.abspath(__file__))
OUT_JAR = os.path.normpath(os.path.join(HERE, "..", "src", "main", "resources", "icon.png"))
OUT_ROOT = os.path.normpath(os.path.join(HERE, "..", "icon.png"))


def clamp(v, lo, hi):
    return lo if v < lo else hi if v > hi else v


def hexc(s):
    s = s.lstrip("#")
    return (int(s[0:2], 16), int(s[2:4], 16), int(s[4:6], 16))


def blend(dst, src):
    sr, sg, sb, sa = src
    dr, dg, db, da = dst
    if sa <= 0:
        return dst
    if da == 0:
        return (sr, sg, sb, sa)
    sa_f = sa / 255.0
    da_f = da / 255.0
    out_a = sa_f + da_f * (1.0 - sa_f)
    r = (sr * sa_f + dr * da_f * (1.0 - sa_f)) / out_a
    g = (sg * sa_f + dg * da_f * (1.0 - sa_f)) / out_a
    b = (sb * sa_f + db * da_f * (1.0 - sa_f)) / out_a
    return (int(round(clamp(r, 0, 255))), int(round(clamp(g, 0, 255))), int(round(clamp(b, 0, 255))), int(round(out_a * 255)))


def put(img, x, y, color, alpha=255.0):
    if 0 <= x < W and 0 <= y < H and alpha > 1.5:
        r, g, b = color
        img[y][x] = blend(img[y][x], (r, g, b, int(clamp(alpha, 0, 255))))


def new_img():
    return [[(0, 0, 0, 0) for _ in range(W)] for _ in range(H)]


def sdf_round_rect(px, py, cx, cy, hw, hh, rad):
    qx = abs(px - cx) - hw + rad
    qy = abs(py - cy) - hh + rad
    return math.hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - rad


def rrect(img, cx, cy, hw, hh, rad, color, alpha=255.0):
    for y in range(H):
        for x in range(W):
            d = sdf_round_rect(x + 0.5, y + 0.5, cx, cy, hw, hh, rad)
            cov = clamp(0.5 - d, 0.0, 1.0)
            put(img, x, y, color, cov * alpha)


def rrect_ring(img, cx, cy, hw, hh, rad, thick, color, alpha=255.0):
    for y in range(H):
        for x in range(W):
            d = sdf_round_rect(x + 0.5, y + 0.5, cx, cy, hw, hh, rad)
            cov = clamp(0.5 - abs(d + thick / 2.0) + thick / 2.0, 0.0, 1.0) if False else clamp(0.5 + thick / 2.0 - abs(d), 0.0, 1.0)
            put(img, x, y, color, cov * alpha)


def disc(img, cx, cy, r, color, alpha=255.0):
    for y in range(H):
        for x in range(W):
            d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            put(img, x, y, color, clamp(r + 0.5 - d, 0.0, 1.0) * alpha)


def ring(img, cx, cy, r_out, r_in, color, alpha=255.0):
    for y in range(H):
        for x in range(W):
            d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            cov = clamp(r_out + 0.5 - d, 0.0, 1.0) * clamp(d - r_in + 0.5, 0.0, 1.0)
            put(img, x, y, color, cov * alpha)


def rect(img, x0, y0, x1, y1, color, alpha=255.0):
    for y in range(H):
        for x in range(W):
            px, py = x + 0.5, y + 0.5
            cov_x = clamp(min(px - x0, x1 - px) + 0.5, 0.0, 1.0)
            cov_y = clamp(min(py - y0, y1 - py) + 0.5, 0.0, 1.0)
            put(img, x, y, color, cov_x * cov_y * alpha)


def build_icon():
    img = new_img()

    # 1. 圆角方形底板：深紫到深蓝的竖向渐变
    top = hexc("1b1238")
    bot = hexc("2c1f63")
    for y in range(H):
        t = y / (H - 1)
        base = (
            int(top[0] + (bot[0] - top[0]) * t),
            int(top[1] + (bot[1] - top[1]) * t),
            int(top[2] + (bot[2] - top[2]) * t),
        )
        for x in range(W):
            d = sdf_round_rect(x + 0.5, y + 0.5, 32, 32, 29.5, 29.5, 9.0)
            cov = clamp(0.5 - d, 0.0, 1.0)
            if cov > 0:
                # 轻微暗角
                vig = 1.0 - 0.22 * clamp((math.hypot(x + 0.5 - 32, y + 0.5 - 32) / 44.0) ** 2, 0.0, 1.0)
                col = (int(base[0] * vig), int(base[1] * vig), int(base[2] * vig))
                put(img, x, y, col, cov * 255.0)

    # 2. 金色描边
    rrect_ring(img, 32, 32, 29.5, 29.5, 9.0, 2.2, hexc("f4c542"), 255.0)
    rrect_ring(img, 32, 32, 27.4, 27.4, 8.0, 0.8, hexc("fff2b0"), 170.0)

    # 3. 青色片区角框（L 形四角 + 小方块角点）
    cyan = hexc("5ff0ff")
    cyan_d = hexc("2fb8d8")
    inset = 9.0
    arm = 9.0
    thick = 2.4
    lo, hi = inset, 64.0 - inset
    for (cx, sy, sx) in ((lo, -1, 1), (hi, -1, -1), (lo, 1, 1), (hi, 1, -1)):
        cy = lo if sy == -1 else hi
        x0, x1 = (cx, cx + arm) if sx == 1 else (cx - arm, cx)
        y0, y1 = (cy, cy + thick) if sy == -1 else (cy - thick, cy)
        rect(img, x0, y0, x1, y1, cyan_d)
        rect(img, x0 + (0.4 if sx == 1 else 0), y0 + (0.4 if sy == -1 else 0), x1 - (0.4 if sx == -1 else 0), y1 - (0.4 if sy == 1 else 0), cyan)
        # 角点小方块
        bx0, bx1 = (cx - 2.6, cx + 2.6) if sx == 1 else (cx - 2.6, cx + 2.6)
        by0, by1 = (cy - 2.6, cy + 2.6)
        rect(img, bx0, by0, bx1, by1, hexc("171226"))
        rect(img, bx0 + 0.8, by0 + 0.8, bx1 - 0.8, by1 - 0.8, cyan)
        rect(img, bx0 + 1.6, by0 + 1.6, bx0 + 2.6, by0 + 2.6, hexc("e8fdff"))

    # 4. 中央发光伽马核心
    disc(img, 32, 32, 16.2, hexc("171226"))       # 外描边
    disc(img, 32, 32, 14.6, hexc("3a2870"))       # 深紫环底
    ring(img, 32, 32, 13.6, 11.4, hexc("6d4fd6"))  # 紫色环
    ring(img, 32, 32, 12.6, 11.8, hexc("9d86f0"), 200.0)
    disc(img, 32, 32, 10.4, hexc("1c1438"))       # 内腔
    disc(img, 32, 32, 9.2, hexc("5f9e24"))        # 光晕
    disc(img, 32, 32, 7.4, hexc("b9f53e"))
    disc(img, 32, 32, 5.2, hexc("e6ff8a"))
    disc(img, 31.4, 31.2, 2.7, hexc("fbffe2"))
    disc(img, 30.8, 30.6, 1.3, hexc("ffffff"))

    # 5. 四颗漂浮光点
    for (sx, sy) in ((13.5, 15.5), (50.5, 17.0), (48.5, 49.5), (16.5, 47.5)):
        disc(img, sx, sy, 1.35, hexc("e9ff8a"))
        disc(img, sx - 0.3, sy - 0.3, 0.55, hexc("ffffff"))
    return img


def save_png(img, path):
    raw = bytearray()
    for y in range(H):
        raw.append(0)
        for x in range(W):
            raw.extend(img[y][x])

    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0))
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

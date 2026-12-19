# -*- coding: utf-8 -*-
"""Generate 16x16 pixel-art item textures for Gamma Zone (pure Python, no deps)."""
import math
import os
import struct
import zlib

W = H = 16
OUT_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "gammazone", "textures", "item")


def new_img():
    return [[(0, 0, 0, 0) for _ in range(W)] for _ in range(H)]


def clamp(v, lo, hi):
    return lo if v < lo else hi if v > hi else v


def blend(dst, src):
    sr, sg, sb, sa = src
    dr, dg, db, da = dst
    if sa <= 0:
        return dst
    if dst[3] == 0:
        return (sr, sg, sb, sa)
    sa_f = sa / 255.0
    da_f = da / 255.0
    out_a = sa_f + da_f * (1.0 - sa_f)
    if out_a <= 0.0001:
        return (0, 0, 0, 0)
    r = (sr * sa_f + dr * da_f * (1.0 - sa_f)) / out_a
    g = (sg * sa_f + dg * da_f * (1.0 - sa_f)) / out_a
    b = (sb * sa_f + db * da_f * (1.0 - sa_f)) / out_a
    return (int(round(clamp(r, 0, 255))), int(round(clamp(g, 0, 255))), int(round(clamp(b, 0, 255))), int(round(out_a * 255)))


def put(img, x, y, color, alpha):
    if 0 <= x < W and 0 <= y < H and alpha > 2:
        r, g, b = color
        img[y][x] = blend(img[y][x], (r, g, b, int(clamp(alpha, 0, 255))))


def hexc(s):
    s = s.lstrip("#")
    return (int(s[0:2], 16), int(s[2:4], 16), int(s[4:6], 16))


def dist_seg(px, py, x1, y1, x2, y2):
    vx, vy = x2 - x1, y2 - y1
    wx, wy = px - x1, py - y1
    l2 = vx * vx + vy * vy
    t = 0.0 if l2 == 0 else clamp((wx * vx + wy * vy) / l2, 0.0, 1.0)
    cx, cy = x1 + t * vx, y1 + t * vy
    return math.hypot(px - cx, py - cy)


def disc(img, cx, cy, r, color, alpha=255.0):
    for y in range(H):
        for x in range(W):
            d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            cov = clamp(r + 0.5 - d, 0.0, 1.0)
            put(img, x, y, color, cov * alpha)


def ring(img, cx, cy, r_out, r_in, color, alpha=255.0):
    for y in range(H):
        for x in range(W):
            d = math.hypot(x + 0.5 - cx, y + 0.5 - cy)
            cov = clamp(r_out + 0.5 - d, 0.0, 1.0) * clamp(d - r_in + 0.5, 0.0, 1.0)
            put(img, x, y, color, cov * alpha)


def line(img, x1, y1, x2, y2, r, color, alpha=255.0):
    for y in range(H):
        for x in range(W):
            d = dist_seg(x + 0.5, y + 0.5, x1, y1, x2, y2)
            cov = clamp(r + 0.5 - d, 0.0, 1.0)
            put(img, x, y, color, cov * alpha)


def rot_rect(img, cx, cy, hw, hh, deg, radius, color, alpha=255.0):
    a = math.radians(deg)
    ca, sa = math.cos(a), math.sin(a)
    for y in range(H):
        for x in range(W):
            dx, dy = x + 0.5 - cx, y + 0.5 - cy
            lx = dx * ca + dy * sa
            ly = -dx * sa + dy * ca
            qx = abs(lx) - hw + radius
            qy = abs(ly) - hh + radius
            d = math.hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - radius
            cov = clamp(0.5 - d, 0.0, 1.0)
            put(img, x, y, color, cov * alpha)


def save_png(img, path):
    raw = bytearray()
    for y in range(H):
        raw.append(0)
        for x in range(W):
            raw.extend(img[y][x])

    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        c += struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
        return c

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", W, H, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    png += chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


OUTLINE = hexc("171226")
DARK = hexc("2a2030")


def make_zone_ruler():
    img = new_img()
    x1, y1, x2, y2 = 2.6, 13.4, 13.0, 3.0
    line(img, x1, y1, x2, y2, 2.5, DARK)
    line(img, x1, y1, x2, y2, 1.75, hexc("d29a2e"))
    line(img, x1, y1, x2, y2, 1.35, hexc("f4c542"))
    line(img, x1 - 0.45, y1 - 0.55, x2 - 0.45, y2 - 0.55, 0.45, hexc("fff2b0"))
    # 刻度
    for t in (0.24, 0.42, 0.60, 0.78):
        px, py = x1 + (x2 - x1) * t, y1 + (y2 - y1) * t
        nx, ny = 0.707, 0.707
        line(img, px - nx * 1.3, py - ny * 1.3, px + nx * 0.5, py + ny * 0.5, 0.32, hexc("a8731f"))
    # 两端青色角点
    for (cx, cy) in ((x1, y1), (x2, y2)):
        disc(img, cx, cy, 2.6, DARK)
        disc(img, cx, cy, 1.85, hexc("2fb8d8"))
        disc(img, cx, cy, 1.45, hexc("5ff0ff"))
        disc(img, cx - 0.5, cy - 0.5, 0.62, hexc("e8fdff"))
    return img


def make_gamma_core():
    img = new_img()
    disc(img, 8, 8, 7.35, OUTLINE)
    disc(img, 8, 8, 6.45, hexc("3a2870"))
    ring(img, 8, 8, 5.9, 5.0, hexc("6d4fd6"))
    disc(img, 8, 8, 4.7, hexc("1c1438"))
    disc(img, 8, 8, 4.15, hexc("5f9e24"))
    disc(img, 8, 8, 3.35, hexc("b9f53e"))
    disc(img, 8, 8, 2.25, hexc("e6ff8a"))
    disc(img, 7.8, 7.8, 1.25, hexc("fbffe2"))
    disc(img, 7.6, 7.6, 0.55, hexc("ffffff"))
    for (sx, sy) in ((3.3, 3.9), (12.7, 5.2), (11.9, 12.4), (4.2, 11.8)):
        disc(img, sx, sy, 0.6, hexc("e9ff8a"))
    return img


def make_gamma_tuner():
    img = new_img()
    disc(img, 8, 8, 7.35, OUTLINE)
    disc(img, 8, 8, 6.5, hexc("6f778c"))
    disc(img, 8, 8, 6.05, hexc("aab2c4"))
    disc(img, 8, 8, 5.25, hexc("7d869b"))
    disc(img, 8, 8, 4.75, hexc("252b40"))
    # 太阳刻度
    for k in range(8):
        ang = math.pi * 2 * k / 8.0
        r1, r2 = (2.45, 3.9) if k % 2 == 0 else (2.6, 3.45)
        line(img, 8 + math.cos(ang) * r1, 8 + math.sin(ang) * r1,
             8 + math.cos(ang) * r2, 8 + math.sin(ang) * r2, 0.48, hexc("ffd84d"))
    disc(img, 8, 8, 1.9, hexc("ffd84d"))
    disc(img, 7.7, 7.7, 1.05, hexc("fff3b8"))
    # 顶部红色指针
    disc(img, 8, 2.15, 1.15, OUTLINE)
    disc(img, 8, 2.15, 0.78, hexc("ff5a6e"))
    disc(img, 7.8, 1.95, 0.3, hexc("ffd0d6"))
    return img


def make_zone_eraser():
    img = new_img()
    cx, cy, deg = 7.6, 8.6, -28.0
    a = math.radians(deg)
    ca, sa = math.cos(a), math.sin(a)
    rot_rect(img, cx, cy, 5.6, 3.5, deg, 1.3, OUTLINE)
    rot_rect(img, cx, cy, 4.7, 2.65, deg, 0.95, hexc("ff7d9e"))
    # 下半部浅色 + 分界带
    for y in range(H):
        for x in range(W):
            dx, dy = x + 0.5 - cx, y + 0.5 - cy
            lx = dx * ca + dy * sa
            ly = -dx * sa + dy * ca
            qx = abs(lx) - 4.7 + 0.95
            qy = abs(ly) - 2.65 + 0.95
            d = math.hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - 0.95
            cov = clamp(0.5 - d, 0.0, 1.0)
            if cov > 0 and ly > -0.35:
                if ly < 0.15:
                    put(img, x, y, hexc("d94b76"), cov * 255)
                else:
                    put(img, x, y, hexc("f6f1fb"), cov * 255)
    # 高光
    rot_rect(img, cx - 2.2, cy - 1.2, 1.7, 0.45, deg, 0.3, hexc("ffc2d3"), 190)
    # 清除的碎屑光点
    for (sx, sy, r) in ((12.8, 3.3, 0.72), (11.4, 1.9, 0.5), (14.0, 5.6, 0.5)):
        disc(img, sx, sy, r, hexc("7ff0ff"))
    return img


def make_zone_probe():
    img = new_img()
    lx, ly = 9.9, 6.1
    # 手柄
    line(img, 6.6, 9.4, 3.0, 13.0, 2.05, OUTLINE)
    line(img, 6.6, 9.4, 3.2, 12.8, 1.3, hexc("8a5a3c"))
    line(img, 6.3, 9.15, 3.3, 12.15, 0.42, hexc("cf9464"))
    # 镜框
    disc(img, lx, ly, 5.0, OUTLINE)
    disc(img, lx, ly, 4.25, hexc("56688c"))
    ring(img, lx, ly, 4.1, 3.5, hexc("9fb4d8"))
    # 镜片
    disc(img, lx, ly, 3.45, hexc("3fb4d8"))
    disc(img, lx, ly, 2.95, hexc("78e2fb"), 225)
    disc(img, lx - 1.05, ly - 1.05, 1.05, hexc("ffffff"), 235)
    disc(img, lx + 1.35, ly + 1.3, 0.55, hexc("e6fbff"), 200)
    return img


def make_zone_manager():
    """片区管理器 2D 图标：紫色边框的平板终端 + 青色屏幕 + 绿/金/白三颗按钮。"""
    img = new_img()
    rot_rect(img, 8, 8, 5.7, 6.7, 0.0, 1.7, OUTLINE)
    rot_rect(img, 8, 8, 4.9, 5.9, 0.0, 1.25, hexc("6d4fd6"))
    rot_rect(img, 8, 7.3, 3.95, 3.45, 0.0, 0.65, hexc("2f9cc0"))
    rot_rect(img, 8, 7.2, 3.3, 2.8, 0.0, 0.45, hexc("7fe6ff"))
    line(img, 5.4, 5.5, 9.2, 5.5, 0.5, hexc("e6fbff"))
    line(img, 5.4, 7.1, 8.0, 7.1, 0.45, hexc("e6fbff"))
    disc(img, 5.3, 12.3, 0.95, hexc("b9f53e"))
    disc(img, 8.0, 12.3, 0.95, hexc("f4c542"))
    disc(img, 10.7, 12.3, 0.95, hexc("ffffff"))
    return img


def main():
    makers = {
        "zone_ruler": make_zone_ruler,
        "gamma_core": make_gamma_core,
        "gamma_tuner": make_gamma_tuner,
        "zone_eraser": make_zone_eraser,
        "zone_probe": make_zone_probe,
        "zone_manager": make_zone_manager,
    }
    for name, fn in makers.items():
        path = os.path.normpath(os.path.join(OUT_DIR, name + ".png"))
        save_png(fn(), path)
        print("wrote", path)


if __name__ == "__main__":
    main()

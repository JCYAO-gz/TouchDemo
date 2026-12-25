# -*- coding: utf-8 -*-
"""生成 README 展示示意图（按应用实际配色与布局手绘，不截取电视画面）。"""
from PIL import Image, ImageDraw, ImageFont
import math
import os

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "images")
os.makedirs(OUT, exist_ok=True)
W, H = 1280, 720

FONT_BOLD = r"C:/Windows/Fonts/msyhbd.ttc"
FONT_REG = r"C:/Windows/Fonts/msyh.ttc"


def f(size, bold=True):
    return ImageFont.truetype(FONT_BOLD if bold else FONT_REG, max(1, int(round(size))))


# 应用配色（与代码常量一致）
HOME_BG = (16, 20, 24)      # #101418 主页底色
BG = (19, 32, 43)           # #13202B 模块页底色
CARD = (27, 44, 59)         # #1B2C3B 选项卡片
BORDER = (53, 84, 107)      # #35546B
TEXT = (242, 245, 248)      # #F2F5F8
DIM = (143, 163, 181)       # #8FA3B5
HINT = (96, 114, 130)       # #607282
GOLD = (255, 193, 7)        # #FFC107
GREEN = (67, 209, 122)      # #43D17A
RED = (255, 112, 67)        # #FF7043
BLUE = (79, 195, 247)       # #4FC3F7
BTN = (30, 136, 229)        # #1E88E5
AMBER = (255, 193, 7)
ACCENT = (79, 195, 247)
SLIDE_TEXT = (242, 245, 248)
SLIDE_DIM = (159, 179, 196)


def canvas(bg=BG):
    im = Image.new("RGB", (W, H), bg)
    return im, ImageDraw.Draw(im)


def rrect(d, box, r, fill=None, outline=None, width=1):
    d.rounded_rectangle([int(round(v)) for v in box], radius=int(round(r)),
                        fill=fill, outline=outline, width=max(1, int(round(width))))


def ctext(d, xy, s, font, fill):
    d.text(xy, s, font=font, fill=fill, anchor="mm")


def alpha_draw(im, fn):
    ov = Image.new("RGBA", im.size, (0, 0, 0, 0))
    fn(ImageDraw.Draw(ov))
    im.paste(Image.alpha_composite(im.convert("RGBA"), ov).convert("RGB"))
    return ImageDraw.Draw(im)


def back_btn(im):
    """左上角统一“返回”按钮：位置 (3%W, 3%H)，尺寸 10.5%W × 7.8%H。"""
    l = W * 0.03
    t = H * 0.03
    r = l + W * 0.105
    b = t + H * 0.078

    def paint(od):
        od.rounded_rectangle([l, t, r, b], radius=12, fill=(255, 255, 255, 0x33),
                             outline=(255, 255, 255, 0x55), width=2)
    d = alpha_draw(im, paint)
    ctext(d, ((l + r) / 2, (t + b) / 2), "返回", f(W * 0.016), TEXT)
    return d


def save(im, name):
    im.save(os.path.join(OUT, name), "PNG", optimize=True)
    print("saved", name)


def dash_line(d, p1, p2, color, width=1, dash=8, gap=6):
    x1, y1 = p1
    x2, y2 = p2
    dx, dy = x2 - x1, y2 - y1
    length = math.hypot(dx, dy)
    if length <= 0:
        return
    ux, uy = dx / length, dy / length
    pos = 0.0
    while pos < length:
        end = min(pos + dash, length)
        d.line([(x1 + ux * pos, y1 + uy * pos), (x1 + ux * end, y1 + uy * end)],
               fill=color, width=width)
        pos = end + gap


def _rrect_path(box, r, step=1.0):
    x0, y0, x1, y1 = box
    r = max(0.0, min(r, (x1 - x0) / 2.0, (y1 - y0) / 2.0))
    pts = []

    def line(ax, ay, bx, by):
        n = max(1, int(math.hypot(bx - ax, by - ay) / step))
        for i in range(n):
            t = i / n
            pts.append((ax + (bx - ax) * t, ay + (by - ay) * t))

    def arc(cx, cy, a0, a1):
        n = max(1, int(abs(a1 - a0) * math.pi / 180.0 * r / step))
        for i in range(n):
            a = math.radians(a0 + (a1 - a0) * i / n)
            pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))

    line(x0 + r, y0, x1 - r, y0)
    arc(x1 - r, y0 + r, -90, 0)
    line(x1, y0 + r, x1, y1 - r)
    arc(x1 - r, y1 - r, 0, 90)
    line(x1 - r, y1, x0 + r, y1)
    arc(x0 + r, y1 - r, 90, 180)
    line(x0, y1 - r, x0, y0 + r)
    arc(x0 + r, y0 + r, 180, 270)
    return pts


def dashed_rrect(d, box, r, color, width=3, dash=10, gap=7):
    pts = _rrect_path(box, r)
    period = dash + gap
    dist = 0.0
    for i in range(1, len(pts)):
        a, b = pts[i - 1], pts[i]
        seg = math.hypot(b[0] - a[0], b[1] - a[1])
        if seg <= 0:
            continue
        t = 0.0
        while t < seg:
            phase = (dist + t) % period
            if phase < dash:
                remain = min(dash - phase, seg - t)
                p1 = (a[0] + (b[0] - a[0]) * t / seg, a[1] + (b[1] - a[1]) * t / seg)
                t2 = t + remain
                p2 = (a[0] + (b[0] - a[0]) * t2 / seg, a[1] + (b[1] - a[1]) * t2 / seg)
                d.line([p1, p2], fill=color, width=width)
                t = t2
            else:
                t += min(period - phase, seg - t)
        dist += seg


def bezier(p0, p1, p2, p3, n=28):
    pts = []
    for i in range(n + 1):
        t = i / n
        u = 1 - t
        x = u ** 3 * p0[0] + 3 * u * u * t * p1[0] + 3 * u * t * t * p2[0] + t ** 3 * p3[0]
        y = u ** 3 * p0[1] + 3 * u * u * t * p1[1] + 3 * u * t * t * p2[1] + t ** 3 * p3[1]
        pts.append((x, y))
    return pts


def grad_rrect(im, box, r, c_top, c_bot, outline=None, width=1):
    x0, y0, x1, y1 = [int(round(v)) for v in box]
    w, h = x1 - x0, y1 - y0
    grad = Image.new("RGB", (w, h))
    gd = ImageDraw.Draw(grad)
    for i in range(h):
        t = i / max(1, h - 1)
        col = tuple(int(c_top[k] + (c_bot[k] - c_top[k]) * t) for k in range(3))
        gd.line([(0, i), (w - 1, i)], fill=col)
    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, w - 1, h - 1], radius=int(r), fill=255)
    im.paste(grad, (x0, y0), mask)
    d = ImageDraw.Draw(im)
    if outline is not None:
        d.rounded_rectangle([x0, y0, x1, y1], radius=int(r), outline=outline,
                            width=max(1, int(round(width))))
    return d


def grad_rect(im, box, c_top, c_bot):
    x0, y0, x1, y1 = [int(round(v)) for v in box]
    w, h = x1 - x0, y1 - y0
    grad = Image.new("RGB", (w, h))
    gd = ImageDraw.Draw(grad)
    for i in range(h):
        t = i / max(1, h - 1)
        col = tuple(int(c_top[k] + (c_bot[k] - c_top[k]) * t) for k in range(3))
        gd.line([(0, i), (w - 1, i)], fill=col)
    im.paste(grad, (x0, y0))
    return ImageDraw.Draw(im)


def star(d, cx, cy, r_out, r_in, fill):
    pts = []
    for i in range(10):
        ang = math.radians(-90 + i * 36)
        rr = r_out if i % 2 == 0 else r_in
        pts.append((cx + rr * math.cos(ang), cy + rr * math.sin(ang)))
    d.polygon(pts, fill=fill)


# ---------------- 图标（与 drawable 矢量图标对应的手绘近似） ----------------

def icon_board(d, cx, cy, size):
    s = size / 120.0

    def P(x, y):
        return (cx - size / 2 + x * s, cy - size / 2 + y * s)

    def R(x0, y0, x1, y1):
        return [P(x0, y0)[0], P(x0, y0)[1], P(x1, y1)[0], P(x1, y1)[1]]

    rrect(d, R(12, 14, 108, 84), 12 * s, fill=(245, 247, 250))
    blue = bezier(P(26, 44), P(34, 32), P(44, 54), P(56, 42)) + \
        bezier(P(56, 42), P(64, 34), P(72, 34), P(80, 42))
    d.line(blue, fill=(41, 121, 255), width=max(2, int(5 * s)), joint="curve")
    red = bezier(P(28, 66), P(40, 56), P(50, 76), P(64, 64)) + \
        bezier(P(64, 64), P(72, 56), P(78, 60), P(84, 68))
    d.line(red, fill=(255, 82, 82), width=max(2, int(5 * s)), joint="curve")
    green = bezier(P(32, 30), P(38, 26), P(42, 34), P(48, 30))
    d.line(green, fill=(0, 200, 83), width=max(2, int(4 * s)), joint="curve")
    d.polygon([P(84, 98), P(108, 74), P(116, 82), P(92, 106)], fill=(255, 193, 7))
    d.polygon([P(84, 98), P(92, 106), P(76, 114)], fill=(255, 204, 128))
    d.polygon([P(76, 114), P(80, 108), P(82, 110)], fill=(55, 71, 79))
    d.polygon([P(108, 74), P(116, 82), P(118, 80), P(110, 72)], fill=(255, 112, 67))


def icon_game(d, cx, cy, size):
    s = size / 120.0

    def P(x, y):
        return (cx - size / 2 + x * s, cy - size / 2 + y * s)

    def R(x0, y0, x1, y1):
        return [P(x0, y0)[0], P(x0, y0)[1], P(x1, y1)[0], P(x1, y1)[1]]

    white = (245, 247, 250)
    rrect(d, R(32, 32, 112, 76), 22 * s, fill=white)
    for ex, ey in ((40, 74), (86, 74)):
        x, y = P(ex, ey)
        d.ellipse([x - 22 * s, y - 22 * s, x + 22 * s, y + 22 * s], fill=white)
    rrect(d, R(29, 50, 53, 58), 2 * s, fill=(69, 90, 100))
    rrect(d, R(37, 42, 45, 66), 2 * s, fill=(69, 90, 100))
    x, y = P(85, 42)
    d.ellipse([x - 7 * s, y - 7 * s, x + 7 * s, y + 7 * s], fill=(255, 82, 82))
    x, y = P(76, 56)
    d.ellipse([x - 6 * s, y - 6 * s, x + 6 * s, y + 6 * s], fill=(255, 193, 7))
    x, y = P(94, 56)
    d.ellipse([x - 6 * s, y - 6 * s, x + 6 * s, y + 6 * s], fill=(41, 121, 255))
    x, y = P(85, 70)
    d.ellipse([x - 7 * s, y - 7 * s, x + 7 * s, y + 7 * s], fill=(0, 200, 83))
    x, y = P(35, 70)
    d.ellipse([x - 11 * s, y - 11 * s, x + 11 * s, y + 11 * s], fill=(55, 71, 79))
    d.ellipse([x - 7 * s, y - 7 * s, x + 7 * s, y + 7 * s], fill=(120, 144, 156))


def icon_video(d, cx, cy, size):
    s = size / 120.0

    def P(x, y):
        return (cx - size / 2 + x * s, cy - size / 2 + y * s)

    def R(x0, y0, x1, y1):
        return [P(x0, y0)[0], P(x0, y0)[1], P(x1, y1)[0], P(x1, y1)[1]]

    white = (245, 247, 250)
    rrect(d, R(10, 16, 110, 82), 12 * s, fill=(27, 58, 75), outline=(46, 90, 112),
          width=max(2, int(2.5 * s)))
    d.polygon([P(50, 34), P(82, 49), P(50, 64)], fill=(77, 208, 225))
    d.line([P(18, 100), P(102, 100)], fill=(90, 110, 124), width=max(2, int(4 * s)))
    d.line([P(18, 100), P(66, 100)], fill=(77, 208, 225), width=max(2, int(4 * s)))
    x, y = P(66, 100)
    d.ellipse([x - 7 * s, y - 7 * s, x + 7 * s, y + 7 * s], fill=white)


def icon_ppt(d, cx, cy, size):
    s = size / 120.0

    def P(x, y):
        return (cx - size / 2 + x * s, cy - size / 2 + y * s)

    def R(x0, y0, x1, y1):
        return [P(x0, y0)[0], P(x0, y0)[1], P(x1, y1)[0], P(x1, y1)[1]]

    rrect(d, R(14, 18, 106, 82), 6 * s, fill=(255, 248, 225), outline=(255, 179, 0),
          width=max(2, int(2.5 * s)))
    d.rectangle(R(26, 46, 40, 68), fill=(66, 165, 245))
    d.rectangle(R(46, 34, 62, 68), fill=(255, 112, 67))
    d.rectangle(R(68, 52, 84, 68), fill=(102, 187, 106))
    d.polygon([P(60, 82), P(50, 106), P(70, 106)], fill=(141, 110, 99))
    d.line([P(36, 106), P(84, 106)], fill=(141, 110, 99), width=max(2, int(3 * s)))


def icon_pinyin(d, cx, cy, size):
    s = size / 120.0

    def P(x, y):
        return (cx - size / 2 + x * s, cy - size / 2 + y * s)

    def R(x0, y0, x1, y1):
        return [P(x0, y0)[0], P(x0, y0)[1], P(x1, y1)[0], P(x1, y1)[1]]

    rrect(d, R(8, 8, 112, 112), 22 * s, fill=(245, 247, 250), outline=(176, 190, 197),
          width=max(1, int(2 * s)))
    blocks = [((16, 16, 56, 56), (41, 121, 255), "拼"),
              ((64, 16, 104, 56), (255, 152, 0), "音"),
              ((16, 64, 56, 104), (67, 160, 71), "闯"),
              ((64, 64, 104, 104), (229, 57, 53), "关")]
    for b, col, ch in blocks:
        rrect(d, R(*b), 8 * s, fill=col)
        ctext(d, P((b[0] + b[2]) / 2.0, (b[1] + b[3]) / 2.0), ch, f(24 * s), (255, 255, 255))


def icon_math(d, cx, cy, size):
    s = size / 120.0

    def P(x, y):
        return (cx - size / 2 + x * s, cy - size / 2 + y * s)

    def R(x0, y0, x1, y1):
        return [P(x0, y0)[0], P(x0, y0)[1], P(x1, y1)[0], P(x1, y1)[1]]

    rrect(d, R(8, 8, 112, 112), 22 * s, fill=(245, 247, 250), outline=(176, 190, 197),
          width=max(1, int(2 * s)))
    lw = max(1, int(2 * s))
    d.rectangle(R(56, 32, 64, 90), fill=(120, 144, 156))
    d.polygon([P(40, 90), P(80, 90), P(88, 103), P(32, 103)], fill=(120, 144, 156))
    rrect(d, R(18, 31, 102, 39), 4 * s, fill=(84, 110, 122))
    x, y = P(60, 27)
    d.ellipse([x - 6 * s, y - 6 * s, x + 6 * s, y + 6 * s], fill=(255, 179, 0))
    for a, b in (((24, 39), (14, 64)), ((24, 39), (46, 64)),
                 ((96, 39), (74, 64)), ((96, 39), (106, 64))):
        d.line([P(*a), P(*b)], fill=(144, 164, 174), width=lw)
    rrect(d, R(12, 66, 48, 74), 4 * s, fill=(227, 242, 253), outline=(41, 121, 255), width=lw)
    rrect(d, R(10, 74, 50, 86), 10 * s, fill=(187, 222, 251), outline=(41, 121, 255), width=lw)
    rrect(d, R(72, 66, 108, 74), 4 * s, fill=(255, 243, 224), outline=(251, 140, 0), width=lw)
    rrect(d, R(70, 74, 110, 86), 10 * s, fill=(255, 224, 178), outline=(251, 140, 0), width=lw)
    ctext(d, P(30, 54), "4+3", f(13 * s), (21, 101, 192))
    ctext(d, P(90, 56), "?", f(16 * s), (239, 108, 0))


def icon_mole(d, cx, cy, size):
    s = size / 120.0

    def P(x, y):
        return (cx - size / 2 + x * s, cy - size / 2 + y * s)

    for ex in (30, 66):
        x, y = P(ex, 30)
        d.ellipse([x - 12 * s, y - 12 * s, x + 12 * s, y + 12 * s], fill=(168, 98, 44))
        d.ellipse([x - 5 * s, y - 5 * s, x + 5 * s, y + 5 * s], fill=(232, 160, 107))
    x, y = P(48, 58)
    d.ellipse([x - 28 * s, y - 28 * s, x + 28 * s, y + 28 * s], fill=(168, 98, 44))
    x, y = P(48, 62)
    d.ellipse([x - 20 * s, y - 17 * s, x + 20 * s, y + 17 * s], fill=(232, 178, 122))
    for ex in (38, 58):
        x, y = P(ex, 48)
        d.ellipse([x - 3.6 * s, y - 3.6 * s, x + 3.6 * s, y + 3.6 * s], fill=(43, 27, 14))
    x, y = P(48, 58)
    d.ellipse([x - 4 * s, y - 4 * s, x + 4 * s, y + 4 * s], fill=(229, 115, 115))
    lw = max(1, int(1.5 * s))
    d.line([P(28, 62), P(40, 65)], fill=(140, 100, 70), width=lw)
    d.line([P(68, 62), P(56, 65)], fill=(140, 100, 70), width=lw)


# ---------- 1. 主页（2×2 功能卡片） ----------
im, d = canvas(HOME_BG)
ctext(d, (W / 2, 38), "触控功能综合演示", f(24), TEXT)
home_cards = [
    # (x0, y0, x1, y1, 标题, 描述, 图标函数, 是否聚焦)
    (36, 62, 630, 360, "画板", "多点书写 · 笔画轨迹", icon_board, True),
    (36, 380, 630, 678, "视频控制", "快进 · 快退 · 暂停 · 播放 · 音量", icon_video, False),
    (650, 62, 1244, 360, "游戏", "打地鼠 · 单人或双人PK", icon_game, False),
    (650, 380, 1244, 678, "PPT控制", "翻页 · 放映 · 黑屏", icon_ppt, False),
]
for x0, y0, x1, y1, title, desc, icon_fn, focused in home_cards:
    if focused:
        d = grad_rrect(im, [x0, y0, x1, y1], 16, (42, 92, 128), (23, 53, 73), BLUE, 3)
    else:
        d = grad_rrect(im, [x0, y0, x1, y1], 16, (31, 41, 52), (21, 28, 36), (46, 58, 71), 2)
    icx = (x0 + x1) / 2
    icy = (y0 + y1) / 2
    icon_fn(d, icx, icy - 45, 124)
    ctext(d, (icx, icy + 38), title, f(32), TEXT)
    ctext(d, (icx, icy + 82), desc, f(15, False), DIM)
ctext(d, (W / 2, 702), "方向键：选择模块　OK / 点击：进入　返回键：退出", f(13, False), HINT)
save(im, "01-home.png")

# ---------- 2. 画板（默认网格画布：黑底 9×9 虚线网格 + 0–80 序号） ----------
im, d = canvas((0, 0, 0))
GRID_COLOR = (51, 51, 51)       # 0x33FFFFFF 叠在黑底
GRID_LABEL = (77, 77, 77)       # 0x4DFFFFFF 叠在黑底
cells = 9
cell_w = W / float(cells)
cell_h = H / float(cells)
for i in range(1, cells):
    dash_line(d, (cell_w * i, 0), (cell_w * i, H), GRID_COLOR, 1, 6, 5)
    dash_line(d, (0, cell_h * i), (W, cell_h * i), GRID_COLOR, 1, 6, 5)
grid_font = f(11, False)
for row in range(cells):
    for col in range(cells):
        idx = row * cells + col
        ctext(d, (cell_w * (col + 0.5), cell_h * (row + 0.5)), str(idx), grid_font, GRID_LABEL)
# 蓝色笔画（默认 3dp 中粗）
stroke_col = (30, 136, 229)
strokes = [
    bezier((110, 430), (210, 300), (300, 520), (430, 380)) + bezier((430, 380), (520, 300), (600, 460), (700, 360)),
    bezier((760, 210), (840, 300), (900, 180), (1000, 260)) + bezier((1000, 260), (1060, 310), (1120, 230), (1190, 290)),
    bezier((260, 560), (360, 600), (430, 520), (520, 580)),
    bezier((880, 520), (940, 470), (1000, 560), (1060, 500), 40),
]
for pts in strokes:
    d.line(pts, fill=stroke_col, width=4, joint="curve")
# 左上返回按钮 + 顶部标题
d = back_btn(im)
ctext(d, (W / 2, 36), "画板", f(18), (204, 204, 204))
# 右上工具栏：画布 / 颜色 / 粗细 三个下拉列表 + 加速（弹出配置页）+ 清屏
tool_bg = (51, 51, 51)          # 0x33FFFFFF 叠在黑底
tools = ["画布: 网格 ▾", "颜色: 蓝 ▾", "粗细: 中 ▾", "加速: 硬件+预测", "清屏"]
tool_widths = [d.textlength(t, font=f(15)) + 36 for t in tools]
x = W - 24
for t, tw in reversed(list(zip(tools, tool_widths))):
    rrect(d, [x - tw, 20, x, 56], 8, fill=tool_bg)
    ctext(d, (x - tw / 2, 38), t, f(15), (255, 255, 255))
    x -= tw + 8
# 左下 HUD：设备 + 帧率
hud_font = f(14, False)
hud_text = "设备: 自动识别所有 HID    帧率: 60 fps"
hud_w = d.textlength(hud_text, font=hud_font)
rrect(d, [16, H - 12 - 28, 16 + hud_w + 24, H - 12], 4, fill=(0, 0, 0))
d.text((28, H - 26), hud_text, font=hud_font, fill=(224, 224, 224), anchor="lm")
save(im, "02-board.png")

# ---------- 3. 游戏列表 ----------
im, d = canvas()
d = back_btn(im)
ctext(d, (W / 2, 62), "游戏", f(44), TEXT)
ctext(d, (W / 2, 114), "选择要体验的互动游戏", f(17, False), DIM)
games = [
    (178, 156, "拼音闯关", "看字拼拼音 · 一年级", icon_pinyin, "focus"),
    (652, 156, "数学天平", "拖数字平衡天平 · 20以内加减", icon_math, "normal"),
    (178, 420, "打地鼠", "点触反应 · 单人 / 双人PK", icon_mole, "normal"),
    (652, 420, "更多游戏", "敬请期待", None, "disabled"),
]
for gx, gy, title, desc, icon_fn, state in games:
    cw, ch = 450, 250
    if state == "focus":
        rrect(d, [gx, gy, gx + cw, gy + ch], 10, fill=BTN, outline=BLUE, width=3)
    elif state == "disabled":
        rrect(d, [gx, gy, gx + cw, gy + ch], 10, fill=(36, 48, 58))
    else:
        rrect(d, [gx, gy, gx + cw, gy + ch], 10, fill=(66, 77, 85))
    cx = gx + cw / 2
    if icon_fn is not None:
        icon_fn(d, cx, gy + 88, 92)
    else:
        ctext(d, (cx, gy + 88), "＋", f(44), (78, 97, 117))
    if state == "disabled":
        ctext(d, (cx, gy + 166), title, f(26), (94, 114, 134))
        ctext(d, (cx, gy + 201), desc, f(15, False), (78, 97, 117))
    else:
        ctext(d, (cx, gy + 166), title, f(26), TEXT)
        ctext(d, (cx, gy + 201), desc, f(15, False), DIM)
ctext(d, (W / 2, 703), "方向键：选择　OK / 点击：进入　左上角 / 返回键：回主页", f(13, False), HINT)
save(im, "03-game-list.png")

# ---------- 4. 打地鼠（单人模式对局） ----------
im, d = canvas()
HOLE_OUT = (10, 18, 24)
HOLE_RIM = (59, 90, 112)
HOLE_IN = (26, 46, 62)
MOLE_BODY = (201, 123, 60)
MOLE_FACE = (232, 178, 122)
hole_r = min(W, H) * 0.085
hole_cols = [0.25 * W, 0.5 * W, 0.75 * W]
hole_rows = [0.31 * H, 0.52 * H, 0.73 * H]
mole_cells = {(0, 0), (1, 2), (2, 1)}
for ri, hy in enumerate(hole_rows):
    for ci, hx in enumerate(hole_cols):
        d.ellipse([hx - hole_r * 1.08, hy - hole_r * 1.08, hx + hole_r * 1.08, hy + hole_r * 1.08], fill=HOLE_OUT)
        d.ellipse([hx - hole_r * 0.98, hy - hole_r * 0.98, hx + hole_r * 0.98, hy + hole_r * 0.98],
                  outline=HOLE_RIM, width=max(2, int(hole_r * 0.14)))
        d.ellipse([hx - hole_r * 0.88, hy - hole_r * 0.88, hx + hole_r * 0.88, hy + hole_r * 0.88], fill=HOLE_IN)
for ri, hy in enumerate(hole_rows):
    for ci, hx in enumerate(hole_cols):
        if (ri, ci) not in mole_cells:
            continue
        r = hole_r * 0.8
        cx, cy = hx, hy
        d.ellipse([cx - r * 0.9, cy - r * 0.9, cx + r * 0.9, cy + r * 0.9], fill=MOLE_BODY)
        for sx in (-1, 1):
            ex, ey = cx + sx * r * 0.62, cy - r * 0.62
            d.ellipse([ex - r * 0.28, ey - r * 0.28, ex + r * 0.28, ey + r * 0.28], fill=MOLE_BODY)
        d.ellipse([cx - r * 0.62, cy - r * 0.5, cx + r * 0.62, cy + r * 0.74], fill=MOLE_FACE)
        for sx in (-1, 1):
            d.ellipse([cx + sx * r * 0.24 - r * 0.11, cy - r * 0.06 - r * 0.11,
                       cx + sx * r * 0.24 + r * 0.11, cy - r * 0.06 + r * 0.11], fill=(43, 27, 14))
        d.ellipse([cx - r * 0.13, cy + r * 0.2 - r * 0.13, cx + r * 0.13, cy + r * 0.2 + r * 0.13], fill=(229, 115, 115))
        lw = max(1, int(r * 0.05))
        d.line([(cx - r * 0.5, cy + r * 0.16), (cx - r * 0.22, cy + r * 0.22)], fill=(120, 90, 60), width=lw)
        d.line([(cx + r * 0.5, cy + r * 0.16), (cx + r * 0.22, cy + r * 0.22)], fill=(120, 90, 60), width=lw)
d = back_btn(im)
d.text((W * 0.155, H * 0.075), "得分  120", font=f(24), fill=TEXT, anchor="lm")
ctext(d, (W * 0.5, H * 0.075), "19 s", f(26), TEXT)
ctext(d, (W * 0.5, H * 0.105), "难度 普通    最高连击 8    命中率 92%    活跃触点 2    HID 60 fps",
      f(13, False), DIM)
ctext(d, (hole_cols[1], hole_rows[0] - hole_r - 34), "+1", f(34), GOLD)
ctext(d, (hole_cols[2], hole_rows[1] - hole_r - 34), "+1", f(34), GOLD)
ctext(d, (W / 2, H - 16), "多点同时拍打 · 左上角：返回菜单", f(12, False), HINT)
save(im, "04-mole.png")

# ---------- 5. 拼音闯关（第 1 关对局） ----------
im, d = canvas()


def top_bar(d, page_text, total, score):
    d.text((W * 0.165, H * 0.068), "第", font=f(15, False), fill=DIM, anchor="lm")
    d.text((W * 0.190, H * 0.071), page_text, font=f(26), fill=TEXT, anchor="lm")
    d.text((W * 0.218, H * 0.068), "/ %d 关" % total, font=f(15, False), fill=DIM, anchor="lm")
    dot_r = H * 0.0075
    dot_gap = dot_r * 3.0
    dots_start = W * 0.315
    for i in range(total):
        if i == 0:
            col, rr = GOLD, dot_r * 1.25
        else:
            col, rr = (51, 73, 92), dot_r
        cx = dots_start + i * dot_gap
        cy = H * 0.062
        d.ellipse([cx - rr, cy - rr, cx + rr, cy + rr], fill=col)
    d.text((W * 0.955 - W * 0.075, H * 0.068), "分数", font=f(15, False), fill=DIM, anchor="rm")
    d.text((W * 0.955, H * 0.072), str(score), font=f(30), fill=GOLD, anchor="rm")


d = back_btn(im)
top_bar(d, "1", 10, 0)
# 汉字
ctext(d, (W * 0.5, H * 0.335), "爸", f(W * 0.125), TEXT)
# 组合作答预览 b + à
preview_y = H * 0.435
ctext(d, (W * 0.5 - W * 0.095, preview_y), "b", f(W * 0.030), BLUE)
ctext(d, (W * 0.5 - W * 0.030, preview_y), "+", f(W * 0.024, False), DIM)
ctext(d, (W * 0.5 + W * 0.040, preview_y), "à", f(W * 0.030), GOLD)
# 声母选项行（正确项 b 已选中）
init_opts = ["b", "d", "p"]
init_y = H * 0.595
init_h = H * 0.125
init_w = W * 0.16
init_gap = W * 0.024
init_total = len(init_opts) * init_w + (len(init_opts) - 1) * init_gap
init_left = (W - init_total) / 2
d.text((init_left, init_y - init_h / 2 - H * 0.018), "声母", font=f(W * 0.014, False), fill=DIM, anchor="lm")
for i, t in enumerate(init_opts):
    x = init_left + i * (init_w + init_gap)
    y = init_y - init_h / 2
    sel = (i == 0)
    rrect(d, [x, y, x + init_w, y + init_h], 18,
          fill=(30, 90, 140) if sel else CARD, outline=BLUE if sel else BORDER, width=4)
    ctext(d, (x + init_w / 2, y + init_h * 0.62), t, f(W * 0.038), TEXT if sel else (191, 230, 255))
    if sel:
        cx = x + W * 0.015
        cy = y + W * 0.015
        rr = W * 0.010
        d.ellipse([cx - rr, cy - rr, cx + rr, cy + rr], fill=BLUE)
        ctext(d, (cx, cy), "✓", f(W * 0.012), (16, 32, 43))
# 韵母选项行（à 已选中）
fin_opts = ["ā", "á", "à", "ǎ"]
fin_y = H * 0.730
fin_h = H * 0.105
fin_w = W * 0.16
fin_gap = W * 0.024
fin_total = len(fin_opts) * fin_w + (len(fin_opts) - 1) * fin_gap
fin_left = (W - fin_total) / 2
d.text((fin_left, fin_y - fin_h / 2 - H * 0.018), "韵母（带声调）",
       font=f(W * 0.014, False), fill=DIM, anchor="lm")
for i, t in enumerate(fin_opts):
    x = fin_left + i * (fin_w + fin_gap)
    y = fin_y - fin_h / 2
    sel = (i == 2)
    rrect(d, [x, y, x + fin_w, y + fin_h], 18,
          fill=(122, 90, 16) if sel else CARD, outline=GOLD if sel else BORDER, width=4)
    ctext(d, (x + fin_w / 2, y + fin_h * 0.64), t, f(W * 0.038), TEXT if sel else (255, 224, 138))
    if sel:
        cx = x + W * 0.015
        cy = y + W * 0.015
        rr = W * 0.010
        d.ellipse([cx - rr, cy - rr, cx + rr, cy + rr], fill=GOLD)
        ctext(d, (cx, cy), "✓", f(W * 0.012), (16, 32, 43))
# 确定 / 跳过
rrect(d, [W * 0.5 - W * 0.16, H * 0.82, W * 0.5 + W * 0.16, H * 0.82 + H * 0.105], 18,
      fill=BTN, outline=BLUE, width=3)
ctext(d, (W * 0.5, H * 0.82 + H * 0.105 / 2), "确 定", f(W * 0.024), TEXT)
skip_fill = (57, 69, 78)
rrect(d, [W * 0.84 - W * 0.085, H * 0.82, W * 0.84 + W * 0.085, H * 0.82 + H * 0.105], 18,
      fill=skip_fill, outline=(100, 110, 118), width=2)
ctext(d, (W * 0.84, H * 0.82 + H * 0.105 / 2), "跳过", f(W * 0.018), DIM)
save(im, "05-pinyin.png")

# ---------- 6. 数学天平（第 1 关对局：4 + 3，右盘问号槽） ----------
im, d = canvas()
d = back_btn(im)
top_bar(d, "1", 10, 0)
pivot_x = W * 0.5
pivot_y = H * 0.27
beam_l = W * 0.32
pan_top = H * 0.36
pan_h = H * 0.17
pan_cy = pan_top + pan_h / 2
left_pan = [pivot_x - beam_l - W * 0.14, pan_top, pivot_x - beam_l + W * 0.14, pan_top + pan_h]
right_pan = [pivot_x + beam_l - W * 0.15, pan_top, pivot_x + beam_l + W * 0.15, pan_top + pan_h]
right_cx = (right_pan[0] + right_pan[2]) / 2
base_col = (59, 85, 104)
d.rectangle([pivot_x - W * 0.008, pivot_y, pivot_x + W * 0.008, H * 0.63], fill=base_col)
d.polygon([(W * 0.40, H * 0.63), (W * 0.60, H * 0.63), (W * 0.64, H * 0.675), (W * 0.36, H * 0.675)], fill=base_col)
rrect(d, [pivot_x - beam_l, pivot_y - H * 0.011, pivot_x + beam_l, pivot_y + H * 0.011], H * 0.011,
      fill=(159, 180, 198))
string_col = (126, 150, 170)
for a, b in (((pivot_x - beam_l, pivot_y), (left_pan[0] + W * 0.035, pan_top)),
             ((pivot_x - beam_l, pivot_y), (left_pan[2] - W * 0.035, pan_top)),
             ((pivot_x + beam_l, pivot_y), (right_pan[0] + W * 0.035, pan_top)),
             ((pivot_x + beam_l, pivot_y), (right_pan[2] - W * 0.035, pan_top))):
    d.line([a, b], fill=string_col, width=3)
for pan in (left_pan, right_pan):
    rrect(d, pan, 22, fill=CARD, outline=BORDER, width=3)
    pw = pan[2] - pan[0]
    rrect(d, [pan[0] + pw * 0.12, pan[3] - pan_h * 0.09, pan[2] - pw * 0.12, pan[3]], 8, fill=(43, 68, 89))
piv_r = W * 0.018
d.ellipse([pivot_x - piv_r, pivot_y - piv_r, pivot_x + piv_r, pivot_y + piv_r], fill=GOLD)
d.ellipse([pivot_x - W * 0.007, pivot_y - W * 0.007, pivot_x + W * 0.007, pivot_y + W * 0.007], fill=BG)
# 左盘算式
ctext(d, ((left_pan[0] + left_pan[2]) / 2, pan_cy + W * 0.018), "4 + 3", f(W * 0.05), TEXT)
# 右盘问号槽（虚线）
slot_w = W * 0.115
slot_h = H * 0.15
slot_box = [right_cx - slot_w / 2, pan_cy - slot_h / 2, right_cx + slot_w / 2, pan_cy + slot_h / 2]
rrect(d, slot_box, 16, fill=(35, 51, 66))
dashed_rrect(d, slot_box, 16, BLUE, width=4, dash=12, gap=8)
ctext(d, (right_cx, pan_cy), "?", f(slot_h * 0.56), BLUE)
# 下方选项块：7、5、8、6（第一块带焦点白框）
opts = [7, 5, 8, 6]
card_w = W * 0.115
card_h = H * 0.15
gap = W * 0.03
total = len(opts) * card_w + (len(opts) - 1) * gap
left = (W - total) / 2
row_cy = H * 0.80
ts = min(card_h * 0.55, W * 0.045)
for i, v in enumerate(opts):
    cx = left + card_w / 2 + i * (card_w + gap)
    box = [cx - card_w / 2, row_cy - card_h / 2, cx + card_w / 2, row_cy + card_h / 2]
    rrect(d, box, 20, fill=(23, 40, 54))
    dashed_rrect(d, box, 20, (61, 170, 222), width=4, dash=12, gap=8)
    ctext(d, (cx, row_cy + ts * 0.06), str(v), f(ts), TEXT)
    if i == 0:
        rrect(d, [box[0] - 5, box[1] - 5, box[2] + 5, box[3] + 5], 20, outline=(204, 204, 204), width=3)
save(im, "06-math.png")

# ---------- 7. 视频控制（5 个操作按钮 + 进度条叠加层） ----------
im, d = canvas((0, 0, 0))
bar_h = 57
video_h = H - bar_h
d = grad_rect(im, [0, 0, W, video_h], (14, 22, 30), (8, 13, 18))
# 视频画面示意（抽象胶片帧，非实拍）
ctext(d, (W / 2, video_h * 0.48), "▶", f(90), (60, 84, 102))
ctext(d, (W / 2, video_h * 0.60), "视频播放区域", f(24, False), (92, 112, 130))
d = back_btn(im)
# 进度条
margin = W * 0.04
bar_y = video_h - 46
bar_h_prog = 8
rrect(d, [margin, bar_y, W - margin, bar_y + bar_h_prog], 4, fill=(24, 24, 24))
played_x = margin + (W - 2 * margin) * 0.47
rrect(d, [margin, bar_y, played_x, bar_y + bar_h_prog], 4, fill=BLUE)
d.text((margin, video_h - 16), "左上角「返回」/ 返回键：退出", font=f(14, False), fill=(204, 204, 204), anchor="lm")
d.text((W - margin, video_h - 16), "01:24 / 03:00  ▶ 播放中", font=f(14, False), fill=(204, 204, 204), anchor="rm")
# 底部按钮条
d.rectangle([0, video_h, W, H], fill=(18, 27, 36))
labels = ["◀◀ 快退 10s", "❚❚ 暂停", "快进 10s ▶▶", "音量 -", "音量 +"]
btn_font = f(17)
widths = [d.textlength(t, font=btn_font) + 40 for t in labels]
total_w = sum(widths) + 14 * len(labels)
x = (W - total_w) / 2
btn_h = 40
btn_cy = video_h + bar_h / 2
for i, (t, bw) in enumerate(zip(labels, widths)):
    bx = x + 7
    if i == 1:
        rrect(d, [bx, btn_cy - btn_h / 2, bx + bw, btn_cy + btn_h / 2], 10, fill=BTN, outline=BLUE, width=2)
    else:
        rrect(d, [bx, btn_cy - btn_h / 2, bx + bw, btn_cy + btn_h / 2], 10, fill=(65, 73, 80))
    ctext(d, (bx + bw / 2, btn_cy), t, btn_font, (255, 255, 255))
    x += bw + 14
save(im, "07-video.png")

# ---------- 8. PPT 控制（第 3 页：激光雷达触控原理） ----------
im, d = canvas((11, 20, 28))
slide_x = W * 0.055
slide_y = H * 0.085
slide_w = W - 2 * slide_x
slide_h = H * 0.765
d = grad_rect(im, [slide_x, slide_y, slide_x + slide_w, slide_y + slide_h], (19, 50, 76), (10, 26, 41))


def slide_decor(od):
    # 顶部装饰条 + 两个装饰圆
    od.rectangle([slide_x, slide_y, slide_x + slide_w, slide_y + max(2, slide_h * 0.014)], fill=ACCENT + (255,))
    r = slide_h * 0.22
    cx1, cy1 = slide_x + slide_w * 0.94, slide_y + slide_h * 0.06
    od.ellipse([cx1 - r, cy1 - r, cx1 + r, cy1 + r], fill=ACCENT + (0x22,))
    r = slide_h * 0.20
    cx2, cy2 = slide_x + slide_w * 0.06, slide_y + slide_h * 0.96
    od.ellipse([cx2 - r, cy2 - r, cx2 + r, cy2 + r], fill=AMBER + (0x14,))


d = alpha_draw(im, slide_decor)
d.rectangle([slide_x, slide_y, slide_x + slide_w, slide_y + slide_h], outline=(60, 76, 90), width=1)
# 幻灯片标题与装饰线
pad_x = slide_w * 0.075
title_x = slide_x + pad_x
title_y = slide_y + slide_h * 0.165
d.text((title_x, title_y), "激光雷达触控原理", font=f(slide_h * 0.085), fill=SLIDE_TEXT, anchor="ls")
u_y = title_y + slide_h * 0.035
d.rectangle([title_x, u_y, title_x + slide_w * 0.075, u_y + max(2, slide_h * 0.011)], fill=AMBER)
line_y = title_y + slide_h * 0.006
d.rectangle([title_x + slide_w * 0.155, line_y, slide_x + slide_w - pad_x, line_y + max(1, slide_h * 0.004)],
            fill=(75, 92, 108))
# 要点列表
items = [
    "激光扫描平面，实时获取触点坐标",
    "支持多点同时触控，多人协作不冲突",
    "无需触摸屏，普通电视即可升级为触控大屏",
    "屏外触控：手指悬于屏幕前方即可操作",
    "标准 USB HID 协议，免驱即插即用",
]
start_y = slide_y + slide_h * 0.31
end_y = slide_y + slide_h * 0.89
step = (end_y - start_y) / len(items)
text_size = min(slide_h * 0.050, step * 0.48)
dot_r = min(step * 0.12, slide_h * 0.012)
for i, t in enumerate(items):
    cy = start_y + step * i + step * 0.42
    d.ellipse([title_x + dot_r - dot_r, cy - dot_r, title_x + dot_r * 3, cy + dot_r], fill=AMBER)
    d.text((title_x + dot_r * 4 + slide_w * 0.022, cy), t, font=f(text_size, False),
           fill=SLIDE_TEXT, anchor="lm")
# HUD 页眉与底部提示
d.text((W * 0.155, H * 0.052), "PPT 控制演示", font=f(H * 0.032), fill=SLIDE_DIM, anchor="ls")
d.text((W - slide_x, H * 0.052), "3 / 10", font=f(H * 0.032), fill=ACCENT, anchor="rs")
hint_font = f(H * 0.026, False)
ctext(d, (W / 2, H * 0.945),
      "滑动或点击两侧：翻页 · 顶部：缩略图 · 左上角：返回 · 左下：结束放映 · 右下：黑屏",
      hint_font, (94, 110, 124))
d = back_btn(im)
save(im, "08-ppt.png")

# ---------- 9. 功能总览 ----------
im, d = canvas()
ctext(d, (W / 2, 80), "功能模块", f(44), TEXT)
ctext(d, (W / 2, 130), "统一交互：左上角「返回」按钮 · 支持雷达 HID 多点触控 / 遥控器 / 鼠标", f(20, False), DIM)
mods = [("画板", ["多点书写 · 笔画轨迹", "白板 / 黑板 / 网格 / 网格29×29", "颜色 · 粗细 · 清屏"], BLUE),
        ("游戏", ["拼音闯关 · 数学天平", "打地鼠 单人/双人PK", "开始页 · 设置页"], GOLD),
        ("视频控制", ["快退 / 快进 10s", "播放 / 暂停", "音量 + / -"], GREEN),
        ("PPT 控制", ["滑动 / 点击翻页", "缩略图跳转", "黑屏 / 结束放映"], RED)]
mw = 270
for i, (t, lines, c) in enumerate(mods):
    x = 45 + i * (mw + 30)
    rrect(d, [x, 200, x + mw, 620], 20, fill=CARD, outline=c, width=3)
    rrect(d, [x + 30, 230, x + 110, 310], 18, fill=c)
    ctext(d, (x + 70, 270), t[0], f(38), BG)
    d.text((x + 30, 340), t, font=f(30), fill=TEXT, anchor="lm")
    for j, l in enumerate(lines):
        d.ellipse([x + 34, 412 + j * 52 - 5, x + 44, 412 + j * 52 + 5], fill=c)
        d.text((x + 58, 412 + j * 52), l, font=f(19, False), fill=DIM, anchor="lm")
ctext(d, (W / 2, H - 44), "Android TV · 纯 Java 自绘 · 支持 /dev/hidraw 雷达原始触点", f(18, False), HINT)
save(im, "09-modules.png")

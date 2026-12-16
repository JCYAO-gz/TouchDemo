# -*- coding: utf-8 -*-
"""生成 README 展示示意图（按应用实际配色与布局手绘，不截取电视画面）。"""
from PIL import Image, ImageDraw, ImageFont
import os

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "images")
os.makedirs(OUT, exist_ok=True)
W, H = 1280, 720

FONT_BOLD = r"C:/Windows/Fonts/msyhbd.ttc"
FONT_REG = r"C:/Windows/Fonts/msyh.ttc"


def f(size, bold=True):
    return ImageFont.truetype(FONT_BOLD if bold else FONT_REG, size)


BG = (19, 32, 43)
CARD = (27, 44, 59)
BORDER = (53, 84, 107)
TEXT = (242, 245, 248)
DIM = (143, 163, 181)
GOLD = (255, 193, 7)
GREEN = (67, 209, 122)
RED = (255, 112, 67)
BLUE = (79, 195, 247)
BTN = (30, 136, 229)


def canvas(bg=BG):
    im = Image.new("RGB", (W, H), bg)
    return im, ImageDraw.Draw(im)


def rrect(d, box, r, fill=None, outline=None, width=1):
    d.rounded_rectangle(box, radius=r, fill=fill, outline=outline, width=width)


def ctext(d, xy, s, font, fill):
    d.text(xy, s, font=font, fill=fill, anchor="mm")


def back_btn(im, d):
    l, t, r, b = int(W * 0.03), int(H * 0.03), int(W * 0.135), int(H * 0.108)
    ov = Image.new("RGBA", im.size, (0, 0, 0, 0))
    od = ImageDraw.Draw(ov)
    od.rounded_rectangle([l, t, r, b], radius=12, fill=(255, 255, 255, 52),
                         outline=(255, 255, 255, 90), width=2)
    im.paste(Image.alpha_composite(im.convert("RGBA"), ov).convert("RGB"))
    d2 = ImageDraw.Draw(im)
    ctext(d2, ((l + r) // 2, (t + b) // 2), "返回", f(18), TEXT)
    return d2


def save(im, name):
    im.save(os.path.join(OUT, name), "PNG", optimize=True)
    print("saved", name)


# ---------- 1. 主页 ----------
im, d = canvas()
ctext(d, (W // 2, 70), "触控演示", f(44), TEXT)
ctext(d, (W // 2, 120), "多点触控 · 综合功能演示", f(20, False), DIM)
cards = [("画板", "多点书写与笔迹展示", BLUE), ("游戏", "拼音 / 数学 / 打地鼠", GOLD),
         ("视频控制", "快进快退 / 播放暂停 / 音量", GREEN), ("PPT 控制", "翻页 / 缩略图 / 黑屏", RED)]
cw, ch = 400, 200
gx, gy = 430, 250
for i, (t, s, c) in enumerate(cards):
    x = gx + (i % 2) * (cw + 40)
    y = gy + (i // 2) * (ch + 40)
    rrect(d, [x, y, x + cw, y + ch], 20, fill=CARD, outline=BORDER, width=3)
    rrect(d, [x + 24, y + 24, x + 88, y + 88], 16, fill=c, outline=None)
    ctext(d, (x + 56, y + 56), t[0], f(34), BG)
    d.text((x + 110, y + 30), t, font=f(32), fill=TEXT)
    d.text((x + 110, y + 80), s, font=f(18, False), fill=DIM)
    d.text((x + cw - 26, y + ch - 26), "进入 ›", font=f(18), fill=c, anchor="rm")
save(im, "01-home.png")

# ---------- 2. 画板 ----------
im, d = canvas(BG)
d = back_btn(im, d)
ctext(d, (W // 2, 40), "画板", f(26), TEXT)
tools = ["画布: 网格 ▾", "颜色: 白 ▾", "粗细: 中 ▾", "清屏"]
x = W - 30
for t in reversed(tools):
    tw = d.textlength(t, font=f(20)) + 40
    rrect(d, [x - tw, 22, x, 66], 8, fill=(255, 255, 255), outline=BORDER, width=2)
    ctext(d, (x - tw / 2, 44), t, f(20), (34, 34, 34))
    x -= tw + 8
# 网格（白板示意）
for gx_ in range(0, W, 64):
    d.line([(gx_, 90), (gx_, H - 40)], fill=(225, 230, 235), width=1)
for gy_ in range(90, H - 40, 64):
    d.line([(0, gy_), (W, gy_)], fill=(225, 230, 235), width=1)
strokes = [((150, 300), (300, 180), (420, 320), (520, 220), BLUE),
           ((520, 220), (640, 380), (760, 260), (880, 360), GOLD),
           ((300, 440), (460, 500), (600, 440), (740, 520), GREEN),
           ((820, 180), (900, 250), (980, 190), (1080, 300), RED)]
for s in strokes:
    p = s[:4]
    col = s[4]
    d.line(list(p), fill=col, width=8, joint="curve")
    for pt in p:
        d.ellipse([pt[0] - 4, pt[1] - 4, pt[0] + 4, pt[1] + 4], fill=col)
rrect(d, [16, H - 48, 470, H - 12], 6, fill=(0, 0, 0, 136))
d.text((28, H - 30), "设备: 自动识别所有 HID    帧率: 60 fps", font=f(16, False),
       fill=(224, 224, 224), anchor="lm")
save(im, "02-board.png")

# ---------- 3. 游戏列表 ----------
im, d = canvas()
d = back_btn(im, d)
ctext(d, (W // 2, 56), "游戏", f(40), TEXT)
ctext(d, (W // 2, 110), "选择要体验的互动游戏", f(20, False), DIM)
games = [("拼音闯关", "看字拼拼音 · 一年级", BLUE), ("数学天平", "拖数字平衡天平 · 20以内加减", GOLD),
         ("打地鼠", "点触反应 · 单人 / 双人PK", GREEN), ("更多游戏", "敬请期待", DIM)]
cw, ch = 450, 230
gx, gy = (W - (cw * 2 + 24)) // 2, 150
for i, (t, s, c) in enumerate(games):
    x = gx + (i % 2) * (cw + 24)
    y = gy + (i // 2) * (ch + 20)
    rrect(d, [x, y, x + cw, y + ch], 22, fill=CARD, outline=(c if i != 3 else BORDER), width=3)
    rrect(d, [x + cw // 2 - 44, y + 36, x + cw // 2 + 44, y + 124], 20, fill=c)
    ctext(d, (x + cw // 2, y + 80), t[0], f(46), BG)
    ctext(d, (x + cw // 2, y + 160), t, f(28), TEXT)
    ctext(d, (x + cw // 2, y + 200), s, f(17, False), DIM)
ctext(d, (W // 2, H - 40), "方向键：选择　OK / 点击：进入　左上角 / 返回键：回主页", f(17, False), (96, 114, 130))
save(im, "03-game-list.png")

# ---------- 4. 打地鼠 ----------
im, d = canvas()
d = back_btn(im, d)
ctext(d, (W // 2, 46), "打地鼠", f(34), TEXT)
d.text((360, 34), "得分  120", font=f(26), fill=GOLD, anchor="lm")
d.text((W - 60, 34), "剩余 19s", font=f(26), fill=BLUE, anchor="rm")
for r in range(3):
    for c in range(3):
        cx = 280 + c * 360
        cy = 270 + r * 170
        d.ellipse([cx - 110, cy + 20, cx + 110, cy + 90], fill=(10, 18, 26), outline=BORDER, width=3)
        if (r, c) in [(0, 1), (2, 0), (2, 2)]:
            d.ellipse([cx - 70, cy - 70, cx + 70, cy + 80], fill=(196, 132, 74), outline=(120, 76, 40), width=4)
            d.ellipse([cx - 38, cy - 18, cx - 14, cy + 6], fill=(30, 20, 10))
            d.ellipse([cx + 14, cy - 18, cx + 38, cy + 6], fill=(30, 20, 10))
            d.arc([cx - 30, cy + 6, cx + 30, cy + 50], 20, 160, fill=(120, 76, 40), width=4)
        if (r, c) in [(0, 2), (1, 1)]:
            ctext(d, (cx, cy - 90), "+1", f(34), GOLD)
ctext(d, (W // 2, H - 36), "多点同时拍打 · 左上角：返回菜单", f(18, False), (96, 114, 130))
save(im, "04-mole.png")

# ---------- 5. 拼音闯关 ----------
im, d = canvas()
d = back_btn(im, d)
ctext(d, (W // 2, 44), "拼音闯关", f(32), TEXT)
d.text((310, 44), "第 1 关", font=f(18), fill=DIM, anchor="lm")
for i in range(5):
    d.ellipse([400 + i * 30 - 6, 38, 400 + i * 30 + 6, 50], fill=(GOLD if i == 0 else (51, 73, 92)))
d.text((W - 64, 44), "分数 20", font=f(22), fill=GOLD, anchor="rm")
ctext(d, (W // 2, 210), "春", f(150), TEXT)
ctext(d, (W // 2, 350), "？  +  ？", f(44), DIM)
for i, t in enumerate(["c", "ch", "sh"]):
    cx = W // 2 + (i - 1) * 170
    rrect(d, [cx - 70, 430, cx + 70, 500], 16, fill=CARD, outline=BLUE, width=3)
    ctext(d, (cx, 465), t, f(32), BLUE)
for i, t in enumerate(["ūn", "uēn", "ēn", "uēng"]):
    cx = W // 2 + (i - 1.5) * 150
    rrect(d, [cx - 62, 530, cx + 62, 600], 16, fill=CARD, outline=GOLD, width=3)
    ctext(d, (cx, 565), t, f(30), GOLD)
rrect(d, [W // 2 - 200, 630, W // 2 + 200, 690], 16, fill=BTN, outline=BLUE, width=3)
ctext(d, (W // 2, 660), "确定", f(26), TEXT)
rrect(d, [W - 330, 630, W - 140, 690], 16, fill=(40, 60, 80), outline=BORDER, width=3)
ctext(d, (W - 235, 660), "跳过", f(24), DIM)
save(im, "05-pinyin.png")

# ---------- 6. 数学天平 ----------
im, d = canvas()
d = back_btn(im, d)
ctext(d, (W // 2, 44), "数学天平", f(32), TEXT)
d.text((310, 44), "第 1 关", font=f(18), fill=DIM, anchor="lm")
d.text((W - 64, 44), "分数 15", font=f(22), fill=GOLD, anchor="rm")
px, py = W // 2, 190
d.polygon([(px, py), (px - 30, py + 170), (px + 30, py + 170)], fill=BORDER)
d.rectangle([px - 260, py - 6, px + 260, py + 6], fill=DIM)
lx = px - 260
d.line([(lx, py), (lx - 90, py + 90)], fill=DIM, width=4)
d.line([(lx, py), (lx + 90, py + 90)], fill=DIM, width=4)
d.pieslice([lx - 130, py + 60, lx + 130, py + 130], 0, 180, fill=(40, 62, 82), outline=BORDER)
ctext(d, (lx, py + 84), "4 + 3", f(40), TEXT)
rx = px + 260
d.line([(rx, py), (rx - 90, py + 90)], fill=DIM, width=4)
d.line([(rx, py), (rx + 90, py + 90)], fill=DIM, width=4)
d.pieslice([rx - 130, py + 60, rx + 130, py + 130], 0, 180, fill=(40, 62, 82), outline=BORDER)
rrect(d, [rx - 55, py + 58, rx + 55, py + 118], 12, fill=CARD, outline=GOLD, width=4)
ctext(d, (rx, py + 88), "?", f(44), GOLD)
for i, v in enumerate([5, 7, 9, 11]):
    cx = W // 2 + (i - 1.5) * 190
    rrect(d, [cx - 72, 520, cx + 72, 610], 16, fill=CARD, outline=BLUE, width=4)
    ctext(d, (cx, 565), str(v), f(44), BLUE)
ctext(d, (W // 2, H - 44), "拖动下面的数字到右边天平盘里", f(20, False), DIM)
save(im, "06-math.png")

# ---------- 7. 视频控制 ----------
im, d = canvas((10, 14, 18))
d = back_btn(im, d)
d.rectangle([0, 0, W, 590], fill=(16, 24, 32))
ctext(d, (W // 2, 280), "▶", f(110), (120, 150, 170))
ctext(d, (W // 2, 380), "视频播放区域", f(26, False), (110, 130, 150))
rrect(d, [60, 540, W - 60, 548], 4, fill=(60, 70, 80))
rrect(d, [60, 540, 520, 548], 4, fill=BLUE)
d.ellipse([512, 534, 528, 550], fill=TEXT)
d.text((60, 568), "左上角「返回」/ 返回键：退出", font=f(17, False), fill=(200, 210, 220), anchor="lm")
d.text((W - 60, 568), "01:24 / 03:00  ▶ 播放中", font=f(17, False), fill=(200, 210, 220), anchor="rm")
d.rectangle([0, 590, W, H], fill=(18, 27, 36))
labels = ["快退", "上一段", "播放/暂停", "下一段", "快进", "音量-", "音量+"]
bw = (W - 120) // len(labels) - 14
for i, t in enumerate(labels):
    x = 60 + i * (bw + 14)
    rrect(d, [x, 618, x + bw, 690], 14, fill=BTN if t == "播放/暂停" else (40, 60, 80),
          outline=BLUE if t == "播放/暂停" else BORDER, width=3)
    ctext(d, (x + bw // 2, 654), t, f(22), TEXT)
save(im, "07-video.png")

# ---------- 8. PPT 控制 ----------
im, d = canvas((11, 20, 28))
d = back_btn(im, d)
d.text((W * 0.155, 42), "PPT 控制演示", font=f(26), fill=DIM, anchor="lm")
d.text((W - 70, 42), "3 / 10", font=f(26), fill=BLUE, anchor="rm")
mx, top, sw, sh = 70, 72, W - 140, 550
rrect(d, [mx, top, mx + sw, top + sh], 8, fill=(20, 38, 54), outline=(90, 120, 140), width=2)
d.rectangle([mx + 50, top + 50, mx + 58, top + 140], fill=BLUE)
d.text((mx + 80, top + 64), "产品介绍", font=f(52), fill=TEXT, anchor="lm")
d.text((mx + 82, top + 140), "TouchDemo 触控功能综合演示", font=f(24, False), fill=DIM, anchor="lm")
items = ["激光扫描平面，实时获取触点坐标", "支持多点同时触控，多人协作不冲突", "屏外触控：手指悬于屏幕前方即可操作"]
for i, t in enumerate(items):
    y = top + 240 + i * 62
    d.ellipse([mx + 84, y - 8, mx + 100, y + 8], fill=GOLD)
    d.text((mx + 124, y), t, font=f(26, False), fill=TEXT, anchor="lm")
d.text((W // 2, H - 36), "滑动或点击两侧：翻页 · 顶部：缩略图 · 左上角：返回 · 左下：结束放映 · 右下：黑屏",
       font=f(17, False), fill=(160, 143, 181), anchor="mm")
save(im, "08-ppt.png")

# ---------- 9. 功能总览 ----------
im, d = canvas()
ctext(d, (W // 2, 80), "功能模块", f(44), TEXT)
ctext(d, (W // 2, 130), "统一交互：左上角「返回」按钮 · 支持雷达 HID 多点触控 / 遥控器 / 鼠标", f(20, False), DIM)
mods = [("画板", ["多点书写", "白板 / 黑板 / 网格", "颜色 · 粗细 · 清屏"], BLUE),
        ("游戏", ["拼音闯关", "数学天平", "打地鼠 单人/PK"], GOLD),
        ("视频控制", ["快进 / 快退", "播放 / 暂停", "音量 + / -"], GREEN),
        ("PPT 控制", ["滑动 / 点击翻页", "缩略图跳转", "黑屏 / 结束放映"], RED)]
mw = 270
for i, (t, lines, c) in enumerate(mods):
    x = 45 + i * (mw + 30)
    rrect(d, [x, 200, x + mw, 620], 20, fill=CARD, outline=c, width=3)
    rrect(d, [x + 30, 230, x + 110, 310], 18, fill=c)
    ctext(d, (x + 70, 270), t[0], f(38), BG)
    d.text((x + 30, 340), t, font=f(30), fill=TEXT)
    for j, l in enumerate(lines):
        d.ellipse([x + 34, 412 + j * 52 - 5, x + 44, 412 + j * 52 + 5], fill=c)
        d.text((x + 58, 412 + j * 52), l, font=f(20, False), fill=DIM, anchor="lm")
ctext(d, (W // 2, H - 44), "Android TV · 纯 Java 自绘 · 支持 /dev/hidraw 雷达原始触点", f(18, False), (96, 114, 130))
save(im, "09-modules.png")

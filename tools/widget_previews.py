#!/usr/bin/env python3
"""Purrsi 1.2 — renders the widget-picker preview images (res/drawable-nodpi/preview_*.webp).
Android 11 and older show android:previewImage in the widget picker; Android 12+ uses previewLayout.
Re-run after a pose/shirt/theme/widget change:  python3 tools/widget_previews.py"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"
OUT = RES / "drawable-nodpi"
FB = str(RES / "font/vazirmatn_bold.ttf")
FR = str(RES / "font/vazirmatn_regular.ttf")
S = 2  # supersample

def font(path, px): return ImageFont.truetype(path, px * S)

def cat(pose, frame, size):
    im = Image.open(OUT / f"atlas_{pose}.webp").convert("RGBA")
    c = im.crop(((frame % 8) * 192, (frame // 8) * 192, (frame % 8 + 1) * 192, (frame // 8 + 1) * 192))
    return c.resize((size * S, size * S), Image.LANCZOS)

def card(w, h, violet=False):
    img = Image.new("RGBA", (w * S, h * S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    edge = (139, 92, 246, 110) if violet else (138, 42, 55, 120)
    d.rounded_rectangle((0, 0, w * S - 1, h * S - 1), radius=22 * S, fill=(18, 18, 26, 242), outline=edge, width=2 * S)
    return img, d

def tile(img, box, accent):
    """blend a translucent tile onto the card (ImageDraw alone would punch see-through holes)"""
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).rounded_rectangle(box, radius=13 * S,
        fill=(224, 85, 107, 78) if accent else (255, 255, 255, 16),
        outline=(224, 85, 107, 170) if accent else (255, 255, 255, 34), width=S)
    img.alpha_composite(layer)

def rtl(d, xy_right, text, f, fill):
    """draw right-aligned RTL text whose right edge is at xy_right[0]"""
    w = d.textlength(text, font=f, direction="rtl", language="fa")
    d.text((xy_right[0] - w, xy_right[1]), text, font=f, fill=fill, direction="rtl", language="fa")

def center_text(d, cx, cy, text, f, fill, rtl_text=True):
    w = d.textlength(text, font=f, direction="rtl" if rtl_text else "ltr", language="fa" if rtl_text else None)
    d.text((cx * S - w / 2, cy * S), text, font=f, fill=fill, direction="rtl" if rtl_text else "ltr", language="fa" if rtl_text else None)

def save(img, name, w, h):
    img = img.resize((w, h), Image.LANCZOS)
    img.save(OUT / f"{name}.webp", "WEBP", quality=88, method=6)
    print(name, (OUT / f"{name}.webp").stat().st_size, "bytes")

def cat_widget():
    w, h = 360, 170
    img, d = card(w, h)
    img.alpha_composite(cat("idea", 8, 128), ((w - 140) * S, 20 * S))
    rtl(d, ((w - 150) * S, 50 * S), "صبح بخیر! پر انرژی‌ام ☀", font(FB, 17), (244, 244, 246))
    rtl(d, ((w - 150) * S, 84 * S), "امروز ۳ بار نوازشم کردی 💜".replace(" 💜", ""), font(FR, 13), (156, 163, 175))
    rtl(d, ((w - 150) * S, 112 * S), "برای نوازش بزن", font(FR, 12), (224, 85, 107))
    save(img, "preview_cat_widget", w, h)

def home_widget():
    w, h = 420, 210
    img, d = card(w, h)
    img.alpha_composite(cat("thumbs_up", 6, 46), ((w - 58) * S, 8 * S))
    rtl(d, ((w - 62) * S, 14 * S), "پرسی · همراه هوشمند", font(FB, 15), (244, 244, 246))
    rtl(d, ((w - 62) * S, 38 * S), "۲ یادداشت باز · ۱ یادآور فعال", font(FR, 11), (156, 163, 175))
    # 3x2 grid of icon+label tiles
    labels = [("مکالمه", True), ("پرسش", False), ("تمرکز", False),
              ("مرور روز", False), ("دوربین", False), ("پیام", False)]
    tw = (w - 24 - 2 * 10) / 3
    th = 62
    for idx, (lab, acc) in enumerate(labels):
        row, col = divmod(idx, 3)
        x1 = w - 12 - col * (tw + 10)
        x0 = x1 - tw
        y1 = 58 + row * (th + 8)
        y0 = y1 - th
        tile(img, (x0 * S, y0 * S, x1 * S, y1 * S), acc)
        f = font(FB, 11)
        tl = d.textlength(lab, font=f, direction="rtl", language="fa")
        d.text((((x0 + x1) / 2) * S - tl / 2, ((y0 + y1) / 2 - 8) * S), lab, font=f, fill=(244, 244, 246), direction="rtl", language="fa")
    save(img, "preview_home_widget", w, h)

def today_widget():
    w, h = 420, 220
    img, d = card(w, h)
    rtl(d, ((w - 16) * S, 12 * S), "پنج‌شنبه ۱۳ قوس", font(FB, 15), (244, 244, 246))
    rtl(d, ((w - 16) * S, 36 * S), "هرات · ☀ ۱۴° آفتابی", font(FR, 12), (156, 163, 175))
    rtl(d, ((w - 16) * S, 62 * S), "تا نماز عصر: ۱:۲۴", font(FB, 13), (45, 212, 191))
    # 3x2 prayer grid
    names = ["صبح", "طلوع", "ظهر", "عصر", "شام", "خفتن"]
    times = ["05:41", "07:07", "12:02", "14:38", "16:57", "18:20"]
    tw = (w - 32 - 2 * 8) / 3
    th = 46
    for i in range(6):
        row, col = divmod(i, 3)
        x1 = w - 16 - col * (tw + 8)
        x0 = x1 - tw
        y1 = 92 + row * (th + 6)
        y0 = y1 - th
        nxt = i == 3
        tile(img, (x0 * S, y0 * S, x1 * S, y1 * S), nxt)
        f = font(FR, 10)
        tl = d.textlength(names[i], font=f, direction="rtl", language="fa")
        d.text((((x0 + x1) / 2) * S - tl / 2, (y0 + 6) * S), names[i], font=f, fill=(156, 163, 175), direction="rtl", language="fa")
        f2 = font(FB, 12)
        tl = d.textlength(times[i], font=f2)
        d.text((((x0 + x1) / 2) * S - tl / 2, (y0 + 26) * S), times[i], font=f2, fill=(244, 244, 246))
    rtl(d, ((w - 16) * S, (h - 14) * S), "📅 امروز: عید قربان", font(FR, 11), (201, 204, 218))
    save(img, "preview_today_widget", w, h)

def clock_widget():
    w, h = 420, 200
    img, d = card(w, h)
    rtl(d, ((w - 16) * S, 14 * S), "☀ ۱۴°", font(FB, 14), (156, 163, 175))
    center_text(d, w / 2, 78, "۱۴:۳۸", font(FB, 46), (244, 244, 246))
    rtl(d, ((w - 16) * S, 148 * S), "پنج‌شنبه ۱۳ قوس", font(FB, 14), (201, 204, 218))
    rtl(d, ((w - 16) * S, 170 * S), "۱۴ رجب ۱۴۴۷", font(FR, 12), (156, 163, 175))
    save(img, "preview_clock_widget", w, h)

def rates_widget():
    w, h = 420, 190
    img, d = card(w, h)
    rtl(d, ((w - 16) * S, 14 * S), "💱 نرخ ارز", font(FB, 14), (244, 244, 246))
    col_w = (w - 32 - 12) / 2
    rtl(d, ((w - 16) * S, 40 * S), "AFN", font(FB, 10), (156, 163, 175))
    rtl(d, ((w - 16 - col_w - 12) * S, 40 * S), "Toman", font(FB, 10), (156, 163, 175))
    for i, (cur, afn, tom) in enumerate([("$", "۸۶٫۵", "۲۸۲۰۰"), ("€", "۷۹", "۲۶۲۰۰"), ("£", "۱۰۸", "۳۶۰۰")]):
        y = 62 + i * 38
        rtl(d, ((w - 16) * S, y * S), f"{cur}  {afn}", font(FB, 13), (244, 244, 246) if i == 0 else (201, 204, 218))
        rtl(d, ((w - 16 - col_w - 12) * S, y * S), tom, font(FR, 13), (201, 204, 218))
    rtl(d, ((w - 16) * S, (h - 14) * S), "هر واحد در افغانی / تومان", font(FR, 9), (156, 163, 175))
    save(img, "preview_rates_widget", w, h)

def mic_widget():
    w, h = 170, 170
    img, d = card(w, h, violet=True)
    # accent fill
    ImageDraw.Draw(img).rounded_rectangle((0, 0, w * S - 1, h * S - 1), radius=22 * S, fill=(224, 85, 107, 200))
    center_text(d, w / 2, 62, "🎤", font(FB, 30), (255, 255, 255))
    center_text(d, w / 2, 112, "با پرسی بگو", font(FB, 12), (255, 255, 255))
    save(img, "preview_mic_widget", w, h)

def focus_widget():
    w, h = 260, 180
    img, d = card(w, h)
    rtl(d, ((w - 16) * S, 14 * S), "تمرکز", font(FB, 14), (244, 244, 246))
    center_text(d, w / 2, 72, "۱۷:۲۳", font(FB, 34), (52, 211, 153))
    rtl(d, ((w - 16) * S, 120 * S), "۲۵ دقیقه باقی — تمرکز", font(FR, 12), (156, 163, 175))
    rtl(d, ((w - 16) * S, 148 * S), "برای تمرکز بزن", font(FR, 11), (201, 204, 218))
    save(img, "preview_focus_widget", w, h)

def catlive_widget():
    w, h = 420, 200
    img, d = card(w, h)
    img.alpha_composite(cat("sit", 0, 96), (16 * S, 50 * S))
    rtl(d, ((w - 130) * S, 60 * S), "همین‌جام، کنارت", font(FB, 15), (244, 244, 246))
    rtl(d, ((w - 130) * S, 88 * S), "برای نوازش بزن 🐾", font(FR, 12), (156, 163, 175))
    # talk button
    bx0, bx1 = 16 * S, (w - 16) * S
    by0, by1 = 150 * S, 184 * S
    ImageDraw.Draw(img).rounded_rectangle((bx0, by0, bx1, by1), radius=14 * S, fill=(224, 85, 107, 200))
    d.text((bx0 + 14 * S, (by0 + by1) / 2 - 10 * S), "🎤", font=font(FB, 16), fill=(255, 255, 255))
    rtl(d, ((bx1 - 14 * S), (by0 + by1) / 2 - 8 * S), "با پرسی بگو", font(FB, 12), (255, 255, 255))
    save(img, "preview_catlive_widget", w, h)

def steps_widget():
    w, h = 260, 180
    img, d = card(w, h)
    # progress ring
    ring = Image.new("RGBA", img.size, (0, 0, 0, 0))
    rd = ImageDraw.Draw(ring)
    cx, cy, r = (76 * S), (h / 2) * S, 30 * S
    rd.ellipse(((cx - r) * 1, (cy - r) * 1, (cx + r) * 1, (cy + r) * 1), outline=(52, 211, 153, 255), width=10 * S)
    rd.arc(((cx - r) * 1, (cy - r) * 1, (cx + r) * 1, (cy + r) * 1), start=90, end=90 - int(62 * 3.6), fill=(244, 244, 246, 255), width=10 * S)
    img.alpha_composite(ring)
    center_text(d, cx / S, cy / S, "۶۲٪", font(FB, 16), (244, 244, 246))
    rtl(d, ((w - 140) * S, 46 * S), "۳٬۷۲۰", font(FB, 26), (244, 244, 246))
    rtl(d, ((w - 140) * S, 88 * S), "قدم امروز", font(FR, 11), (156, 163, 175))
    rtl(d, ((w - 140) * S, 112 * S), "۲٫۸ کیلومتر · ۲۹۷ کالری", font(FR, 11), (201, 204, 218))
    save(img, "preview_steps_widget", w, h)

if __name__ == "__main__":
    cat_widget(); home_widget(); today_widget()
    clock_widget(); rates_widget(); mic_widget(); focus_widget(); catlive_widget(); steps_widget()

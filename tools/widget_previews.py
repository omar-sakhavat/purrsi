#!/usr/bin/env python3
"""Purrsi 1.1 — renders the widget-picker preview images (res/drawable-nodpi/preview_*.webp).
Android 11 and older show android:previewImage in the widget picker; Android 12+ uses previewLayout.
Re-run after a pose/shirt/theme change:  python3 tools/widget_previews.py"""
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

def card(w, h):
    img = Image.new("RGBA", (w * S, h * S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((0, 0, w * S - 1, h * S - 1), radius=22 * S, fill=(18, 18, 26, 242), outline=(139, 92, 246, 110), width=2 * S)
    return img, d

def tile(img, box, accent):
    """blend a translucent tile onto the card (ImageDraw alone would punch see-through holes)"""
    layer = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).rounded_rectangle(box, radius=13 * S,
        fill=(139, 92, 246, 70) if accent else (255, 255, 255, 16),
        outline=(168, 85, 247, 150) if accent else (255, 255, 255, 34), width=S)
    img.alpha_composite(layer)

def rtl(d, xy_right, text, f, fill):
    """draw right-aligned RTL text whose right edge is at xy_right[0]"""
    w = d.textlength(text, font=f, direction="rtl", language="fa")
    d.text((xy_right[0] - w, xy_right[1]), text, font=f, fill=fill, direction="rtl", language="fa")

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
    rtl(d, ((w - 150) * S, 112 * S), "برای نوازش بزن", font(FR, 12), (168, 85, 247))
    save(img, "preview_cat_widget", w, h)

def home_widget():
    w, h = 420, 190
    img, d = card(w, h)
    img.alpha_composite(cat("thumbs_up", 6, 46), ((w - 58) * S, 8 * S))
    rtl(d, ((w - 62) * S, 14 * S), "پرسی · همراه هوشمند", font(FB, 15), (244, 244, 246))
    rtl(d, ((w - 62) * S, 36 * S), "۲ یادداشت باز · ۱ یادآور فعال", font(FR, 11), (156, 163, 175))
    labels = ["مکالمه صوتی", "بپرس", "تمرکز ۲۵ دقیقه", "مرور روزانه"]
    tw = (w - 24 - 3 * 8) / 4
    for i, lab in enumerate(labels):
        x1 = w - 12 - i * (tw + 8)
        x0 = x1 - tw
        acc = i == 0
        tile(img, (x0 * S, 70 * S, x1 * S, (h - 14) * S), acc)
        f = font(FB, 11)
        tl = d.textlength(lab, font=f, direction="rtl", language="fa")
        d.text((((x0 + x1) / 2) * S - tl / 2, ((70 + h - 14) / 2 - 9) * S), lab, font=f, fill=(244, 244, 246), direction="rtl", language="fa")
    save(img, "preview_home_widget", w, h)

def today_widget():
    w, h = 420, 200
    img, d = card(w, h)
    rtl(d, ((w - 16) * S, 12 * S), "پنج‌شنبه ۱۳ قوس", font(FB, 16), (244, 244, 246))
    rtl(d, ((w - 16) * S, 38 * S), "هرات · ☀ ۱۴° آفتابی", font(FR, 12), (156, 163, 175))
    d.text((16 * S, 14 * S), "1 USD = 70 AFN", font=font(FR, 11), fill=(45, 212, 191))
    rtl(d, ((w - 16) * S, 62 * S), "تا نماز عصر: ۱:۲۴", font(FB, 13), (168, 85, 247))
    names = ["صبح", "طلوع", "ظهر", "عصر", "شام", "خفتن"]
    times = ["05:41", "07:07", "12:02", "14:38", "16:57", "18:20"]
    tw = (w - 32 - 5 * 6) / 6
    for i in range(6):
        x1 = w - 16 - i * (tw + 6)
        x0 = x1 - tw
        nxt = i == 3
        tile(img, (x0 * S, 96 * S, x1 * S, (h - 16) * S), nxt)
        f = font(FR, 11)
        tl = d.textlength(names[i], font=f, direction="rtl", language="fa")
        d.text((((x0 + x1) / 2) * S - tl / 2, 108 * S), names[i], font=f, fill=(244, 244, 246), direction="rtl", language="fa")
        f2 = font(FB, 11)
        tl = d.textlength(times[i], font=f2)
        d.text((((x0 + x1) / 2) * S - tl / 2, 134 * S), times[i], font=f2, fill=(244, 244, 246))
    save(img, "preview_today_widget", w, h)

if __name__ == "__main__":
    cat_widget(); home_widget(); today_widget()

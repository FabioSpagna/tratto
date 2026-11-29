"""Renders the Play Store icon (512x512) and feature graphic (1024x500) from the launcher icon geometry.

Run from the repository root: python docs/store/render_graphics.py
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

PAPER = (0xF7, 0xF5, 0xF0)
INK = (0x1E, 0x3A, 0x8A)
TEXT = (0x22, 0x22, 0x22)
MUTED = (0x6B, 0x67, 0x60)
SS = 4  # supersampling
OUT = Path("docs/store")
FONTS = Path("core/designsystem/src/main/res/font")

# Launcher foreground, 108x108 viewport: cursive stem (cubic Béziers) and cross bar.
STEM = [((55, 30), (53, 46), (50, 60), (50, 70)), ((50, 70), (50, 79), (57, 81), (65, 74))]
BAR = ((42, 45), (67, 43))


def cubic(p0, p1, p2, p3, steps=200):
    for i in range(steps + 1):
        t = i / steps
        u = 1 - t
        yield (u**3 * p0[0] + 3 * u * u * t * p1[0] + 3 * u * t * t * p2[0] + t**3 * p3[0],
               u**3 * p0[1] + 3 * u * u * t * p1[1] + 3 * u * t * t * p2[1] + t**3 * p3[1])


def round_line(draw, points, width, color):
    """Stamps round dabs along the polyline: thick lines with round caps and no seams at joints."""
    points = list(points)
    r = width / 2
    for (x0, y0), (x1, y1) in zip(points, points[1:] or points):
        n = max(1, int(max(abs(x1 - x0), abs(y1 - y0)) / 2))
        for i in range(n + 1):
            x, y = x0 + (x1 - x0) * i / n, y0 + (y1 - y0) * i / n
            draw.ellipse((x - r, y - r, x + r, y + r), fill=color)


def draw_t(draw, scale, ox, oy):
    def tr(p):
        return ox + p[0] * scale, oy + p[1] * scale

    stem = [tr(p) for seg in STEM for p in cubic(*seg)]
    round_line(draw, stem, 6 * scale, INK)
    round_line(draw, [tr(BAR[0]), tr(BAR[1])], 5 * scale, INK)


def font(name, size, weight):
    f = ImageFont.truetype(str(FONTS / name), size)
    f.set_variation_by_axes([weight, 60] if "serif" in name else [32, weight])
    return f


def icon():
    img = Image.new("RGB", (512 * SS, 512 * SS), PAPER)
    draw_t(ImageDraw.Draw(img), 512 * SS / 108, 0, 0)
    img.resize((512, 512), Image.LANCZOS).save(OUT / "play-icon-512.png")


def feature_graphic():
    w, h = 1024 * SS, 500 * SS
    img = Image.new("RGB", (w, h), PAPER)
    d = ImageDraw.Draw(img)
    draw_t(d, 4.6 * SS, 70 * SS, 0)
    d.line([(562 * SS, 285 * SS), (960 * SS, 285 * SS)], fill=(0xD9, 0xD4, 0xC9), width=2 * SS)  # one ruled line
    d.text((560 * SS, 150 * SS), "Tratto", font=font("source_serif_4_variable.ttf", 120 * SS, 600), fill=TEXT)
    d.text((562 * SS, 300 * SS), "Handwritten notes", font=font("inter_variable.ttf", 38 * SS, 450), fill=TEXT)
    d.text((562 * SS, 352 * SS), "offline · open source", font=font("inter_variable.ttf", 30 * SS, 400), fill=MUTED)
    img.resize((1024, 500), Image.LANCZOS).save(OUT / "feature-graphic-1024x500.png")


if __name__ == "__main__":
    icon()
    feature_graphic()

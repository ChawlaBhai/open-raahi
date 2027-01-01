#!/usr/bin/env python3
"""Makes every picture in docs/media from a folder of recordings: python3 tools/media/scenes.py FOLDER [NAME ...]

The folder holds what phone.py filmed and the videos tools/fakedash.py received. README.md beside this file says how."""
import os
import sys

from compose import Scene

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
FONT = ROOT + "/app/src/main/res/font/"
GROUND = "#191A15"       # the dash's own map, brightened for the sun
BG, LINE, INK, DIM, AMBER = "#08090A", "#2A2B2E", "#F2EFE6", "#A5A297", "#FF9D1F"
FILMS = sys.argv[1]
MEDIA = ROOT + "/docs/media/"
MARK = open(ROOT + "/assets/logo.svg").read().split(">", 1)[1].rsplit("</svg>", 1)[0]


def film(n):
    return f"{FILMS}/{n}"


def scene(w, h, **k):
    return Scene(w, h, BG, LINE, {"Bold": FONT + "barlowc_bold.ttf", "Semi": FONT + "barlowc_semibold.ttf"}, **k)


def phone(s, src, x, y, h, **k):
    s.put(src, x, y, round(h * 1080 / 2340), h, r=round(h * 0.05), **k)


def dial(s, src, x, y, d, fill=BG, **k):
    """A plain round frame for the dash picture, filled around it with the picture's own ground.
    Not a drawing of the real instrument."""
    w = round(d * 528 / 570)
    h = round(w * 304 / 528)
    cx, cy = x + d / 2, y + d / 2
    s.put(src, round(cx - w / 2), round(cy - h / 2), w, h, rim=0, **k)
    left, top = round(cx - w / 2), round(cy - h / 2)
    s.svg(f'<path fill="{fill}" fill-rule="evenodd" d="M{x} {y}h{d}v{d}h{-d}z M{left} {top}h{w}v{h}h{-w}z"/>')
    if fill != BG:                    # roads fade out at the edge of the picture instead of stopping dead
        for n, (fx, fy, fw, fh, turn) in enumerate(((left, top, w, h * 0.07, 1), (left, top + h - h * 0.05, w, h * 0.05 + 1, -1), (left, top, w * 0.07, h, 2), (left + w * 0.97, top, w * 0.03 + 1, h, -2))):
            x1, y1, x2, y2 = {1: (0, 0, 0, 1), -1: (0, 1, 0, 0), 2: (0, 0, 1, 0), -2: (1, 0, 0, 0)}[turn]
            s.svg(f'<linearGradient id="e{x}{n}" x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}"><stop stop-color="{fill}"/><stop offset="1" stop-color="{fill}" stop-opacity="0"/></linearGradient><rect x="{fx}" y="{fy}" width="{fw}" height="{fh}" fill="url(#e{x}{n})"/>')
    s.svg(f'<path fill="{BG}" fill-rule="evenodd" d="M{x - 9} {y - 9}h{d + 18}v{d + 18}h{-d - 18}z M{cx} {y}a{d / 2} {d / 2} 0 1 0 .01 0z"/>')
    s.svg(f'<circle cx="{cx}" cy="{cy}" r="{d / 2 + 5}" fill="none" stroke="{LINE}" stroke-width="10"/>')


def label(s, words, x, y, size=22, fill=DIM, anchor="middle"):
    s.text(words, x, y, size, fill, "Semi", anchor, spacing=2)


CARD = "784:1386:150:400"


# phone.py films in real time. Guidance and dash are shown a little faster than they ran.
FASTER = 1.5


def hero():
    s = scene(1200, 720)
    phone(s, film("nav.mp4"), 110, 40, 640, start=13, grow=FASTER)
    dial(s, film("dash2.mp4"), 540, 75, 570, fill=GROUND, start=12.4, fps=3.87, grow=FASTER)
    s.loop(MEDIA + "hero.webp", 10)


def ride():
    s = scene(1200, 720)
    phone(s, film("cockpit.mp4"), 62, 40, 640, start=1)
    s.put(film("card.png"), 419, 40, 362, 640, r=34, crop=CARD, rim=5)
    phone(s, film("trip.png"), 843, 40, 640)
    s.loop(MEDIA + "ride.webp", 9)


def dash():
    s = scene(1200, 480)
    for i, (words, at, fill) in enumerate((("TRIP", 3, BG), ("MAP", 19.5, "#0B0B09"), ("CONVOY", 31.5, BG))):
        dial(s, film("dash1.mp4"), 50 + i * 380, 36, 340, fill=fill, start=at, fps=4)
        label(s, words, 50 + i * 380 + 170, 438)
    s.loop(MEDIA + "dash.webp", 8)


def convoy():
    s = scene(1200, 720)
    phone(s, film("convoy.mp4"), 90, 40, 640, start=0.5)
    s.put(film("convoy.mp4"), 455, 165, 660, 390, r=34, start=0.5, crop="948:560:66:624", rim=5)
    s.loop(MEDIA + "convoy.webp", 9)


def garage():
    s = scene(1200, 720)
    for i, n in enumerate(("garage", "fuel", "service")):
        phone(s, film(n + ".png"), 79 + i * 374, 40, 640)
    s.still(MEDIA + "garage.webp")


def social():
    s = scene(1280, 640)
    s.svg(f'<svg x="76" y="96" width="120" height="120" viewBox="0 0 1938 1938">{MARK}</svg>')
    s.text("RAAHI", 80, 330, 112, INK, "Bold", spacing=3)
    s.text("The ride, the road, the bike", 82, 392, 36, AMBER, "Semi")
    s.text("and the group. In one app.", 82, 436, 36, AMBER, "Semi")
    s.text("Android, Kotlin. Open source. No account, no keys.", 82, 520, 24, DIM, "Semi")
    phone(s, film("nav.mp4"), 556, 40, 560, start=22)
    dial(s, film("dash2.mp4"), 860, 130, 380, fill=GROUND, start=21.4, fps=3.87)
    s.still(MEDIA + "social.png", corners=False)


if __name__ == "__main__":
    os.makedirs(MEDIA, exist_ok=True)
    scenes = {n: f for n, f in globals().items() if callable(f) and n in ("hero", "ride", "dash", "convoy", "garage", "social")}
    for n in sys.argv[2:] or scenes:
        scenes[n]()

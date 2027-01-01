"""Rebuild the bundled silent sample. Optional dependencies: numpy, Pillow, imageio-ffmpeg."""
from math import pi, sin, cos
from pathlib import Path
from random import Random
import subprocess

import imageio_ffmpeg
import numpy as np
from PIL import Image, ImageDraw

WIDTH, HEIGHT, SHORE = 768, 432, 278
FPS, SECONDS = 24, 24
OUT = Path(__file__).resolve().parents[1] / "app/src/main/res/raw/moonrise.mp4"


def scene():
    rng = Random(39)
    y, x = np.mgrid[:HEIGHT, :WIDTH].astype(np.float32)
    stops = [0, 112, SHORE - 1, SHORE, HEIGHT]
    colors = [(7, 13, 39), (22, 64, 91), (193, 211, 161), (71, 148, 150), (6, 21, 42)]
    sky = np.stack([np.interp(y, stops, c) for c in zip(*colors)], axis=-1).astype(np.float32)
    glow = np.exp(-((x - 480) ** 2 + (y - 141) ** 2) / 15400)
    sky += glow[:, :, None] * (116, 92, 39)
    sky = Image.fromarray(sky.clip(0, 255).astype("uint8"))
    layer = Image.new("RGBA", sky.size)
    pen = ImageDraw.Draw(layer)
    # Overlapping ridgelines, with nearby trees silhouetted along the shore.
    for i, color in enumerate(("#557f87", "#2d5c71", "#1a3d56", "#0c243b")):
        ridge = []
        for px in range(0, WIDTH + 4, 4):
            depth = min(1, abs(px - 428) / 315)
            h = (45 + 86 * depth) * (1 - i * .22)
            h *= .89 + .22 * sin(px * .019 + i * 4) + .065 * sin(px * .091) + rng.random() * .05
            ridge.append((px, int(SHORE - h + 7 * i)))
        pen.polygon([(0, SHORE), *ridge, (WIDTH, SHORE)], fill=color)
        if i >= 2:
            for px, py in ridge:
                h = rng.randrange(3, 10 + 3 * i)
                pen.polygon([(px - 4, py + 4), (px, py - h), (px + 4, py + 4)], fill=color)
    for px in (12, 57, 92, 683, 720, 754):
        h = rng.randint(69, 147)
        for q in range(18):
            py = SHORE - h + q * h / 20
            r = (q + 2) * h / 78
            pen.polygon([(px - r, py + h / 6), (px, py), (px + r, py + h / 6)], fill="#071c30")
    return sky, layer


def frames():
    sky, land = scene()
    rng = Random(161)
    stars = [(rng.randrange(WIDTH), rng.randrange(141), rng.random() * 7) for _ in range(157)]
    ripples = [(rng.randrange(WIDTH), rng.randrange(SHORE, HEIGHT), rng.random() * 7) for _ in range(505)]
    for frame in range(SECONDS * FPS):
        t = frame / FPS
        view = sky.copy()
        pen = ImageDraw.Draw(view, "RGBA")
        for x, y, phase in stars:
            pen.ellipse((x, y, x + 1, y + 1), fill=(248, 255, 214, int(123 + 108 * sin(phase + t))))
        cy = 172 - 2.8 * t
        for r in range(99, 56, -3):
            pen.ellipse((480-r, cy-r, 480+r, cy+r), fill=(255, 232, 105, 8))
        pen.ellipse((424, cy-56, 536, cy+56), fill="#fff9b3")
        for i in range(4):
            s = (t - 1.9 - i * 6) / 1.4
            if 0 < s < 1:
                x, y = 300 + i * 104 - 185 * s, 10 + 90 * s
                for j in range(43):
                    pen.line((x+j, y-j*.48, x+j+1, y-(j+1)*.48),
                             fill=(255, 249, 173, int(255 * (1-j/43) * sin(s*pi))), width=2)
        view.paste(land, mask=land)
        pen = ImageDraw.Draw(view, "RGBA")
        # Project the distant mountains into the rippled water.
        reflection = view.crop((0, SHORE - 122, WIDTH, SHORE)).transpose(Image.Transpose.FLIP_TOP_BOTTOM)
        reflection = reflection.resize((WIDTH, HEIGHT - SHORE))
        for y in range(0, HEIGHT-SHORE, 3):
            shift = int((2+y*.065) * sin(t*2.7+y*.4))
            view.paste(reflection.crop((0, y, WIDTH, y+3)), (shift, SHORE+y))
        pen.rectangle((0, SHORE, WIDTH, HEIGHT), fill=(6, 34, 58, 148))
        for x, y, phase in ripples:
            p = sin(t * 2 + phase)
            left = x + p * 7
            sun = abs(left - 480) < 48 + 21 * cos(phase+t)
            color = (255, 239, 139, int(160 + 70*p)) if sun else (140, 229, 235, int(48 + 32*p))
            pen.line((left, y, left + 7 + 6 * cos(phase), y), fill=color, width=2 if sun else 1)
        for i in range(7):
            x = 35 + 28*t - i*22
            y = 119 + abs(i-3)*7 - 20*sin(.17*t+i*.13) + 3*cos(2*t+i)
            a = 5*sin(5*t+i*4)
            pen.line((x-8, y-a, x, y, x+8, y-a), fill="#142b40", width=2)
        x, y = 99 + 16.7 * t, 338 + 1.5 * sin(2.8*t)
        for i in range(26):
            r = (i*2.7 + t*24) % 85
            pen.line((x-18-r, y+7+.07*r, x-12-r, y+7+.07*r), fill=(215, 255, 242, int(175-2*r)))
        pen.polygon([(x-33,y),(x+35,y-2),(x+23,y+8),(x-21,y+8)], fill="#081b36")
        pen.line((x-2,y-72,x-2,y),fill="#172d46",width=2)
        pen.polygon([(x-6,y-67),(x-7,y-6),(x-32,y-7)], fill="#ffcb73")
        pen.polygon([(x+1,y-58),(x+29,y-9),(x+1,y-6)], fill="#fff8c6")
        pen.polygon([(x-3,y-71),(x-17,y-67+2*sin(t*6)),(x-3,y-64)], fill="#ef8054")
        yield view.tobytes()


if __name__ == "__main__":
    OUT.parent.mkdir(parents=True, exist_ok=True)
    command = [imageio_ffmpeg.get_ffmpeg_exe(), "-loglevel", "error", "-y", "-f", "rawvideo",
               "-pixel_format", "rgb24", "-video_size", f"{WIDTH}x{HEIGHT}", "-framerate", str(FPS),
               "-i", "-", "-an", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-threads", "2",
               "-g", str(FPS * 2), "-crf", "22", "-movflags", "+faststart", str(OUT)]
    with subprocess.Popen(command, stdin=subprocess.PIPE) as process:
        for pixels in frames():
            process.stdin.write(pixels)
    if process.returncode:
        raise SystemExit(process.returncode)
    print(OUT, OUT.stat().st_size)

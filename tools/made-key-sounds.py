#!/usr/bin/env python3
"""Makes our own key sounds in app/src/main/assets/sounds, computed and not recorded.

Recorded knocks keep little below 1.2 kHz once cut short and sound thin. Each of these is a few
damped tones between 400 Hz and 2.4 kHz, the body, under a millisecond's puff of noise, the contact:
as low as a phone's speaker still plays well.
"""
import array
import math
import pathlib
import random
import wave

RATE = 48000
OUT = pathlib.Path(__file__).parent.parent / "app/src/main/assets/sounds"
LENGTH = RATE * 45 // 1000
# Tones as (hertz, strength, milliseconds to fall to 1/e), then the noise's strength and its top hertz.
SETS = {
    "dam": ([(560, 1, 6.5), (1010, 0.55, 4.5), (1690, 0.22, 2.6)], 1.3, 3200),
    "danh": ([(860, 1, 4.8), (1420, 0.5, 3.4), (2350, 0.22, 2)], 1.5, 4200),
    "dem": ([(430, 1, 7.5), (760, 0.4, 5)], 0.5, 1800),
}
# Against a letter: pitch, how long it rings, noise, the noise's top, seed, loudness.
KEYS = {
    "letter": (1, 1, 1, 1, 1, 1),
    "space": (0.74, 1.25, 0.8, 0.8, 1, 1.08),
    "backspace": (1.12, 0.9, 1, 1, 2, 1.08),
    "enter": (0.86, 1.1, 1.1, 1, 3, 1.08),
}
# The loudest 10 ms of a letter as a phone plays it, about that of the recorded sets.
LEVEL = 4700


def knock(tones, noise, top, seed):
    x = [0.0] * LENGTH
    for hertz, strength, fall in tones:
        phase = 0.0
        for i in range(LENGTH):
            ms = i * 1000 / RATE
            phase += 2 * math.pi * hertz * (1 + 0.06 * math.exp(-ms / 3)) / RATE
            x[i] += strength * math.sin(phase) * math.exp(-ms / fall)
    rnd = random.Random(seed)
    fast, slow = (1 - math.exp(-2 * math.pi * f / RATE) for f in (top, top / 4))
    a = b = 0.0
    for i in range(LENGTH):
        a += fast * (rnd.uniform(-1, 1) - a)
        b += slow * (a - b)
        x[i] += noise * (a - b) * math.exp(-i * 1000 / RATE / 1.1)
        x[i] *= min(1, i / 18) * min(1, (LENGTH - 1 - i) / 240)
    return x


def loudness(x):
    """The root mean square of the loudest 10 ms, without what a small speaker loses below 400 Hz."""
    keep = math.exp(-2 * math.pi * 400 / RATE)
    y, last, out = [], 0.0, 0.0
    for v in x:
        out = keep * (out + v - last)
        last = v
        y.append(out)
    n = RATE // 100
    return math.sqrt(max(sum(v * v for v in y[i:i + n]) for i in range(0, len(y) - n, n // 4)) / n)


def write(path, x):
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(array.array("h", [round(v) for v in x]).tobytes())


for name, (tones, noise, top) in SETS.items():
    for key, (pitch, ring, puff, bright, seed, loud) in KEYS.items():
        x = knock([(f * pitch, s, t * ring) for f, s, t in tones], noise * puff, top * bright, seed)
        scale = LEVEL * loud / loudness(x)
        x = [v * scale for v in x]
        assert max(map(abs, x)) < 32767, f"{name}/{key} clips"
        # Every row of letters sounds the same.
        for clip in [f"row{i}" for i in range(5)] if key == "letter" else [key]:
            write(OUT / name / f"{clip}.wav", x)

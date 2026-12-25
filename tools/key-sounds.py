#!/usr/bin/env python3
"""Makes app/src/main/assets/sounds from kbsim's recordings. Needs ffmpeg and the network.

A recorded stroke is several knocks over a tenth of a second, which runs into the next key when
typing fast. Only its loudest knock is kept, from its first instant, and faded about as fast as
Android's own key sound. The recordings differ a lot in loudness: each is set to a level that suits
its key.
"""
import array
import math
import pathlib
import subprocess
import sys
import urllib.request
import wave

COMMIT = "ba103f3b0afa9dab80447aa2e7e2ed80b6bd80e4"
SOURCE = f"https://raw.githubusercontent.com/tplai/kbsim/{COMMIT}/"
SETS = ["cream", "holypanda", "alpaca", "topre"]
CLIPS = {f"row{i}": f"press/GENERIC_R{i}" for i in range(5)}
CLIPS |= {k: f"press/{k.upper()}" for k in ("space", "backspace", "enter")}
RATE = 48000
OUT = pathlib.Path(__file__).parent.parent / "app/src/main/assets/sounds"
# Decibels against the letters: how much louder or softer a recording may stay.
WIDE = (0.0, 2.0)
PEAK = 30000
# In samples: how far before its peak a knock may start, its whole length, what stays untouched, and
# the first few raised from nothing so that it does not crackle. FADE is decibels a sample after HOLD.
LEAD = RATE * 3 // 1000
LENGTH = RATE * 40 // 1000
HOLD = RATE * 15 // 1000
RISE = RATE // 4000
FADE = 1000 / RATE


def decode(data):
    pcm = subprocess.run(
        ["ffmpeg", "-nostdin", "-v", "error", "-i", "pipe:0", "-ac", "1", "-ar", str(RATE), "-f", "s16le", "-"],
        input=data, capture_output=True, check=True).stdout
    return [float(x) for x in array.array("h", pcm)]


def cut(x):
    """The loudest knock alone, from where it starts."""
    peak = max(map(abs, x))
    top = next(i for i, v in enumerate(x) if abs(v) == peak)
    start = max(0, top - LEAD)
    while start < top and abs(x[start]) < peak * 0.1:
        start += 1
    x = x[start:start + LENGTH]
    for i in range(len(x)):
        fade = 10 ** (-max(0, i - HOLD) * FADE / 20)
        x[i] *= fade * min(1, i / RISE) * min(1, (len(x) - 1 - i) / (RATE // 200))
    return x


def loudness(x):
    """The loudest 10 ms, in decibels: the ear takes a click by its strongest part."""
    n = RATE // 100
    best = max(sum(v * v for v in x[i:i + n]) for i in range(0, max(1, len(x) - n), n // 4))
    return 10 * math.log10(best / n)


def main():
    made = {}
    for name in SETS:
        clips = {c: cut(decode(urllib.request.urlopen(f"{SOURCE}src/assets/audio/{name}/{f}.mp3", timeout=30).read()))
                 for c, f in CLIPS.items()}
        letters = sum(loudness(clips[f"row{i}"]) for i in range(5)) / 5
        for c, x in clips.items():
            above = loudness(x) - letters
            low, high = (0.0, 0.0) if c.startswith("row") else WIDE
            made[name, c] = x, min(max(above, low), high) - loudness(x)
    # As loud as most can be together without clipping; the few sharpest stay a little softer.
    tops = {k: 20 * math.log10(PEAK / max(map(abs, x))) - g for k, (x, g) in made.items()}
    level = sorted(tops.values())[len(tops) // 4]
    for (name, c), (x, g) in made.items():
        path = OUT / name / f"{c}.wav"
        path.parent.mkdir(parents=True, exist_ok=True)
        scale = 10 ** ((g + min(level, tops[name, c])) / 20)
        with wave.open(str(path), "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(RATE)
            w.writeframes(array.array("h", [round(v * scale) for v in x]).tobytes())
    print(f"{len(made)} clips, letters at {level:.1f} dB", file=sys.stderr)


main()

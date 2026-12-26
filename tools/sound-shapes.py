#!/usr/bin/env python3
"""Draws app/src/main/res/drawable/ic_sound_<set>.xml from the sets' own files.

Each bar is the loudness of two milliseconds of the letters' sound, from its first instant on. All
the sets are drawn to one time scale and each to its own loudest bar.
"""
import array
import pathlib
import wave

RES = pathlib.Path(__file__).parent.parent / "app/src/main"
SETS = ["dam", "danh", "dem", "cream", "holypanda", "alpaca", "topre"]
BARS = 11
BAR_MS = 2
WIDTH, HEIGHT, PITCH, THICK, LEAST = 44, 28, 4, 2.4, 2.4


def shape(path):
    with wave.open(str(path)) as w:
        assert w.getsampwidth() == 2 and w.getnchannels() == 1
        rate, x = w.getframerate(), array.array("h", w.readframes(w.getnframes()))
    loud = max(map(abs, x))
    x = x[next(i for i, v in enumerate(x) if abs(v) > loud / 20):]
    n = rate * BAR_MS // 1000
    levels = [(sum(v * v for v in x[i * n:(i + 1) * n]) / n) ** 0.5 for i in range(BARS)]
    # Raised for the eye: the tail would be a row of dots otherwise.
    return [(v / max(levels)) ** 0.6 for v in levels]


for name in SETS:
    path = []
    for i, level in enumerate(shape(RES / "assets/sounds" / name / "row2.wav")):
        half = max(LEAST, (HEIGHT - 2) * level) / 2 - THICK / 2
        x = (WIDTH - (BARS - 1) * PITCH) / 2 + i * PITCH
        path.append(f"M{x:g},{HEIGHT / 2 - half:.1f} L{x:g},{HEIGHT / 2 + half + 0.01:.2f}")
    (RES / "res/drawable" / f"ic_sound_{name}.xml").write_text(f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Made by tools/sound-shapes.py. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{WIDTH}dp"
    android:height="{HEIGHT}dp"
    android:viewportWidth="{WIDTH}"
    android:viewportHeight="{HEIGHT}">
    <path
        android:pathData="{" ".join(path)}"
        android:strokeWidth="{THICK}"
        android:strokeColor="@color/on_surface"
        android:strokeLineCap="round" />
</vector>
""")

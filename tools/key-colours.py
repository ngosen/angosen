#!/usr/bin/env python3
"""Writes the keyboard's colours, one set of resources for each tint in KeyTint.

usage: tools/key-colours.py [--check] [--show]

The jade set is the design; the others keep the lightness of each of its colours and take their
own hue, so every tint reads as well as jade does. The wallpaper set names Android 12's own
colours. --check writes nothing and fails when the files differ or a label is hard to read;
--show prints the contrast on the keycaps.
"""
import math
import pathlib
import struct
import sys
import zlib

RES = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/res"

# Light, dark. Letter keys stand out from the grey function keys; in the dark they stand 2.4:1 off
# the board. The glass colours lie over a blur of the app: thin in the light, where a denser one
# could not be seen on a phone, denser and darker in the dark, over apps that stay white.
JADE = {
    "keyboard_bg": ("#E4E7E3", "#1A1E1C"),
    "key": ("#FFFFFF", "#545C58"),
    "key_mod": ("#C9CFCB", "#3C4340"),
    "key_pressed": ("#D3D9D5", "#6A7370"),
    "key_text": ("#1B1F1D", "#E8ECE9"),
    "keyboard_bg_glass": ("#66E4E7E3", "#A8181B19"),
    "key_glass": ("#B2FFFFFF", "#D1484F4C"),
    "key_mod_glass": ("#80C9CFCB", "#C2303633"),
    "bar_icon": ("#48504C", "#B4BDB8"),
    "key_hint": ("#5B635F", "#CDD4D0"),
    # Enter with an action, Shift locked, what is chosen in a panel.
    "key_action": ("#1C6B5F", "#7FD3C2"),
    "key_action_pressed": ("#15564C", "#6BBFAE"),
    "on_key_action": ("#FFFFFF", "#0E1A17"),
    "key_shift_on": ("#D4E8E2", "#2F5A52"),
    "on_key_shift_on": ("#1C6B5F", "#7FD3C2"),
    # The name on the space bar: text, so lighter than the action colour in the dark.
    "key_mark": ("#1C6B5F", "#9BE3D4"),
    # The strip's button that takes a change back.
    "take_back": ("#D4E8E2", "#2F5A52"),
    "take_back_pressed": ("#BCD9D0", "#3B6C63"),
    "on_take_back": ("#14564C", "#E8ECE9"),
    "take_back_icon": ("#1C6B5F", "#9BE3D4"),
    # The undo bar is dark on the light keyboard and light on the dark one.
    "snack_action": ("#9BE3D4", "#1C6B5F"),
}

# Hue in degrees, colour of the marks and of the greys, as OKLCH measures them.
TINTS = {
    "lotus": (2, 0.13, 0.020),
    "violet": (300, 0.13, 0.020),
    "sea": (256, 0.12, 0.018),
    "clay": (45, 0.11, 0.018),
    "grey": (250, 0.008, 0.002),
}
MARKS = {
    "key_action", "key_action_pressed", "on_key_shift_on", "key_mark", "take_back_icon", "snack_action",
}
SOFT = {"key_shift_on", "take_back", "take_back_pressed"}

# Android's palettes run from 0, white, to 1000, black.
PHONE = {
    "keyboard_bg": ("neutral2_100", "neutral1_900"),
    "key": ("neutral1_0", "neutral2_600"),
    "key_mod": ("neutral2_200", "neutral2_700"),
    "key_pressed": ("neutral2_300", "neutral2_500"),
    "key_text": ("neutral1_900", "neutral1_50"),
    "keyboard_bg_glass": ("neutral2_100", "neutral1_900"),
    "key_glass": ("neutral1_0", "neutral2_700"),
    "key_mod_glass": ("neutral2_200", "neutral2_800"),
    "bar_icon": ("neutral2_700", "neutral2_200"),
    "key_hint": ("neutral2_600", "neutral2_100"),
    "key_action": ("accent1_600", "accent1_200"),
    "key_action_pressed": ("accent1_700", "accent1_300"),
    "on_key_action": ("accent1_0", "accent1_900"),
    "key_shift_on": ("accent1_100", "accent1_700"),
    "on_key_shift_on": ("accent1_600", "accent1_200"),
    "key_mark": ("accent1_600", "accent1_100"),
    "take_back": ("accent1_100", "accent1_700"),
    "take_back_pressed": ("accent1_200", "accent1_600"),
    "on_take_back": ("accent1_800", "accent1_50"),
    "take_back_icon": ("accent1_600", "accent1_100"),
    "snack_action": ("accent1_200", "accent1_600"),
}

# The ready-made looks, whose keys are pictures: their flat colours are for panels and bubbles. Each
# has one light, so the pair is the same twice.
LOOKS = {}
LOOKS["celadon"] = {
    "keyboard_bg": "#DED4C2",
    "key": "#C6DECA",
    "key_mod": "#A9C4B0",
    "key_pressed": "#A6C9B2",
    "key_text": "#102B21",
    "keyboard_bg_glass": "#66DED4C2",
    "key_glass": "#B2C6DECA",
    "key_mod_glass": "#80A9C4B0",
    "bar_icon": "#4F4A3E",
    "key_hint": "#1F4032",
    "key_action": "#6B3D20",
    "key_action_pressed": "#57301A",
    "on_key_action": "#FFF7EA",
    "key_shift_on": "#E4EBD9",
    "on_key_shift_on": "#17352A",
    "key_mark": "#14412F",
    "take_back": "#C6DECA",
    "take_back_pressed": "#A9C4B0",
    "on_take_back": "#17352A",
    "take_back_icon": "#1B4537",
    "snack_action": "#9BE3D4",
}
LOOKS["cobalt"] = {
    "keyboard_bg": "#D9CFBF",
    "key": "#F3F6F5",
    "key_mod": "#BDD0E8",
    "key_pressed": "#CBD6E4",
    "key_text": "#122A66",
    "keyboard_bg_glass": "#66D9CFBF",
    "key_glass": "#B2F3F6F5",
    "key_mod_glass": "#80BDD0E8",
    "bar_icon": "#3D4354",
    "key_hint": "#2F4377",
    "key_action": "#23479A",
    "key_action_pressed": "#183A86",
    "on_key_action": "#FFFFFF",
    "key_shift_on": "#F3F6F5",
    "on_key_shift_on": "#122A66",
    "key_mark": "#1D3F8F",
    "take_back": "#D3DFEE",
    "take_back_pressed": "#BDD0E8",
    "on_take_back": "#122A66",
    "take_back_icon": "#1D3F8F",
    "snack_action": "#A9C4F5",
}
LOOKS["eel"] = {
    "keyboard_bg": "#2A2320",
    "key": "#5C3218",
    "key_mod": "#45301F",
    "key_pressed": "#7A4824",
    "key_text": "#F8E8C6",
    "keyboard_bg_glass": "#A82A2320",
    "key_glass": "#D15C3218",
    "key_mod_glass": "#C245301F",
    "bar_icon": "#CDBCA0",
    "key_hint": "#F8E8C6",
    "key_action": "#D6B26E",
    "key_action_pressed": "#C09A56",
    "on_key_action": "#2E1608",
    "key_shift_on": "#6B3B1C",
    "on_key_shift_on": "#F8E8C6",
    "key_mark": "#F6DFB0",
    "take_back": "#5C3218",
    "take_back_pressed": "#7A4824",
    "on_take_back": "#F8E8C6",
    "take_back_icon": "#F6DFB0",
    "snack_action": "#7A4412",
}
# What lies over the letter and side keys of a look, and so under their labels.
TEXTURES = {"celadon": "crackle", "eel": "mottle"}
# Labels on the keycaps' pictures: 4.5:1 over 95% of the face, 3:1 where a hair crack crosses a
# letter and while pressed, as over flat keys.
CAPS = [
    ("key", ["key_text", "key_hint", "key_mark", "on_key_shift_on"], 4.5), ("key_pressed", ["key_text"], 3.0),
    ("mod", ["key_text"], 4.5), ("mod_pressed", ["key_text"], 3.0),
    ("action", ["on_key_action"], 4.5), ("action_pressed", ["on_key_action"], 3.0),
]
CAP_RIM = 9 * 4  # pixels of shadow and rim, where no label reaches

# Text on its background, all at 4.5:1 or more.
READ = [
    ("key_text", "key"), ("key_text", "key_mod"), ("key_text", "keyboard_bg"),
    ("key_hint", "key"), ("key_mark", "key"), ("bar_icon", "keyboard_bg"),
    ("on_key_action", "key_action"), ("on_key_action", "key_action_pressed"),
    ("on_take_back", "take_back"),
]
# Marks, and the large letter of a key while it is pressed: 3:1.
SEEN = [("key_text", "key_pressed"), ("on_key_shift_on", "key_shift_on"), ("take_back_icon", "take_back")]


def split(colour):
    digits = colour[1:]
    alpha, rgb = (digits[:2], digits[2:]) if len(digits) == 8 else ("", digits)
    return alpha, [int(rgb[i:i + 2], 16) / 255 for i in (0, 2, 4)]


def linear(v):
    return v / 12.92 if v <= 0.04045 else ((v + 0.055) / 1.055) ** 2.4


def gamma(v):
    return 12.92 * v if v <= 0.0031308 else 1.055 * v ** (1 / 2.4) - 0.055


def lightness(rgb):
    r, g, b = map(linear, rgb)
    l = (0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b) ** (1 / 3)
    m = (0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b) ** (1 / 3)
    s = (0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b) ** (1 / 3)
    return 0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s


def rgb_of(light, chroma, hue):
    """The colour, with as much of [chroma] as the screen can show at that lightness."""
    while True:
        a, b = chroma * math.cos(math.radians(hue)), chroma * math.sin(math.radians(hue))
        l = (light + 0.3963377774 * a + 0.2158037573 * b) ** 3
        m = (light - 0.1055613458 * a - 0.0638541728 * b) ** 3
        s = (light - 0.0894841775 * a - 1.2914855480 * b) ** 3
        out = (
            4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
            -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
            -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s,
        )
        if all(-0.0005 <= v <= 1.0005 for v in out) or chroma < 0.0005:
            return [gamma(min(1, max(0, v))) for v in out]
        chroma *= 0.97


def tinted(role, colour, hue, mark, plain):
    if colour.endswith("FFFFFF"):
        return colour
    alpha, rgb = split(colour)
    chroma = mark if role in MARKS else mark * 0.4 if role in SOFT else plain
    out = rgb_of(lightness(rgb), chroma, hue)
    return "#" + alpha + "".join(f"{round(v * 255):02X}" for v in out)


def contrast(a, b):
    def luminance(colour):
        r, g, b = map(linear, split(colour)[1])
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    a, b = sorted((luminance(a), luminance(b)), reverse=True)
    return (a + 0.05) / (b + 0.05)


def picture(path):
    """The rows of an 8-bit PNG as (red, green, blue, alpha), all from 0 to 1."""
    data, at, chunks = path.read_bytes(), 8, {}
    while at < len(data):
        size, kind = struct.unpack(">I4s", data[at:at + 8])
        chunks[kind] = chunks.get(kind, b"") + data[at + 8:at + 8 + size]
        at += size + 12
    width, height, depth, colour, _, _, laced = struct.unpack(">IIBBBBB", chunks[b"IHDR"])
    if depth != 8 or laced or colour not in (3, 6):
        sys.exit(f"{path.name}: expected a plain 8-bit PNG with alpha or a palette")
    each = 4 if colour == 6 else 1
    raw, last, rows = zlib.decompress(chunks[b"IDAT"]), bytearray(width * each), []
    for y in range(height):
        start = y * (width * each + 1)
        how, line = raw[start], bytearray(raw[start + 1:start + 1 + width * each])
        for i in range(len(line)):
            a = line[i - each] if i >= each else 0
            b = last[i]
            c = last[i - each] if i >= each else 0
            near = min((abs(b - c), 0, a), (abs(a - c), 1, b), (abs(a + b - 2 * c), 2, c))[2]
            line[i] = (line[i] + (0, a, b, (a + b) // 2, near)[how]) & 255
        last = line
        rows.append(line)
    if colour == 6:
        return [[tuple(v / 255 for v in r[i:i + 4]) for i in range(0, len(r), 4)] for r in rows]
    rgb, clear = chunks[b"PLTE"], chunks.get(b"tRNS", b"")
    shades = [
        tuple(v / 255 for v in (*rgb[i * 3:i * 3 + 3], clear[i] if i < len(clear) else 255)) for i in range(len(rgb) // 3)
    ]
    return [[shades[i] for i in r] for r in rows]


def hard_to_read(look, roles):
    """The labels that fall short somewhere on a keycap, under any shade its texture has."""
    folder, poor = RES / "drawable-xxxhdpi", []
    luminance = lambda rgb: sum(k * linear(v) for k, v in zip((0.2126, 0.7152, 0.0722), rgb))
    bare = {(0, 0, 0, 0): 1}
    counts = {} if look in TEXTURES else bare
    for shade in (s for row in picture(folder / f"glazed_{look}_{TEXTURES[look]}.png") for s in row) if look in TEXTURES else ():
        counts[shade] = counts.get(shade, 0) + 1
    for cap, inks, least in CAPS:
        rows = picture(folder / f"glazed_{look}_{cap}.9.png")
        under = [p[:3] for r in rows[CAP_RIM:-CAP_RIM - 16] for p in r[CAP_RIM:-CAP_RIM]]
        shades = counts if not cap.startswith("action") else bare
        faces = [
            (luminance([v * (1 - s[3]) + c * s[3] for v, c in zip(p, s)]), share)
            for p in under[::7] for s, share in shades.items()
        ]
        whole = sum(share for _, share in faces)
        for ink in inks:
            own = luminance(split(roles[ink][0])[1])
            ratios = sorted(((max(f, own) + 0.05) / (min(f, own) + 0.05), share) for f, share in faces)
            worst, most, seen = ratios[0][0], 0, 0
            for most, share in ratios:
                seen += share
                if seen > whole * 0.05:
                    break
            if "--show" in sys.argv:
                print(f"{look} {cap}: {ink} {most:.2f}:1, {worst:.2f}:1 at worst")
            if most < least or worst < 3:
                poor.append(f"{ink} on the {look} {cap} keycap is {most:.2f}:1, {worst:.2f}:1 at worst")
    return poor


HEAD = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Written by tools/key-colours.py. -->\n'


def colours(rows):
    return HEAD + "<resources>\n" + "".join(f'    <color name="{n}">{v}</color>\n' for n, v in rows) + "</resources>\n"


def main():
    sets = {"jade": JADE}
    for tint, (hue, mark, plain) in TINTS.items():
        sets[tint] = {r: tuple(tinted(r, c, hue, mark, plain) for c in pair) for r, pair in JADE.items()}
    poor = []
    for look, roles in LOOKS.items():
        sets[look] = {r: (c, c) for r, c in roles.items()}
        poor += hard_to_read(look, sets[look])
    for tint, roles in sets.items():
        for night in (0, 1):
            for pairs, least in ((READ, 4.5), (SEEN, 3.0)):
                for ink, under in pairs:
                    got = contrast(roles[ink][night], roles[under][night])
                    if got < least:
                        poor.append(f"{tint} {'dark' if night else 'light'}: {ink} on {under} is {got:.2f}:1")
    files = {}
    for night, folder in ((0, "values"), (1, "values-night")):
        rows = [(f"{t}_{r}", pair[night]) for t, roles in sets.items() for r, pair in roles.items()]
        if not night:
            # Before Android 12 there are no wallpaper colours, and the setting is not shown.
            rows += [(f"phone_{r}", f"@color/jade_{r}") for r in JADE]
        files[f"{folder}/key_colours.xml"] = colours(rows)
        def named(role, name):
            return f"@color/phone_{role}_{'dark' if night else 'light'}" if role.endswith("_glass") else f"@android:color/system_{name}"
        files[f"{folder}-v31/key_colours.xml"] = colours(
            [(f"phone_{r}", named(r, pair[night])) for r, pair in PHONE.items()])
        for role in (r for r in JADE if r.endswith("_glass")):
            alpha = int(split(JADE[role][night])[0], 16) / 255
            files[f"color-v31/phone_{role}_{'dark' if night else 'light'}.xml"] = HEAD + (
                '<selector xmlns:android="http://schemas.android.com/apk/res/android">\n'
                f'    <item android:alpha="{alpha:.2f}" android:color="@android:color/system_{PHONE[role][night]}" />\n'
                "</selector>\n")
    styles = "".join(f'    <attr name="{r}" format="color|reference" />\n' for r in JADE)
    # The rendered keycaps the keys are drawn as, if any.
    styles += '    <attr name="glaze" format="string" />\n'
    for tint in [*sets, "phone"]:
        styles += f'\n    <style name="KeyTint.{tint.capitalize()}">\n'
        styles += "".join(f'        <item name="{r}">@color/{tint}_{r}</item>\n' for r in JADE)
        styles += f'        <item name="glaze">{tint if tint in LOOKS else ""}</item>\n'
        styles += "    </style>\n"
    files["values/key_tints.xml"] = HEAD + '<resources>\n' + styles.replace(
        "\n    <style", '\n    <style name="KeyTint" />\n\n    <style', 1) + "</resources>\n"
    # For code. Drawings name ?attr/ themselves: inside a vector Android 8 shows these in magenta.
    # Only a drawing uses the take-back icon's colour.
    for role in (r for r in JADE if r != "take_back_icon"):
        files[f"color/{role}.xml"] = HEAD + (
            '<selector xmlns:android="http://schemas.android.com/apk/res/android">\n'
            f'    <item android:color="?attr/{role}" />\n</selector>\n')
    poor += [
        f"{p.name}: use ?attr/{r}, not @color/{r}"
        for p in sorted((RES / "drawable").glob("*.xml")) for r in JADE if f'"@color/{r}"' in p.read_text()
    ]
    if poor:
        sys.exit("\n".join(poor))
    stale = [p for p, text in files.items() if not (RES / p).exists() or (RES / p).read_text() != text]
    if "--check" in sys.argv:
        if stale:
            sys.exit("run tools/key-colours.py: " + ", ".join(stale))
        return
    for p in stale:
        (RES / p).parent.mkdir(exist_ok=True)
        (RES / p).write_text(files[p])


main()

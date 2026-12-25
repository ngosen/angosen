#!/usr/bin/env python3
"""Renders the keycaps of the ceramic looks, as nine-patches, and what is laid over them.

usage: tools/glazed-keys.py [celadon|cobalt|eel]...

Needs Blender's Python module and Pillow (pip install bpy==5.3.1 pillow); the build does not.
The keycaps hold only what may stretch: crackle, mottling and brushwork are pictures of their own,
drawn at one size on every key. tools/key-colours.py --check reads the results and fails where a label is hard to read.
"""
import math
import pathlib
import sys
import tempfile

import bpy
import numpy as np
from mathutils import Vector
from PIL import Image, ImageDraw, ImageFilter

OUT = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/res/drawable-xxxhdpi"
PX = 4  # pixels per dp
UNIT = 100 / 3  # dp per Blender unit
KEY = 30  # dp; the middle of a side is what stretches
LEFT, TOP, RIGHT, BOTTOM = 3, 3, 4, 7  # dp of shadow around it, as in KeyGlaze.kt
RIM, DISH, HEIGHT = 0.17, 0.36, 0.36
SINK = 0.17
# A key held down darkens, so it shows without the bubble too; a dark one brightens.
HELD, HELD_DARK = 0.72, 1.45

# Glaze where it runs thin on the rim, over the slope, and where it gathers in the dish; then the
# line painted round the lip, if any.
GLAZES = {
    "celadon": {
        "key": ("e4ebd9", "c6deca", "b3d5be", None),
        "mod": ("c2d5be", "a6c6b0", "98bda5", None),
        "action": ("85532a", "5f3318", "502a12", None),
    },
    "cobalt": {
        "key": ("f8f9f5", "f4f7f6", "e9f0f4", "24489a"),
        "mod": ("d3dfee", "bdd0e8", "aac2e0", "24489a"),
        "action": ("4468b0", "23479a", "183a86", None),
    },
    "eel": {
        "key": ("82451a", "5c2d0f", "44210b", "7c4219"),
        "mod": ("5c3416", "3e2009", "2c1606", "5a3214"),
        "action": ("ead6a6", "d6b26e", "c99f56", None),
    },
}
# Where that line runs, in from the edge, and half its width, sharp and soft. On the brown glaze it
# is the whole wall, worn thin.
LIPS = {"celadon": (0, 0, 0), "cobalt": (0.075, 0.008, 0.026), "eel": (0, 0.07, 0.15)}
# The room mirrored in the glaze: a cool one turns the rims of a dark glaze grey.
ROOMS = {"celadon": ((0.94, 0.96, 1, 1), 0.5), "cobalt": ((0.94, 0.96, 1, 1), 0.5), "eel": ((1, 0.74, 0.5, 1), 0.42)}
CRACK = (106, 90, 60)


def linear(code):
    v = [int(code[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    return [c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4 for c in v] + [1]


def ring(half, r, steps=14):
    r = max(min(r, half - 1e-3), 1e-3)
    c = half - r
    return [
        (x * c + r * math.cos(a), y * c + r * math.sin(a))
        for x, y, start in ((1, 1, 0), (-1, 1, 90), (-1, -1, 180), (1, -1, 270))
        for a in (math.radians(start + 90 * i / steps) for i in range(steps + 1))
    ]


def keycap():
    half = KEY / UNIT / 2
    profile = [(0.035, 0), (0, 0.05), (0, 0.16)]
    for i in range(1, 11):
        a = math.pi / 2 * i / 10
        profile.append((RIM * (1 - math.cos(a)), 0.16 + (HEIGHT - 0.16) * math.sin(a)))
    # A shallow dish, flat in the middle so that part can stretch.
    for i in range(1, 15):
        t = i / 14
        profile.append((RIM + (DISH - RIM) * t, HEIGHT - 0.055 * (0.5 - 0.5 * math.cos(math.pi * t))))
    points, faces, n = [], [], 0
    for inset, z in profile:
        r = ring(half - inset, 0.23 - inset * 0.5)
        n = len(r)
        points += [(x, y, z) for x, y in r]
    for j in range(len(profile) - 1):
        faces += [(j * n + i, j * n + (i + 1) % n, (j + 1) * n + (i + 1) % n, (j + 1) * n + i) for i in range(n)]
    faces.append(tuple(range((len(profile) - 1) * n, len(profile) * n)))
    mesh = bpy.data.meshes.new("key")
    mesh.from_pydata(points, [], faces)
    mesh.shade_smooth()
    inset = mesh.attributes.new("inset", "FLOAT", "POINT")
    inset.data.foreach_set("value", [at for at, _ in profile for _ in range(n)])
    key = bpy.data.objects.new("key", mesh)
    bpy.context.scene.collection.objects.link(key)
    return key


def glaze(colours, light, where_lip):
    thin, body, deep, lip = ([v * light for v in linear(c)[:3]] + [1] if c else None for c in colours)
    m = bpy.data.materials.new("glaze")
    m.use_nodes = True
    nodes, links = m.node_tree.nodes, m.node_tree.links
    where, xyz = nodes.new("ShaderNodeTexCoord"), nodes.new("ShaderNodeSeparateXYZ")
    links.new(where.outputs["Object"], xyz.inputs[0])
    ramp = nodes.new("ShaderNodeValToRGB")
    span = nodes.new("ShaderNodeMapRange")
    span.inputs[1].default_value, span.inputs[2].default_value = HEIGHT - 0.055, HEIGHT + 0.004
    links.new(xyz.outputs[2], span.inputs[0])
    ramp.color_ramp.elements[0].color, ramp.color_ramp.elements[1].color = deep, thin
    ramp.color_ramp.elements.new(0.45).color = body
    links.new(span.outputs[0], ramp.inputs[0])
    b = nodes["Principled BSDF"]
    colour = ramp.outputs[0]
    if lip:
        inset, off, line, mix = (nodes.new(f"ShaderNode{n}") for n in ("Attribute", "Math", "MapRange", "MixRGB"))
        inset.attribute_name = "inset"
        off.operation, off.inputs[1].default_value = "SUBTRACT", where_lip[0]
        size = nodes.new("ShaderNodeMath")
        size.operation = "ABSOLUTE"
        links.new(inset.outputs["Fac"], off.inputs[0])
        links.new(off.outputs[0], size.inputs[0])
        links.new(size.outputs[0], line.inputs[0])
        line.inputs[1].default_value, line.inputs[2].default_value = where_lip[1:]
        line.inputs[3].default_value, line.inputs[4].default_value = 0.85, 0
        links.new(line.outputs[0], mix.inputs[0])
        links.new(colour, mix.inputs[1])
        mix.inputs[2].default_value = lip
        colour = mix.outputs[0]
    links.new(colour, b.inputs["Base Color"])
    for name, value in (("Roughness", 0.38), ("Coat Weight", 1), ("Coat Roughness", 0.045), ("Coat IOR", 1.55), ("Subsurface Weight", 0.12)):
        b.inputs[name].default_value = value
    b.inputs["Subsurface Radius"].default_value = (0.05, 0.05, 0.05)
    return m


def stage():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    bpy.ops.mesh.primitive_plane_add(size=40)
    bpy.context.object.is_shadow_catcher = True
    for at, wide, high, power in (((-6, 13, 11), 9, 4, 2150), ((14, 3, 9), 2.5, 8, 260), ((0, -16, 8), 14, 3, 170)):
        light = bpy.data.lights.new("softbox", "AREA")
        light.shape, light.size, light.size_y, light.energy = "RECTANGLE", wide, high, power
        o = bpy.data.objects.new("softbox", light)
        o.location = at
        o.rotation_euler = (-Vector(at)).to_track_quat("-Z", "Y").to_euler()
        scene.collection.objects.link(o)
    scene.world = bpy.data.worlds.new("room")
    scene.world.use_nodes = True
    camera = bpy.data.cameras.new("top")
    wide, high = KEY + LEFT + RIGHT, KEY + TOP + BOTTOM
    camera.type, camera.ortho_scale = "ORTHO", max(wide, high) / UNIT
    eye = bpy.data.objects.new("top", camera)
    eye.location = ((RIGHT - LEFT) / 2 / UNIT, (TOP - BOTTOM) / 2 / UNIT, 20)
    scene.collection.objects.link(eye)
    scene.camera = eye
    r = scene.render
    r.engine, r.film_transparent = "CYCLES", True
    r.resolution_x, r.resolution_y = wide * PX, high * PX
    r.threads_mode, r.threads = "FIXED", 32
    r.image_settings.color_mode = "RGBA"
    scene.cycles.samples, scene.cycles.use_denoising = 512, True
    scene.view_settings.view_transform = "Standard"
    return scene


def fade(picture):
    """[picture] with its shadow let out to nothing before the edge, which would show as a cut."""
    a = np.array(picture).astype(float)
    h, w = a.shape[:2]
    y, x = np.mgrid[:h, :w] + 0.5
    out = [np.clip(d / (m * PX), 0, 1) for d, m in ((x, LEFT), (y, TOP), (w - x, RIGHT), (h - y, BOTTOM))]
    a[..., 3] *= np.prod([v * v * (3 - 2 * v) for v in out], axis=0)
    return Image.fromarray(a.round().astype(np.uint8), "RGBA")


def nine_patch(picture):
    """[picture] with the black marks that say which pixels stretch: the middle two each way."""
    w, h = picture.size
    out = Image.new("RGBA", (w + 2, h + 2))
    out.paste(picture, (1, 1))
    for i in (0, 1):
        out.putpixel(((LEFT + KEY // 2) * PX + i, 0), (0, 0, 0, 255))
        out.putpixel((0, (TOP + KEY // 2) * PX + i), (0, 0, 0, 255))
    return out


def noise(w, h, cells, seed, down=None):
    """Smooth noise that repeats at the edges, [cells] across and as square, or [down] high."""
    rng = np.random.default_rng(seed)
    cx, cy = cells, down or max(1, round(cells * h / w))
    grid = rng.random((cy, cx))
    x, y = np.arange(w) * cx / w, np.arange(h) * cy / h
    x0, y0 = x.astype(int), y.astype(int)
    fx, fy = x - x0, y - y0
    fx, fy = fx * fx * (3 - 2 * fx), (fy * fy * (3 - 2 * fy))[:, None]
    a = grid[np.ix_(y0, x0)] * (1 - fx) + grid[np.ix_(y0, (x0 + 1) % cx)] * fx
    b = grid[np.ix_((y0 + 1) % cy, x0)] * (1 - fx) + grid[np.ix_((y0 + 1) % cy, (x0 + 1) % cx)] * fx
    return a * (1 - fy) + b * fy


def cracks(w, h, across, seed, width):
    """How much of a crack lies on each pixel: the borders between scattered cells."""
    rng = np.random.default_rng(seed)
    down = round(across * h / w)
    size = w / across
    seeds = [((i + rng.random()) * size, (j + rng.random()) * h / down) for j in range(down) for i in range(across)]
    bend = size * 0.45
    x = np.arange(w)[None, :] + bend * (noise(w, h, across, seed + 1) - 0.5)
    y = np.arange(h)[:, None] + bend * (noise(w, h, across, seed + 2) - 0.5)
    near = []
    for sx, sy in seeds:
        dx, dy = np.abs(x - sx) % w, np.abs(y - sy) % h
        d = np.hypot(np.minimum(dx, w - dx), np.minimum(dy, h - dy))
        near.append(d)
    order = np.argsort(near, axis=0)[:4]
    near = np.array(near)
    first = np.take_along_axis(near, order[:1], 0)
    gap = np.full((h, w), 1e9)
    at = np.array(seeds)
    for other in order[1:]:
        apart = np.abs(at[order[0]] - at[other])
        apart = np.hypot(np.minimum(apart[..., 0], w - apart[..., 0]), np.minimum(apart[..., 1], h - apart[..., 1]))
        d = np.take_along_axis(near, other[None], 0)
        # The distance to the line halfway between the two, not the difference of distances,
        # which spreads the crack where two cells barely touch.
        gap = np.minimum(gap, ((d ** 2 - first ** 2)[0]) / (2 * apart))
    return np.clip(1 - gap / width, 0, 1)


def crackle():
    w, h = 240 * PX, 96 * PX
    # Long cracks, some of them faint, and a finer net between them.
    long = cracks(w, h, 15, 5, 1.6) * (0.15 + 0.85 * noise(w, h, 14, 8))
    fine = cracks(w, h, 34, 11, 1.2) * np.clip(noise(w, h, 10, 14) * 1.6 - 0.45, 0, 1)
    line = np.clip(0.42 * long + 0.2 * fine, 0, 1)
    # Glaze is never quite even: clouds, lighter and darker.
    cloud = (noise(w, h, 9, 21) * 0.65 + noise(w, h, 24, 22) * 0.35 - 0.5) * 0.36
    tone = np.where(cloud > 0, 255, 0)
    soft = np.abs(cloud) * np.where(cloud > 0, 1, 0.35)
    alpha = line + soft * (1 - line)
    rgb = (np.array(CRACK) * line[..., None] + (tone * soft * (1 - line))[..., None]) / np.maximum(alpha, 1e-6)[..., None]
    full = Image.fromarray(np.dstack([rgb, alpha * 255]).round().clip(0, 255).astype(np.uint8), "RGBA")
    # A few dozen shades look the same and take a fraction of the room.
    return full.quantize(64, Image.Quantize.FASTOCTREE)


def mottle():
    """The clouds and runs of an iron glaze, honey where it is thin and near black where it pooled."""
    w, h = 240 * PX, 96 * PX
    # Stretched downwards, the way the glaze ran in the kiln.
    runs = noise(w, h, 44, 31, down=6)
    clouds = noise(w, h, 11, 32) * 0.34 + noise(w, h, 23, 33) * 0.3 + noise(w, h, 47, 34) * 0.16 + runs * 0.2
    steps = 32
    level = np.clip((clouds - 0.5) * 3.2, -1, 1)
    # A palette of the two tones, each from clear to its strongest: no banding, and small.
    tones = [((14, 6, 2), 0.5)] * steps + [((190, 104, 40), 0.28)] * steps
    clear = [round(255 * most * (n % steps) / (steps - 1)) for n, (_, most) in enumerate(tones)]
    index = np.where(level > 0, steps, 0) + (np.abs(level) * (steps - 1)).round().astype(int)
    out = Image.fromarray(index.astype(np.uint8), "P")
    out.putpalette([v for rgb, _ in tones for v in rgb])
    out.info["transparency"] = bytes(clear)
    return out


class Brush:
    """Cobalt under glaze: each stroke a pale wash with the pigment gathered at its edge."""

    INK = (27, 58, 140)
    S = 6

    def __init__(self, wide, high, seed):
        self.size = (wide * PX * self.S, high * PX * self.S)
        self.ink = np.zeros(self.size[::-1])
        self.rng = np.random.default_rng(seed)

    def shape(self, points, wash=0.5, edge=0.95):
        k = PX * self.S
        mask = Image.new("L", self.size)
        ImageDraw.Draw(mask).polygon([(x * k, y * k) for x, y in points], fill=255)
        inner = np.asarray(mask.filter(ImageFilter.GaussianBlur(k * 0.22))) / 255
        solid = np.asarray(mask.filter(ImageFilter.GaussianBlur(k * 0.05))) / 255
        rim = np.clip(1 - (inner - 0.5) / 0.42, 0, 1)
        self.ink = np.maximum(self.ink, solid * (wash + (edge - wash) * rim))

    def leaf(self, x, y, angle, length, width, bend=0.0, wash=0.45):
        """A petal or leaf from its foot at [x], [y]: one press of the brush, let go to a point."""
        spine, a = [(x, y)], math.radians(angle)
        steps = 24
        for _ in range(steps):
            a += math.radians(bend) / steps
            spine.append((spine[-1][0] + math.cos(a) * length / steps, spine[-1][1] + math.sin(a) * length / steps))
        sides = [], []
        for i, (px, py) in enumerate(spine):
            t = i / steps
            half = width / 2 * math.sin(math.pi * min(1, t ** 0.75 + 0.02)) ** 0.8
            nx, ny = -math.sin(a), math.cos(a)
            if i < steps:
                dx, dy = spine[i + 1][0] - px, spine[i + 1][1] - py
                d = math.hypot(dx, dy)
                nx, ny = -dy / d, dx / d
            sides[0].append((px + nx * half, py + ny * half))
            sides[1].append((px - nx * half, py - ny * half))
        self.shape(sides[0] + sides[1][::-1], wash)
        return spine

    def line(self, x, y, angle, length, width, bend=0.0):
        return self.leaf(x, y, angle, length, width, bend, wash=0.85)

    def picture(self):
        w, h = self.size[0] // self.S, self.size[1] // self.S
        a = self.ink.reshape(h, self.S, w, self.S).mean((1, 3))
        # The pigment never lies quite even.
        a = np.clip(a * (0.8 + 0.4 * self.rng.random((h // 4 + 1, w // 4 + 1)).repeat(4, 0).repeat(4, 1)[:h, :w]), 0, 1)
        out = Image.fromarray(np.dstack([np.full((h, w, 3), self.INK), a * 235]).round().astype(np.uint8), "RGBA")
        return out


def corners():
    """Small paintings for the lower left corner of a letter key, side by side in one strip."""
    out = []
    for n in range(6):
        b = Brush(11, 11, 60 + n)
        if n == 0:  # bamboo
            for a, l in ((-88, 7.5), (-58, 9), (-30, 9), (-4, 7)):
                b.leaf(1.2, 9.8, a, l, 2.0, 12)
        elif n == 1:  # half a chrysanthemum
            for a in range(-94, 10, 17):
                b.leaf(1.6 + 1.6 * math.cos(math.radians(a)), 9.6 + 1.6 * math.sin(math.radians(a)), a, 5.6, 2.0, 0)
            b.leaf(0.9, 10.3, -45, 2.6, 2.4, 0, 0.9)
        elif n == 2:  # a lotus bud on its stem
            b.line(0.8, 10.6, -38, 6, 0.7, -30)
            for a, w in ((-92, 2.3), (-32, 2.3), (-62, 3.2)):
                b.leaf(5.0, 6.6, a, 5.6, w, 0)
        elif n == 3:  # a scroll with leaves
            b.line(0.8, 10.0, -8, 9.5, 0.7, -45)
            b.leaf(2.6, 9.7, -70, 4.4, 1.9, 30)
            b.leaf(5.4, 8.9, -95, 4.0, 1.8, 30)
            b.leaf(4.2, 9.4, 8, 3.4, 1.4, -30)
        elif n == 4:  # plum blossom
            b.line(0.6, 10.6, -52, 5, 0.8, 20)
            for a in range(0, 360, 72):
                b.leaf(4.6 + 0.6 * math.cos(math.radians(a)), 6.0 + 0.6 * math.sin(math.radians(a)), a, 2.9, 2.5, 0, 0.35)
            b.leaf(1.6, 9.2, 5, 4.4, 1.6, -30)
        else:  # orchid leaves
            for a, l, c in ((-84, 9, 46), (-60, 8.5, 60), (-38, 8, 40), (-100, 5.5, 20)):
                b.leaf(1.6, 10.2, a, l, 1.2, c, 0.6)
        out.append(b.picture())
    strip = Image.new("RGBA", (sum(i.width for i in out), out[0].height))
    for n, picture in enumerate(out):
        strip.paste(picture, (n * picture.width, 0))
    return strip


def spray():
    """A lotus and its leaves, for the left end of the space bar."""
    b = Brush(46, 26, 90)
    b.line(1, 21, -14, 42, 0.9, 26)
    for x, y, a, l, w, c in (
        (24, 15.8, -140, 7, 2.6, 40), (28, 15.4, 30, 7, 2.6, -40), (33, 15.2, -40, 8, 2.6, 30),
        (37, 15.3, 38, 6, 2.2, -40),
    ):
        b.leaf(x, y, a, l, w, c)
    for a, l, w in ((-172, 8.5, 3.0), (-8, 8.5, 3.0), (-150, 10, 3.8), (-30, 10, 3.8), (-126, 11, 4.2), (-54, 11, 4.2), (-90, 12, 5)):
        b.leaf(13, 18, a, l, w, 0, 0.38)
    b.leaf(11, 19, 0, 4, 2.4, 0, 0.9)
    return b.picture()


OVERLAYS = {
    "celadon_crackle": crackle,
    "eel_mottle": mottle,
    "cobalt_corners": corners,
    "cobalt_spray": spray,
}


def main():
    OUT.mkdir(exist_ok=True)
    wanted = sys.argv[1:] or list(GLAZES)
    for name, paint in OVERLAYS.items():
        if name.split("_")[0] not in wanted:
            continue
        paint().save(OUT / f"glazed_{name}.png", optimize=True)
    scene = stage()
    key = keycap()
    with tempfile.TemporaryDirectory() as tmp:
        scene.render.filepath = f"{tmp}/key.png"
        for look in wanted:
            caps = GLAZES[look]
            sky = scene.world.node_tree.nodes["Background"]
            sky.inputs[0].default_value, sky.inputs[1].default_value = ROOMS[look]
            for name, colours in caps.items():
                held = HELD_DARK if look == "eel" and name != "action" else HELD
                for pressed in (False, True):
                    key.data.materials.clear()
                    key.data.materials.append(glaze(colours, held if pressed else 1, LIPS[look]))
                    key.location.z = -SINK if pressed else 0
                    bpy.ops.render.render(write_still=True)
                    nine_patch(fade(Image.open(scene.render.filepath).convert("RGBA"))).save(
                        OUT / f"glazed_{look}_{name}{'_pressed' if pressed else ''}.9.png", optimize=True)


main()

"""An original ceramic plum doll for the local preview. No photos or network I/O."""

import json
import struct
from functools import lru_cache
from io import BytesIO
from math import cos, hypot, pi, sin, tau

from PIL import Image, ImageDraw


# Two painted panels and a row of solid glazes share a single texture.
_GLAZES = {
    "hair": "#412d40", "bun": "#513448", "skin": "#ffdebf",
    "rose": "#d64e64", "coral": "#eb7080", "cream": "#fff0cb",
    "jade": "#3c857b", "leaf": "#77bc98", "pool": "#23575b",
    "gold": "#f5bc5d", "shoe": "#703049", "petal": "#ffb5ae",
}
_PANELS = {"head": (0, 0, 1024, 512), "robe": (0, 520, 1024, 432)}
_PANELS.update({name: (i * 80 + 12, 970, 56, 40) for i, name in enumerate(_GLAZES)})


def _texture() -> bytes:
    """Paint directly in the UV space of the head and robe."""
    atlas = Image.new("RGB", (1024, 1024), _GLAZES["hair"])
    ink = ImageDraw.Draw(atlas)

    def dot(x, y, rx, ry, color):
        ink.ellipse((x - rx, y - ry, x + rx, y + ry), fill=color)

    def plum(x, y, radius):
        for i in range(5):
            a = tau * i / 5
            dot(x + radius * sin(a), y - radius * cos(a), radius * .79, radius * .87, "#fff2d3")
        dot(x, y, radius * .5, radius * .55, "#f6ab49")

    # The seam is on the back. Paint the bangs as a continuous wave over the forehead.
    edge = []
    for x in range(1025):
        t = (x / 1024 - .5) * tau
        side = min(1., max(0., (abs(t) - .73) / .76))
        y = 183 + 281 * side * side * (3 - 2 * side)
        edge.append((x, y + 9 * sin(9 * t) + 6 * cos(15 * t)))
    ink.polygon([(0, 0), (1024, 0), *reversed(edge)], fill=_GLAZES["hair"])
    for x, y in edge:
        ink.line((x, y, x, 512), fill=_GLAZES["skin"])
    for x in range(12, 1024, 25):
        length = edge[x][1] - 32
        ink.line([(x + 7 * sin(t * pi / 30), 15 + t * length / 30) for t in range(31)],
                 fill="#503648", width=3)

    for side in (-1, 1):
        x = 512 + side * 57
        dot(512 + side * 87, 302, 23, 12, "#ffb0a0")
        dot(512 + side * 87, 302, 16, 9, "#ffa198")
        ink.arc((x - 15, 237, x + 15, 257), 210, 330, "#68413d", 4)
        dot(x, 272, 10, 14, "#41212c")
        dot(x, 278, 7, 5, "#895043")
        dot(x - 3, 266, 3, 4, "#fffdeb")
        dot(x + 4, 275, 1, 1, "#fffdeb")
    ink.arc((495, 289, 529, 315), 20, 160, "#a34148", 5)
    plum(512, 222, 5)

    # Brocade, overlapping lapels, gold piping, and a flowering branch around the skirt.
    for y in range(432):
        ink.line((0, y + 520, 1023, y + 520),
                 fill=(190 + y * 54 // 432, 55 + y * 63 // 432, 83 + y * 44 // 432))
    for y in range(542, 929, 34):
        for x in range((y // 34) % 2 * 16, 1024, 32):
            ink.arc((x - 14, y - 16, x + 14, y + 15), 188, 352, "#f28a89", 2)
    for a, b in ((327, 563), (697, 461)):
        ink.line((a, 533, b, 728), fill="#ffce73", width=37)
        ink.line((a, 533, b, 728), fill="#fff3da", width=30)
    for y, width, color in ((720, 53, "gold"), (720, 43, "jade"), (720, 5, "leaf"),
                            (906, 5, "gold"), (937, 19, "cream")):
        ink.line((0, y, 1023, y), fill=_GLAZES[color], width=width)
    for x in (42, 292, 549, 810):
        branch = [(x - 95, 925), (x - 37, 864), (x + 8, 848), (x + 51, 783), (x + 93, 765)]
        ink.line(branch, fill="#852d4a", width=7, joint="curve")
        ink.line((x - 37, 864, x - 41, 806, x - 63, 778), fill="#852d4a", width=5)
        for dx, y, r in ((-60, 785, 11), (-37, 859, 16), (19, 836, 13), (56, 785, 9)):
            plum(x + dx, y, r)
    for i, color in enumerate(_GLAZES.values()):
        ink.rectangle((i * 80, 960, i * 80 + 79, 1023), fill=color)
    with BytesIO() as png:
        atlas.save(png, format="PNG")
        return png.getvalue()


class _Pottery:
    """Sweep top-to-bottom profiles. Axis +Y is up and +Z faces the viewer."""

    def __init__(self):
        self.positions = []
        self.normals = []
        self.uv = []
        self.indices = []

    def turn(self, glaze, center, scale, profile, segments, *, roll=0., yaw=0.):
        cr, sr, cy, sy = cos(roll), sin(roll), cos(yaw), sin(yaw)

        def rotate(x, y, z):
            x, y = x * cr - y * sr, x * sr + y * cr
            return x * cy + z * sy, y, z * cy - x * sy

        sx, sy_size, sz = scale
        left, top, width, height = _PANELS[glaze]
        rows = len(profile) - 1
        for j, (radius, height_at_ring) in enumerate(profile):
            before = profile[max(0, j - 1)]
            after = profile[min(rows, j + 1)]
            # A perpendicular to the meridian, transformed by the inverse scale.
            outward = before[1] - after[1] if radius else 0.
            up = (after[0] - before[0]) / sy_size
            for i in range(segments + 1):
                u, v = i / segments, j / rows
                theta = tau * (u - .5)
                dx, dz = sin(theta), cos(theta)
                pos = rotate(sx * dx * radius, sy_size * height_at_ring, sz * dz * radius)
                normal = rotate(dx * outward / sx, up, dz * outward / sz)
                length = hypot(*normal)
                self.positions.extend(center[k] + pos[k] for k in range(3))
                self.normals.extend(component / length for component in normal)
                self.uv.extend(((left + 1 + (width - 2) * u) / 1024,
                                (top + 1 + (height - 2) * v) / 1024))
                if i and j:
                    d = len(self.positions) // 3 - 1
                    a = d - segments - 2
                    if before[0]:
                        self.indices.extend((a, d - 1, a + 1))
                    if radius:
                        self.indices.extend((a + 1, d - 1, d))

    def oval(self, glaze, center, scale, *, steps=16, roll=0., yaw=0.):
        rings = steps // 2
        profile = [(0., 1.)]
        profile.extend((sin(pi * i / rings), cos(pi * i / rings)) for i in range(1, rings))
        profile.append((0., -1.))
        self.turn(glaze, center, scale, profile, steps, roll=roll, yaw=yaw)

    def flower(self, glaze, center, r, yaw=0.):
        def point(x, y, z):
            return (center[0] + r * (x * cos(yaw) + z * sin(yaw)),
                    center[1] + r * y,
                    center[2] + r * (z * cos(yaw) - x * sin(yaw)))

        for i in range(5):
            a = i * tau / 5
            self.oval(glaze, point(-.56 * sin(a), .56 * cos(a), 0.),
                      (.39 * r, .51 * r, .24 * r), steps=12, roll=a, yaw=yaw)
        self.oval("gold", point(0., 0., .24), (.3 * r, .3 * r, .21 * r), steps=12)


def _doll() -> _Pottery:
    pot = _Pottery()
    oval = pot.oval
    # Celadon pedestal, a low flared robe and two tiny slippers.
    pot.turn("pool", (0, 0, 0), (1, 1, .84),
             [(0, .122), (.51, .122), (.56, .114), (.59, .084),
              (.59, .044), (.56, .015), (.51, .0), (0, .0)], 48)
    oval("gold", (0, .069, 0), (.596, .043, .501), steps=36)
    pot.turn("robe", (0, 0, 0), (1, 1, .8),
             [(0, 1.086), (.21, 1.083), (.30, 1.034), (.348, .965),
              (.368, .899), (.375, .829), (.379, .766), (.382, .702),
              (.397, .633), (.433, .554), (.479, .473), (.52, .39),
              (.55, .311), (.556, .259), (.537, .222), (0, .221)], 48)
    for side in (-1, 1):
        oval("shoe", (.208 * side, .20, .203), (.151, .094, .186))
        oval("rose", (.359 * side, .808, .069), (.164, .247, .197), roll=.39 * side)
        oval("coral", (.378 * side, .749, .208), (.17, .172, .248), yaw=-.59 * side)
        oval("gold", (.292 * side, .748, .357), (.153, .158, .055), yaw=-.59 * side)
        oval("cream", (.278 * side, .748, .379), (.146, .152, .05), yaw=-.59 * side)
        oval("skin", (.181 * side, .749, .416), (.131, .11, .105))
        oval("skin", (.146 * side, .815, .467), (.051, .055, .041), steps=12)
        # Jade bow on the back of the sash.
        oval("jade", (.143 * side, .743, -.33), (.19, .097, .064), roll=side * .43)
        oval("leaf", (.083 * side, .606, -.362), (.065, .151, .042), roll=side * .47)
    oval("gold", (0, .708, -.411), (.075, .075, .039))
    pot.flower("rose", (0, .762, .513), .164)

    oval("head", (0, 1.504, 0), (.615, .564, .565), steps=64)
    for side in (-1, 1):
        oval("skin", (.588 * side, 1.396, .053), (.088, .102, .071))
        oval("hair", (.507 * side, 1.526, .249), (.102, .239, .104), roll=-side * .18)
        oval("gold", (.615 * side, 1.305, .115), (.032, .041, .033), steps=12)
    oval("bun", (0, 2.044, -.174), (.25, .229, .24), steps=28)
    oval("gold", (0, 2.026, -.165), (.263, .051, .249), steps=28)
    oval("leaf", (.53, 1.876, .253), (.072, .161, .046), roll=-.64)
    oval("jade", (.567, 1.747, .268), (.135, .064, .049), roll=-.07)
    pot.flower("petal", (.427, 1.809, .331), .166, .71)
    pot.flower("rose", (.30, 1.903, .334), .091, .51)
    return pot


@lru_cache(maxsize=1)
def sample_glb() -> bytes:
    """Build one indexed mesh with an embedded PNG. Every buffer view starts on 4 bytes."""
    mesh = _doll()
    binary = bytearray()
    views = []
    accessors = []

    def add_view(data, **fields):
        binary.extend(b"\0" * (-len(binary) % 4))
        views.append(dict(buffer=0, byteOffset=len(binary), byteLength=len(data), **fields))
        binary.extend(data)
        return len(views) - 1

    def attribute(values, shape, components, *, index=False):
        payload = struct.pack(f"<{len(values)}{'H' if index else 'f'}", *values)
        view = add_view(payload, target=34963 if index else 34962)
        accessors.append(dict(bufferView=view, componentType=5123 if index else 5126,
                              count=len(values) // components, type=shape))
        return len(accessors) - 1

    position = attribute(mesh.positions, "VEC3", 3)
    accessors[position].update(min=[min(mesh.positions[i::3]) for i in range(3)],
                               max=[max(mesh.positions[i::3]) for i in range(3)])
    attrs = dict(POSITION=position, NORMAL=attribute(mesh.normals, "VEC3", 3),
                 TEXCOORD_0=attribute(mesh.uv, "VEC2", 2))
    indices = attribute(mesh.indices, "SCALAR", 1, index=True)
    texture = add_view(_texture())
    material = dict(baseColorTexture={"index": 0}, roughnessFactor=.52, metallicFactor=0)
    gltf = {
        "asset": {"version": "2.0", "generator": "Meijian local sample"},
        "scene": 0, "scenes": [{"nodes": [0]}], "nodes": [{"name": "Plum doll", "mesh": 0}],
        "meshes": [{"primitives": [{"attributes": attrs, "indices": indices, "material": 0}]}],
        "materials": [{"pbrMetallicRoughness": material}],
        "textures": [{"source": 0}], "images": [{"bufferView": texture, "mimeType": "image/png"}],
        "accessors": accessors, "bufferViews": views, "buffers": [{"byteLength": len(binary)}],
    }
    data = json.dumps(gltf, separators=(",", ":")).encode("utf-8")
    data += b" " * (-len(data) % 4)
    binary.extend(b"\0" * (-len(binary) % 4))
    return (struct.pack("<4sIII4s", b"glTF", 2, 28 + len(data) + len(binary), len(data), b"JSON")
            + data + struct.pack("<I4s", len(binary), b"BIN\0") + binary)

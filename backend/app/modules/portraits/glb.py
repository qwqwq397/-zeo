"""Validate self-contained, textured, static portraits before publishing to Filament."""

import json
import math
import struct
from io import BytesIO

from PIL import Image

from app.modules.portraits.archive import MAX_GLB


def _object(pairs):
    # Do not let two JSON readers disagree about a resource's source.
    result = dict(pairs)
    if len(result) != len(pairs) or "uri" in result or any("\0" in key for key in result):
        raise ValueError("duplicate key or external resource")
    return result


def _finite(text):
    value = float(text)
    if not math.isfinite(value):
        raise ValueError("non-finite JSON number")
    return value


def _number(value, minimum=0):
    if type(value) is not int or not minimum <= value <= MAX_GLB:
        raise ValueError("invalid resource size or reference")
    return value


def _rows(obj, name, limit, minimum=1):
    items = obj.get(name, [])
    if (not isinstance(items, list) or not minimum <= len(items) <= limit
            or not all(isinstance(item, dict) for item in items)):
        raise ValueError("invalid resource table")
    return items


def _unpack(payload: bytes):
    if not 32 <= len(payload) <= MAX_GLB:
        raise ValueError("model size")
    magic, version, size, count, kind = struct.unpack_from("<4sIII4s", payload)
    if (magic != b"glTF" or version != 2 or size != len(payload) or kind != b"JSON"
            or not 4 <= count <= 2 * 1024 * 1024 or count % 4 or 28 + count >= size):
        raise ValueError("model header")
    length, tag = struct.unpack_from("<I4s", payload, 20 + count)
    if tag != b"BIN\0" or length % 4 or 28 + count + length != size:
        raise ValueError("model binary chunk")
    doc = json.loads(payload[20:20 + count].decode("utf-8"), object_pairs_hook=_object,
                     parse_float=_finite, parse_constant=_finite)
    declared = _number(_rows(doc, "buffers", 1)[0]["byteLength"], 1)
    if (not length - 3 <= declared <= length or doc["asset"]["version"] != "2.0"
            or doc.get("animations") or doc.get("skins")):
        raise ValueError("unsupported model")
    # BIN padding cannot be addressed by a view.
    data = memoryview(payload)[28 + count:28 + count + declared]
    views = _rows(doc, "bufferViews", 2048)
    for view in views:
        end = _number(view.get("byteOffset", 0)) + _number(view["byteLength"], 1)
        if _number(view["buffer"]) != 0 or end > declared or view.get("extensions"):
            raise ValueError("invalid or compressed buffer view")
    return doc, data, views


def _textures(doc, data, views):
    images = _rows(doc, "images", 16)
    samplers = _rows(doc, "samplers", 64, 0)
    textures = _rows(doc, "textures", 32)
    pixels = 0
    for image in images:
        view = views[_number(image["bufferView"])]
        start = view.get("byteOffset", 0)
        fmt = {"image/jpeg": "JPEG", "image/png": "PNG"}[image["mimeType"]]
        with Image.open(BytesIO(data[start:start + view["byteLength"]]), formats=[fmt]) as picture:
            pixels += picture.width * picture.height
            if (max(picture.size) > 4096 or pixels > 24 * 1024 * 1024
                    or getattr(picture, "is_animated", False)):
                raise ValueError("texture budget exceeded")
            picture.load()
    for texture in textures:
        if (_number(texture["source"]) >= len(images)
                or ("sampler" in texture and _number(texture["sampler"]) >= len(samplers))):
            raise ValueError("invalid texture reference")
    materials = _rows(doc, "materials", 128)
    for material in materials:
        for block in (material, material.get("pbrMetallicRoughness", {})):
            for key, value in block.items():
                if key.endswith("Texture") and _number(value["index"]) >= len(textures):
                    raise ValueError("invalid material reference")
    return materials


def _accessors(doc, data, views):
    """Bound both the individual strided spans and their aggregate decoded size."""
    accessors = _rows(doc, "accessors", 2048)
    budget = 2 * MAX_GLB
    for item in accessors:
        view = views[_number(item["bufferView"])]
        offset = _number(item.get("byteOffset", 0))
        count = _number(item["count"], 1)
        component = _number(item["componentType"])
        unit = {5120: 1, 5121: 1, 5122: 2, 5123: 2, 5125: 4, 5126: 4}[component]
        width = unit * {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4}[item["type"]]
        stride = _number(view.get("byteStride", width), width)
        start = view.get("byteOffset", 0) + offset
        size = (count - 1) * stride + width
        budget -= size
        if (start % unit or stride % unit or stride > 252 or offset + size > view["byteLength"]
                or "sparse" in item or budget < 0):
            raise ValueError("invalid accessor span")
        if component == 5126:
            # Validate the values the renderer consumes, skipping interleaved attributes.
            row = struct.Struct(f"<{width // unit}f")
            for pos in range(start, start + size, stride):
                if not all(map(math.isfinite, row.unpack_from(data, pos))):
                    raise ValueError("non-finite vertex")
    return accessors


def _meshes(doc, data, views, materials, accessors):
    textured = set()
    draw_count = 0
    for mesh_id, mesh in enumerate(_rows(doc, "meshes", 128)):
        for primitive in _rows(mesh, "primitives", 128):
            attrs = primitive["attributes"]
            position = accessors[_number(attrs["POSITION"])]
            count = position["count"]
            if (_number(primitive.get("mode", 4)) != 4 or primitive.get("targets")
                    or "KHR_draco_mesh_compression" in primitive.get("extensions", {})
                    or position["type"] != "VEC3" or position["componentType"] == 5125
                    or count > 600_000 or len(attrs) > 16
                    or any(accessors[_number(i)]["count"] != count for i in attrs.values())):
                raise ValueError("unsupported geometry")
            indices = accessors[_number(primitive["indices"])] if "indices" in primitive else None
            drawn = indices["count"] if indices is not None else count
            draw_count += drawn
            if drawn % 3 or draw_count > 1_800_000:
                raise ValueError("triangle budget exceeded")
            if indices is not None:
                view = views[indices["bufferView"]]
                if indices["type"] != "SCALAR" or "byteStride" in view:
                    raise ValueError("invalid indices")
                start = view.get("byteOffset", 0) + indices.get("byteOffset", 0)
                fmt = {5121: "<B", 5123: "<H", 5125: "<I"}[indices["componentType"]]
                index_bytes = data[start:start + drawn * struct.calcsize(fmt)]
                if any(i >= count for i, in struct.iter_unpack(fmt, index_bytes)):
                    raise ValueError("index outside vertex array")
            if "material" in primitive:
                material = materials[_number(primitive["material"])]
                color = material.get("pbrMetallicRoughness", {}).get("baseColorTexture")
                if color is not None and f"TEXCOORD_{_number(color.get('texCoord', 0))}" in attrs:
                    textured.add(mesh_id)
    return textured


def _scene(doc, textured):
    nodes = _rows(doc, "nodes", 512)
    scenes = _rows(doc, "scenes", 32)
    selected = _number(doc.get("scene", 0))
    if selected >= len(scenes):
        raise ValueError("missing default scene")
    for index, scene in enumerate(scenes):
        seen = set()
        if not isinstance(scene["nodes"], list) or len(scene["nodes"]) > len(nodes):
            raise ValueError("invalid roots")
        stack = [(node, 0) for node in scene["nodes"]]
        visible = False
        while stack:
            key, depth = stack.pop()
            node = nodes[_number(key)]
            if key in seen or depth > 64 or "skin" in node:
                raise ValueError("invalid scene graph")
            seen.add(key)
            if "mesh" in node:
                mesh = _number(node["mesh"])
                if mesh >= len(doc["meshes"]):
                    raise ValueError("invalid mesh reference")
                visible |= mesh in textured
            children = node.get("children", [])
            if not isinstance(children, list) or len(children) + len(stack) + len(seen) > len(nodes):
                raise ValueError("invalid child nodes")
            stack.extend((child, depth + 1) for child in children)
        if index == selected and not visible:
            raise ValueError("missing textured portrait")


def check_model(payload: bytes) -> None:
    """Reject unsupported or malformed GLBs without disclosing provider data."""
    try:
        doc, data, views = _unpack(payload)
        materials = _textures(doc, data, views)
        accessors = _accessors(doc, data, views)
        _scene(doc, _meshes(doc, data, views, materials, accessors))
    except (AttributeError, LookupError, TypeError, ValueError, OSError, OverflowError,
            RecursionError, SyntaxError, struct.error, Image.DecompressionBombError):
        raise ValueError("invalid portrait GLB") from None

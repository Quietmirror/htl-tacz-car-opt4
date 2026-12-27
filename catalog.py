"""从原始枪模生成筛选条件，不存储或替代任何顶点内容。"""
import json
from struct import pack, unpack
from zipfile import ZipFile

from bundle import require


def bits(value):
    return unpack(">I", pack(">f", value))[0]


def signature(width, height, pivot, mesh):
    key = 0
    sizes = [len(mesh[t]) for t in ("polys", "positions", "normals", "uvs")]
    for i in sizes + [bits(v) for v in (width, height, *pivot)]:
        key = (key * 1000003 + i) & 0xffffffffffffffff
    return key - (1 << 64) if key >> 63 else key


def generate(client, dest):
    prefix = "overrides/tacz/htl_arms/assets/htl_arms/geo_models/gun/"
    shapes = set()
    eligible = 0
    with ZipFile(client) as z:
        models = [p for p in z.namelist() if p.startswith(prefix) and p.endswith(".json")]
        require(len(models) == 44, "枪模数量不符")
        for path in models:
            geo = json.loads(z.read(path))["minecraft:geometry"][0]
            desc = geo["description"]
            w, h = desc["texture_width"], desc["texture_height"]
            for bone in geo["bones"]:
                if "poly_mesh" not in bone:
                    continue
                mesh = bone["poly_mesh"]
                require(all(len(face) == 4 for face in mesh["polys"]) and mesh["normalized_uvs"] is True,
                        "枪模结构不符 " + path)
                if len(mesh["polys"]) < 32 or "htl_wing_v1" in mesh:
                    continue
                eligible += 1
                shapes.add(signature(w, h, bone.get("pivot", [0, 0, 0]), mesh))
    require(eligible == 990 and len(shapes) == 652, "无法匹配目标网格")
    java = ("package com.htl.taczaddon.lib.client;\n\nfinal class Opt5Shapes {\n"
            "    private Opt5Shapes() {}\n    private static final long[] KEYS = {\n")
    for i, key in enumerate(sorted(shapes)):
        java += ("        " if i % 4 == 0 else " ") + str(key) + "L," + ("\n" if i % 4 == 3 else "")
    java += ("\n    };\n    static boolean contains(long key) { "
             "return java.util.Arrays.binarySearch(KEYS, key) >= 0; }\n}\n")
    dest.write_text(java, "utf-8")

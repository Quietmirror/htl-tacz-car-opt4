"""从原始枪模和动画生成筛选条件，不存储或替代任何顶点内容。"""
import json
import re
from hashlib import sha256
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
    cases = []
    files = []
    eligible = 0
    index_limit = 0
    with ZipFile(client) as z:
        models = [p for p in z.namelist() if p.startswith(prefix) and p.endswith(".json")]
        require(len(models) == 44, "枪模数量不符")
        for path in models:
            raw = z.read(path)
            geo = json.loads(raw)["minecraft:geometry"][0]
            offsets = []
            sections = iter(re.finditer(rb'"(polys|positions|normals|uvs)":(\[[0-9Ee.+,\[\]-]+\])(?=,|\})', raw))
            max_index = 0
            desc = geo["description"]
            w, h = desc["texture_width"], desc["texture_height"]
            for bone in geo["bones"]:
                if "poly_mesh" not in bone:
                    continue
                mesh = bone["poly_mesh"]
                require(all(len(face) == 4 for face in mesh["polys"]) and mesh["normalized_uvs"] is True,
                        "枪模结构不符 " + path)
                # Only offsets and lengths are compiled. Values always come from the loaded resource.
                fields = ("polys", "positions", "normals", "uvs")
                seen = set()
                for _ in fields:
                    match = next(sections, None)
                    require(match, "模型数组缺失 " + path)
                    field = match[1].decode("ascii")
                    require(field not in seen and json.loads(match[2]) == mesh[field],
                            "模型数组位置不匹配 " + path)
                    seen.add(field)
                    offsets.extend((match.start(2), match.end(2), (len(mesh[field]) << 2) | fields.index(field)))
                max_index = max(max_index, len(mesh["positions"]), len(mesh["normals"]), len(mesh["uvs"]))
                if len(mesh["polys"]) < 32 or "htl_wing_v1" in mesh:
                    continue
                eligible += 1
                shapes.add(signature(w, h, bone.get("pivot", [0, 0, 0]), mesh))
            if offsets:
                require(raw.isascii() and next(sections, None) is None, "无法识别枪模索引 " + path)
                index_limit = max(index_limit, max_index)
                name = path.split("/assets/htl_arms/")[1]
                key = json.dumps(name, ensure_ascii=True)
                indices = ",".join(map(str, offsets))
                label = "model" + str(len(cases))
                cases.append(f'            case {key} -> {label}();')
                files.append(f'    private static Opt6Geometry {label}() {{ return new Opt6Geometry({len(raw)}, '
                             f'"{sha256(raw).hexdigest()}", {max_index}, new int[]{{{indices}}}); }}')
        animations = []
        folder = "overrides/tacz/htl_arms/assets/htl_arms/animations/"
        for path in sorted(p for p in z.namelist() if p.startswith(folder) and p.endswith(".json")):
            raw = z.read(path)
            require(raw.isascii() and b"\\" not in raw and isinstance(json.loads(raw).get("animations"), dict),
                    "无法验证动画结构 " + path)
            # A replacement file still goes through Gson at runtime. Only use
            # the fixed-width reader for this exact, checked animation catalog.
            triples = re.findall(rb"\[[-+0-9.eE]+,[-+0-9.eE]+,[-+0-9.eE]+\]", raw)
            require(raw.count(b"[") == raw.count(b"]") == len(triples), "动画向量结构不符 " + path)
            key = json.dumps(path.split("/assets/htl_arms/")[1], ensure_ascii=True)
            animations.append(f'            case {key} -> new Opt6Geometry({len(raw)}, '
                              f'"{sha256(raw).hexdigest()}", 0, null);')
        require(len(animations) == 43, "动画索引清单不匹配")
    require(eligible == 990 and len(shapes) == 652, "无法匹配目标网格")
    java = ("package com.htl.taczaddon.lib.client;\n\nfinal class Opt5Shapes {\n"
            "    private Opt5Shapes() {}\n    private static final long[] KEYS = {\n")
    for i, key in enumerate(sorted(shapes)):
        java += ("        " if i % 4 == 0 else " ") + str(key) + "L," + ("\n" if i % 4 == 3 else "")
    java += ("\n    };\n    static boolean contains(long key) { "
             "return java.util.Arrays.binarySearch(KEYS, key) >= 0; }\n}\n")
    dest.write_text(java, "utf-8")
    require(0 < index_limit <= 32768, "枪模索引范围不符")
    require(len(cases) == 43, "枪模索引清单不匹配")
    keys = ("package com.htl.taczaddon.lib.client;\nfinal class Opt6Files {\n"
            f"    static final int INDEX_LIMIT = {index_limit};\n"
            "    static Opt6Geometry lookup(String path) {\n        return switch(path) {\n"
            + "\n".join(cases) + "\n            default -> null;\n        };\n    }\n"
            + "    static Opt6Geometry animation(String path) {\n        return switch(path) {\n"
            + "\n".join(animations) + "\n            default -> null;\n        };\n    }\n"
            + "\n".join(files) + "\n}\n")
    dest.with_name("Opt6Files.java").write_text(keys, "utf-8")

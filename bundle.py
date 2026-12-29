"""从已校验的上游客户端构建并回读验证 Opt13 成品。"""
from copy import copy
from hashlib import file_digest, sha256
from io import BytesIO
import json
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

JAR = "mods/Apex-Legends-Arsenal-0.1.16+mc1.21.1-neoforge.jar"
CLIENT = "Arsenal-0.1.16-Opt4-Client.mrpack"
TARGET = "Arsenal-0.1.16-Opt13-Client.mrpack"
CLIENT_SHA = "d0681964e5d826b3c150887dfe4e76ab29bf3bb8b41659f90ea01aec33ebdb23"
JAR_SHA = "b2eaa6a38c53be1fd4a71bbc21ea7c9a9a59e5ab659390e794f103b5edc4a1cd"
STAMP = (2026, 12, 28, 0, 0, 0)
PREFIX = "com/htl/taczaddon/"
EXISTING = {PREFIX + k + ".class" for k in (
    "mixin/HtlMixinPlugin", "mixin/CarGunMotionMixin", "lib/client/IndexedMesh",
    "mixin/BedrockGunModelMixin", "lib/client/GunFx",
    "lib/client/IndexedMesh$Plan", "lib/client/IndexedMesh$Cache",
)}
ADDED = {PREFIX + "lib/client/" + k + ".class" for k in (
    "Opt5Bake", "Opt5Bake$Pool", "Opt5Shapes", "Opt6Display", "Opt7Effects",
    "Opt6Files", "Opt6Geometry", "Opt6Geometry$Replay", "Opt6Geometry$Decimal",
    "Opt6Geometry$Indices", "Opt6Geometry$Values",
    "Opt6Geometry$AsciiReplay", "Opt9Animation", "Opt11Spin", "Opt13Mesh",
)} | {PREFIX + "mixin/Opt6ReaderMixin.class", PREFIX + "mixin/Opt9AssetsMixin.class"}
MIXINS = "htltacz.mixins.json"
NOTE = "META-INF/arsenal-opt13.txt"
MANIFEST = "META-INF/MANIFEST.MF"
INSTALL = "Arsenal-Info/INSTALL.txt"
SUMS = "Arsenal-Info/SHA256SUMS.txt"
MARK = b'Opt13-local based on 0.1.16 Opt4\nDirectly bake verified static meshes. Skip unbound geometry arrays in the verified TaCZ Bedrock model reader. Bound index reuse and verify numeric vectors. Skip forced sight levelling during the Peacekeeper bolt action. Preload shot classes without initialization. Verified TaCZ animation and geometry reads. Compact model input, batched additive vertex attributes, validated geometry decoding, scoped FX display and numeric reads, static mesh bake, pooled columns and compact indices.\n-Dhtltacz.disableOpt13=true restores Opt12. -Dhtltacz.disableOpt12=true restores Opt11. -Dhtltacz.disableOpt11=true restores Opt10. -Dhtltacz.disableOpt10=true restores Opt9. -Dhtltacz.disableOpt9=true restores Opt8. -Dhtltacz.disableOpt8=true restores Opt7. -Dhtltacz.disableOpt7=true restores Opt6. -Dhtltacz.disableOpt6=true restores Opt5. -Dhtltacz.disableOpt5=true restores the upstream path.\nOriginal Opt4 attribution is in META-INF/arsenal-opt4.txt.\n'

INSTALL_TEXT = """Apex Legends Arsenal 0.1.16 · Opt13 本地优化测试版

Minecraft Java 1.21.1 / NeoForge 21.1.268 / 64 位 Java 21
以 0.1.16 Opt4 交接客户端为基础。保留上游 8 把枪、76 件皮肤、1,809 份枪包文件和另外 10 个依赖。模组 ID、内部版本号和网络协议沿用 0.1.16。

新安装
在支持 mrpack 的启动器中选择导入本地整合包，新建独立客户端实例。不要将 mrpack 当作模组放进 mods，不要混入 0.1.15 的主 JAR、资源或旧增量包。启动器、Java、游戏本体和 NeoForge 不在包内。

已有 0.1.16 Opt4、Opt5、Opt6、Opt7、Opt8、Opt9、Opt10、Opt11 或 Opt12 客户端
完全退出游戏。将原来的主 JAR 备份到实例外，用本版的同名 JAR 替换。只留一个主模组，保留 0.1.16 枪包、Core 0.1.1、Arsenal Acoustics 0.1.4 和其他配套依赖。不同版本请使用新实例。

排查与回退
要恢复 Opt12，给该实例添加 -Dhtltacz.disableOpt13=true 并重启。关闭本次模型读取和静态网格优化，保留和平捍卫者转枪修正。
单独恢复静态网格完整数组读取可用 -Dhtltacz.fullMeshJson=true。
要恢复 Opt11，给该实例添加 -Dhtltacz.disableOpt12=true 并重启。此参数关闭 Opt13 及 Opt12 的索引、坐标、动画向量和时间标记优化，保留和平捍卫者的转枪修正。
要恢复 Opt10，给该实例添加 -Dhtltacz.disableOpt11=true 并重启。此参数关闭 Opt13、Opt12 和和平捍卫者转枪修正。
要恢复 Opt9，给该实例添加 -Dhtltacz.disableOpt10=true 并重启。此参数关闭 Opt10 至 Opt13 的优化及转枪修正。
使用 -Dhtltacz.disableOpt9=true 可关闭 Opt9 至 Opt13，恢复 Opt8。只关闭动画读取优化用 -Dhtltacz.stockAnimationJson=true。恢复 TaCZ 的原始延迟读取用 -Dhtltacz.stockLazyJson=true。
使用 -Dhtltacz.disableOpt8=true 可关闭 Opt8 至 Opt13，恢复 Opt7 的宽字符读取。单独使用 -Dhtltacz.wideModelText=true 也会改用宽字符读取，保留转枪修正。
使用 -Dhtltacz.disableOpt7=true 可关闭 Opt7 至 Opt13，恢复 Opt6 的处理路径。只恢复原特效顶点提交用 -Dhtltacz.directFxVertices=true。
使用 -Dhtltacz.disableOpt6=true 可恢复 Opt5 的处理路径。要临时恢复上游处理路径，可使用 -Dhtltacz.disableOpt5=true。
要恢复原枪模与动画 JSON 解析，可添加 -Dhtltacz.stockModelJson=true。要关闭特效显示查询复用，可添加 -Dhtltacz.directFxDisplay=true。
只恢复特效数字原始读取用 -Dhtltacz.stockFxNumbers=true。
只关闭静态烘焙数组共享用 -Dhtltacz.uniqueBakes=true。只恢复宽索引用 -Dhtltacz.wideIndices=true。
移除对应参数并重启即可恢复默认行为。完全回退请退出游戏，恢复原主 JAR 或切回原实例。

本版为非官方客户端测试版。光影与联机兼容性需分别验证。请勿把整套客户端组件装到专服。
上游项目 https://github.com/ht1580/htl-tacz-car/releases/tag/v0.1.16-arsenal-neo121-full
原 Opt4 补丁 https://github.com/Quietmirror/htl-tacz-car-opt4/tree/95420b751d0aced4322e713e70c6576663e5fb83
这是个人非商业社区模组的本地改版。非 EA / Respawn 官方产品。各项权利、署名和许可见原作者说明、NOTICES.txt 和各组件内的许可文件。
"""


def require(condition, message):
    if not condition:
        raise ValueError(message)


def digest(data):
    return sha256(data).hexdigest()


def hashfile(path):
    with path.open("rb") as f:
        return file_digest(f, "sha256").hexdigest()


def make_jar(before, overlay):
    require(digest(before) == JAR_SHA, "主 JAR 版本不匹配")
    files = {p.relative_to(overlay).as_posix(): p.read_bytes() for p in overlay.rglob("*.class")}
    require(set(files) == ADDED | EXISTING, "补丁类清单不符")
    require(all(b[:8] == bytes.fromhex("cafebabe00000041") for b in files.values()),
            "补丁必须使用 Java 21 字节码")
    buf = BytesIO()
    with ZipFile(BytesIO(before)) as src, ZipFile(buf, "w") as dst:
        require(not any(k.upper().endswith((".SF", ".RSA", ".DSA", ".EC")) for k in src.namelist()),
                "本补丁不处理签名 JAR")
        for info in src.infolist():
            name = info.filename
            data = files[name] if name in EXISTING else src.read(info)
            if name == MANIFEST:
                data = data.replace(b"Arsenal-Client-Patch: Opt4-95420b7",
                                    b"Arsenal-Client-Patch: Opt13-local\r\nArsenal-Base-Patch: Opt4-95420b7")
            if name == MIXINS:
                mix = json.loads(data)
                require(mix["plugin"] == "com.htl.taczaddon.mixin.HtlMixinPlugin" and
                        len(mix["client"]) == 48 and "Opt6ReaderMixin" not in mix["client"],
                        "Mixin 清单不匹配")
                mix["client"].extend(["Opt6ReaderMixin","Opt9AssetsMixin"])
                data = (json.dumps(mix, ensure_ascii=False, indent=2) + "\n").encode()
            dst.writestr(copy(info), data)
        for name in sorted(ADDED | {NOTE}):
            dst.writestr(ZipInfo(name, STAMP), MARK if name == NOTE else files[name],
                         compress_type=ZIP_DEFLATED)
    result = buf.getvalue()
    with ZipFile(BytesIO(before)) as a, ZipFile(BytesIO(result)) as b:
        require(len(a.namelist()) == 526 and len(b.namelist()) == 526 + len(ADDED) + 1, "JAR 条目数量不符")
        require(set(b.namelist()) == set(a.namelist()) | ADDED | {NOTE}, "JAR 文件清单不符")
        changed = {p for p in a.namelist() if a.read(p) != b.read(p)}
        require(changed == EXISTING | {MANIFEST, MIXINS}, "JAR 修改范围不符")
        require(b.read(NOTE) == MARK and b"Arsenal-Client-Patch: Opt13-local" in b.read(MANIFEST),
                "缺少版本标记")
        require(all(b.read(n) == data for n, data in files.items()), "JAR 回读不一致")
    return result


def make_pack(source, target, jar):
    with ZipFile(source) as src:
        index = json.loads(src.read("modrinth.index.json"))
        require(index["versionId"] == "0.1.16-opt4" and index["files"] == [] and
                index["dependencies"] == {"minecraft": "1.21.1", "neoforge": "21.1.268"},
                "客户端版本不符")
        index.update(versionId="0.1.16-opt13-local", name="Apex Legends Arsenal 0.1.16 - Opt13")
        index["summary"] = ("Local client preview. Minecraft 1.21.1, NeoForge 21.1.268, Java 21. "
                            "Import into a new instance.")
        manifest = src.read("overrides/" + SUMS).decode("utf-8-sig").splitlines()
        changes = {INSTALL: INSTALL_TEXT.encode("utf-8"), JAR: jar}
        updated = {}
        for line in manifest:
            h, name = line.split("  ", 1)
            if name in changes:
                require(h == digest(src.read("overrides/" + name)), "原文件校验失败 " + name)
                h = digest(changes[name])
            updated[name] = h
        require(len(manifest) == len(updated) == 1827, "原始清单数量不符")
        changes[SUMS] = "".join(h + "  " + name + "\n" for name, h in updated.items()).encode()
        entries = {"overrides/" + k: v for k, v in changes.items()}
        entries["modrinth.index.json"] = (json.dumps(index, ensure_ascii=False, indent=2) + "\n").encode()
        with ZipFile(target, "x") as dest:
            for old in src.infolist():
                key = old.filename
                payload = entries[key] if key in entries else src.read(old)
                dest.writestr(copy(old), payload)
        with ZipFile(target) as rebuilt:
            require(rebuilt.namelist() == src.namelist() and len(rebuilt.namelist()) == 1829,
                    "客户端文件清单不符")
            for name, data in entries.items():
                require(rebuilt.read(name) == data, "客户端写入不一致 " + name)
            for name, h in updated.items():
                require(digest(rebuilt.read("overrides/" + name)) == h, "成品校验失败 " + name)

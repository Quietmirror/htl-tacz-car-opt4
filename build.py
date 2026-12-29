"""使用上游 0.1.16 交接 ZIP 或原版客户端 mrpack 构建本地 Opt13。"""
import argparse
from hashlib import file_digest
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import urllib.request
from zipfile import ZipFile, BadZipFile

from bundle import (JAR, JAR_SHA, CLIENT, CLIENT_SHA, TARGET, digest, hashfile,
                    make_jar, make_pack, require)
from catalog import generate

ROOT = Path(__file__).resolve().parent
HANDOFF_SHA = "4e72a550e3971c26756578583d02e181d336363dc40780da1856c53248afebd1"
ASM = {
    "asm": "03d99a74ad1ee5c71334ef67437f4ef4fe3488caa7c96d8645abc73c8e2017d4",
    "asm-tree": "42178f3775c9c63f9e5e1446747d29b4eca4d91bd6e75e5c43cfa372a47d38c6",
    "asm-analysis": "6a15d28e8bd29ba4fd5bca4baf9b50e8fba2d7b51fbf78cfa0c875a7214c678b",
    "asm-commons": "db2f6f26150bbe7c126606b4a1151836bcc22a1e05a423b3585698bece995ff8",
}
DEPENDENCIES = {f"org/ow2/asm/{key}/9.9/{key}-9.9.jar": value for key, value in ASM.items()}
DEPENDENCIES["com/google/code/gson/gson/2.10.1/gson-2.10.1.jar"] = (
    "4241c14a7727c34feea6507ec801318a3d4a90f070e4525681079fb94ee4c593"
)
# 仅用于 javac 类型检查。占位接口不会打入结果。
API = """package com.mojang.blaze3d.vertex;
public interface VertexConsumer {
    void addVertex(float x, float y, float z, int color, float u, float v,
                   int overlay, int light, float nx, float ny, float nz);
}
"""


def effect_types(folder):
    """生成只用于编译的接口签名，运行时只使用上游提供的实现。"""
    declarations = {
        "net.minecraft.client.renderer.texture.OverlayTexture": "public static int NO_OVERLAY;",
        "net.minecraft.world.item.Item": "",
        "net.minecraft.util.GsonHelper": ("public static native <T> T fromJson(com.google.gson.Gson g,java.io.Reader in,Class<T> type,boolean lenient);"),
        "net.minecraft.world.item.ItemStack": "public native Item getItem();",
        "net.minecraft.resources.ResourceLocation": "public native String getNamespace(); public native String getPath();",
        "net.minecraft.nbt.CompoundTag": "public native String getString(String name);",
        "com.htl.arsenalcore.ArsenalData":
            "public static native net.minecraft.nbt.CompoundTag view(net.minecraft.world.item.ItemStack s);",
        "com.htl.taczaddon.skin.SkinSlot":
            "public static native int kills(net.minecraft.world.item.ItemStack s);",
        "com.htl.taczaddon.lib.client.MeshPass": "public static boolean active;",
        "com.mojang.blaze3d.systems.RenderSystem": "public static native boolean isOnRenderThread();",
        "com.htl.taczaddon.arms.Peacekeeper": "public static native boolean is(net.minecraft.world.item.ItemStack s);",
        "com.example.taczmeshloader.api.IPolyMeshBone": "",
        "com.example.taczmeshloader.core.PolyMeshModel":
            "public PolyMeshModel(com.example.taczmeshloader.api.IPolyMeshBone bone, com.google.gson.JsonObject json){}",
        "com.tacz.guns.client.resource.GunDisplayInstance": "",
        "com.tacz.guns.resource.manager.LazyJsonDataManager": "",
        "com.tacz.guns.client.resource.ClientAssetsManager":
            "public static final com.google.gson.Gson GSON = null;",
        "com.tacz.guns.client.resource.pojo.model.BedrockModelPOJO": "",
        "com.tacz.guns.client.resource.pojo.model.GeometryModelNew": "",
        "com.tacz.guns.client.resource.pojo.model.BonesItem": "",
        "com.tacz.guns.api.TimelessAPI": (
            "public static native java.util.Optional<com.tacz.guns.client.resource.GunDisplayInstance>"
            " getGunDisplay(net.minecraft.world.item.ItemStack s);"
        ),
        "com.tacz.guns.item.ModernKineticGunItem": "",
    }
    builder = folder / "BufferBuilder.java"
    builder.write_text("package com.mojang.blaze3d.vertex; "
                       "public abstract class BufferBuilder implements VertexConsumer {}\n", encoding="utf-8")
    files = [builder]
    for key, body in declarations.items():
        package, name = key.rsplit(".", 1)
        parent = " extends net.minecraft.world.item.Item" if name == "ModernKineticGunItem" else ""
        path = folder / (name + ".java")
        path.write_text(f"package {package}; public class {name}{parent} {{ {body} }}\n", encoding="utf8")
        files.append(path)
    return files


def prepare(source, wd):
    client = wd / CLIENT
    print("核对上游原始文件", flush=True)
    with source.open("rb") as f:
        h = file_digest(f, "sha256").hexdigest()
        f.seek(0)
        with client.open("xb") as output:
            if h == HANDOFF_SHA:
                with ZipFile(f) as z, z.open("client/" + CLIENT) as inner:
                    shutil.copyfileobj(inner, output, 1024 * 1024)
            elif h == CLIENT_SHA:
                shutil.copyfileobj(f, output, 1024 * 1024)
            else:
                raise ValueError("请提供上游 0.1.16 原始交接 ZIP 或其中的原始 mrpack。实际 SHA-256 为 " + h)
    require(hashfile(client) == CLIENT_SHA, "内层客户端校验失败")
    with ZipFile(client) as z:
        raw = z.read("overrides/" + JAR)
    require(digest(raw) == JAR_SHA, "上游主 JAR 校验失败")
    return client, raw


def download(relative):
    url = "https://repo.maven.apache.org/maven2/" + relative
    print("下载并校验", Path(relative).name, flush=True)
    if os.name == "nt" and os.getenv("SystemRoot"):
        curl = Path(os.environ["SystemRoot"]) / "System32" / "curl.exe"
        if curl.is_file():
            return subprocess.check_output([
                curl, "-q", "--proto", "=https", "--fail", "--silent", "--show-error",
                "--max-time", "45", "--max-filesize", "2097152", url,
            ])
    with urllib.request.urlopen(url, timeout=45) as response:
        return response.read(2 * 1024 * 1024)


def classpath(folder, wd):
    result = []
    for relative, expected in DEPENDENCIES.items():
        name = Path(relative).name
        if folder:
            src = folder / name
            if not src.is_file():
                src = folder / relative
            data = src.read_bytes()
        else:
            data = download(relative)
        require(digest(data) == expected, "依赖校验失败 " + name)
        path = wd / name
        path.write_bytes(data)
        result.append(str(path))
    return os.pathsep.join(result)


def model_reader(folder):
    """从同一份解码逻辑生成 char[] 和 byte[] 重载，让热点循环直接访问数组。"""
    source = (ROOT / "patch" / "Opt6Geometry.java").read_text(encoding="utf-8")
    methods = []
    for tag in ("MODEL HEADER", "MODEL ARRAYS"):
        start, end = "// BEGIN " + tag, "// END " + tag
        require(source.count(start) == source.count(end) == 1, "解码器模板不完整")
        body = source.split(start, 1)[1].split(end, 1)[0]
        require("char[]" in body, "解码器输入类型不符")
        body = body.replace("char[]", "byte[]").replace("new char[", "new byte[")
        body = body.replace("char c;", "byte c;")
        body = body.replace("new CharArrayReader(skeleton)",
                            "new InputStreamReader(new ByteArrayInputStream(skeleton),StandardCharsets.US_ASCII)")
        body = body.replace("new String(source,first,p-first)",
                            "new String(source,first,p-first,StandardCharsets.US_ASCII)")
        methods.append(body.rstrip())
    require(source.rstrip().endswith("}"), "解码器模板尾部不符")
    path = folder / "Opt6Geometry.java"
    path.write_text(source.rstrip()[:-1] + "\n".join(methods) + "\n}\n", encoding="utf-8")
    return path


def compile_patch(args, wd, client, raw):
    def tool(name):
        if args.jdk:
            path = args.jdk.resolve() / "bin" / (name + (".exe" if os.name == "nt" else ""))
        else:
            path = shutil.which(name)
        require(path and Path(path).is_file(), "找不到 " + name + "，请用 --jdk 指定 JDK 21 根目录")
        return str(path)

    javac, java = tool("javac"), tool("java")
    cp = classpath(args.libraries, wd)
    build = wd / "build"
    build.mkdir()
    shapes = build / "Opt5Shapes.java"
    api = build / "VertexConsumer.java"
    api.write_text(API, encoding="utf-8")
    print("核对网格并生成筛选条件", flush=True)
    generate(client, shapes)
    original = wd / "original.jar"
    original.write_bytes(raw)
    scripts = [ROOT / "patch" / (name + ".java")
               for name in ("Opt5Bake", "Opt5Hook", "Opt5Plan", "Opt6Display", "Opt7Effects", "Opt9Animation", "Opt11Spin", "Opt13Mesh", "Weave")]
    scripts.append(model_reader(build))
    classes = build / "classes"
    subprocess.run([javac, "-proc:none", "-encoding", "UTF-8", "-source", "21", "-target", "21",
                    "-cp", cp, "-d", classes, *scripts, shapes, build / "Opt6Files.java", api,
                    *effect_types(build)], cwd=wd, check=True)
    # Read the original mod strictly as data. It is not on the Java classpath.
    subprocess.run([java, "-Xmx192m", "-Xverify:all", "-cp", str(classes) + os.pathsep + cp,
                    "Weave", original], cwd=wd, check=True)
    return make_jar(raw, build / "overlay")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="上游原始交接 ZIP 或内层 mrpack")
    parser.add_argument("--jdk", type=Path, default=os.getenv("JAVA_HOME"), help="JDK 21 根目录")
    parser.add_argument("--out", type=Path, default=Path("Opt13-out"), help="输出到新目录")
    parser.add_argument("--jar-only", action="store_true", help="仅生成主 JAR")
    deps = parser.add_mutually_exclusive_group(required=True)
    deps.add_argument("--fetch-deps", action="store_true", help="下载并校验 5 项依赖")
    deps.add_argument("--libraries", type=Path, help="本地依赖目录，支持 Maven 布局或平铺")
    args = parser.parse_args()
    dest = args.out.absolute()
    require(not dest.exists() and not dest.is_symlink(), "输出目录已存在，请用 --out 指定新目录")
    with tempfile.TemporaryDirectory(prefix="opt13-") as temp:
        wd = Path(temp).resolve()
        client, raw = prepare(args.source, wd)
        jar = compile_patch(args, wd, client, raw)
        dest.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(dir=dest.parent, prefix=".opt13-") as stage:
            folder = Path(stage) / "result"
            (folder / "mods").mkdir(parents=True)
            (folder / JAR).write_bytes(jar)
            require((folder / JAR).read_bytes() == jar, "主 JAR 回读失败")
            if not args.jar_only:
                print("打包并检查 1,827 条文件记录", flush=True)
                make_pack(client, folder / TARGET, jar)
            require(not dest.exists() and not dest.is_symlink(), "输出目录已存在")
            folder.rename(dest)
    print("输出目录", dest)
    print("主 JAR SHA-256", digest(jar))
    if not args.jar_only:
        print("客户端 SHA-256", hashfile(dest / TARGET))


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, BadZipFile, subprocess.CalledProcessError) as error:
        sys.exit(f"构建未完成。{error}")

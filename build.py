"""Build a local Opt4 update from an untouched 0.1.15 Full ZIP."""

import argparse
import hashlib
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import urllib.request
from zipfile import BadZipFile, ZIP_DEFLATED, ZipFile, ZipInfo

from compile_api import signatures

ROOT = Path(__file__).resolve().parent
FULL_SHA256 = "0de40a9a078a7cfcb1c3e7a40f29a949718b50ecafd23628ac4a8c2caceebbe1"
MAIN_SHA256 = "2f28f3be15a8993ad7f1f9369bbeb44234508748189e913a075cdbb3014721c1"
MAIN = "mods/Apex-Legends-Arsenal-0.1.15+mc1.21.1-neoforge.jar"
DISPLAY = "tacz/htl_arms/assets/htl_arms/display/guns/"
GUNS = ("car", "flatline", "nemesis", "r99", "volt")
ZIP_DATE = (2026, 12, 27, 0, 0, 0)
ASM_VERSION = "9.9"
ASM_SHA256 = {
    "asm": "03d99a74ad1ee5c71334ef67437f4ef4fe3488caa7c96d8645abc73c8e2017d4",
    "asm-tree": "42178f3775c9c63f9e5e1446747d29b4eca4d91bd6e75e5c43cfa372a47d38c6",
    "asm-analysis": "6a15d28e8bd29ba4fd5bca4baf9b50e8fba2d7b51fbf78cfa0c875a7214c678b",
}
PREFIX = "com/htl/taczaddon/"
CHANGED = {PREFIX + path + ".class" for path in (
    "client/ArsenalType", "lib/client/ArsenalLightPatch", "lib/client/HotbarTextures",
    "lib/client/GunFx", "mixin/BedrockGunModelMixin", "mixin/HtlMixinPlugin",
    "skin/client/ClientSkins",
)}
ADDED = {PREFIX + "lib/client/IndexedMesh" + suffix + ".class"
         for suffix in ("", "$Plan", "$Ticket", "$Cache")}


def check(condition, message):
    if not condition:
        raise ValueError(message)


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def fetch_dependency(url):
    # Use the Windows certificate store when the system curl is available.
    if os.name == "nt" and os.getenv("SystemRoot"):
        curl = Path(os.environ["SystemRoot"]) / "System32" / "curl.exe"
        if curl.is_file():
            return subprocess.check_output([
                curl, "-q", "--proto", "=https", "--fail", "--silent", "--show-error",
                "--max-time", "45", "--max-filesize", "2097152", url,
            ])
    with urllib.request.urlopen(url, timeout=45) as response:
        return response.read(2 * 1024 * 1024)


def inputs(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
        check(digest.hexdigest() == FULL_SHA256,
              f"输入包不匹配。需要上游 0.1.15 Full.zip，实际 SHA-256 为 {digest.hexdigest()}")
        stream.seek(0)
        with ZipFile(stream) as src:
            original = src.read(MAIN)
            check(sha256(original) == MAIN_SHA256, "主 JAR 版本不匹配")
            configs = {}
            for gun in GUNS:
                name = DISPLAY + gun + "_display.json"
                raw = src.read(name)
                obj = json.loads(raw)
                check(raw.startswith(b"{") and "model_type" not in obj, f"显示结构不匹配 {name}")
                configs[name] = b'{"model_type":"mesh",' + raw[1:]
                check(json.loads(configs[name]) == dict(obj, model_type="mesh"), name)
    return original, configs


def dependencies(folder, tmp):
    result = []
    for artifact, expected in ASM_SHA256.items():
        filename = f"{artifact}-{ASM_VERSION}.jar"
        relative = f"org/ow2/asm/{artifact}/{ASM_VERSION}/{filename}"
        if folder:
            source = folder / filename
            if not source.is_file():
                source = folder / relative
            data = source.read_bytes()
        else:
            url = f"https://repo.maven.apache.org/maven2/{relative}"
            print("获取构建依赖", filename, flush=True)
            data = fetch_dependency(url)
        check(sha256(data) == expected, f"ASM 文件校验失败 {filename}")
        target = tmp / filename
        target.write_bytes(data)
        result.append(str(target))
    return os.pathsep.join(result)


def compiler_tools(home):
    if home:
        exe = ".exe" if os.name == "nt" else ""
        javac = home / "bin" / ("javac" + exe)
        java = home / "bin" / ("java" + exe)
        check(javac.is_file() and java.is_file(), "请将 --jdk 指向 JDK 根目录，目录下应有 bin/javac 及 bin/java")
    else:
        javac, java = shutil.which("javac"), shutil.which("java")
        check(javac and java, "找不到 javac 或 java，请使用 --jdk 指定 JDK 21")
    return str(javac), str(java)


def transform(tmp, original, cp, home):
    javac, java = compiler_tools(home)
    flags = [javac, "-proc:none", "-encoding", "UTF-8", "-source", "21", "-target", "21"]
    stub_dir = tmp / "api"
    out = tmp / "work/classes"
    incoming = tmp / "original.jar"
    incoming.write_bytes(original)
    api = signatures(tmp / "signatures")
    subprocess.run([*flags, "-cp", cp, "-d", stub_dir, *api], cwd=tmp, check=True)
    patches = sorted((ROOT / "patch").glob("*.java"))
    subprocess.run([*flags, "-cp", str(stub_dir) + os.pathsep + cp, "-d", out, *patches],
                   cwd=tmp, check=True)
    # The input mod is a ZIP data source. It is never on the Java classpath.
    subprocess.run([java, "-Xverify:all", "-cp", str(out) + os.pathsep + cp, "Build", incoming],
                   cwd=tmp, check=True)
    changed = tmp / "work/changed"
    files = {p.relative_to(changed).as_posix(): p.read_bytes() for p in changed.rglob("*.class")}
    check(set(files) == CHANGED | ADDED, "输出类清单不匹配")
    check(all(b[:8] == bytes.fromhex("cafebabe00000041") for b in files.values()),
          "补丁包含非 Java 21 字节码")
    return files


def make_jar(original, files):
    buffer = io.BytesIO()
    with ZipFile(io.BytesIO(original)) as src, ZipFile(buffer, "w") as dst:
        names = src.namelist()
        check(len(names) == len(set(names)) == 331, "原始 JAR 条目不匹配")
        check(not any(n.upper().endswith((".SF", ".RSA", ".DSA", ".EC")) for n in names),
              "当前补丁不处理签名 JAR")
        for info in src.infolist():
            data = files[info.filename] if info.filename in CHANGED else src.read(info)
            dst.writestr(info, data)
        for name in sorted(ADDED):
            dst.writestr(ZipInfo(name, ZIP_DATE), files[name], compress_type=ZIP_DEFLATED)
    result = buffer.getvalue()
    with ZipFile(io.BytesIO(original)) as src, ZipFile(io.BytesIO(result)) as rebuilt:
        check(rebuilt.namelist() == names + sorted(ADDED), "构建后条目清单不匹配")
        diff = {name for name in names if rebuilt.read(name) != src.read(name)}
        check(diff == CHANGED, "修改了预期以外的原包条目")
        check(all(rebuilt.read(name) == data for name, data in files.items()), "JAR 回读失败")
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("full", type=Path, help="上游原版 Full.zip")
    parser.add_argument("--jdk", type=Path, default=os.environ.get("JAVA_HOME"), help="JDK 21 根目录")
    parser.add_argument("--out", type=Path, default=Path("Apex-Legends-Arsenal-0.1.15-Opt4-Update.zip"),
                        help="新建的增量包路径")
    deps = parser.add_mutually_exclusive_group(required=True)
    deps.add_argument("--fetch-asm", action="store_true", help="从 Maven Central 下载并校验 ASM 9.9")
    deps.add_argument("--asm-dir", type=Path, help="已有的 ASM JAR 所在目录或 Maven 本地仓库根目录")
    args = parser.parse_args()
    check(not args.out.exists(), "输出文件已存在。请使用 --out 选择另一个路径。")
    print("核对上游完整包", flush=True)
    original, payloads = inputs(args.full)
    with tempfile.TemporaryDirectory(prefix="opt4-") as td:
        tmp = Path(td)
        cp = dependencies(args.asm_dir, tmp)
        home = args.jdk.resolve() if args.jdk else None
        files = transform(tmp, original, cp, home)
        payloads[MAIN] = make_jar(original, files)
    buf = io.BytesIO()
    with ZipFile(buf, "w") as out:
        for name, data in payloads.items():
            out.writestr(ZipInfo(name, ZIP_DATE), data, compress_type=ZIP_DEFLATED)
    with ZipFile(io.BytesIO(buf.getvalue())) as out:
        check(set(out.namelist()) == set(payloads) and len(out.namelist()) == 6, "更新包清单错误")
        check(all(out.read(name) == data for name, data in payloads.items()), "更新包回读失败")
    args.out.parent.mkdir(parents=True, exist_ok=True)
    with args.out.open("xb") as f:
        f.write(buf.getvalue())
    print(f"已生成 {args.out.resolve()}")
    print("主 JAR SHA-256", sha256(payloads[MAIN]))
    print("增量包 SHA-256", sha256(buf.getvalue()))


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, BadZipFile, KeyError, subprocess.CalledProcessError) as err:
        sys.exit(f"构建未完成。{err}")

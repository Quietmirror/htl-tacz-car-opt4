# Apex Legends Arsenal · Opt4 性能补丁

适用于 **Minecraft Java 1.21.1、NeoForge 21.1.268、Apex Legends Arsenal 0.1.15** 的非官方客户端补丁。

本仓库只提供补丁源码、构建脚本和说明。请从 [ht1580 的原版发布页](https://github.com/ht1580/htl-tacz-car/releases/tag/v0.1.15-arsenal-neo121-full) 自行下载完整包，在本地生成增量 ZIP。仓库不含模组 JAR、枪包、模型、贴图、动画或音频。

## 快速构建

1. [下载补丁源码 ZIP](https://github.com/Quietmirror/htl-tacz-car-opt4/archive/refs/heads/main.zip) 并解压，进入有 `build.py` 的目录。
2. 把上游发布页的 `Apex-Legends-Arsenal-0.1.15-NeoForge-1.21.1-Full.zip` 放在该目录。保留下载时的原始 ZIP，不要解压重打包。GitHub 自动生成的 `Source code` 不能用作输入。
3. 安装 Python 3.10 或更高版本和 **JDK 21**。确保 `JAVA_HOME` 指向 JDK 21，或让 `java` 和 `javac` 都能从 PATH 找到。
4. 在该目录打开 PowerShell，运行下面的命令。

```powershell
py -3 -B .\build.py ".\Apex-Legends-Arsenal-0.1.15-NeoForge-1.21.1-Full.zip" --fetch-asm
```

若系统里有多个 Java 版本，可以在命令末尾添加 `--jdk "实际的 JDK 21 根目录"`。指定的目录下应有 `bin/java` 和 `bin/javac`。其他平台可用 `python3 -B ./build.py` 和对应的文件路径运行同一脚本。

成功后，当前目录会生成 **`Apex-Legends-Arsenal-0.1.15-Opt4-Update.zip`**。脚本不会改写原包、安装游戏或自动覆盖已有输出。需要再次构建时，可添加 `--out ".\Opt4-new.zip"` 指定新文件名。

### 离线构建

`--fetch-asm` 从 Maven Central 获取 3 个构建用的 ASM 9.9 依赖，并逐个校验 SHA-256。选择离线构建时，将下面的文件放入 `asm` 子目录。

- `asm-9.9.jar`
- `asm-tree-9.9.jar`
- `asm-analysis-9.9.jar`

```powershell
py -3 -B .\build.py ".\Apex-Legends-Arsenal-0.1.15-NeoForge-1.21.1-Full.zip" --asm-dir ".\asm"
```

`--asm-dir` 也接受含 `org/ow2/asm/` 的 Maven 本地仓库根目录。使用此参数时脚本不联网。无需将这些依赖装入游戏。

## 安装和回退

1. 按原版说明装好匹配版本的客户端并退出游戏。找到该实例的根目录，里面应能看到 `mods/` 和 `tacz/`。
2. 把下面的主 JAR 和 5 份显示配置备份到实例目录外。请勿把新旧两份主 JAR 同时放在 `mods/`。
3. 解压本地生成的增量 ZIP，将其中的 `mods/` 和 `tacz/` 合并到实例根目录，替换对应文件，保留其他依赖。请勿把 ZIP 本身放入 `mods/`。
4. 如需回退，退出游戏并恢复备份的文件。

| 增量包位置 | 内容 |
| --- | --- |
| `mods/` | `Apex-Legends-Arsenal-0.1.15+mc1.21.1-neoforge.jar` |
| `tacz/htl_arms/assets/htl_arms/display/guns/` | `car_display.json`、`flatline_display.json`、`nemesis_display.json`、`r99_display.json`、`volt_display.json` |

五份原版显示配置只增加顶层字段 `"model_type":"mesh"`。**已有自定义配置时，建议只替换主 JAR**，自行核对是否需要这个字段。已经使用 Opt2 或 Opt3 且保留对应配置的玩家也只需替换主 JAR。

## 优化范围

- 对完全相同的枪模基础顶点数据进行共享，保留各自的姿态、变形结果和渲染缓冲。
- 为符合条件的第一人称静态网格建立索引，复用位置和法线变换，保持顶点提交顺序与每个面角的 UV。
- 减少快捷栏贴图预载时的同步等待，合并部分 HUD 绘制，减少近墙补光、特效和皮肤处理中的重复计算。
- 保留原模组 ID、资源路径和射击逻辑。无需更换随原版提供的 Mesh Loader。

遇到兼容问题时，可在启动器的 **JVM 参数** 中逐项试用下列开关。移除参数并重启即可恢复默认行为。

| JVM 参数 | 效果 |
| --- | --- |
| `-Dhtltacz.uniqueMeshes=true` | 关闭基础顶点数组共享 |
| `-Dhtltacz.stockMesh=true` | 同时关闭顶点共享和网格索引，恢复原版网格处理路径 |
| `-Dhtltacz.syncPreload=true` | 恢复原版预载贴图查询方式 |
| `-Dhtltacz.preloadPbr=true` | 恢复预载阶段的 PBR 贴图查询 |

## 构建校验

`build.py` 先校验输入 ZIP 和主 JAR，再调用 `patch/Build.java` 对指定类应用补丁。`compile_api.py` 只提供编译所需的最小接口声明，生成的占位类不会打入成品。构建后脚本检查主 JAR 内修改的 7 个类、新增的 4 个类及其余 324 个未变化的条目，并回读增量包中的 6 个文件。

| 文件 | SHA-256 |
| --- | --- |
| 上游原版 Full.zip | `0de40a9a078a7cfcb1c3e7a40f29a949718b50ecafd23628ac4a8c2caceebbe1` |
| Opt4 主 JAR 参考值 | `5cb6e6d361bf224534490d59ce8da2c3eed85101393fdfd1049285d1539c7897` |

参考构建环境为 Windows、Python 3.14.6 和 Microsoft OpenJDK 21.0.3。不同编译器或压缩库可能改变输出文件的字节布局。输入包校验失败时，请重新核对上游版本和下载文件。

已完成本地构建及文件一致性验证。尚未完成完整 NeoForge 客户端启动、光影兼容性和实际帧率测试。原模组及其资源的署名和许可请参阅上游发布包。

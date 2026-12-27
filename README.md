# Apex Legends Arsenal · Opt8 性能补丁

**Minecraft Java 1.21.1 · NeoForge 21.1.268 · Arsenal 0.1.16 · Java 21**

本仓库当前只维护 Opt8。补丁针对 [ht1580 的 0.1.16 交接测试版](https://github.com/ht1580/htl-tacz-car/releases/tag/v0.1.16-arsenal-neo121-full)，可在本地生成能直接导入的 `.mrpack` 和单独替换用的主 JAR。

[下载 Opt8 补丁源码](https://github.com/Quietmirror/htl-tacz-car-opt4/archive/refs/heads/main.zip) · [下载上游交接 ZIP](https://github.com/ht1580/htl-tacz-car/releases/download/v0.1.16-arsenal-neo121-full/Apex-Legends-Arsenal-0.1.16-Opt4-Handoff.zip)

> 上游输入文件的名称带有 `Opt4`，生成的客户端为 `Opt8`。仓库只提供补丁源码和构建说明。模组 JAR、模型、贴图、音频和完整客户端均需从上游包在本地取得。

## 生成安装包

1. 安装 **Python 3.11 或更高版本**及 **JDK 21**，将 `JAVA_HOME` 指向 JDK 根目录，或确保 `java` 和 `javac` 均为 21。
2. 解压补丁源码，在含有 `build.py` 的文件夹里打开 PowerShell。把上游交接 ZIP 放到这个目录，保留原始压缩文件。
3. 运行下列命令。脚本从 Maven Central 下载 5 个编译依赖并核对 SHA-256。

```powershell
py -3 -B -X utf8 .\build.py ".\Apex-Legends-Arsenal-0.1.16-Opt4-Handoff.zip" --fetch-deps
```

已有交接包内的 `client/Arsenal-0.1.16-Opt4-Client.mrpack` 时，也可以直接把这个文件的路径作为第一个参数。上游仓库自动生成的 `Source code` 压缩包不含所需客户端。

| 默认输出 | 使用方式 |
| --- | --- |
| `Opt8-out/Arsenal-0.1.16-Opt8-Client.mrpack` | 用支持 mrpack 的启动器导入，建议新建独立实例 |
| `Opt8-out/mods/Apex-Legends-Arsenal-0.1.16+mc1.21.1-neoforge.jar` | 已安装匹配的 0.1.16 交接客户端、Opt5、Opt6 或 Opt7 时，退出游戏并备份原文件，再替换同名主 JAR |

两种方式任选一种。不要把 `.mrpack` 或交接 ZIP 放进 `mods`。不要同时安装两份主 JAR，也不要混用其他版本的枪包。游戏本体、Java、NeoForge 和启动器需要自行准备。脚本不会修改现有游戏目录或启动客户端。

### 只构建主 JAR

```powershell
py -3 -B -X utf8 .\build.py ".\Arsenal-0.1.16-Opt4-Client.mrpack" --fetch-deps --jar-only --out ".\Opt8-jar"
```

若有多个 Java 版本，可追加 `--jdk "实际的 JDK 21 根目录"`。输出目录必须是新目录，重复构建时用 `--out` 换一个路径。在提供 `python3` 的系统上可以使用 `python3 -B -X utf8 ./build.py` 及相应路径。

### 完全离线构建

将下列文件平铺在 `deps` 子目录，或指定包含 `org/ow2/asm/` 和 `com/google/code/gson/` 的本地 Maven 仓库根目录。

- `asm-9.9.jar`、`asm-tree-9.9.jar`、`asm-analysis-9.9.jar`、`asm-commons-9.9.jar`
- `gson-2.10.1.jar`

```powershell
py -3 -B -X utf8 .\build.py ".\Apex-Legends-Arsenal-0.1.16-Opt4-Handoff.zip" --libraries ".\deps" --out ".\Opt8-offline"
```

`--libraries` 与 `--fetch-deps` 二选一。使用本地目录时脚本不联网。5 项依赖只供构建使用。

## 优化内容

- Opt8 对原包已知枪模使用单字节输入缓冲，减少模型解析时的临时分配。遇到中文等非 ASCII 字符、内容不符或额外数据时，会把已读内容连同剩余输入完整交还 Gson。原始文件和数值精度保持不变。
- 第一人称加色特效中使用 Minecraft 的整顶点提交接口，将位置、颜色、UV、光照和法线一起交给原版 `BufferBuilder`。对符合三角形展开顺序的顶点复用覆盖率颜色计算，逐组检查顺序。自定义接收器、子类、第三人称、导管和非加色分支保留原调用。
- 对原始枪模的索引、坐标、法线和 UV 进行专门解析，减少重复整数和数字字符串分配。只在命名空间、资源路径、长度与完整 SHA-256 都匹配时使用。自定义模型和其他枪包沿用原有 Gson 解析。
- 在同一次第一人称持枪绘制中，复用特效挂点对同一物品显示信息的查询结果。核对物品、枪械、皮肤和进阶数据，在退出绘制或重载时清空。第三人称及未知物品类型保持原逻辑。
- 复用已验证的浮点转换方法读取特效网格，保留原始透明度、动画和图层顺序。
- 对符合条件的静态枪模减少中间数组和重复法线计算。动态羽翼、异常数据及未识别的布局保留原有处理。
- 逐项核对烘焙后的顶点数据，复用完全相同的只读数组。姿态、动态变形和渲染缓冲独立。
- 修正加载器保留调试行号时部分网格优化未生效的问题，保留对实际指令布局的校验。
- 对能够精确表示的索引使用紧凑存储，沿用 8 MiB 索引预算。保留 8 把枪、76 件皮肤、动画、音效和射击逻辑。

## 构建校验和回退

脚本检查原包、主 JAR 和编译依赖的摘要，生成筛选条件和两种数组读取方法，编译补丁，然后回读成品。请通过 `build.py` 构建，直接运行 `javac` 会缺少生成的源文件。完整构建核对 1,827 条文件记录。除主 JAR 外，1,809 份枪包文件和另外 10 个依赖 JAR 的内容保持原样。

| 文件 | SHA-256 |
| --- | --- |
| 上游交接 ZIP | `4e72a550e3971c26756578583d02e181d336363dc40780da1856c53248afebd1` |
| 上游客户端 mrpack | `d0681964e5d826b3c150887dfe4e76ab29bf3bb8b41659f90ea01aec33ebdb23` |
| Opt8 主 JAR 参考值 | `911e2f97f116bffaaad85ec554e3be6822f813e0fd2927629a64630773eaa0d8` |
| Opt8 客户端 mrpack 参考值 | `48032362b19521908dc5bde5eb6b17f99a601ee2072d00bb430683fb6e7827c9` |

参考输出使用 Windows、Python 3.14.6 和 Microsoft OpenJDK 21.0.3 构建。不同编译器和压缩库可能导致输出摘要不同。遇到输入校验错误时，请重新核对下载版本和文件完整性。

| 实例 JVM 参数 | 用途 |
| --- | --- |
| `-Dhtltacz.disableOpt8=true` | 关闭紧凑模型读取，恢复 Opt7 路径 |
| `-Dhtltacz.wideModelText=true` | 单独使用宽字符模型缓冲 |
| `-Dhtltacz.disableOpt7=true` | 同时关闭 Opt7 与 Opt8，恢复 Opt6 路径 |
| `-Dhtltacz.directFxVertices=true` | 单独恢复原始特效顶点提交方式 |
| `-Dhtltacz.disableOpt6=true` | 停用从 Opt6 到 Opt8 的改动，恢复 Opt5 路径 |
| `-Dhtltacz.stockModelJson=true` | 只恢复原版枪模 JSON 解析 |
| `-Dhtltacz.directFxDisplay=true` | 每个特效挂点均重新查询物品显示 |
| `-Dhtltacz.stockFxNumbers=true` | 只恢复原版特效数字读取 |
| `-Dhtltacz.disableOpt5=true` | 恢复上游交接客户端的处理路径 |
| `-Dhtltacz.uniqueBakes=true` | 只禁用新增的静态烘焙数组共享 |
| `-Dhtltacz.wideIndices=true` | 只恢复宽索引 |

修改参数后请重启客户端。要完全回退，退出游戏并恢复备份的原始主 JAR，或切回原实例。

## 验证范围

- 在 Microsoft OpenJDK 21.0.3 和 Temurin 21.0.12.1 上分别完成构建结果回读、Mixin 转换、模型解析和 CPU 顶点对照。43 个模型的完整 JSON 树、4,062,426 个小数的文本以及 float 和 double 结果与原始读取路径一致。另测了 Unicode、分段读取、截断和自定义模型的回退。
- 对同一批 43 个模型，每个模型交替测 6 对 Opt7 与 Opt8，按模型取中位数后求和。解析与网格构造的累计线程分配从约 736.9 MiB 降到 658.1 MiB，减少 10.69%。两套 Java 的这部分耗时分别减少 3.50% 和 5.50%。这些数据仅覆盖模型读取与构造，不能据此推算整包启动时间、峰值内存或游戏帧率。
- 已在隔离的 1.21.1 单机实例中通过 NeoForge 21.1.268 启动、进入世界并检查 8 把枪的第一人称显示。游戏内重载后再次注册 76 件皮肤，加载 8 个基础枪模。光影、联机和逐件皮肤效果尚未全面验证。

非官方本地改版。原模组和各组件的署名及许可见上游发布包。

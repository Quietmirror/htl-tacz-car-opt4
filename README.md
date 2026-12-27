# Apex Legends Arsenal · Opt10 性能补丁

**Minecraft Java 1.21.1 · NeoForge 21.1.268 · Arsenal 0.1.16 · Java 21**

本仓库当前只维护 Opt10。补丁针对 [ht1580 的 0.1.16 交接测试版](https://github.com/ht1580/htl-tacz-car/releases/tag/v0.1.16-arsenal-neo121-full)，可在本地生成能直接导入的 `.mrpack` 和单独替换用的主 JAR。

[下载 Opt10 补丁源码](https://github.com/Quietmirror/htl-tacz-car-opt4/archive/refs/heads/main.zip) · [下载上游交接 ZIP](https://github.com/ht1580/htl-tacz-car/releases/download/v0.1.16-arsenal-neo121-full/Apex-Legends-Arsenal-0.1.16-Opt4-Handoff.zip)

> 上游输入文件的名称带有 `Opt4`，生成的客户端为 `Opt10`。仓库只提供补丁源码和构建说明。模组 JAR、模型、贴图、音频和完整客户端均需从上游包在本地取得。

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
| `Opt10-out/Arsenal-0.1.16-Opt10-Client.mrpack` | 用支持 mrpack 的启动器导入，建议新建独立实例 |
| `Opt10-out/mods/Apex-Legends-Arsenal-0.1.16+mc1.21.1-neoforge.jar` | 已安装匹配的 0.1.16 交接客户端、Opt5、Opt6、Opt7、Opt8 或 Opt9 时，退出游戏并备份原文件，再替换同名主 JAR |

两种方式任选一种。不要把 `.mrpack` 或交接 ZIP 放进 `mods`。不要同时安装两份主 JAR，也不要混用其他版本的枪包。游戏本体、Java、NeoForge 和启动器需要自行准备。脚本不会修改现有游戏目录或启动客户端。

### 只构建主 JAR

```powershell
py -3 -B -X utf8 .\build.py ".\Arsenal-0.1.16-Opt4-Client.mrpack" --fetch-deps --jar-only --out ".\Opt10-jar"
```

若有多个 Java 版本，可追加 `--jdk "实际的 JDK 21 根目录"`。输出目录必须是新目录，重复构建时用 `--out` 换一个路径。在提供 `python3` 的系统上可以使用 `python3 -B -X utf8 ./build.py` 及相应路径。

### 完全离线构建

将下列文件平铺在 `deps` 子目录，或指定包含 `org/ow2/asm/` 和 `com/google/code/gson/` 的本地 Maven 仓库根目录。

- `asm-9.9.jar`、`asm-tree-9.9.jar`、`asm-analysis-9.9.jar`、`asm-commons-9.9.jar`
- `gson-2.10.1.jar`

```powershell
py -3 -B -X utf8 .\build.py ".\Apex-Legends-Arsenal-0.1.16-Opt4-Handoff.zip" --libraries ".\deps" --out ".\Opt10-offline"
```

`--libraries` 与 `--fetch-deps` 二选一。使用本地目录时脚本不联网。5 项依赖只供构建使用。

## 优化内容

- Opt10 在 TaCZ 资源预加载线程首次解析并校验原包枪模后，尝试提前加载 23 个首发时用到的类，覆盖枪口、粒子、弹壳和后坐力。仅尝试一次，使用 `Class.forName(..., false, loader)`，不要求执行目标类的静态初始化。没有新增线程。非目标线程、没有匹配的枪模或关闭优化时维持原路径。
- Opt9 将紧凑读取扩展到 TaCZ 的延迟资源管理器。只为完整校验通过的 43 个枪模和 43 个动画文件启用，校验不符的内容交回原来的 GsonHelper 解析。读取器不改动 TaCZ 的依赖文件。
- 读取动画时按三维向量的长度预留数组空间，在当前文件内复用相同的时间标记和名称。解码小数时保留负零、有效位数和原始文本，无法精确处理的值交给 Gson。每个文件都使用独立缓冲，不共享可变的骨骼或关键帧。
- Opt8 对原包已知枪模使用单字节输入缓冲，减少模型解析时的临时分配。遇到中文等非 ASCII 字符、内容不符或额外数据时，会把已读内容连同剩余输入完整交还 Gson。原始文件和数值精度保持不变。
- 第一人称加色特效中使用 Minecraft 的整顶点提交接口，将位置、颜色、UV、光照和法线一起交给原版 `BufferBuilder`。对符合三角形展开顺序的顶点复用覆盖率颜色计算，逐组检查顺序。自定义接收器、子类、第三人称、导管和非加色分支保留原调用。
- 对原始枪模的索引、坐标、法线和 UV 进行专门解析，减少重复整数和数字字符串分配。只在命名空间、资源路径、长度与完整 SHA-256 都匹配时使用。自定义模型和其他枪包沿用原有 JSON 解析。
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
| Opt10 主 JAR 参考值 | `79d089d9883d71a926b6ef1140fd6407d20585cd081637bc6245702b2c7be0a1` |
| Opt10 客户端 mrpack 参考值 | `d46d5235627e1b4a0fff5f45cd2359cccf4f90430d862f63ce92a9e968e2e5d2` |

参考输出使用 Windows、Python 3.14.6 和 Microsoft OpenJDK 21.0.3 构建。不同编译器和压缩库可能导致输出摘要不同。遇到输入校验错误时，请重新核对下载版本和文件完整性。

| 实例 JVM 参数 | 用途 |
| --- | --- |
| `-Dhtltacz.disableOpt10=true` | 关闭首发相关类的提前加载，恢复 Opt9 路径 |
| `-Dhtltacz.disableOpt9=true` | 关闭 Opt9、Opt10 的改动，恢复 Opt8 路径 |
| `-Dhtltacz.stockLazyJson=true` | 恢复 TaCZ 延迟资源管理器的原始读取 |
| `-Dhtltacz.stockAnimationJson=true` | 只恢复原始动画读取 |
| `-Dhtltacz.disableOpt8=true` | 停用 Opt8 至 Opt10 的改动，恢复 Opt7 路径 |
| `-Dhtltacz.wideModelText=true` | 改用宽字符模型缓冲，同时关闭 Opt9 和 Opt10 的改动 |
| `-Dhtltacz.disableOpt7=true` | 关闭 Opt7 至 Opt10 的改动，恢复 Opt6 路径 |
| `-Dhtltacz.directFxVertices=true` | 单独恢复原始特效顶点提交方式 |
| `-Dhtltacz.disableOpt6=true` | 停用从 Opt6 到 Opt10 的改动，恢复 Opt5 路径 |
| `-Dhtltacz.stockModelJson=true` | 使用原版枪模与动画 JSON 解析，同时关闭首发提前加载 |
| `-Dhtltacz.directFxDisplay=true` | 每个特效挂点均重新查询物品显示 |
| `-Dhtltacz.stockFxNumbers=true` | 只恢复原版特效数字读取 |
| `-Dhtltacz.disableOpt5=true` | 恢复上游交接客户端的处理路径 |
| `-Dhtltacz.uniqueBakes=true` | 只禁用新增的静态烘焙数组共享 |
| `-Dhtltacz.wideIndices=true` | 只恢复宽索引 |

修改参数后请重启客户端。要完全回退，退出游戏并恢复备份的原始主 JAR，或切回原实例。

## 验证范围

在两个隔离的单机实例里，用同一份 Opt10 主 JAR 分别开启和关闭预加载，各启动 3 次，每次先轮换 3 把带皮肤武器，再依次开火和换弹。开启时 3 次都在 TaCZ 预加载线程中观察到全部 23 个目标类的加载，事件耗时之和分别为 31.83、13.58 和 23.71 毫秒。这些工作移到资源加载阶段，可能增加该阶段的耗时。

接着用 Java Flight Recorder 跟踪渲染线程。后两组记录所有类加载事件，关闭时每次都在开火期间观察到 23 个目标类的加载，耗时合计分别为 6.07 和 9.61 毫秒。开启时两次均为 0 个。第一组只记录耗时至少 0.25 毫秒的事件，关闭时观察到 13 个，开启时为 0 个。事件耗时的总和不能直接视为某一帧的耗时变化。首轮射击仍可能遇到长帧。小帮手首次射击所在的 10 秒内，三组最长帧依次从 21.61、47.03、48.63 毫秒变为 17.40、41.69、49.33 毫秒，未观察到一致的下降。

使用 Microsoft OpenJDK 21.0.3 和 Temurin 21.0.12.1 检查完整 JSON、数值、Mixin、网格与回退路径。用 TaCZ 自带的动画反序列化器对照了 43 个动画文件中的 1,514 段动画、11,039 条骨骼记录和 694,439 个关键帧。时间、插值模式和向量分量逐项一致。未将修改后的动画或模型加入补丁仓库。

下表是仍保留在本版的 Opt9 读取优化，与 Opt8 在相同入口的局部对照。每个文件交替测量新旧路径 6 对，先按文件取中位数再求和。枪模测试包含 43 个文件，游戏会按需使用其中一部分。

| 测试项 | Opt8 累计分配 | Opt9 累计分配 | 两套 Java 的耗时降幅 |
| --- | ---: | ---: | ---: |
| TaCZ 延迟加载入口的枪模 JSON 读取 | 1,331.91 MiB | 570.04 MiB | 70.06% 和 68.13% |
| 动画 JSON 读取与 TaCZ 关键帧构造 | 531.19 MiB | 314.67 MiB | 38.52% 和 40.63% |

数据针对内存中已有的输入，表示这部分操作的累计分配和耗时，不能换算成整包启动时间、内存峰值或帧率。

已在 Minecraft 1.21.1、NeoForge 21.1.268 独立单机实例中启动和进世界。实测覆盖 8 把基础枪的第一人称显示、连续切枪、小帮手、专注和和平捍卫者的开镜射击与换弹，以及资源重载。三把枪的测试皮肤在重启后仍能显示。日志显示 76 件皮肤完成注册。预热后帧率接近上限，未测得稳定的帧率提升。未逐件验证 76 件皮肤，也未测试联机、独立服务器和光影。

非官方本地改版。原模组和各组件的署名及许可见上游发布包。

# 加载期翻译层 · 单一类规则（Single Class Rule）

> Fork 专用文档，配套 `docs/UNIVERSAL-MATRIX.md`、`docs/ROADMAP-1.7-26.3.md`。2026-12-25。
> 口径：**所有版本的类名规则归成一张表，别名 → 规范名 → 当前模组加载器的名字**。

## 1. 一句话

原来的多套 per-version 类规则（notch 名、flat 名、forward 改名、相邻版本改名、层内 compat 类、shim 槽）
统一成**一条规则**：

```
(源版本 s, 类名)  ──① 别名 / 恒等──▶  规范名 canonical  ──② 宿主绑定 HostBinding──▶  模组加载器认得的名字
```

- **① 别名 → 规范名**：`SingleClassRule`。每个类只有一个身份（规范名），各版本里的写法都是它的别名；没有规则行
  的类就是恒等别名（规范名 = 原名）。
- **② 规范名 → 加载器名字**：`HostBinding`。每个模组加载器一个实现；今天有 NeoForge 1.21.1（`neoForge1211`）和
  Fabric（`fabric(Map)`，独立模组 `fabric/`，preLaunch 入口；同一份源码按宿主 Minecraft 版本出 jar：1.21.1、1.21.11）。
- **加载时机**：NeoForge 端在 `LegacyModLocator.findCandidates(...)` 开头调用 `TranslationLayer.load()`（游戏加载、
  模组发现之前）；Fabric 端在 `FabricPreLaunch.onPreLaunch()` 里调 `FabricTranslationLayer.load()`。
  两者都是一次构造、之后只读，所有翻译 pass 以后查同一个实例，不再各读各的版本表。

## 2. 为什么改掉双 hub

双 hub（Hub-1 shim + Hub-2 相邻迁移链）要维护"23 个源 adapter + 13 条相邻边 + 1 个宿主 backend"，
每加一个版本都要写/调一段代码，且相邻边要**顺次执行**。单一规则把这两件事变成数据：

| 原概念 | 现在是什么 |
|---|---|
| Hub-1 legacy API shim | `HostBinding` 的 legacy 分支：legacy 身份 → `<源版本 family 的 link 前缀>/<类在 family 版本的名字>` |
| Hub-2 相邻版本迁移链（13 条边） | 别名行：`forward/<v>/mc-classes.tsv` 每行 `(旧, 新)` 就是一条 rename，链式传递由并查集一次算完 |
| 23 个源 adapter | 别名行：`notch.txt` 的 `C` 行、`flat-names.tsv`、`class-renames.tsv` 全部归成 `rename`；无行的类 = 恒等别名 |
| 1.13.2+ 的 stand-in / `migrate` 类 | `redirect` 行：目标在 `org/kylebeep/legacyconnector/` 的行不是改名，是"宿主用这个层类顶替" |

**加一个新版本 = 加它的别名行；加一个新宿主 = 加一个 `HostBinding` 实现。** 没有逐格代码，也没有边的执行顺序。

## 3. 单一规则的数据模型

`SingleClassRule`（`loader/.../loader/rule/SingleClassRule.java`）：

- **别名**：`(version, internalName)`，如 `("1.6.4", "net/minecraft/util/Icon")`、`("1.7.10", "baj")`。
- **身份（Identity）**：并查集把 `rename` 行连起来的分量；再加一条归并——**同一时代（legacy < 1.13.2 ≤ modern）
  里规范名相同的两个分量是同一个类**（改名表跨阶段的缺口：1.5.2 的 `net/minecraft/pathfinding/Path` 与 1.12.2 的
  `net/minecraft/pathfinding/Path` 之间夹着没有表行的 `PathEntity` 阶段；1.16.5 `LanguageInfo` 与 1.20.1 `LanguageInfo`）。
  legacy 名与 modern 名即使字面相同也不合并。
- **规范名**：分量里最新版本别名的名字（同版本优先带包名的名字，不取裸 notch 名；再按字典序）。
  该别名的版本记作 `anchorVersion`；`modernEra` = 任一同名别名 ≥ 1.13.2。
- **解析**：`canonicalOf(version, name)` = 别名索引里的规范名，否则原名（恒等别名）。

`HostBinding`（`HostBinding.java`）· `neoForge1211(Redirects)` 按顺序：

1. **redirect 命中**（`byAliasKey`：按写出的 `(源版本, 名)`；`byCanonical`：已知别名按规范名）→ 层内 migrate 类；
2. 身份有 **modern-era** 别名 → 规范名本身（1.13.2+ 是 Mojang 名，NeoForge 1.21.1 直接认）；
3. 身份只有 **legacy-era** 别名 → `<源版本的 linkPrefix>` + `<类在源 family 版本的名字>`，例如
   1.6.4 `net/minecraft/util/Icon` → 规范名 `net/minecraft/util/IIcon` → `legacyconnector/v1_7_10/net/minecraft/util/IIcon`；
4. 无规则行的类（恒等别名）→ 若**源版本是 legacy** 且是 relocated root（`net/minecraft/`、`net/minecraftforge/`、
   `cpw/mods/fml/`、LWJGL 2 …，沿用 `LegacyVersion.isRelocatedRoot`）→ `<源版本 linkPrefix>` + 原名；否则原名
   （模组自己的类、库类、modern 源的类都不动）。

例子（`RuleSelfCheck` 里的用例，全部通过）：

| 源版本 | 类名 | 走哪条规则 | 输出（1.21.1 宿主） |
|---|---|---|---|
| 1.7.10 | `baj` | notch → MCP | `legacyconnector/v1_7_10/net/minecraft/client/renderer/ActiveRenderInfo` |
| 1.4.7 | `arn` | notch → flat 名 → 规范名 | `legacyconnector/v1_7_10/net/minecraft/util/ThreadDownloadResources` |
| 1.6.4 | `net/minecraft/util/Icon` | legacy forward 改名 | `legacyconnector/v1_7_10/net/minecraft/util/IIcon` |
| 1.6.4 | `net/minecraft/pathfinding/Path` | 同名跨缺口归并 | `legacyconnector/v1_7_10/net/minecraft/pathfinding/Path` |
| 1.8.9 | `net/minecraft/pathfinding/PathEntity` | legacy forward 改名（另一 family） | `legacyconnector/v1_12_2/net/minecraft/pathfinding/Path` |
| 1.12.2 | `net/minecraft/block/Block` | 恒等别名 + relocated root | `legacyconnector/v1_12_2/net/minecraft/block/Block` |
| 1.12.2 | `com/example/MyMod` | 恒等别名（非 relocated root） | `com/example/MyMod` |
| 1.15.2 | `net/minecraft/client/resources/language/Language` | modern 改名 | `net/minecraft/client/resources/language/LanguageInfo` |
| 1.20.1 | `com/mojang/blaze3d/vertex/BufferBuilder` | redirect | `org/kylebeep/legacyconnector/v1_20_1/migrate/CompatBufferBuilder` |

## 4. 所有类规则如何归一（`ClassRuleSources.loadAll()`）

| 现有表 | 行数（2026-12-25） | 归一成 |
|---|---|---|
| `legacy/<v>/notch.txt` 的 `C` 行（1.4.7 / 1.5.2 / 1.6.4 / 1.7.10 / 1.12.2） | 9,565 行 → 9,565 rename | `rename(v, notch, v, mcp)`，空格分隔 |
| `forward/1.4.7/flat-names.tsv` | 1,436 | `rename(1.4.7 → 1.5.2)` |
| `forward/<v>/class-renames.tsv`（8 张：1.4.7 / 1.5.2 / 1.6.4 / 1.8.9 / 1.9-1.10 / 1.9.4 / 1.10.2 / 1.11.2） | 603 | `rename(from → to)`；`1.9-1.10` 记作 `1.9.4 → 1.12.2` |
| `forward/<v>/mc-classes.tsv`（8 张：1.13.2 … 1.20.1） | 470 rename（含 5 条 old==new 的"名字稳定"行）+ 572 redirect | 目标在 `org/kylebeep/legacyconnector/` → redirect，否则 `rename(from → next)` |
| **合计** | **12,074 rename + 572 redirect** | → **4,883 个身份 / 20,758 个别名**（439 modern / 4,444 legacy） |

**没有归一进本层的**（成员级，不是类规则）：`McpMappings`、`SrgMojangTable`、`SrgIdentityChanges` 等 SRG↔MCP/Mojang
成员表，`notch.txt` 的 `F`/`M` 行。**构建期生成、尚未提交**的：`NeighbourMappings` 的 `neighbour.tsv`、
`BetaMappings` 的 `official-named.tsv`、`SrgJoin1132` 的输出——生成后按别名行接入即可。

## 5. 加载时序与代码落点

```
游戏启动 → FML 发现 IModFileCandidateLocator (priority 100)
        → LegacyModLocator.findCandidates(...)
             TranslationLayer.load()          ← 本层：读表、建 SingleClassRule、选 HostBinding（一次，之后只读）
             … 逐个 legacy jar 翻译（下一步才改为查这一层，见 §7）
```

新增文件（`loader/src/main/java/org/kylebeep/legacyconnector/loader/rule/`）：

| 文件 | 职责 |
|---|---|
| `RuleVersions.java` | 38 个版本的先后序（`LegacyVersion` 的 23 个 id + 源版本别名 `1.9`，共 24 个 legacy 项；14 个 modern 宿主 1.21.1 → 26.3）；`MODERN_ERA = 1.13.2` |
| `SingleClassRule.java` | **单一规则**：别名索引 + Identity（并查集 + 同时代同名归并）；`canonicalOf` / `identityOf` / `aliasAt` |
| `ClassRuleSources.java` | 读 `legacy/<v>/notch.txt`、`flat-names.tsv`、`class-renames.tsv`、`mc-classes.tsv` 归一成 `Rename` 与 `Redirect` |
| `HostBinding.java` | 第二段：规范名 → 加载器名字；`neoForge1211(Redirects)` 与 `fabric(Map)`（规范名查 jar 内宿主版的 canonical → intermediary 表；`fabric1211` 是同一实现的 1.21.1 名字）两个实现 |
| `TranslationLayer.java` | 加载期入口：`load()`（DCL，线程安全）/ `loaded()` / `translate(版本, 类名)` / `canonical(版本, 类名)`；`build(Sources, HostBinding)` 给其他宿主（Fabric）用 |
| `RuleSelfCheck.java` | 自检 main：打印身份/别名统计，跑 11 条翻译用例 + canonical 腿，失败退出码 1 |

对既有代码只动一行：`LegacyModLocator.findCandidates(...)` 开头加 `TranslationLayer.load();`。
**没有**改动 `LegacyRemapper` 等翻译 pass（Slice 2 才接）。

Fabric 模组（`fabric/src/main/java` 共享源码 + `fabric/hosts/<mc>/fabric.mod.json` 每宿主元数据 + `tools/fabric/build_fabric.py` + `smoke_server.py`；同一份源码出 1.21.1 与 1.21.11 两个 jar，`build_fabric.py --mc <mc>`）：

```
Fabric Loader → preLaunch 入口 FabricPreLaunch.onPreLaunch()
             → FabricTranslationLayer.load()
                  ClassRuleSources.loadAll() → SingleClassRule（与 NeoForge 同一份）
                  HostBinding.fabric(FabricHostNames.load())        ← jar 内 host-intermediary.tsv（构建时按宿主版生成）
             → FabricLegacyMods.serveAll(gameDir, layer)        ← 翻译管线（类名）
                  mods/ 里带 mcmod.info、无 fabric.mod.json 的 jar → 读 mcversion（源版本）
                  ClassFileRemapper：常量池类引用 / 描述符 走 layer.translate(mcversion, 类名)
                  写 .legacyconnector-fabric/remapped/<jar>-<mcversion>-remapped.jar
                  FabricLauncher.addToClassPath(jar) + Knot.addUrlFwd(url) → 挂上游戏类加载器
Fabric Loader → main 入口 FabricMod.onInitialize()               ← 打印服务结果
             → FabricForgeLifecycle.run(gameDir, served)         ← 找 @Mod 类：无参构造 → @Mod.EventHandler(preInit>init>postInit)
                                                                        （事件对象/ModMetadata：net.minecraftforge.fml.common 最小 shim）
             → probe.txt 自测
```

| 文件 | 职责 |
|---|---|
| `fabric/hosts/<mc>/fabric.mod.json` | 每宿主元数据：id `legacyconnector-fabric`，`entrypoints.preLaunch` + `main`，`minecraft ~<mc>`，`java >=21`（`1.21.1/` 与 `1.21.11/` 两份） |
| `fabric/src/main/java/.../fabric/FabricPreLaunch.java` | `PreLaunchEntrypoint.onPreLaunch()`：加载翻译层、调 `FabricLegacyMods.serveAll` |
| `fabric/src/main/java/.../fabric/FabricTranslationLayer.java` | 用 Fabric 绑定构建 `TranslationLayer`，单例（DCL） |
| `fabric/src/main/java/.../fabric/FabricHostNames.java` | 读 `legacyconnector/fabric/host.txt`（宿主版本）与 `host-intermediary.tsv`（canonical 1.21.1 Mojang → 宿主 intermediary：1.21.1 有 8,262 行，1.21.11 过滤后 7,710 行） |
| `fabric/src/main/java/.../fabric/FabricLegacyMods.java` | legacy Forge 模组发现（`mcmod.info` 的 `mcversion`）、重映射 jar、挂 Knot 类加载器 |
| `fabric/src/main/java/.../fabric/ClassFileRemapper.java` | 纯 Java 类文件常量池重写：`CONSTANT_Class` 名、`NameAndType`/`MethodType` 描述符；无 ASM |
| `fabric/src/main/java/.../fabric/FabricMod.java` | `ModInitializer`：打印服务的 legacy 模组、跑 Forge 生命周期、跑 `META-INF/legacyconnector/probe.txt` 自测行 |
| `fabric/src/main/java/.../fabric/FabricForgeLifecycle.java` | 找服务过的 legacy jar 里的 `@Mod` 类：无参构造实例，按 Forge 顺序调 `@Mod.EventHandler`（preInit / init / postInit） |
| `fabric/src/main/java/net/minecraftforge/fml/common/Mod.java`、`ModMetadata.java`、`event/FML*.java` | Forge 1.12.2 最小 shim：`@Mod`（含 `@EventHandler`）、`ModMetadata`、三个生命周期事件 |
| `fabric/src/main/java/net/minecraftforge/common/MinecraftForge.java`、`fml/common/eventhandler/{Event,EventBus,SubscribeEvent,Cancelable}.java` | 最小主事件总线 shim：`EVENT_BUS.register/unregister/post` + `@SubscribeEvent`；`Event` 取消/结果、`@Cancelable` |
| `fabric/src/main/java/.../fabric/FabricSelfCheck.java` | 无头自检（14 条翻译 + 2 条回退 + 3 条成员名，每个宿主 jar 各跑一遍） |
| `fabric/src/main/java/.../fabric/FabricHostMembers.java` | 成员名翻译：SRG → Mojang 1.14.4（提交表）→ 宿主 intermediary 成员名（`host-intermediary-members.tsv`：1.21.1 有 62,538 行，1.21.11 过滤后 53,382 行） |
| `tools/fabric/build_fabric.py` | 按宿主 `--mc`：取 canonical 1.21.1 表 → 按宿主 Yarn intermediary 宇宙过滤 → 编译 → 打 `fabric/build/legacyconnector-fabric-<mc>-0.1.0.jar` → 自检 → 演示 legacy mod jar |
| `tools/fabric/smoke_server.py` | 真实 Fabric 服务端冒烟测试，`--mc <mc>`（官方服务端安装器 + 离线平坦世界；`build/fabric-server-test-<mc>/`） |

## 6. 验证（做了什么、没做什么）

- **做了**：JDK 21 `javac -Xlint:all` 独立编译 `LegacyVersion` + `rule/*`：零错误零告警；运行 `RuleSelfCheck`：
  `single class rule: 4883 classes (439 modern era, 4444 legacy era), 20758 aliases` + `rule self-check: ok`。
  复现：
  ```
  javac -d out loader/src/main/java/org/kylebeep/legacyconnector/loader/LegacyVersion.java \
        loader/src/main/java/org/kylebeep/legacyconnector/loader/rule/*.java
  java -cp out:loader/src/main/resources org.kylebeep.legacyconnector.loader.rule.RuleSelfCheck
  ```
- **做了（Fabric 1.21.1）**：`python3 tools/fabric/build_fabric.py` 通过：8,262 个类的
  `1.21.1 Mojang → intermediary` 表（Mojang client mappings 与 Yarn 1.21.1+build.3 mergedv2 按 official 名连接，无冲突）；
  对 fabric-loader 0.20.1 API 编译通过；产出 976 KiB 的 `legacyconnector-fabric-1.21.1-0.1.0.jar`；jar 内
  `FabricSelfCheck: ok (11 translations + 3 fallbacks)`（如 1.21.1/1.20.1/1.13.2 `Block` → `net/minecraft/class_2248`，
  1.15.2 `Language` → `class_1077`，1.20.1 `BufferBuilder` → `class_287`；1.6.4 `Icon` → 规范名 `net/minecraft/util/IIcon` 回退；
  1.12.2 `net/minecraft/block/Block` 规则断点保持原名）；把 fabric-loader jar 放进 classpath 时 `FabricPreLaunch`
  是 `PreLaunchEntrypoint` 实例，`onPreLaunch()` 正常执行并打印 4883 类 / 20758 别名统计。
- **做了（Fabric 1.21.1 翻译管线 + 真服务端实跑，2026-12-26）**：`python3 tools/fabric/smoke_server.py`
  起真实 Fabric Loader 0.20.1 + MC 1.21.1 专用服务端（离线、平坦世界），`mods/` 放本模组 + 两个演示 legacy mod：
  - 1.20.1 演示（`Block`）→ `[legacyconnector-fabric] served legacydemoblock ... 1/1 classes remapped [on Knot classpath]`，
    探针 `demo.LegacyProbe#blockClassName -> net.minecraft.class_2248`；
  - 1.15.2 演示（`net/minecraft/world/item/UseOnContext`，1.16.5 改名 `world/item/context/UseOnContext`）→
    `served legacydemocontext ... 1/1 classes remapped [on Knot classpath]`，探针
    `demo.old.OldContextProbe#contextClassName -> net.minecraft.class_1838`；
  - 服务端 `Done (1.308s)!`；重映射后常量池 `#7 = Class #22 // net/minecraft/class_2248`、`ldc #7`。
  - 1.12.2 Forge 风格演示（`@Mod(modid="forgedemo", mcversion="1.12.2")` + 3 个 `@Mod.EventHandler`）→ `forge lifecycle: forgedemo (demo.forgedemo.LegacyForgeDemo, version 1.2, mcversion 1.12.2): preInit>init>postInit (3 handlers)`，探针 `demo.forgedemo.LegacyForgeDemo#report -> modid=forgedemo lifecycle=preInit(Legacy Forge Demo)>init>postInit config=forgedemo.cfg bus=hello-bus`
    （preInit 里 `MinecraftForge.EVENT_BUS.register(this)`，init 里 `post(new PingEvent("hello-bus"))`，`@SubscribeEvent` 收到 → 最小主事件总线 shim 通过）。
  - 同日后续补齐：成员名（SRG → Mojang → intermediary）、@SidedProxy / @Mod.EventBusSubscriber / 事件优先级、注册表 / 网络 shim（见本文末尾两节）；
    真服务端 `smoke_server.py` 现在校验 15 项（含成员名探针 `floor(2.9)=2` 与 Forge 报告行），1.21.1 与 1.21.11 两个宿主都全过。
- **没做**：`tools/dev/gate.sh` 仍跑不了（4 GiB 云主机在 NeoForm `decompile` 整机重启，见 ROADMAP Phase 0），
  所以整模块 `compileJava` 与 `LegacyModLocator` 那一行没有过 Gradle 编译；但那一行只是调用本包 `load()`，
  本包只用 `LegacyVersion` + JDK，已独立编译验证。

## 7. 后续切片

1. **Slice 2 — 接入翻译管线**：`LegacyRemapper` / `Forge1201Transformer` 等的类名解析改查 `TranslationLayer`
   （先影子比对现有 `ForwardRenames` / `ForwardMembers` / `mc-classes` 的结果，不一致列清单）；一致后再删重复表。
   依赖：先有 ≥8 GB 的机器跑通 gate。
2. **Slice 3 — 宿主绑定**：`HostBinding` 的 1.21.2 → 26.3 实现（每个宿主一个，名字空间 + 该宿主的 redirect 表）；
   老宿主反向 binding（1.7.10 宿主跑 1.12.2 模组）= 同一个接口反向实现，单独立项。
3. **Fabric 侧后续**：类名管线已接通（preLaunch 发现 → 常量池重写 → Knot 类路径）；下一步是成员名（SRG/MCP → Mojang）、
   Forge API 的 Fabric 端 shim、注册表 / 事件 / 网络桥（mixin 改写），以及 Fabric 绑定的 legacy 分支不再回退规范名。
4. **Slice 4 — 别名表回填**：1.12.2 → 1.13.2 边界表（现在缺失：1.12.2 名字自成 legacy 身份 → 落 v1_12_2 shim 槽，
   与今天行为一致）、1.7.10 → 1.8.9、Beta `official-named.tsv`、`neighbour.tsv`；生成脚本直接产出别名行，
   单一规则的数据文件统一为 `legacyconnector/rule/` 下 TSV。
4. **可选 — 成员同构**：`(owner, name, desc)` 的别名 → 规范成员，仍走同一个 `HostBinding`。
## Fabric 1.21.1 shim 更新（@SidedProxy / @Mod.EventBusSubscriber / 事件优先级）

- `net/minecraftforge/fml/common/SidedProxy.java`、`fml/relauncher/{Side,SideOnly}.java`、`fml/common/FMLCommonHandler.java`、
  `fml/common/eventhandler/EventPriority.java` 新增；`Mod.java` 加嵌套注解 `Mod.EventBusSubscriber`。
- `EventBus` 重写：监听器可以是对象（实例方法）或 `Class`（静态方法）；按 `EventPriority.ordinal()` 升序（HIGHEST 先）调用；
  事件被取消后只调用 `receiveCanceled() == true` 的处理器；单参数且 `param.isInstance(event)` 才算匹配。
- `FabricForgeLifecycle.run`：先在 `MinecraftForge.EVENT_BUS` 注册所有 `@Mod.EventBusSubscriber` 类（在 `@Mod` 实例之前），
  再对每个 `@Mod` 类注入 `@SidedProxy` 字段（`FMLCommonHandler.instance().getSide()` 为 SERVER 时用 `serverSide`），
  然后 preInit → init → postInit。
- 真实 Fabric 1.21.1 服务端实跑：`forge lifecycle: forgedemo ... (3 handlers, 1 proxy fields on SERVER)`、
  `report -> ... proxy=server-proxy side=SERVER watcher=sub:hello-bus`、`forge event bus: 1 @Mod.EventBusSubscriber class(es) registered`。

## Fabric 1.21.1 成员名翻译（SRG func_/field_ → Mojang → intermediary）

类名一段只改类引用与描述符里的类名；这一步补上**成员名**一段，让 1.12.2 Forge 模组的方法/字段调用在 Fabric 1.21.1 上真正解析到 intermediary 名。仍是两条腿、各一张表：

| 表 | 资源位置 | 键 → 值 | 来源 |
|---|---|---|---|
| SRG → Mojang 成员名 | `legacyconnector/forward/1.12.2/srg-mojang.tsv`（提交，29,537 行） | `func_77973_b` → `getItem` | `tools/compat/srg_mojang.py`：MCPConfig 1.14.4 `joined.tsrg` + Mojang 1.14.4 `client.txt` 按 obf owner/name/desc 连接 |
| Mojang → intermediary 成员名 | `legacyconnector/fabric/host-intermediary-members.tsv`（构建期生成，62,538 行） | `net/minecraft/world/item/ItemStack\|getItem\|()L...Item;` → `method_7909` | `tools/compat/mojang_intermediary.py`：Mojang 1.21.1 `client.txt` + Yarn 1.21.1 mergedv2 按 obf owner/name/desc 连接 |

- `ClassFileRemapper` 增加 owner 感知的成员名改写：`Fieldref`/`Methodref`/`InterfaceMethodref` 的 `NameAndType`
  被多个 owner 共享时**按引用复制**（不原地改共享项）；`InvokeDynamic` 与 `Signature` 仍不改。
- `FabricHostMembers.remapMember(sourceVer, owner, name, desc)`：先 `owner/desc` 走 `layer.canonical` 规范到 1.21.1 Mojang，
  再 `SRG 名 → Mojang 名`（冲突 id 用 `id@canonicalOwner` 行）、`Mojang owner|name|desc → intermediary 名`。
- 自检新增 3 项：`getItem`（`func_77973_b` → `method_7909`）、`floor`（`func_76128_c` → `method_15357`）、
  `count`（`field_77994_a` → `field_8031`）。
- 真实 Fabric 1.21.1 服务端实跑：1.12.2 演示调用 `MathHelper.func_76128_c(2.9)`，重映射为
  `net/minecraft/class_3532.method_15357` 后实际执行，probe 返回 `floor(2.9)=2`。

**已知边界**：第一条腿给出的是 1.14.4 Mojang 名，所以 1.14.4 之后 Mojang 改名的成员（少数）仍按旧名解析、
保持不翻译；1.14.4 → 1.21.1 成员改名链与那约 799 个 1.12.2 有、1.14.4 已删的类同属后续工作。

## Fabric 多宿主：同一份源码出 1.21.1 与 1.21.11 两个 jar

`fabric/` 不再写死宿主版本。目录：

```
fabric/src/main/java/...                共享源码（FabricPreLaunch / FabricMod / FabricLegacyMods / FabricHostNames /
                                        FabricHostMembers / FabricTranslationLayer / FabricForgeLifecycle /
                                        FabricSelfCheck / ClassFileRemapper + net.minecraftforge.* shim）
fabric/hosts/1.21.1/fabric.mod.json     宿主 1.21.1 的模组元数据（version 1.21.1-0.1.0，minecraft ~1.21.1）
fabric/hosts/1.21.11/fabric.mod.json    宿主 1.21.11 的模组元数据（version 1.21.11-0.1.0，minecraft ~1.21.11）
fabric/build/legacyconnector-fabric-1.21.1-0.1.0.jar
fabric/build/legacyconnector-fabric-1.21.11-0.1.0.jar
tools/fabric/build_fabric.py            --mc <mc>（可多次；默认 1.21.1 与 1.21.11）
tools/fabric/smoke_server.py            --mc <mc>（默认 1.21.1；服务端目录 build/fabric-server-test-<mc>/）
```

**为什么能一份源码通吃**：intermediary 名是 Fabric 生产环境里跨 Minecraft 版本稳定的身份（`class_2248` 永远是 Block，
`method_7909` 永远是 ItemStack.getItem，`field_8031` 永远是 count）。所以 canonical 名空间固定为 1.21.1 Mojang 名，
每个宿主 jar 只带「canonical → 宿主 intermediary」两张表（类 + 成员），由构建期用宿主版的 Yarn mergedv2 过滤 canonical 表得到：

| 表 | 1.21.1 宿主 | 1.21.11 宿主 | 规则 |
|---|---|---|---|
| `legacyconnector/fabric/host-intermediary.tsv`（canonical 类 → intermediary） | 8,262 行（全保留） | 7,710 行（丢 552） | 保留行：intermediary 类名仍在宿主 Yarn 的类表里 |
| `legacyconnector/fabric/host-intermediary-members.tsv`（canonical `owner\|name\|desc` → intermediary 成员名） | 62,538 行（全保留） | 53,382 行（2404 条 owner 已删、6752 条成员消失/改形） | 保留行：`interOwner\|interName\|interDesc` 仍在宿主成员表里（desc 先经 canonical 类表改写成 intermediary 再比） |
| `legacyconnector/fabric/host.txt` | `1.21.1` | `1.21.11` | 运行时日志 / 自检读它打出宿主版本 |

过滤在 `tools/fabric/build_fabric.py`：`build_canonical_tables`（Mojang 1.21.1 client.txt + Yarn 1.21.1 → canonical 类/成员表，结果与 1.21.1 宿主表相同）
→ `host_universe`（宿主 Yarn tiny：类集合 + `interOwner|interName|interDesc` 集合；tiny 成员行的描述符是 official 命名空间，须先经该版 tiny 的 official→intermediary 类表改写）
→ `filter_to_host`。被丢的行运行时查不到，翻译层回退原名（不猜）。

**真机验证（2026-12-26）**：

- `python3 tools/fabric/build_fabric.py`（JAVA_HOME=JDK 21）：
  - `[1.21.1] host tables: classes 8262/8262 (0 not in host), members 62538/62538 ...; host Yarn 1.21.1+build.3` → `fabric/build/legacyconnector-fabric-1.21.1-0.1.0.jar`（2100 KiB），自检 `fabric 1.21.1 self-check: ok (14 translations + 2 fallbacks + 3 members)`
  - `[1.21.11] host tables: classes 7710/8262 (552 not in host), members 53382/62538 (2404 owner gone, 6752 member gone/shaped); host Yarn 1.21.11+build.6` → `fabric/build/legacyconnector-fabric-1.21.11-0.1.0.jar`（1978 KiB），自检 `fabric 1.21.11 self-check: ok (14 translations + 2 fallbacks + 3 members)`
- `python3 tools/fabric/smoke_server.py --mc 1.21.11`：真实 Fabric Loader 0.20.1 + MC 1.21.11 专用服务端，15 项全过：
  日志 `Loading 5 mods: - legacyconnector-fabric 1.21.11-0.1.0`、`translation layer loaded at preLaunch: single class rule 5899 classes ...; host Fabric 1.21.11 (intermediary)`、
  `member translation: 29537 SRG -> Mojang rows, 53382 Mojang -> intermediary rows`、5 个演示模组（1.20.1 Block、1.15.2 UseOnContext、1.12.2 ItemStack、1.12.2 成员名 `MathHelper.floor`、1.12.2 Forge `@Mod` 生命周期/事件总线/注册表/网络）
  全部被服务并探针返回 `net.minecraft.class_2248` / `class_1838` / `class_1799` / `floor(2.9)=2` / `modid=forgedemo ... registry=forgedemo:test_entry netMsgs=1`。
- `python3 tools/fabric/smoke_server.py --mc 1.21.1` 回归同样 15 项全过。

**边界（如实）**：1.21.11 宿主下，1.21.1 有而 1.21.11 没有的 552 个类、9,156 条成员（owner 已删或成员消失/改形）只能回退原名，需要后续的 stand-in/迁移层；
1.14.4 → 1.21.1 成员改名链未做；客户端 / mixin 未做；Forge 真实注册（方块/物品/实体）未做；新宿主（1.21.2 … 26.3）只需加 `fabric/hosts/<mc>/fabric.mod.json` 并 `--mc` 即可出 jar，
前提是该版本的 Yarn mergedv2 在 maven 上存在。

## 1.12.2 修补：SRG → canonical 1.21.1 成员改名链 + Forge shim 补件（2026-12-26）

**问题**：成员名第一段（`tools/compat/srg_mojang.py`）给的是 Mojang **1.14.4** 名，宿主成员表键在 canonical **1.21.1** 名上；
1.14.4 之后被 Mojang 改名的成员（`Entity.isSneaking→isShiftKeyDown`、`Item.getMaxStackSize→getDefaultMaxStackSize`、
`LivingEntity.canSee→hasLineOfSight`、`Blocks.GRASS→SHORT_GRASS` 等）按旧名查宿主表必 miss，调用点保持 SRG 名 → `NoSuchMethodError`。

**做法**：新表 `loader/src/main/resources/legacyconnector/forward/1.12.2/srg-canonical.tsv`（35,290 行，`tools/compat/srg_canonical.py` 生成，
打包在 jar 的 `legacyconnector/forward/1.12.2/srg-canonical.tsv`），`FabricHostMembers` 从「SRG → 1.14.4 名 → 宿主」改为「SRG → canonical 1.21.1 名 → 宿主」：

```
SRG id ──1.16.5 MCPConfig joined.tsrg──▶ obf 成员 ──intermediary-1.16.5-v2 tiny──▶ interOwner|interName|interDesc ──┐
       └─1.14.4 MCPConfig + intermediary-1.14.4-v2（补旧 id）────────────────────────────────────────────────────┴─▶
           Mojang 1.21.1 client.txt + Yarn 1.21.1 mergedv2（按 obf owner/name/desc 对齐）──▶ canonical 1.21.1 name
未解析的 id：沿用 srg-mojang.tsv 的 1.14.4 名（13,341 行）；冲突 id 写 id@canonicalOwner 消歧行（92 个）
```

- 仅 1.14.4 路线只能连 15,687 个 id（intermediary-1.14.4 与 1.21.1 的 intermediary 键重叠低）；加 1.16.5 中继后 21,640 个 id 拿到 canonical 1.21.1 名：
  相对旧表 811 个真实改名（另 6,126 个是只在 1.16.5 链出现的 1.15/1.16 新 id）、名称级命中宿主成员表从 23,536 → 29,385。
- 路径里两个坑：tiny v2 的描述符引用别的类，必须**两遍解析**（先收类行再改描述符）；Yarn mergedv2 是 `official intermediary named` 三命名空间
  （`p[3]`=official、`p[4]`=intermediary、`p[5]`=named），与 intermediary 的 2 命名空间 tiny 列位不同。
- SRG id 是全局键（按 obf 名 + 描述符分配），同一个 id 可同时指 `LevelSettings.hardcore` 与 `LevelSettings.allowCommands`；
  这类 id 的 bare 行保留 1.14.4 旧名（`hardcore`），同一 owner 内多名的只留 bare 行。

**Forge 1.12.2 shim 补件**（`fabric/src/main/java/net/minecraftforge/**` + `FabricForgeLifecycle`）：

| 新增 / 改动 | 说明 |
|---|---|
| `fml/common/Loader` | `isModLoaded(String)`（Fabric 模组 / 本次服务的 legacy 模组 / `minecraft` / `forge`）、`instance()`、`isDedicatedServer()` |
| `@Mod.Instance` 字段注入、`@Mod.InstanceFactory` | lifecycle 造实例优先调静态无参 `@Mod.InstanceFactory` 方法；`@Mod.Instance` 字段：`String` → modid，其它 → 模组实例 |
| 生命周期事件补全 | `FMLLoadCompleteEvent`、`FMLServerAboutToStartEvent`、`FMLServerStartingEvent`、`FMLServerStartedEvent`、`FMLServerStoppingEvent`、`FMLConstructionEvent`；preInit→init→postInit 之后派发 loadComplete → serverAboutToStart → serverStarting → serverStarted；`FMLServerStoppingEvent` 处理器挂在 JVM shutdown hook |
| `common/config/Configuration` | 1.12.2 `.cfg` 读写 shim：`load/save/getInt/getBoolean/getFloat/getDouble/getString/getStringList/get(...)→Property/getCategory` |
| `MinecraftForge` / `IForgeRegistry` | `TERRAIN_GEN_BUS`、`ORE_GEN_BUS`；`registerAll(T...)`、`registerAll(Collection)`、`getValues()` |
| `@Mod.EventBusSubscriber` 侧面过滤 | 按 `value()` 的 Side 列表过滤，空列表 = 双端 |

**验证**：两个宿主 `build_fabric.py` 自检 `ok (14 translations + 2 fallbacks + 9 members)`（新增 6 条 1.14.4 后改名成员用例，如
`Entity.func_70093_af ()Z -> method_5715`、`Item.func_77639_j ()I -> method_7882`、`Blocks.field_150349_c L...Block; -> field_10479`）；
真实服务端 `smoke_server.py --mc 1.21.1` / `--mc 1.21.11` 各 16 项全过，1.12.2 成员演示模组实际调用改名方法
`MathHelper.func_154354_b(5,4)`（SDK 名 `roundUp`，1.21.1 canonical `Mth.roundToward` → `method_28139`）返回 `roundUp(5,4)=8`；
Forge 演示模组走完 `preInit>init>postInit>loadComplete>serverStarting`（6 handlers、1 proxy、2 instance 字段）、写出并读回 `config/forgedemo.cfg`（`answer=42, enabled=true`）、
`Loader.isModLoaded("forgedemo")=true / isModLoaded("absentmod")=false / isDedicatedServer()=true`。

## 1.12.2 修补（第二轮）：注册表真实包名 + 纯类型 shim + 内部类推导（2026-12-26）

**1. 注册表包名对齐 1.12.2 真实 API**。1.12.2 Forge 的 `IForgeRegistry` / `IForgeRegistryEntry` 在
`net.minecraftforge.registries` 包（1.11 及更早才是 `fml.common.registry`）；上一轮 shim 把接口放在 `fml.common.registry`
且 `ForgeRegistries` 字段、`GameRegistry.findRegistry` 的**返回类型描述符**都指向旧包 —— 1.12.2 字节码里的
`Fieldref`/`Methodref` 描述符写的是 `Lnet/minecraftforge/registries/IForgeRegistry;`，字段/方法描述符不匹配会直接
`NoSuchFieldError` / `NoSuchMethodError`。本轮：

- 新接口 `net/minecraftforge/registries/{IForgeRegistry,IForgeRegistryEntry}`（`IForgeRegistry extends Iterable<T>` + `getEntries()`，1.12.2 的 for-each 写法可用）；
- `fml/common/registry/{IForgeRegistry,IForgeRegistryEntry}` 改为 `@Deprecated` 空子接口（旧包名仍可编译/链接）；
- `GameRegistry.findRegistry` 返回 `net.minecraftforge.registries.IForgeRegistry<K>`，`ForgeRegistries.*` 字段同型。

**2. 纯类型 shim 补件（零 MC 依赖，编译期只要 JDK + log4j-api）**：

| 类 | 说明 |
|---|---|
| `fml/common/FMLLog` | log4j2 `Logger`（`ForgeMod`）+ `info/warning/severe/bigWarning/log(Level,...)`；`build_fabric.py` 新增 `ensure_log4j()` 下载 `log4j-api-2.17.1.jar` 到 `build/fabric-1.21.1/cache`，**仅上 javac classpath、不打进 jar**（Minecraft 运行时自带 log4j-api） |
| `common/util/Constants` | `Constants.NBT.TAG_*`（0..12）+ `MAX_NBT_DEPTH`；`WorldEvents`/`BlockFlags` 数值不确定，宁缺不猜 |
| `common/ForgeVersion` | `mcVersion="1.12.2"`、`majorVersion="14"`、`minorVersion="23"`、`revisionVersion="5"`、`buildVersion="2859"`、`version`、`getVersion()` |
| `common/ForgeModContainer` | 静态开关：`forgeCloudsEnabled`、`zombieBabyChance`、`allowEmissiveItems`、`fullBoundingBoxLadders`、`forgeLightPipelineEnabled`、`disableVersionCheck` |
| `event/RegistryEvent` + `RegistryEvent.Register<T>` | `getRegistry()` 返回 `IForgeRegistry<T>`；`setModContainer` / `getModContainer`；**不自动派发**（演示模组自己 post） |
| `fml/common/gameevent/TickEvent` | `Phase`/`Type` 枚举 + `phase`/`type` 字段 + `ServerTickEvent`/`ClientTickEvent`/`PlayerTickEvent`/`WorldTickEvent`/`RenderTickEvent(renderTickTime)`；`player`/`world` 字段要 MC 类型未带；不派发 |
| `fml/common/ModContainer` + `Loader` 模组列表 | 接口 `getModId/getName/getVersion/getMod/getMetadata`；`Loader.getIndexedModList()` / `getActiveModList()` / `getModContainer(String)`，条目 = `minecraft`（版本读 jar 内 `host.txt`）+ `forge` + FabricLoader 全部模组 + 本次服务的 legacy 模组 |
| `fml/common/eventhandler/IEventBus` | 接口，`EventBus implements IEventBus` |
| `FMLCommonHandler` 空操作 | `computeBranding/processWindowMessages/fireKeyInput/fireMouseInput/reloadRenderers/handleExit`（1.12.2 启动/事件线程会调），`stripSpecialChars(String)` 去 `§` 码 |
| `ModMetadata` 公开字段 | `updateJSON`、`parentMod`、`requiredMods`、`childMods`、`authorList`、`credits`、`url`、`logoFile`、`screenshots`、`clientSideOnly`、`serverSideOnly`、`autogenerated` |

**3. 1.12.2 → 1.14.4 类表内部类推导**（`tools/compat/join_1122.py`）：`Outer$Inner` 无行而 `Outer` 有行时，
若推导名 `Mojang(Outer)$Inner` 在 1.14.4 客户端类宇宙（`m1144-client.txt`）里**真实存在**才写行，循环到 fixpoint（嵌套类跟随外层）。
`mc-classes.tsv` 2,374 → 2,443 行（+69，如 `GlStateManager$1 → com/mojang/blaze3d/platform/GlStateManager$1`、
`ModelBlockDefinition$MissingVariantException → BlockModelDefinition$MissingVariantException`）；单一类规则 5,899 → **5,923 类**（23,236 别名），
1.12.2 未配对类 3,344 - 2,443 = 901 中仍有 799 个顶层/内部类无对应物（Flattening 删除类为主）。

**验证**：`build_fabric.py`（59 个源文件）双宿主自检 `ok (14 translations + 2 fallbacks + 9 members)`；
真实服务端 `smoke_server.py --mc 1.21.1` / `--mc 1.21.11` 各 **18 项**全过；forge 演示模组（10 个类）新增断言：
`shim=forge=14.23,nbt=10,clouds=true,self=forgedemo@1.0,mc=ok,bus=true event=seen=1,keys=2,iter=2`
（`Loader.instance().getModContainer(...)`、`IEventBus` 赋值、`ForgeModContainer` 字段读、`Constants.NBT`、`FMLLog.info` 输出
`forgedemo preInit: side=SERVER`、`RegistryEvent.Register<TestEntry>` post 后 `RegisterWatcher` 通过 `event.getRegistry().register(...)`
注册第二个条目、`IForgeRegistry` for-each 迭代 2 项、`@Mod.EventBusSubscriber` 类计数 1 → 2）。

---

## 1.12.2 修补（第三轮）：ResourceLocation 类型签名与构造器重定向

目标：让 1.12.2 模组按真实 API 写 `new ResourceLocation(ns, path)`、`getRegistryName()`、`registry.getValue(rl)` 也能在 1.21.1 / 1.21.11 宿主上跑。

1. **编译期 intermediary stub**：`fabric/compile-stubs/java/net/minecraft/class_2960.java` 是宿主 `class_2960`（1.21 的 `ResourceLocation`）在 javac 眼里的样子，只声明三个静态工厂 `method_60655(String,String)` / `method_60654(String)` / `method_12829(String)`；`build_fabric.py` 把它加入 javac 源列表，打 jar 时跳过 `classes/` 下的 `net/minecraft/` 前缀（jar 内无泄漏；shim 里 `IForgeRegistryEntry` / `IForgeRegistry` 以 `class_2960` 为参数类型，运行时由 Knot 加载宿主真类）。
2. **注册表 shim 回归 1.12.2 真实签名**：`setRegistryName(ResourceLocation)`、`setRegistryName(String,String)` / `(String)`、`getRegistryName(): ResourceLocation`、`IForgeRegistry.getValue(ResourceLocation)`、`containsKey(ResourceLocation)`、`getKey(T): ResourceLocation`；`GameRegistry` 侧用 `class_2960.toString()` 归一成字符串键，内部表仍是字符串键内存注册表。
3. **`ClassFileRemapper` 两处补齐**：
   - **类自身描述符**：`field_info`/`method_info` 的 `descriptor_index` 不在 `NameAndType` 里，追加 `CONSTANT_Utf8` 后就地改索引；
   - **构造器 → 静态工厂**：宿主 `class_2960` 的 `(String,String)` / `(String)` 构造器是 `private`，直接 `new` 会 `IllegalAccessError`。`FabricLegacyMods.constructorRedirects(classMapper)` 注册两条重定向，remapper 在 Code 属性里把 `new X; dup; args; invokespecial X.<init>` 等长改写成 `nop nop nop; nop; args; invokestatic method_60655 / method_60654`（`instructionLength` 覆盖全量 JVM 指令含 `tableswitch/lookupswitch/wide`；只走直线代码；重写后的常量池视图 `poolUtf8` 同时看原始 Utf8 与新追加 Utf8，修复 `ArrayIndexOutOfBoundsException`）。
4. **演示模组** `legacy-demo-forge-1.12.2.jar`：`TestEntry` 写成 `implements IForgeRegistryEntry<TestEntry>`（`ResourceLocation` 类型的 `getRegistryName/setRegistryName`），`init` 里 `new ResourceLocation("forgedemo","test_entry")`、`new ResourceLocation("forgedemo:test_entry")`、`getValue/containsKey/getKey` 与 1-arg 构造器全部走通；`RegisterWatcher` 用 `setRegistryName("forgedemo","event_entry")` 在 `RegistryEvent.Register` 里注册。
5. **验证**：双宿主 `build_fabric.py` 通过（javac 60 sources，self-check `ok (14 translations + 2 fallbacks + 9 members)`）；`smoke_server.py --mc 1.21.1` 与 `--mc 1.21.11` 均 `smoke test (…): ok`，report 行以 `event=seen=1,keys=2,iter=2,value=ok` 结尾；`javap -c` 确认 remapped `LegacyForgeDemo` 中 `new ResourceLocation("forgedemo:test_entry")` 已是 `nop; ldc; invokestatic method_60654`、双参形式已是 `ldc; ldc; invokestatic method_60655`。

---

## 1.12.2 修补（第四轮）：分支参数构造器重定向与生命周期事件补件

1. **分支参数构造器重定向**：第三轮只认直线代码（遇到分支就停），真实 1.12.2 代码里 `new ResourceLocation(cond ? "a" : "b", path)` 这类三元参数会被漏掉。本轮把 `patchRedirectedConstructors` 换成结构化改写：
   - `findRedirectSites`：从 `new X`（+可选 `dup`）之后对其参数区做前向抽象走查（条件跳转 / `goto` / `tableswitch` / `lookupswitch` 全部跟进；回边、另一个 `new`、`return`/`athrow`、`jsr`、别的 `<init>` 调用都放弃；参数里调用 private 实例方法的 `invokespecial` 继续走），找到配对的 `invokespecial X.<init>`（重定向过的 Methodref）后记下 `(newPc, initPc, dup)` 与区内分支目标。
   - `patchStackMapTable`：参数区内栈图帧的栈里那串 `uninitialized(newPc)`（`dup` 时两个）被摘掉（位置不限，`aload registry` 之类的接收者可能在它下面）；`full_frame` 就地去掉条目重写、`same_locals_1_stack_item` 的单项就是它时降为 `same_frame`，其余帧逐字节照抄。
   - `rewriteCode` / `rewriteRedirectedConstructors`：按 class 结构走字段/方法/属性，重建含站点的 `Code` 属性（`StackMapTable` 变长 → 重算属性长度与 `Code` 的 attribute_length），其余属性仍原样拷贝。指令本身长度与偏移全不变，所以行号、异常表、`LocalVariableTable` 无需改动。
2. **Forge 生命周期事件补件**：`FMLStateEvent.getSide()`（返回到达事件的侧面）；`FMLPreInitializationEvent.getSourceFile()`（`mods/` 里的原始模组 jar，由 `FabricForgeLifecycle.run` 按类所属的 `Served` 传入；旧的双参构造器保留）。
3. **演示模组**：`init` 新增 `branchOk` 断言（两处三元参数：`new ResourceLocation(valueOk ? "forgedemo" : "missing", valueOk ? "test_entry" : "nope")` 与 `new ResourceLocation(valueOk ? "forgedemo" : "missing_ns", "event_entry")`）；`preInit` 的 `shimSummary` 追加 `evside=SERVER,src=legacy-demo-forge-1.12.2.jar`。
4. **验证**：双宿主 `build_fabric.py` 通过（javac 60 sources，self-check `ok (14 translations + 2 fallbacks + 9 members)`）；真实 Fabric **1.21.1** 与 **1.21.11** 专用服务端冒烟 18 项全过（JVM 校验器接受改写后的栈图），report 行含 `shim=...,bus=true,evside=SERVER,src=legacy-demo-forge-1.12.2.jar event=seen=1,keys=2,iter=2,value=ok,branch=ok`。

---

## 1.12.2 修补（第五轮）：真实 1.12.2 模组驱动——生成器两趟解析、继承成员回溯、自身类继承成员

驱动：从 Modrinth 取真实 1.12.2 Forge 模组（AI Improvements 0.0.1b3、Ageing Spawners、Better Than Mending 等 15 个）用离线探针跑类重映射，
统计未解析引用；前四轮演示模组只用 `MathHelper.func_*` 直接写声明类，真实模组大量写**继承成员**（`EntityLiving.field_70714_bg`）与**自身类 owner 的继承字段**，暴露了下面几处共性问题。

1. **两个生成器的同一类 bug：单趟流式解析 `client.txt` 丢行**
   - `tools/compat/mojang_intermediary.py` 与 `tools/compat/srg_canonical.py` 读到 Mojang `client.txt` 的 `class X` 行时立刻建类表，紧接着解析成员；
     若字段/方法描述符里引用的类**在文件后面才声明**（如 `Mob` 的 `lookControl:LLookControl;` 在 `LookControl` 类声明之前），`_obf_desc` 查不到就把描述符退化成 Mojang 点名，
     key 对不上 Yarn tiny 的 obf 描述符，整行静默丢失。
   - 改成两趟：第一趟只收集全部 class → obf 映射；第二趟再解析成员。结果：
     `mojang_intermediary.py`：matchedMethods 31,833 → **46,776**（yarnMethodRows 46,811 的 99.9%）、matchedFields 30,705 → **37,711**（= yarnFieldRows 全部）、
     outputRows 62,538 → **84,487**（+21,949）；`srg-canonical.tsv`：35,290 → **40,387** 行（+5,097 新增、修正 45 行、0 删除），
     双路线解析到 canonical 1.21.1 名的 SRG id 21,640 → **28,384**（真实改名 848 个，1.14.4 回退 13,341 → 11,201）。
   - 重新生成的 `srg-canonical.tsv` 里仍落回 1.14.4 旧名的是 1.17+ 已删除/改形的成员（如 `func_70106_y → remove`、`func_180425_c → getCommandSenderBlockPosition`）。
2. **继承链成员回溯（`host-supers.tsv`）**
   - 新工具 `tools/compat/host_supers.py`：读 1.21.1 服务端 jar（bundler 内嵌 `META-INF/versions/1.21.1/server-1.21.1.jar`，6,148 类）的类头 this/super/interfaces
     + Mojang 1.21.1 client mappings + Yarn 1.21.1 tiny，输出 `loader/src/main/resources/legacyconnector/fabric/host-supers.tsv`（6,143 行，`canonicalClass\tsuper,iface...`，
     如 `Level→LevelAccessor`、`Mob→LivingEntity→Entity`、`BlockState→BlockBehaviour$BlockStateBase`）。
   - `FabricHostMembers`：新增 `SUPERS_RESOURCE` / `SRG_EXTRA_RESOURCE` 常量；`resolve()` 直接查宿主成员表 miss 后沿 canonical 超类/接口链 **BFS** 再查；
     新增 `remapInheritedMember(sourceVersion, superOwner, name, desc)` 与 `supersRows()`；`load()` 合并 `forward/1.12.2/srg-canonical-extra.tsv`（覆盖/补充生成行，加载时生效）。
   - 例：`EntityLiving.func_70047_e → method_5751`、`World.func_175625_s → method_8321`(getBlockEntity)、`World.func_180495_p → method_8320`(getBlockState)、`IBlockState.func_177230_c → method_26204`(getBlock)。
3. **模组类自身类名下引用继承成员**
   - `ClassFileRemapper` 新增 `superName(byte[])`、`declaredMethodNames(byte[])`（内部 `PoolView`，纯 Java 读常量池）。
   - `FabricLegacyMods.remap` 改为逐类构造 `memberMapperFor(mod, members, ownName, data)`：引用 owner == 自身类名时——若方法名是该类自己声明的（SRG 名在 `declaredMethodNames` 里）→ 返回 null 保留原名（如 `FixedEntityLookHelper.func_75652_a`）；
     否则用 `superName` 拿源超类交给 `FabricHostMembers.remapInheritedMember`（如 `FixedEntityLookHelper.field_75659_a` → `LookControl.mob → field_6361`）。
4. **手写补丁行** `loader/src/main/resources/legacyconnector/forward/1.12.2/srg-canonical-extra.tsv`（6 行，加载时覆盖生成行）：
   `func_130014_f_@net/minecraft/world/entity/Entity→level`、`field_75782_a→availableGoals`、`field_75733_a→goal`、
   `func_77964_b→setDamageValue`、`func_70690_d→addEffect`、`func_70106_y→discard`。
5. **`mcversion` 别名归一**：`FabricLegacyMods.normalizeMcVersion`——不在 `RuleVersions.order()` 里的两段版本取该行最高 rank 的具体版（`"1.12"→"1.12.2"`、`"1.8"→"1.8.9"`），`readLegacyMod` 返回前调用（真实模组的 mcmod.info 常写 `mcversion: "1.12"`）。
6. **Forge shim 补齐**：`Mod` 注解新增 `acceptedMinecraftVersions / certificateFingerprint / updateJSON / guiFactory / dependencies / customProperties / canBeDeactivated` 等元素；
   `FMLPreInitializationEvent.getModConfigurationDirectory()`（= `getSuggestedConfigurationFile().getParentFile()`）；新 `FMLModDisabledEvent` 类型；新 `net/minecraftforge/event/entity/EntityJoinWorldEvent`（`@Cancelable`，`getEntity(): class_1297` / `getWorld(): class_1937`，两宿主 intermediary 同名）；
   新编译期 stub `fabric/compile-stubs/java/net/minecraft/class_1297.java`、`class_1937.java`（不打进 jar）。
7. **构建 / 自检**：`tools/fabric/build_fabric.py` 的 `MEMBER_TABLES` 追加 `forward/1.12.2/srg-canonical-extra.tsv` 与 `fabric/host-supers.tsv`；
   `FabricSelfCheck` 新增 7 项（继承链 4 + extra 5 中 5 项 + `remapInheritedMember` 3 项），汇总 `self-check: ok (14 translations + 2 fallbacks + 16 members)`；
   启动日志 `member translation: 40392 SRG -> canonical rows, 84487 canonical -> intermediary rows, 6143 canonical class hierarchy rows`。
8. **冒烟脚本**：`tools/fabric/smoke_server.py` 新增 `--extra-jar PATH`（把第三方 jar 拷进测试服务端 `mods/`，不入库）、`--expect TEXT`、`--expect-file PATH`（相对服务端目录，须存在且非空）。
9. **验收**：AI Improvements 0.0.1b3（真实 Modrinth 1.12.2 模组，mcmod.info `mcversion "1.12"`、`@Mod(modid="aiimprovements")`）在**真实 Fabric 1.21.1 与 1.21.11 服务端**都 `smoke test: ok`：
   `served AI-Improvements (ai-improvements.jar, mcversion 1.12.2): 2/3 classes remapped` → `forge lifecycle: aiimprovements (...): preInit>init>postInit (4 handlers, ...)`，
   并由模组自己 `Configuration.save()` 写出非空 `config/bbm/AI_Improvements.cfg`（3 组键）；离线探针未解析引用 40 → 7，剩余为宿主已删/改形成员
   （`field_75655_d hasWanted`、`Entity.posX/posY/posZ` 字段、`Mth.sqrt(D)F`、自身声明 `func_75652_a` 保留）。


---

## 1.12.2 修补（第六轮）：客户端继承链、字段读 → getter 重定向、模组覆写改名、@Config/事件 shim

1. **继承链表覆盖客户端类**：`host_supers.py` 改为可接额外 jar（把 1.21.1 官方 `client.jar` 作第 6 个参数传入），
   `host-supers.tsv` 6,143 → **8,262** 个 canonical 类（解析 8,262，0 不可读）——补上 `LocalPlayer → AbstractClientPlayer → Player`、
   `Minecraft → ...` 等仅客户端才有的类。此前客户端事件处理器里 `class_746`（ClientPlayerEntity）的 `experienceLevel/totalExperience`、
   `getHeldItem` 等继承成员全部 miss（服务端 jar 没有这些类）。
2. **字段读 → getter 重定向**（新表 `loader/src/main/resources/legacyconnector/forward/1.12.2/field-getters.tsv`，4 行）：
   `Entity.x:D → getX`、`Entity.y:D → getY`、`Entity.z:D → getZ`、`Entity.removed:Z → isRemoved`。
   `FabricHostMembers.remapFieldGetter(sourceVersion, owner, name, desc)` 与成员查找同样沿 `host-supers.tsv` 超类链（`EntityLiving.posX`、`Player.posX` 都落到 `Entity` 的行），
   并用宿主的 canonical→intermediary 类表把 getter 返回类型描述符改写成宿主名空间。
   `ClassFileRemapper` 新增 `FieldGetterRedirect`：预扫每个 `Fieldref`，未改名到宿主字段的尝试 getter 重定向；池改写阶段追加 `CONSTANT_Methodref`（新 `Ref` 条目类）而不动原 `Fieldref`；
   再在方法的 `Code` 属性里把引用该 Fieldref 的 `getfield`(0xb4) / `getstatic`(0xb2) **原地**换成 `invokevirtual`(0xb6) / `invokestatic`(0xb8)（3 字节等长、栈效果相同：弹出接收者压入值），
   分支偏移/异常表/行号/`StackMapTable` 全部不动；同字段的 `putfield` 保留原样（不重写写字段）。
   为了安全，`patchFieldReads` 只扫属性名确为 `Code` 的块（按 `poolUtf8` 判名）。
3. **模组覆写改名**（`ClassFileRemapper.OwnMethodRenamer`）：模组类自己声明的 SRG 方法若与 MC 超类方法同名同描述符，重映射时把 `method_info.name_index` 改成宿主映射名（追加 Utf8），
   同时 `FabricLegacyMods.memberMapperFor` 对自身类 owner 的同签名引用也返回新名（静态/私有方法不改）。效果：AI Improvements 的 `FixedEntityLookHelper.func_75649_a()V`
   重映射后声明为 `method_6231()`（= `LookControl.tick()`）真正覆写宿主方法；`FixedEntityLookHelper.func_75652_a(FFF)F` 调用变 `method_6229`（`rotateTowards`）。
4. **手写补行再 +2**（`srg-canonical-extra.tsv` 6 → **8** 行）：`func_180425_c@net/minecraft/world/entity/Entity → blockPosition`（`Entity.getPosition()`，1.21.1 是 `EntityAccess.blockPosition()` 接口方法，经超类链命中 `method_24515`）、
   `func_75652_a → rotateTowards`（`LookControl.rotateTowards(FFF)F = method_6229`）。
5. **@Config 与事件 shim**：`net/minecraftforge/common/config/Config`（`modid/name/category/type` + `Comment/LangKey/Name/RangeInt/RangeDouble/RequiresMcRestart/RequiresWorldRestart/Ignore/Invoke/ListType` + `Type` 枚举）、
   `ConfigManager.sync(String, Config.Type)`（打印日志的空操作）、`fml/client/event/ConfigChangedEvent` + `OnConfigChangedEvent`（`getModID/getConfigID/isWorldRunning/requiresMcRestart`，不派发）、
   `event/entity/living/LivingSpawnEvent` + `SpecialSpawn`（`getWorld(): class_1937`、`getSpawner(): class_1917`）、`event/world/BlockEvent` + `BreakEvent`（`getWorld(): class_1937`、`getPos(): class_2338`）；
   新编译期 stub `class_1917`（BaseSpawner）、`class_2338`（BlockPos），不打进 jar。
6. **自检**：`FabricSelfCheck` 16 → **20** 条成员断言 + 字段 getter 断言（1.21.1 3 条 / 1.21.11 2 条——`isRemoved`、`rotateTowards` 在 1.21.11 宿主表已无，按宿主版本跳过）：
   `self-check: ok (14 translations + 2 fallbacks + 20 members + 3 field getters)`（1.21.1）/ `... + 2 field getters`（1.21.11）。
   `smoke_server.py` 的内置总线断言改为 `forge event bus: ` + `@Mod.EventBusSubscriber class(es) registered`（真实模组会多注册订阅类）。
7. **验收（真实 Fabric 1.21.1 + 1.21.11 服务端）**：
   - **AI Improvements 0.0.1b3**（+ Ageing Spawners 同时挂载）：`served ... 2/3 classes remapped`、`preInit>init>postInit (4 handlers ...)`、写出 `config/bbm/AI_Improvements.cfg`；离线未解析引用 7 → **3**（`hasWanted`、`Mth.sqrt(D)F`、自身声明残留）；
     重映射后的 `FixedEntityLookHelper` 反编译确认 `public void method_6231()`，字段读为 `method_23317/23318/23321`，调用为 `method_6229`。
   - **Ageing Spawners 1.0.0**（真实 Modrinth 1.12.2 模组）：`served ageingspawners (ageing-spawners.jar, mcversion 1.12.2): 2/14 classes remapped`、
     `forge lifecycle: ageingspawners (...): preInit>init>postInit (3 handlers, 1 proxy fields, 1 instance fields on SERVER)`，`@Config` 配置类初始化、`EVENT_BUS.register`、`@Mod.EventBusSubscriber`（`OnConfigChangedEvent` 处理器）与
     `LivingSpawnEvent$SpecialSpawn` / `BlockEvent$BreakEvent` 方法签名解析都通过；离线未解析引用 2（`BaseSpawner.getEntityId()/getPos()`，只在其生成事件处理器被调用时才触发）。
   - 其他真实模组探针：Better Than Mending 6 → **3**、Jump Over Fences 4 → **1**、Mob Sunscreen 3 → **2**。


---

## 1.12.2 修补（第七轮）：钩子重定向、描述符级 Impl 擦除、多模组真实验收

1. **钩子重定向（`ClassFileRemapper.HookRedirect`）**：宿主把成员的形状换掉（描述符改了、方法改名或被删除、字段折叠进 getter/setter）时，
   把调用/字段指令**原地**改成 `invokestatic LegacyHooks.hook(receiver?, args...)`，等长改写、分支偏移与 StackMapTable 不动。
   - 方法：`invokevirtual` / `invokespecial` 3 字节原地换 `invokestatic`；新增 **`invokeinterface`**（5 字节 `invokeinterface idx count 0` → `invokestatic idx nop nop`，
     池条目 `InterfaceMethodref` 改写成指向钩子类的 `CONSTANT_Methodref`）；字段：`getfield/getstatic/putfield/putstatic` 原地换 `invokestatic`（getter 重定向优先于 get 钩子，put 钩子可与 getter 并存）。
   - `FabricHostMembers` 的 `METHOD_HOOKS / FIELD_GET_HOOKS / FIELD_PUT_HOOKS` 共 **33 条**（原 17 + 本轮 16）：
     `IThreadListener.addScheduledTask`（`func_152344_a` 规范名 `addScheduledTask`，含新增 `srg-canonical-extra.tsv` 行）、
     `Attribute.getName → getDescriptionId`、`IForgeRegistryEntry$Impl.getRegistryName`（MCP 名钩子，Forge 包名放宽）、
     `Attributes` 的 11 个常量 get 钩子（`Holder<Attribute>` → `Attribute`，`class_5134.field_23716..23726` 经 `Holder.comp_349()`）、
     `RangedAttribute.maxValue/minValue` 写钩子（宿主字段为 private final，`LegacyHooks` 用反射 `Field.setDouble` 写入），
     以及原有 `Mth.sqrt(D)F`、`ItemStack.getDisplayName()String`、`World.removeEntity`、`World.isBlockFullCube`、`Entity.getRandom`、`Entity.setFire`、
     `Entity.motionX/Y/Z` 读写、`Entity.x/y/z` 写、`Entity.random/Level.random`。
   - 字段读同时新增 `field-getters.tsv` 2 行：`RangedAttribute.maxValue:D → getMaxValue`、`minValue:D → getMinValue`。
   - `FabricLegacyMods.memberMapperFor`：字段有 put 钩子时**不**按普通宿主同名字段改名，让钩子预扫描能接管（否则 `memberName != null` 会跳过钩子）。
   - `FabricSelfCheck` 补 5 条钩子断言（共 15 条钩子断言）：`self-check: ok (14 translations + 2 fallbacks + 20 members + 3/2 field getters + 15 hook assertions, 33 hook rules)`。

2. **描述符级 `IForgeRegistryEntry$Impl → Object` 擦除**：`ClassFileRemapper.remap` 新增独立 `descriptorMapper` 重载（只作用于描述符/数组类名/声明描述符，原始类引用仍走 `classNameMapper`）。
   1.12.2 模组常把 `IForgeRegistryEntry.Impl` 当 helper 参数（EnchantmentDescriptions 的 `TooltipHandler.getModName`），而宿主 `Enchantment`（`class_1887`）并不继承 shim `Impl`，
   直接传参触发 `VerifyError`。描述符擦成 `Object` 后 `getModName(Object)` 通过校验；方法体内对 `Impl.getRegistryName` 的 `invokevirtual` 由 MCP 名钩子 `registryNameOf(Object)` 转静态调用（`instanceof shim IForgeRegistryEntry` 才取注册名，否则 null）。
   类头 `extends Impl` 的原始类引用不变，仍走 shim 实现。

3. **发现 / 版本 / 签名修复**：
   - `tools/compat/mojang_intermediary.py`：Yarn 无行且 obf 名不是混淆名时 intermediary 名取原名（`_kept_name`，正则 `[a-z]{1,3}\d{0,2}_?` 不误伤 Mojang `a_/b_/c_` 接口）；
     宿主表新增 `Component.getString → getString` 等行；`build_fabric.py` 的 `_intermediary_id` 对保留名只校验 owner。
   - `FabricLegacyMods.readLegacyMod`：`mcmod.info` 可缺 `mcversion`，由 manifest 版本前缀 / `pack.mcmeta` pack_format 兜底（`attributefix` 无 mcversion）；
     占位符（`${mcversion}`、`@version@` 等）按版本时代默认（`jump-over-fences` 的 `${mcversion}` → 1.12.2）。
   - 重映射 jar 跳过 `META-INF/*.SF|DSA|RSA|EC|SIG-*`：签名 jar（bad-mobs、enchdesc）改写类字节后不再报 `SHA-256 digest error`。
   - `SidedProxy` 空值回退 `当前类$ClientProxy/$ServerProxy`；`EventBus` 监听器扫描/调用 catch Throwable 并打印 `event bus: listener skipped` / `handler ... failed`；
     `FabricForgeLifecycle` 打印失败 cause 前 4 帧；`FabricSelfCheck` 输出 `type not loadable` 失败 cause。

4. **shim 补齐**：`Configuration.hasCategory`、6 参 `getFloat(category,key,default,min,max,comment)`；`FMLPreInitializationEvent.getModLog()` 返回 log4j Logger；
   `SimpleNetworkWrapper.registerMessage` 改为 1.12.2 真实 `void` 返回（同步改 `build_fabric.py` 内嵌 demo stub）；
   `net/minecraftforge/fml/common/registry/ForgeRegistries` 旧包名别名转发 `net.minecraftforge.registries.ForgeRegistries`（bad-mobs）；
   新事件类型 `PlayerEvent` / `PlayerInteractEvent` + `RightClickItem`（`getItemStack(): class_1799`、`getEntityPlayer(): class_1657`，Better Than Mending 监听类注册不再 skip）、`LivingEvent.LivingUpdateEvent`；
   新 compile-stubs：`class_1320`(Attribute)、`class_6880`(Holder)、`class_5134`(Attributes)、`class_1657`(Player)，以及 `class_1297/1309/1311/1799/1922/1937/1959/243/2561/2680/5819` 扩充。

5. **专用服务端的纯客户端模组降级**：`FabricForgeLifecycle` 在生命周期派发捕获 `NoClassDefFoundError/ClassNotFoundException`，缺失类是客户端专属宿主类
   （`class_310` Minecraft、`class_437` Screen、`class_638` ClientLevel、`class_3042` KeyBinding 或 `net.minecraft.client.*`）时记
   `forge lifecycle: <modid> (...): client-only on dedicated server, skipped at <phase> (missing ...; ran ...)` 并返回成功，不标记 FAILED。

6. **验收（真实 Fabric 1.21.1 与 1.21.11 专用服务端，14 个真实 1.12.2 Forge 模组全量同挂）**：两宿主均 `smoke test: ok`。
   - **完整生命周期通过 12/14**：ageing-spawners、ai-improvements、attributefix（`preInit`）、bad-mobs（`preInit>postInit`）、better-than-mending（`preInit>init>postInit`，`PlayerInteractEvent$RightClickItem` 监听器已注册）、
     clear-water、clumps、jump-over-fences（`preInit>init`）、map-tooltip（0 handler 通过）、mob-sunscreen、nopoison-regen（nmpr）、particle-culling。
   - **纯客户端 2/14 显式跳过（两宿主一致）**：enchdesc（`TooltipHandler.<clinit>` 取 `Minecraft.gameSettings.keyBindSneak` → missing `class_310`；修复了 VerifyError 后触到客户端边界）、
     letmedespawn（缺 Mixin 框架警告 GUI 的监听器签名触发 `GuiScreen`=class_437 缺失）。
   - `map-tooltip` 的 `Tooltip` 事件监听器在事件派发扫描时因客户端 `ClientLevel`(class_638) 被 skip（不拖垮服务端）；`type not loadable` 剩 5 条均为客户端类（`class_897` 粒子、`class_437`、`IRenderFactory`）或可选 CraftTweaker 依赖（`crafttweaker/IAction`）。
   - `smoke_server.py` 内置期望类数同步为 5921（新增手写行后规则数：5921 个单类规则身份、23236 别名）。
   - 未解决边界：宿主端真实客户端环境未实跑（纯客户端模组的工具提示/渲染未验证）；`EnchantmentDescriptions`/`LetMeDespawn` 需真实客户端才能继续；
     其他已删/改形成员仍需逐个钩子（`LookControl.hasWanted`、`EntityList.getKey`、`ItemMonsterPlacer.getEntityIdFromItem`、`ItemStack.hurtAndBreak` 旧签名、`BaseSpawner.getEntityId/getPos`、`IBlockState.getMaterial`、药水 API 等）。

## 1.12.2 修补（第八轮）：1.21.11 改形/被删成员钩子 + 宿主缺失类 shim

用指令级扫描器对比 1.21.1 / 1.21.11 的重映射产物，只处理真正的服务端缺口（客户端残留忽略），钩子规则 33 → **45**，自检断言 15 → **27**。

1. **宿主已删类的兼容 shim**：`net/minecraft/entity/EntityList`、`net/minecraft/world/level/material/Material` 放在 `fabric/src/main/java/net/minecraft/...`（纯 JDK 编译期 stub，永不 remap），由 `build_fabric.py` 的 `shim_whitelist` 打进两个宿主 jar（打包匹配修正为 `<shim>.class`，此前只匹配目录名漏包）。`Material` 保留 `WATER/LAVA/PORTAL` 及 SRG 常量别名 `field_151586_h/field_151587_i/field_151567_E`。
2. **经验球数值**：`ExperienceOrb.value` 字段 get/put 钩子 —— get 走 `method_5919`；put 优先反射 1.21.11 的 `method_66666(int)`（`setValue`），回退 1.21.1 的 `field_6159`。1.21.1 普通成员改名仍直连 `field_6159`，1.21.11 重映射产物已确认改写为 `LegacyHooks.experienceOrbValue/setExperienceOrbValue`。
3. **药水 API（`Potion` → `Holder<MobEffect>`）**：`PotionEffect.getPotion`、`LivingEntity.getActivePotionEffect/addPotionEffect/removePotionEffect` 走方法钩子，经 `BuiltInRegistries.MOB_EFFECT.wrapAsHolder` 互转；
   `new PotionEffect(Potion, ...)` 2/3/4/5 参构造器经扩展后的 `ConstructorRedirect`（返回值新增第三项 hostOwner）重定向到 `LegacyHooks.newPotionEffect`。
4. **附魔（数据驱动注册表，无静态入口）**：`EnchantmentHelper.getEnchantmentByLocation(String)` 用 `Unsafe.allocateInstance(class_1887)` 造代用对象并记请求名；`ItemEnchantmentLevel` 从 `ItemStack.getEnchantments()` 的 `ItemEnchantments` 键集按 `Holder.unwrapKey().location()` 匹配等级。
5. **其他改形成员**：`LookControl.hasWanted` 用 `WeakHashMap` 按实例保存布尔（AI Improvements）；`BlockState.getMaterial` 读 `getFluidState()` 映射到 `Material` shim 单例；`Biome.getMobs` 返回空表（Bad Mobs postInit）；`srg-canonical-extra.tsv` 增 `func_180305_b=getEnchantmentByLocation`、`func_184589_d=removeEffect`、`func_185904_a=getMaterial`。
6. **验收**：双宿主 `build_fabric.py` 自检通过（45 hook rules / 27 hook assertions；1.21.1 3 个 field getters，1.21.11 2 个），14 个真实 1.12.2 模组全量同挂 1.21.1 与 1.21.11 均 `smoke test: ok`（生命周期分布与第七轮一致）。

## 1.12.2 修补（第九轮）：Fapcraft 1.12.2 适配（真实 1.12.2 Forge 模组）

真实模组 `Fapcraft 1.12.2 v1.1.jar`（45 MB、1843 class、主类 `com.trolmastercard.sexmod.Main`、内置第二个 `@Mod` `geckolib3`）在 Fabric 1.21.1 与 1.21.11 专用服务端均完成注册与 Forge 生命周期：

1. **模组识别**：`mcmod.info` 的 `${mcversion}` 视为占位符，按 `MCMOD_INFO_ERA`=1.12.2 处理；日志 `served sexmod (fapcraft.jar, mcversion 1.12.2): 364/1843 classes remapped`。dedicated server 向 remapped jar 追加客户端占位桩，按 `host-surers`/`client-only-intermediary.txt` 生成正确继承链的最小 class。
2. **注册 / 构造链**：`ItemLegacyCtorShim` / `FireBlockLegacyCtorShim` / `FishingRodItemLegacyCtorShim` 解决 `Item id not set` / `Block id not set`；`Item.setCreativeTab/setTranslationKey/setMaxStackSize/setMaxDamage/addPropertyOverride`、`Block.setTranslationKey`、`setRegistryName/getRegistryName` 全部走 `LegacyHooks`。
3. **1.21.11 被删类折叠**：1.21.11 移除 `DirectionProperty`，类映射回退到 `EnumProperty`（`class_2754`，1.21.1 仍用 `class_2753`）；移除 `InteractionResultHolder`，提供同名 shim（构造器 `(class_1269,Object)` + `getResult/getObject` + `success/consume/pass/fail`）。
4. **Forge 1.12.2 生命周期 / 启动探测**：新增 `net/minecraft/launchwrapper/Launch` shim（`blackboard` 含 FML 环境开关）；`FMLCommonHandler.getMinecraftServerInstance()` 返回 Unsafe 分配的 `DedicatedServer`（`class_3176`，`isDedicatedServer()` 恒真），让 1.12.2 模组在 preInit/init/postInit 的 dedicated 探测不再 NPE。
5. **实体 / 音效 / 护甲**：新增 `mc-classes-extra.tsv` 两条覆盖（`EntityAIWatchClosest2→LookAtPlayerGoal`、`ItemArmor$ArmorMaterial→ArmorMaterial`）；`EntityDataAccessor.getSerializer`、`EntityDataSerializers.OPTIONAL_UUID`、`SoundEvent(ResourceLocation)` 工厂重定向、`SoundEvent.setRegistryName/getRegistryName`、`ArmorMaterials` 常量字段读取（兼容 1.21.1 Holder / 1.21.11 直值）全部接通。
6. **事件类型 shim 全量补齐**：新增 Forge 1.12.2 事件类 30 余个（`LivingAttack/Death/Hurt/Damage/Heal/SpawnEvent.CheckSpawn`、`PlayerInteractEvent` 各子类、`AttackEntityEvent`、`PlayerSleepInBedEvent`、`PlayerWakeUpEvent`、`WorldEvent.Load/Save/Unload`、`BlockEvent.PlaceEvent`、`EntityMountEvent`、`ProjectileImpactEvent.Arrow`、`LootTableLoadEvent`、`GetCollisionBoxesEvent`、`PlayerEvent.PlayerLoggedIn/Out/Respawn/ChangedDimensionEvent`、`InputEvent.KeyInputEvent`、客户端事件 `ModelRegistryEvent`、`RenderWorldLastEvent`、`ClientChatEvent`、`RenderPlayerEvent.Pre`、`RenderGameOverlayEvent.Pre`、`RenderHandEvent`、`GuiScreenEvent.InitGuiEvent/ActionPerformedEvent`、`PlayerSPPushOutOfBlocksEvent` 等），并新增 `IChunkGenerator` shim。`sexmod` 的事件监听器不再出现 `listener skipped`。
7. **验收**：
   - 双宿主构建自检通过：`81 hook rules / 27 hook assertions`（1.21.1 field getters 3、1.21.11 field getters 2）。
   - 双宿主冒烟：`java -jar` Fabric 1.21.1 / 1.21.11 专用服务端 + `fapcraft.jar` 均 `smoke test: ok`；`forge lifecycle: sexmod ... preInit>init>postInit>serverStarting (6 handlers, 1 proxy fields, 1 instance fields on SERVER)`、`geckolib3 ... preInit>init`，服务端正常完成世界加载并监听端口。
   - 未解决边界：Fapcraft 的纯客户端类（`GuiComponent`、`GeoLayerRenderer`/`GeoArmorItem` 等客户端渲染/ArmorItem 改版）在专用服务端不做加载；真实游戏内交互/事件派发（当前事件类型只保证注册，未桥接 Fabric 事件到 Forge 事件）未验证。

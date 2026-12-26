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
- **② 规范名 → 加载器名字**：`HostBinding`。每个宿主一个实现；今天有 NeoForge 1.21.1（`neoForge1211`）和
  Fabric 1.21.1（`fabric1211`，独立模组 `fabric-1.21.1/`，preLaunch 入口）两个。
- **加载时机**：NeoForge 端在 `LegacyModLocator.findCandidates(...)` 开头调用 `TranslationLayer.load()`（游戏加载、
  模组发现之前）；Fabric 端在 `Fabric1211PreLaunch.onPreLaunch()` 里调 `Fabric1211TranslationLayer.load()`。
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
| `HostBinding.java` | 第二段：规范名 → 加载器名字；`neoForge1211(Redirects)` 与 `fabric1211(Map)`（规范名查 1.21.1 Mojang→intermediary 表）两个实现 |
| `TranslationLayer.java` | 加载期入口：`load()`（DCL，线程安全）/ `loaded()` / `translate(版本, 类名)` / `canonical(版本, 类名)`；`build(Sources, HostBinding)` 给其他宿主（Fabric）用 |
| `RuleSelfCheck.java` | 自检 main：打印身份/别名统计，跑 11 条翻译用例 + canonical 腿，失败退出码 1 |

对既有代码只动一行：`LegacyModLocator.findCandidates(...)` 开头加 `TranslationLayer.load();`。
**没有**改动 `LegacyRemapper` 等翻译 pass（Slice 2 才接）。

Fabric 1.21.1 模组（`fabric-1.21.1/` + `tools/fabric-1.21.1/build_fabric.py` + `smoke_server.py`）：

```
Fabric Loader → preLaunch 入口 Fabric1211PreLaunch.onPreLaunch()
             → Fabric1211TranslationLayer.load()
                  ClassRuleSources.loadAll() → SingleClassRule（与 NeoForge 同一份）
                  HostBinding.fabric1211(Fabric1211Names.load())   ← jar 内 1.21.1-intermediary.tsv（构建时生成）
             → Fabric1211LegacyMods.serveAll(gameDir, layer)        ← 翻译管线（类名）
                  mods/ 里带 mcmod.info、无 fabric.mod.json 的 jar → 读 mcversion（源版本）
                  ClassFileRemapper：常量池类引用 / 描述符 走 layer.translate(mcversion, 类名)
                  写 .legacyconnector-fabric/remapped/<jar>-<mcversion>-remapped.jar
                  FabricLauncher.addToClassPath(jar) + Knot.addUrlFwd(url) → 挂上游戏类加载器
Fabric Loader → main 入口 Fabric1211Mod.onInitialize()               ← 打印服务结果
             → Fabric1211ForgeLifecycle.run(gameDir, served)         ← 找 @Mod 类：无参构造 → @Mod.EventHandler(preInit>init>postInit)
                                                                        （事件对象/ModMetadata：net.minecraftforge.fml.common 最小 shim）
             → probe.txt 自测
```

| 文件 | 职责 |
|---|---|
| `fabric-1.21.1/src/main/resources/fabric.mod.json` | id `legacyconnector-fabric`，`entrypoints.preLaunch` + `main`，`minecraft ~1.21.1`，`java >=21` |
| `fabric-1.21.1/src/main/java/.../fabric/Fabric1211PreLaunch.java` | `PreLaunchEntrypoint.onPreLaunch()`：加载翻译层、调 `Fabric1211LegacyMods.serveAll` |
| `fabric-1.21.1/src/main/java/.../fabric/Fabric1211TranslationLayer.java` | 用 Fabric 绑定构建 `TranslationLayer`，单例（DCL） |
| `fabric-1.21.1/src/main/java/.../fabric/Fabric1211Names.java` | 读 `legacyconnector/fabric/1.21.1-intermediary.tsv`（8,262 个类） |
| `fabric-1.21.1/src/main/java/.../fabric/Fabric1211LegacyMods.java` | legacy Forge 模组发现（`mcmod.info` 的 `mcversion`）、重映射 jar、挂 Knot 类加载器 |
| `fabric-1.21.1/src/main/java/.../fabric/ClassFileRemapper.java` | 纯 Java 类文件常量池重写：`CONSTANT_Class` 名、`NameAndType`/`MethodType` 描述符；无 ASM |
| `fabric-1.21.1/src/main/java/.../fabric/Fabric1211Mod.java` | `ModInitializer`：打印服务的 legacy 模组、跑 Forge 生命周期、跑 `META-INF/legacyconnector/probe.txt` 自测行 |
| `fabric-1.21.1/src/main/java/.../fabric/Fabric1211ForgeLifecycle.java` | 找服务过的 legacy jar 里的 `@Mod` 类：无参构造实例，按 Forge 顺序调 `@Mod.EventHandler`（preInit / init / postInit） |
| `fabric-1.21.1/src/main/java/net/minecraftforge/fml/common/Mod.java`、`ModMetadata.java`、`event/FML*.java` | Forge 1.12.2 最小 shim：`@Mod`（含 `@EventHandler`）、`ModMetadata`、三个生命周期事件 |
| `fabric-1.21.1/src/main/java/net/minecraftforge/common/MinecraftForge.java`、`fml/common/eventhandler/{Event,EventBus,SubscribeEvent,Cancelable}.java` | 最小主事件总线 shim：`EVENT_BUS.register/unregister/post` + `@SubscribeEvent`；`Event` 取消/结果、`@Cancelable` |
| `fabric-1.21.1/src/main/java/.../fabric/Fabric1211SelfCheck.java` | 无头自检（11 条翻译 + 3 条回退） |
| `tools/fabric-1.21.1/build_fabric.py` | 下载 → 生成 Mojang→intermediary 表 → 编译 → 打 jar → 自检 → 演示 legacy mod jar |
| `tools/fabric-1.21.1/smoke_server.py` | 真实 Fabric 1.21.1 服务端冒烟测试（官方服务端安装器 + 离线平坦世界） |

## 6. 验证（做了什么、没做什么）

- **做了**：JDK 21 `javac -Xlint:all` 独立编译 `LegacyVersion` + `rule/*`：零错误零告警；运行 `RuleSelfCheck`：
  `single class rule: 4883 classes (439 modern era, 4444 legacy era), 20758 aliases` + `rule self-check: ok`。
  复现：
  ```
  javac -d out loader/src/main/java/org/kylebeep/legacyconnector/loader/LegacyVersion.java \
        loader/src/main/java/org/kylebeep/legacyconnector/loader/rule/*.java
  java -cp out:loader/src/main/resources org.kylebeep.legacyconnector.loader.rule.RuleSelfCheck
  ```
- **做了（Fabric 1.21.1）**：`python3 tools/fabric-1.21.1/build_fabric.py` 通过：8,262 个类的
  `1.21.1 Mojang → intermediary` 表（Mojang client mappings 与 Yarn 1.21.1+build.3 mergedv2 按 official 名连接，无冲突）；
  对 fabric-loader 0.20.1 API 编译通过；产出 976 KiB 的 `legacyconnector-fabric-1.21.1-0.1.0.jar`；jar 内
  `Fabric1211SelfCheck: ok (11 translations + 3 fallbacks)`（如 1.21.1/1.20.1/1.13.2 `Block` → `net/minecraft/class_2248`，
  1.15.2 `Language` → `class_1077`，1.20.1 `BufferBuilder` → `class_287`；1.6.4 `Icon` → 规范名 `net/minecraft/util/IIcon` 回退；
  1.12.2 `net/minecraft/block/Block` 规则断点保持原名）；把 fabric-loader jar 放进 classpath 时 `Fabric1211PreLaunch`
  是 `PreLaunchEntrypoint` 实例，`onPreLaunch()` 正常执行并打印 4883 类 / 20758 别名统计。
- **做了（Fabric 1.21.1 翻译管线 + 真服务端实跑，2026-12-26）**：`python3 tools/fabric-1.21.1/smoke_server.py`
  起真实 Fabric Loader 0.20.1 + MC 1.21.1 专用服务端（离线、平坦世界），`mods/` 放本模组 + 两个演示 legacy mod：
  - 1.20.1 演示（`Block`）→ `[legacyconnector-fabric] served legacydemoblock ... 1/1 classes remapped [on Knot classpath]`，
    探针 `demo.LegacyProbe#blockClassName -> net.minecraft.class_2248`；
  - 1.15.2 演示（`net/minecraft/world/item/UseOnContext`，1.16.5 改名 `world/item/context/UseOnContext`）→
    `served legacydemocontext ... 1/1 classes remapped [on Knot classpath]`，探针
    `demo.old.OldContextProbe#contextClassName -> net.minecraft.class_1838`；
  - 服务端 `Done (1.308s)!`；重映射后常量池 `#7 = Class #22 // net/minecraft/class_2248`、`ldc #7`。
  - 1.12.2 Forge 风格演示（`@Mod(modid="forgedemo", mcversion="1.12.2")` + 3 个 `@Mod.EventHandler`）→ `forge lifecycle: forgedemo (demo.forgedemo.LegacyForgeDemo, version 1.2, mcversion 1.12.2): preInit>init>postInit (3 handlers)`，探针 `demo.forgedemo.LegacyForgeDemo#report -> modid=forgedemo lifecycle=preInit(Legacy Forge Demo)>init>postInit config=forgedemo.cfg bus=hello-bus`
    （preInit 里 `MinecraftForge.EVENT_BUS.register(this)`，init 里 `post(new PingEvent("hello-bus"))`，`@SubscribeEvent` 收到 → 最小主事件总线 shim 通过）。
  注意：成员名（SRG/MCP）未接；Forge API 只有最小生命周期 shim（无事件总线 / 注册表 / 网络 / sided proxy）；1.12.2 → 1.13.2 类名别名边界仍缺，所以完整 1.12.2 Forge 模组还不能在 Fabric 上跑。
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
- `Fabric1211ForgeLifecycle.run`：先在 `MinecraftForge.EVENT_BUS` 注册所有 `@Mod.EventBusSubscriber` 类（在 `@Mod` 实例之前），
  再对每个 `@Mod` 类注入 `@SidedProxy` 字段（`FMLCommonHandler.instance().getSide()` 为 SERVER 时用 `serverSide`），
  然后 preInit → init → postInit。
- 真实 Fabric 1.21.1 服务端实跑：`forge lifecycle: forgedemo ... (3 handlers, 1 proxy fields on SERVER)`、
  `report -> ... proxy=server-proxy side=SERVER watcher=sub:hello-bus`、`forge event bus: 1 @Mod.EventBusSubscriber class(es) registered`。

## Fabric 1.21.1 成员名翻译（SRG func_/field_ → Mojang → intermediary）

类名一段只改类引用与描述符里的类名；这一步补上**成员名**一段，让 1.12.2 Forge 模组的方法/字段调用在 Fabric 1.21.1 上真正解析到 intermediary 名。仍是两条腿、各一张表：

| 表 | 资源位置 | 键 → 值 | 来源 |
|---|---|---|---|
| SRG → Mojang 成员名 | `legacyconnector/forward/1.12.2/srg-mojang.tsv`（提交，29,537 行） | `func_77973_b` → `getItem` | `tools/compat/srg_mojang.py`：MCPConfig 1.14.4 `joined.tsrg` + Mojang 1.14.4 `client.txt` 按 obf owner/name/desc 连接 |
| Mojang → intermediary 成员名 | `legacyconnector/fabric/1.21.1-intermediary-members.tsv`（构建期生成，62,538 行） | `net/minecraft/world/item/ItemStack\|getItem\|()L...Item;` → `method_7909` | `tools/compat/mojang_intermediary.py`：Mojang 1.21.1 `client.txt` + Yarn 1.21.1 mergedv2 按 obf owner/name/desc 连接 |

- `ClassFileRemapper` 增加 owner 感知的成员名改写：`Fieldref`/`Methodref`/`InterfaceMethodref` 的 `NameAndType`
  被多个 owner 共享时**按引用复制**（不原地改共享项）；`InvokeDynamic` 与 `Signature` 仍不改。
- `Fabric1211Members.remapMember(sourceVer, owner, name, desc)`：先 `owner/desc` 走 `layer.canonical` 规范到 1.21.1 Mojang，
  再 `SRG 名 → Mojang 名`（冲突 id 用 `id@canonicalOwner` 行）、`Mojang owner|name|desc → intermediary 名`。
- 自检新增 3 项：`getItem`（`func_77973_b` → `method_7909`）、`floor`（`func_76128_c` → `method_15357`）、
  `count`（`field_77994_a` → `field_8031`）。
- 真实 Fabric 1.21.1 服务端实跑：1.12.2 演示调用 `MathHelper.func_76128_c(2.9)`，重映射为
  `net/minecraft/class_3532.method_15357` 后实际执行，probe 返回 `floor(2.9)=2`。

**已知边界**：第一条腿给出的是 1.14.4 Mojang 名，所以 1.14.4 之后 Mojang 改名的成员（少数）仍按旧名解析、
保持不翻译；1.14.4 → 1.21.1 成员改名链与那约 799 个 1.12.2 有、1.14.4 已删的类同属后续工作。

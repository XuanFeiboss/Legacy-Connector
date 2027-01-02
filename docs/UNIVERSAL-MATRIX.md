# 全版本互操作矩阵（all-to-all）· 设计草案

> Fork 专用文档，配套 `docs/ROADMAP-1.7-26.3.md`。基线 `82fc3ef`，2026-12-24。
> 口径：**任意宿主版本 h 都能加载任意源版本 s 的模组**（h ≠ s）——不是只往最新宿主上兼容旧模组。
> 2026-12-25：§3 的双 hub 草案作废，改为**加载期翻译层 · 单一类规则**（细则见 `docs/TRANSLATION-LAYER.md`）；§5 同步改写。

## 1. 节点：37 个（23 legacy + 14 modern）

- **legacy**（`LegacyVersion` 枚举里的 23 个）：
  b1.7.3 · 1.0 · 1.1 · 1.2.5 · 1.3.2 · 1.4.7 · 1.5.2 · 1.6.4 · 1.7.2 · 1.7.10 · 1.8.9 · 1.9.4 · 1.10.2 · 1.11.2 · 1.12.2 · 1.13.2 · 1.14.4 · 1.15.2 · 1.16.5 · 1.17.1 · 1.18.2 · 1.19.2 · 1.20.1
- **modern**（NeoForge host 序列，`maven.creeperhost.net` metadata）：
  1.21.1 · 1.21.2 · 1.21.3 · 1.21.4 · 1.21.5 · 1.21.6 · 1.21.7 · 1.21.8 · 1.21.9 · 1.21.10 · 1.21.11 · 26.1 · 26.2 · 26.3

37 × 37 = 1,369 格，去掉 37 条对角线 = **1,332 格非平凡**。
现在有非-`untested` 状态的只有 `host=1.21.1` 这一列（README 的成熟度）。

## 2. 为什么不能"逐格做"

1,332 个有序对；逐对写就是 1,332 份适配，推不动。
能扩展的形态只有 **hub（中心）**：每加一个节点只增 O(1) 条边（node ↔ hub）。
用 hub 之后"全版本互操作" ≈ 37 个源侧 adapter + 37 个宿主侧 backend，而不是 1,332。

## 3. 单一类规则翻译层（2026-12-25 定，取代原双 hub 草案）

### 3.1 一句话

**所有版本的类名规则归成一张表**：每个类只有一个**规范名**（canonical），各版本里的写法都是它的**别名**。
加载游戏时（`LegacyModLocator.findCandidates` 开头）调 `TranslationLayer.load()` 把这表建成不可变的
`SingleClassRule`，之后只读。翻译永远是两步：

```
(源版本 s, 类名)  ──① 别名 / 恒等──▶  规范名 canonical  ──② 宿主绑定 HostBinding──▶  当前模组加载器认得的名字
```

- ① `SingleClassRule`：宿主无关；`canonicalOf(s, name)`，没有规则行的类 = 恒等别名。（第八轮：1.21.11 改形/被删成员补 12 条钩子规则至 45 条，宿主缺失的 `EntityList`/`Material` 做成只随 jar 打包的兼容 shim，双宿主 14 个真实 1.12.2 模组冒烟通过。）
- ② `HostBinding`：每个**模组加载器**一个实现；今天有 `neoForge1211`（规范名原样 / legacy shim 槽 / redirect）和
  `fabric(Map)`（规范名查 jar 内宿主版的 canonical 1.21.1 → intermediary 表；独立 Fabric 模组 `fabric/`，preLaunch 加载）。
  Fabric 是**多宿主**的同一份源码：`fabric/hosts/<mc>/fabric.mod.json` + `build_fabric.py --mc <mc>` 出
  `legacyconnector-fabric-1.21.1-0.1.0.jar` 与 `legacyconnector-fabric-1.21.11-0.1.0.jar`；宿主表由 1.21.1 canonical 表按
  宿主版 Yarn 的 intermediary 宇宙过滤（第五轮修掉生成器单趟解析丢行后：canonical 成员 84,487；1.21.11：类 7,710/8,262、成员 70,131/84,487 存活；成员查不到时沿 8,262 行 `host-supers.tsv`（服务端 + 客户端 jar，含客户端类）的 canonical 超类/接口链回溯；字段读可经 `field-getters.tsv` 改调同型 getter（`posX→getX()`、`dead→isRemoved()`），模组类自己声明且覆写宿主方法的 SRG 方法改名为宿主名；`srg-canonical.tsv` 40,387 行 + 8 行手写补丁 `srg-canonical-extra.tsv`）。管线已接通：发现旧版 Forge 模组 →
  常量池重写（类名 + 成员名：SRG → canonical 1.21.1 → 宿主 intermediary，1.12.2 成员经 1.16.5/1.14.4 双路线拿到 1.21.1 名；1.12.2 类表 2,443 行含 69 个验证过 1.14.4 类宇宙的内部类推导）→ 挂 Knot 类路径；Forge 1.12.2 shim 含 `@Mod` 生命周期（preInit>init>postInit>loadComplete>serverStarting）、事件总线（`EventBus implements IEventBus`）、`@SidedProxy`、`@Mod.Instance`、`Loader`（含模组列表）、`Configuration`、
  注册表（`net.minecraftforge.registries.IForgeRegistry` 真实包名 + 旧包名别名，签名按 1.12.2 原样用 `ResourceLocation`：`getRegistryName/setRegistryName/getValue/containsKey/getKey`，编译期用 `fabric/compile-stubs` 的 `class_2960` stub）/ 网络（内存级）、`FMLLog`（log4j2，编译期依赖）、`Constants.NBT`、`ForgeVersion`、`ForgeModContainer`、`RegistryEvent`、`TickEvent`、`ModContainer`。`ClassFileRemapper` 另外改写类自身 field/method 描述符，并对 `new ResourceLocation(String,String)` / `new ResourceLocation(String)` 做构造器→静态工厂重定向（`method_60655` / `method_60654`，等长字节码改写；三元/分支参数也支持，同步改写 `StackMapTable` 帧并重建 `Code` 属性）；生命周期事件补 `FMLStateEvent.getSide()` 与 `FMLPreInitializationEvent.getSourceFile()`。真实 Fabric **1.21.1** 与 **1.21.11** 专用服务端冒烟均 18 项全过（含 ResourceLocation 构造/查找 `value=ok`、分支参数 `branch=ok`、`evside=SERVER,src=...`）；另有真实 1.12.2 Forge 模组 **AI Improvements 0.0.1b3** 与 **Ageing Spawners 1.0.0** 在两宿主真服务端通过验收（`preInit>init>postInit`；写出 `config/bbm/AI_Improvements.cfg`；`@Config`/`LivingSpawnEvent`/`BlockEvent` 订阅签名解析通过）。 第七轮再加**钩子重定向**（`ClassFileRemapper.HookRedirect`，33 条方法/字段规则，`invokeinterface` 也等长改写为 `invokestatic+nop nop`）与描述符级 `IForgeRegistryEntry$Impl→Object` 擦除；**14 个真实 1.12.2 Forge 模组**（Ageing Spawners、AI Improvements、AttributeFix、Bad Mobs、Better Than Mending、Clear Water、Clumps、Enchantment Descriptions、Jump Over Fences、Let Me Despawn、Map Tooltip、Mob Sunscreen、NoPoisonRegen、Particle Culling）在 **Fabric 1.21.1 与 1.21.11** 专用服务端全量同挂 `smoke test: ok`：12 个完整通过生命周期，2 个纯客户端（Enchantment Descriptions 需 `Minecraft` class_310、Let Me Despawn 缺 Mixin 警告 GUI 需 `Screen`=class_437）显式按 `client-only on dedicated server, skipped at preInit` 降级；自检 `33 hook rules / 15 hook assertions`。
- 第九轮（Fapcraft 1.12.2 适配）：真实 1.12.2 Forge 模组 `Fapcraft 1.12.2 v1.1.jar`（`sexmod` + `geckolib3`）在 Fabric **1.21.1** 与 **1.21.11** 专用服务端均完成生命周期（`sexmod: preInit>init>postInit>serverStarting`），自检 `81 hook rules / 27 hook assertions`；新增 `DirectionProperty→EnumProperty` 回退、`InteractionResultHolder` shim、`launchwrapper/Launch`、注册/护甲材料钩子与 30+ Forge 事件类型 shim。
- 细则（数据模型、4 条宿主规则、归一表、验证）：`docs/TRANSLATION-LAYER.md`。

### 3.2 原双 hub 去哪了

| 原概念 | 现在是什么 |
|---|---|
| Hub-1 legacy API shim（23 源 adapter + 1.21.1 backend） | `HostBinding` 的 legacy 分支：legacy 身份 → `<源版本 family 的 link 前缀>/<类在 family 版本的名字>`，如 `legacyconnector/v1_7_10/net/minecraft/util/IIcon`；shim/synth 本体不变 |
| Hub-2 相邻版本迁移链（13 条边，要顺次执行） | 别名行：`forward/<v>/mc-classes.tsv` 每行 `(旧, 新)` = 一条 `rename(v, 旧, next, 新)`；链式传递由并查集一次算完 |
| 源 adapter 的类改名表（notch/flat/class-renames） | 别名行：`notch.txt` 的 `C` 行、`flat-names.tsv`、`class-renames.tsv` 全部归成 `rename` |
| 1.13.2+ 的 stand-in / `migrate` 类 | `redirect` 行：目标在 `org/kylebeep/legacyconnector/` 的行不是改名，是"宿主由这个层类顶替" |

**加一个新版本 = 加它的别名行；加一个新宿主 = 加一个 `HostBinding` 实现。** 没有逐格代码，也没有 13 条边要顺次执行。
实测数据（2026-12-25，`RuleSelfCheck`）：12,074 rename + 572 redirect → **4,883 个身份 / 20,758 个别名**（439 modern / 4,444 legacy）。

## 4. 状态矩阵怎么记

后续生成 `docs/data/universal-matrix.tsv`，每行 `host<TAB>source<TAB>status<TAB>notes`。状态词表：

| 状态 | 含义 |
|---|---|
| `native` | 同版本（Forge/NeoForge 原生加载） |
| `beta` / `alpha` / `groundwork` | host 1.21.1 × legacy 源：README 的成熟度 |
| `works` / `loads` / `partial` / `broken` | 有实测结果的其他格 |
| `untested` | 没测过（现在除 host=1.21.1 一列外全是这个） |

## 5. 先后顺序（按依赖）

1. **Slice 1 — 翻译层内核（2026-12-25 已落）**：`loader/.../loader/rule/` 6 个文件（`RuleVersions` / `SingleClassRule` / `ClassRuleSources` / `HostBinding` / `TranslationLayer` / `RuleSelfCheck`）+ `LegacyModLocator` 1 行接线 `TranslationLayer.load()`；独立 javac + 自检 ok。**还没接进翻译 pass**。
2. **Slice 2 — 接入翻译管线**：`LegacyRemapper` / `Forge1201Transformer` 的类名解析改查 `TranslationLayer`（先影子比对现有 `ForwardRenames` / `mc-classes` 结果，不一致列清单），一致后删重复表。需要 ≥8 GB 的机器跑通 gate（Phase 0）。
3. **Slice 3 — 宿主绑定**：`HostBinding` 的 1.21.2 → 26.3 实现（每个宿主一个；名字空间 + 该宿主的 redirect 表）；老宿主反向 binding（1.7.10 宿主跑 1.12.2 模组）单独立项。
4. **Slice 4 — 别名表回填**：1.12.2 → 1.13.2 边界表（现在缺：1.12.2 名字自成 legacy 身份 → 落 v1_12_2 shim 槽，与今天一致）、1.7.10 → 1.8.9、Beta `official-named.tsv`、`neighbour.tsv`；生成脚本直接产别名行。
5. **源侧成熟度**（Phase 4–5，推到 Beta）照旧；现代模组源（1.21.2–26.3）= 补别名行（Slice 4）+ 宿主 binding（Slice 3）。

每一条缺口都按 "先量（`tools/dev/host_symbol_diff.py`、`RuleSelfCheck` 的未命中统计）→ 再补表" 推进；除 1.21.4/1.21.5/1.21.8/1.21.11 外符号差仍是未知量。
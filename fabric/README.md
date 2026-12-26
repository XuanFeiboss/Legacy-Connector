# Legacy Connector · Fabric（1.21.1 / 1.21.11 及后续宿主）

Minecraft **Fabric** 模组形态：把加载期翻译层（单一类规则）接到 Fabric 运行时，并在 `preLaunch` 跑通
"发现旧版本 Forge 模组 → 类名 + 成员名重映射 → 挂进 Knot 类加载器"，游戏 `main` 阶段再跑 Forge 1.12.2 的 `@Mod` 生命周期。

**一份源码，按宿主 Minecraft 版本出 jar**：`fabric/src/main/java` 共享；`fabric/hosts/<mc>/fabric.mod.json` 是每宿主元数据；
`tools/fabric/build_fabric.py --mc <mc>` 构建。

| 宿主 MC | 产物 | 模组版本 | 真实服务端冒烟 |
|---|---|---|---|
| 1.21.1 | `fabric/build/legacyconnector-fabric-1.21.1-0.1.0.jar` | `1.21.1-0.1.0` | 18 项全过 |
| 1.21.11 | `fabric/build/legacyconnector-fabric-1.21.11-0.1.0.jar` | `1.21.11-0.1.0` | 18 项全过 |

```
(源版本, 写出的类名) ──① 单一类规则 SingleClassRule──▶ 规范名（1.21.1 Mojang 名）──② Fabric 宿主绑定──▶ 宿主 intermediary 名
```

- **① 第一段**：与 NeoForge 版同一份规则代码（`loader/.../loader/rule/`）和同一批类表（`legacy/.../notch.txt`、`forward/.../class-renames.tsv`、`mc-classes.tsv` 等）。
- **② 第二段**：`HostBinding.fabric(Map)` —— 规范名查 jar 内**宿主版** `legacyconnector/fabric/host-intermediary.tsv`（canonical 1.21.1 Mojang → 宿主 intermediary），
  得到 Fabric 生产环境认的名字（`net/minecraft/world/level/block/Block` → `net/minecraft/class_2248`）；表里没有的名字（模组自己的类、库、宿主已删的类）原样返回。
- **为什么一份源码通吃**：intermediary 名（`class_*` / `method_*` / `field_*`）是 Fabric 生产环境里**跨 MC 版本稳定**的身份。
  canonical 名空间固定为 1.21.1 Mojang 名，宿主差异全部落在构建期生成的两张表 + `host.txt` 上。
- **加载时机**：Fabric `preLaunch` 入口（`FabricPreLaunch.onPreLaunch()`，在游戏类被读取之前），一次建好 `TranslationLayer`，之后只读。

## 宿主表（构建期按宿主过滤）

| jar 内资源 | 内容 | 1.21.1 宿主 | 1.21.11 宿主 |
|---|---|---|---|
| `legacyconnector/fabric/host-intermediary.tsv` | canonical 类名 → 宿主 intermediary 类名 | 8,262 行（全保留） | 7,710 行（丢 552 个 1.21.11 已不存在的类） |
| `legacyconnector/fabric/host-intermediary-members.tsv` | canonical `owner\|name\|desc` → 宿主 intermediary 成员名 | 62,538 行（全保留） | 53,382 行（2,404 条 owner 类已删、6,752 条成员消失/改形） |
| `legacyconnector/fabric/host.txt` | 宿主 MC 版本（日志/自检读它） | `1.21.1` | `1.21.11` |
| `legacyconnector/forward/1.12.2/srg-canonical.tsv`（提交在 `loader/.../resources`） | SRG id → **canonical 1.21.1** Mojang 成员名（含 `srg@canonicalOwner` 消歧行） | 35,290 行 | 同左（再经宿主成员表过滤） |

`srg-canonical.tsv` 由 `tools/compat/srg_canonical.py` 生成（输入：MCPConfig 1.16.5 + intermediary-1.16.5-v2、MCPConfig 1.14.4 + intermediary-1.14.4-v2、Mojang 1.21.1 `client.txt`、Yarn 1.21.1 mergedv2、旧 `srg-mojang.tsv` 回退）：

```
SRG id ──1.16.5 joined.tsrg──▶ obf 成员 ──intermediary-1.16.5-v2──▶ interOwner|interName|interDesc
       └─1.14.4 路线（同样两步，补 1.14.4 才有的 id）─┘                    │
                                                                   Mojang 1.21.1 client.txt + Yarn 1.21.1 mergedv2（按 obf 对齐）
                                                                           ▼
                                              canonical 1.21.1 owner|name|descriptor（取 name 列）
```

- 35,290 行里 21,640 个 SRG id 由双路线解析到 canonical 1.21.1 名（相对 1.14.4 路线多 6,126 个 id、811 个真实改名，
  如 `func_70093_af isSneaking→isShiftKeyDown`、`func_77639_j getMaxStackSize→getDefaultMaxStackSize`、
  `func_70685_l canSee→hasLineOfSight`、`field_150349_c GRASS→SHORT_GRASS`）；其余 13,341 行沿用 `srg-mojang.tsv` 的 1.14.4 名。
- 一个 SRG id 是全局键（按 obf 名 + 描述符分配），可能同时指多个类的成员：这类 id 写出 `id@canonicalOwner` 消歧行（92 个冲突 id），
  bare 行优先保留 1.14.4 旧名；同一 owner 内仍歧义的（如 `field_77170_d` = `LevelSettings.hardcore`/`allowCommands`）只留 bare 行。

过滤规则（`tools/fabric/build_fabric.py`）：
1. 先建 canonical 表（Mojang 1.21.1 `client.txt` + Yarn 1.21.1 mergedv2）：类 8,262、成员 62,538。
2. 取宿主版 Yarn mergedv2 的 intermediary 宇宙：类集合 + `interOwner|interName|interDesc` 成员集合
   （tiny 成员行的描述符是 official 命名空间，先经该版 tiny 的 official→intermediary 类表改写）。
3. 类行保留条件：intermediary 类名仍在宿主类集合里；成员行保留条件：`interOwner|interName|interDesc` 仍在宿主成员集合里
   （`interOwner`/`interDesc` 由 canonical 类表把 canonical owner/desc 改写成 intermediary 得到）。
4. 被丢的行运行时查不到 → 回退原名（不猜）。

## 翻译管线（preLaunch → main）

`FabricPreLaunch.onPreLaunch()`：

1. `FabricTranslationLayer.load()`：建 `TranslationLayer`（规则 + Fabric 宿主绑定）。
2. `FabricLegacyMods.serveAll(gameDir, layer)`：
   - **发现**：扫 `mods/` 下的 jar，有 `mcmod.info` 且没有 `fabric.mod.json` 的算 legacy Forge 模组，从 `mcmod.info` 读 `mcversion`（如 `1.12.2`、`1.15.2`、`1.20.1`）；版本不在单一规则版本序（`RuleVersions`）里的跳过并打日志。
   - **重映射**：`ClassFileRemapper`（纯 Java、无 ASM）改写每个 `.class` 的常量池：
     - 类：`CONSTANT_Class` 名字、`CONSTANT_NameAndType` / `CONSTANT_MethodType` 描述符全部走 `layer.translate(mcversion, 类名)`；类自己的 `this_class` 不动；
     - 成员：`Fieldref` / `Methodref` / `InterfaceMethodref` 的 owner 先规范成 canonical，`FabricHostMembers.remapMember(mcversion, owner, name, desc)` 查
       `SRG 名 → canonical 1.21.1 Mojang 名`（`func_*`/`field_*`，冲突 id 用 `id@canonicalOwner` 行）→ `canonical owner|canonical 名|canonical desc` → 宿主 intermediary 成员名；
       命中时**按引用复制**一个 `NameAndType`（不原地改共享项）。`InvokeDynamic` 与 `Signature` 不改。
     - **自身描述符**：类自己的 `field_info` / `method_info` 的 `descriptor_index` 也改（它不在 `NameAndType` 里，早先漏改会让 remapped 类签名仍写着 `Lnet/minecraft/util/ResourceLocation;` → `NoClassDefFoundError`）；做法是把新描述符追加成 `CONSTANT_Utf8` 并就地改 `descriptor_index`。
     - **构造器 → 静态工厂重定向**（`ConstructorRedirect`）：1.21 的 `ResourceLocation` 构造器是 `private`（`(String,String)` / `(String)` 都算），直接 `new` 会 `IllegalAccessError`；重映射器把
       `new X; dup; args; invokespecial X.<init>` 改成 `nop nop nop; nop; args; invokestatic 工厂`（字节长度不变，分支偏移 / 行号 / 异常表都不变），
       工厂是宿主同名成员：`method_60655(String,String)`（`fromNamespaceAndPath`）与 `method_60654(String)`（`parse`），1.21.1 与 1.21.11 上同名。
       **分支参数也支持**（`new ResourceLocation(cond ? "a" : "b", flag ? "x" : "y")`）：`findRedirectSites` 从 `new` 之后做前向抽象走查
       （条件跳转 / `goto` / `tableswitch` / `lookupswitch` 都跟，回边、另一个 `new`、return/throw、`jsr`、别的 `<init>` 调用则放弃该点；
       参数里的 private 实例方法调用 `invokespecial` 不算构造器，继续走），找到配对的 `invokespecial X.<init>` 后记下整段参数区；
       `patchStackMapTable` 把参数区内的栈图帧里那串 `uninitialized(newPc)`（`dup` 时 2 个）摘掉（`full_frame` 重写成去掉后的 `full_frame`、
       `same_locals_1_stack_item` 的单项就是它时降成 `same_frame`），栈图变长时按结构重建 tail（`rewriteRedirectedConstructors` → `rewriteCode`）。
       其它属性（`LineNumberTable` / `LocalVariableTable` / 异常表）原样保留。
       仍不处理：参数表达式里嵌套另一个 `new`、回边/循环、非 `<init>` 的 `invokespecial` 到重定向类的构造器（即构造器引用当方法句柄用）；非 MC 类上的构造器不重定向。
     结果写到 `<gameDir>/.legacyconnector-fabric/remapped/<原jar名>-<mcversion>-remapped.jar`。
   - **挂上类加载器**：`FabricLauncher.addToClassPath(remappedJar)` + 反射调用 Knot 的 `addUrlFwd(URL)`，让游戏类加载器（Knot）能加载重映射后的类。
3. Fabric `main` 入口 `FabricMod.onInitialize()`：
   - `FabricForgeLifecycle.run(...)`：先在 `MinecraftForge.EVENT_BUS` 注册 `@Mod.EventBusSubscriber` 类（按 `value` 侧面过滤）；再扫服务过的 legacy jar，找带 `@Mod` 的类，
     造实例（有静态无参 `@Mod.InstanceFactory` 方法时调它，否则无参构造），注入 `@SidedProxy` 与 `@Mod.Instance` 字段（实例字段收模组实例，`String` 字段收 modid），
     按 Forge 顺序调用 `@Mod.EventHandler` 方法：`FMLPreInitializationEvent` → `FMLInitializationEvent` → `FMLPostInitializationEvent` →
     `FMLLoadCompleteEvent` → `FMLServerAboutToStartEvent` → `FMLServerStartingEvent` → `FMLServerStartedEvent`（服务器事件在 `main` 阶段紧接着派发，因为 Fabric 宿主没有单独的服务器启动入口）；
     `FMLServerStoppingEvent` 处理器登记在 JVM shutdown hook 上（尽力而为：MC 服务端收到 SIGTERM 时有时会先 halt 掉 JVM）；
   - 若重映射 jar 里有 `META-INF/legacyconnector/probe.txt`（每行 `类名#无参静态方法`，自测用），反射调用并打印返回值。

### Forge 1.12.2 最小 shim（`fabric/src/main/java/net/minecraftforge/...`）

| 类 | 内容 |
|---|---|
| `fml/common/Mod` | `@Mod(modid, name, version, mcversion, ...)` + 嵌套 `@Mod.EventHandler`、`@Mod.InstanceFactory`、`@Mod.Instance`、`@Mod.EventBusSubscriber` |
| `fml/common/Loader` | `Loader.isModLoaded(String)`（Fabric 模组 / 本次服务的 legacy 模组 / `minecraft` / `forge` = true）、`instance()`、`isDedicatedServer()`、模组列表 `getIndexedModList()` / `getActiveModList()` / `getModContainer(String)`（`minecraft` 版本读宿主 jar 的 `host.txt`，`forge` = `ForgeVersion.version`，Fabric 模组来自 FabricLoader，legacy 来自本次服务的模组） |
| `fml/common/ModMetadata` | `modId` / `name` / `version` / `description` 的 getter/setter + Forge 1.12.2 公开字段 `updateJSON`、`parentMod`、`requiredMods`、`childMods`、`authorList`、`credits`、`url`、`logoFile`、`screenshots`、`clientSideOnly`、`serverSideOnly`、`autogenerated` |
| `fml/common/ModContainer` | 1.12.2 `ModContainer` 接口 shim：`getModId()` / `getName()` / `getVersion()` / `getMod()` / `getMetadata()`（`Loader` 的模组列表元素） |
| `fml/common/FMLLog` | 1.12.2 `FMLLog`：`log`（log4j2 `Logger`，`LogManager.getLogger("ForgeMod")`）+ `info`/`warning`/`severe`/`bigWarning`/`log(Level,...)`；log4j-api 仅编译期依赖（Minecraft 运行时自带），不打进 jar |
| `fml/common/SidedProxy`、`fml/relauncher/{Side,SideOnly}`、`FMLCommonHandler` | 侧面 / 代理 shim：服务端取 `serverSide`，`getSide()` 返回 `SERVER`；`computeBranding` / `processWindowMessages` / `fireKeyInput` / `fireMouseInput` / `reloadRenderers` / `handleExit` 为空操作，`stripSpecialChars(String)` 去 `§` 格式码 |
| `fml/common/event/FMLStateEvent`、`FMLConstructionEvent`、`FMLPreInitializationEvent`、`FMLInitializationEvent`、`FMLPostInitializationEvent`、`FMLLoadCompleteEvent`、`FMLServerAboutToStartEvent`、`FMLServerStartingEvent`、`FMLServerStartedEvent`、`FMLServerStoppingEvent` | 生命周期事件；`FMLStateEvent.getSide()` 返回到达事件的侧面；`FMLPreInitializationEvent.getSuggestedConfigurationFile()` → `<gameDir>/config/<modid>.cfg`，`getSourceFile()` → `mods/` 里的原始模组 jar（不是 remapped 副本）；服务器事件只提供事件对象（`registerServerCommand` 等需要 MC 命令类型的 API 未提供） |
| `common/config/Configuration` | 1.12.2 `Configuration` shim：`category.key=value` 的 `.cfg` 读写（`load`/`save`/`getInt`/`getBoolean`/`getFloat`/`getDouble`/`getString`/`getStringList`/`get(String category,key,...)`→`Property`/`getCategory`） |
| `common/MinecraftForge`、`fml/common/eventhandler/{Event,EventBus,IEventBus,SubscribeEvent,Cancelable,EventPriority}` | 事件总线：`EVENT_BUS` / `TERRAIN_GEN_BUS` / `ORE_GEN_BUS`；`EventBus implements IEventBus`；对象或 `Class` 监听器、`@SubscribeEvent(priority, receiveCanceled)` 按优先级调用、`@Cancelable` 取消短路、`Event.setResult` |
| `common/{ForgeVersion,ForgeModContainer}`、`common/util/Constants`、`event/RegistryEvent`、`fml/common/gameevent/TickEvent` | 纯类型 shim（零 MC 依赖）：`ForgeVersion` 常量（14.23.5.2859 / 1.12.2）；`ForgeModContainer` 开关（`forgeCloudsEnabled`、`zombieBabyChance`、`allowEmissiveItems` 等）；`Constants.NBT.TAG_*` + `MAX_NBT_DEPTH`；`RegistryEvent<T>` + `RegistryEvent.Register<T>`（`getRegistry()` / `setModContainer`，**不自动派发**）；`TickEvent` + `Phase`/`Type` 与 `ServerTickEvent`/`ClientTickEvent`/`PlayerTickEvent`/`WorldTickEvent`/`RenderTickEvent`（供 `@SubscribeEvent` 签名解析；不带 `player`/`world` 字段，也不派发） |
| `registries/{IForgeRegistry,IForgeRegistryEntry,ForgeRegistries}`、`fml/common/registry/{GameRegistry,IForgeRegistry,IForgeRegistryEntry}` | 注册表 shim：**1.12.2 真实包名 `net.minecraftforge.registries.IForgeRegistry` / `IForgeRegistryEntry`**，签名按 1.12.2 原样用 `ResourceLocation`（`setRegistryName(ResourceLocation)`、`setRegistryName(String,String)` / `(String)` default 辅助、`getRegistryName(): ResourceLocation`、`IForgeRegistry extends Iterable<T>` + `getEntries()` + `getValue(ResourceLocation)` + `containsKey(ResourceLocation)` + `getKey(T): ResourceLocation`）；`GameRegistry.findRegistry` 返回它，`ForgeRegistries.*` 字段也声明成它；旧包 `fml/common/registry` 两个接口留作子接口别名。内部仍以 `ResourceLocation` 字符串形式做内存注册表（`findRegistry` / `register` / `registerAll` / `getValues`），不创建真实游戏对象。编译期由 `fabric/compile-stubs/java/net/minecraft/class_2960.java`（宿主名 stub，只参与 javac、不打进 jar）提供 `ResourceLocation` 类型 |
| `fml/common/network/NetworkRegistry`、`network/simpleimpl/{SimpleNetworkWrapper,IMessage,IMessageHandler,MessageContext}` | 网络 shim：`newSimpleChannel` + `registerMessage` + `sendToAll`/`sendToServer` 等，服务端线程内存分发 |

## 实跑验证（真实 Fabric 专用服务端）

`tools/fabric/smoke_server.py --mc <mc>` 用 Fabric 官方服务端安装器（MC `<mc>` + Fabric Loader 0.20.1）起一个离线平坦世界服，
`mods/` 放宿主 jar + 5 个演示 legacy mod jar（`build_fabric.py` 生成，两个宿主相同）：

| 演示 legacy mod | mcversion | 探针/行为 | 经规则 → 宿主绑定 | 服务端实际返回（1.21.1 与 1.21.11 相同） |
|---|---|---|---|---|
| `legacy-demo-block-1.20.1.jar` | 1.20.1 | `Block` 类引用 | 规范名不变 → intermediary | `net.minecraft.class_2248` |
| `legacy-demo-context-1.15.2.jar` | 1.15.2 | `world/item/UseOnContext` | 改名 `world/item/context/UseOnContext` → intermediary | `net.minecraft.class_1838` |
| `legacy-demo-item-1.12.2.jar` | 1.12.2 | `net/minecraft/item/ItemStack` | 1.12.2→1.14.4 扁平化 → intermediary | `net.minecraft.class_1799` |
| `legacy-demo-member-1.12.2.jar` | 1.12.2 | 真实调用 `MathHelper.func_76128_c(2.9)` 与 `MathHelper.func_154354_b(5,4)`（1.14.4 后改名为 `Mth.roundToward`） | `class_3532.method_15357`、`class_3532.method_28139`（SRG→canonical 1.21.1→intermediary） | `floor(2.9)=2`、`roundUp(5,4)=8`（调用成功） |
| `legacy-demo-forge-1.12.2.jar` | 1.12.2 | `@Mod` + 6 个 `@Mod.EventHandler`（preInit/init/postInit/loadComplete/serverStarting/serverStopping）、`@SidedProxy`、`@Mod.Instance`（实例 + String 字段）、2 个 `@Mod.EventBusSubscriber` 类（总线监听 + `RegistryEvent.Register`/`TickEvent.ServerTickEvent` 签名）、`EVENT_BUS`（赋给 `IEventBus`）、`GameRegistry.register`、`GameRegistry.findRegistry`（1.12.2 的 `net.minecraftforge.registries` 包）、`RegistryEvent.Register` post + `IForgeRegistry` for-each 迭代、`SimpleNetworkWrapper`、`Configuration`、`Loader.isModLoaded/isDedicatedServer/instance().getModContainer/getIndexedModList`、`ForgeVersion`、`ForgeModContainer`、`Constants.NBT`、`FMLLog.info` | 类名不动；走 Forge shim | `modid=forgedemo lifecycle=preInit(Legacy Forge Demo)>init>postInit>loadComplete>serverStarting config=forgedemo.cfg bus=hello-bus proxy=server-proxy side=SERVER watcher=sub:hello-bus registry=forgedemo:test_entry netMsgs=1 inst=ok/forgedemo cfg=answer=42,enabled=true loading=true/false/true shim=forge=14.23,nbt=10,clouds=true,self=forgedemo@1.0,mc=ok,bus=true event=seen=1,keys=2,iter=2` |

2026-12-26 实测日志（1.21.11 宿主，节选）：

```
Loading 5 mods:
	- legacyconnector-fabric 1.21.11-0.1.0
[legacyconnector-fabric] translation layer loaded at preLaunch: single class rule 5923 classes (2839 modern era, 3084 legacy era), 23236 aliases; host Fabric 1.21.11 (intermediary)
[legacyconnector-fabric] check: 1.21.1 net/minecraft/world/level/block/Block -> net/minecraft/class_2248
[legacyconnector-fabric] member translation: 35290 SRG -> canonical rows, 53382 canonical -> intermediary rows
[legacyconnector-fabric] served legacydemoblock (legacy-demo-block-1.20.1.jar, mcversion 1.20.1): 1/1 classes remapped -> legacy-demo-block-1.20.1-1.20.1-remapped.jar [on Knot classpath]
[legacyconnector-fabric] served legacydemocontext (legacy-demo-context-1.15.2.jar, mcversion 1.15.2): 1/1 classes remapped -> legacy-demo-context-1.15.2-1.15.2-remapped.jar [on Knot classpath]
[legacyconnector-fabric] served forgedemo (legacy-demo-forge-1.12.2.jar, mcversion 1.12.2): 0/10 classes remapped -> legacy-demo-forge-1.12.2-1.12.2-remapped.jar [on Knot classpath]
[legacyconnector-fabric] served legacydemoitem (legacy-demo-item-1.12.2.jar, mcversion 1.12.2): 1/1 classes remapped -> legacy-demo-item-1.12.2-1.12.2-remapped.jar [on Knot classpath]
[legacyconnector-fabric] served legacydemomember (legacy-demo-member-1.12.2.jar, mcversion 1.12.2): 1/1 classes remapped -> legacy-demo-member-1.12.2-1.12.2-remapped.jar [on Knot classpath]
[legacyconnector-fabric] game init: 5 legacy mod(s) served by the translation layer
[legacyconnector-fabric] forge event bus: 2 @Mod.EventBusSubscriber class(es) registered
[main/INFO]: forgedemo preInit: side=SERVER
[legacyconnector-fabric] forge lifecycle: forgedemo (demo.forgedemo.LegacyForgeDemo, version 1.2, mcversion 1.12.2): preInit>init>postInit>loadComplete>serverStarting (6 handlers, 1 proxy fields, 2 instance fields on SERVER)
[legacyconnector-fabric] probe demo.LegacyProbe#blockClassName -> net.minecraft.class_2248
[legacyconnector-fabric] probe demo.old.OldContextProbe#contextClassName -> net.minecraft.class_1838
[legacyconnector-fabric] probe demo.forgedemo.LegacyForgeDemo#report -> modid=forgedemo lifecycle=preInit(Legacy Forge Demo)>init>postInit>loadComplete>serverStarting config=forgedemo.cfg bus=hello-bus proxy=server-proxy side=SERVER watcher=sub:hello-bus registry=forgedemo:test_entry netMsgs=1 inst=ok/forgedemo cfg=answer=42,enabled=true loading=true/false/true shim=forge=14.23,nbt=10,clouds=true,self=forgedemo@1.0,mc=ok,bus=true event=seen=1,keys=2,iter=2
[legacyconnector-fabric] probe demo.item.ItemProbe#itemStackClassName -> net.minecraft.class_1799
[legacyconnector-fabric] probe demo.member.MemberProbe#floorOf -> floor(2.9)=2
[legacyconnector-fabric] probe demo.member.MemberProbe#roundUpOf -> roundUp(5,4)=8
[Server thread/INFO]: Done (...)! For help, type "help"
```

1.21.1 宿主日志同形（`legacyconnector-fabric 1.21.1-0.1.0`、`host Fabric 1.21.1 (intermediary)`、`62538 canonical -> intermediary rows`）。

## 装法

1. 对应宿主版本的 Fabric Loader（1.21.11 用 0.20.x）、Java 21。
2. 把对应宿主的 `legacyconnector-fabric-<mc>-0.1.0.jar` 放进 `mods/`；旧版本 Forge 模组（带 `mcmod.info`）也放 `mods/`。
3. 启动日志里能看到 `translation layer loaded at preLaunch ... host Fabric <mc> (intermediary)` 与 `served <modid> ...`。

## 构建 / 测试

需要 JDK 21 与 Python 3（首次联网下载 fabric-loader 0.20.1、Mojang 1.21.1 client mappings、Yarn 1.21.1 + 宿主版 Yarn mergedv2）：

```
# 默认构建 1.21.1 与 1.21.11 两个宿主 jar（各自自检 + 生成演示 legacy mod jar）
JAVA_HOME=/path/to/jdk-21 python3 tools/fabric/build_fabric.py
# 只构建某个宿主
JAVA_HOME=/path/to/jdk-21 python3 tools/fabric/build_fabric.py --mc 1.21.11

# 真实 Fabric 服务端冒烟（--mc 默认 1.21.1；每个宿主一个服务端目录 build/fabric-server-test-<mc>/）
JAVA_HOME=/path/to/jdk-21 python3 tools/fabric/smoke_server.py --mc 1.21.11
JAVA_HOME=/path/to/jdk-21 python3 tools/fabric/smoke_server.py --mc 1.21.1
```

缓存：canonical 输入在 `build/fabric-1.21.1/cache/`，宿主输入在 `build/fabric-<mc>/cache/`；生成资源在 `build/fabric-<mc>/generated-resources/`。

说明：`smoke_server.py` 会清掉子进程环境里的空代理变量（Fabric 安装器的 HTTP 客户端会被空 `http_proxy=` 弄崩），并用
`/etc/ssl/certs/java/cacerts` 作为 truststore（若存在）。

## 源文件

| 文件 | 职责 |
|---|---|
| `hosts/<mc>/fabric.mod.json` | 每宿主元数据：id `legacyconnector-fabric`，`preLaunch` + `main` 入口，`minecraft ~<mc>`，`java >=21`（`1.21.1/`、`1.21.11/`） |
| `src/main/java/.../fabric/FabricPreLaunch.java` | `PreLaunchEntrypoint.onPreLaunch()`：建翻译层、打宿主版本、调 `FabricLegacyMods.serveAll` |
| `src/main/java/.../fabric/FabricTranslationLayer.java` | 用 `HostBinding.fabric` 构建 `TranslationLayer` 并单例持有（DCL） |
| `src/main/java/.../fabric/FabricHostNames.java` | 读 `host.txt`（宿主版本）与 `host-intermediary.tsv`（canonical → 宿主 intermediary 类表） |
| `src/main/java/.../fabric/FabricHostMembers.java` | 成员名腿：SRG → canonical 1.21.1（读 `forward/1.12.2/srg-canonical.tsv`）→ 宿主 intermediary（读 `host-intermediary-members.tsv`） |
| `tools/compat/srg_canonical.py` | 生成 `srg-canonical.tsv`：SRG → 1.16.5/1.14.4 intermediary → canonical 1.21.1 Mojang 名（带 `@owner` 消歧与 1.14.4 回退） |
| `src/main/java/.../fabric/FabricLegacyMods.java` | legacy Forge 模组发现（`mcmod.info`）、重映射 jar（类 + 成员）、挂 Knot 类加载器 |
| `src/main/java/.../fabric/ClassFileRemapper.java` | 纯 Java 类文件常量池重写（类引用 + 描述符；类自身 field/method 描述符；owner 感知的成员名替换，按引用复制 NameAndType）；`ConstructorRedirect` 回调做 `new X; dup; ...; invokespecial X.<init>` → `nop; nop; ...; invokestatic 工厂` 的等长改写（直线与分支参数都支持，分支时同步改写 `StackMapTable` 并重建 `Code` 属性），无 ASM 依赖 |
| `src/main/java/.../fabric/FabricMod.java` | `ModInitializer`：打印服务结果、跑 Forge 生命周期、跑 probe 自测 |
| `src/main/java/.../fabric/FabricForgeLifecycle.java` | 注册 `@Mod.EventBusSubscriber`（按侧面）→ 找 `@Mod` 类 → 造实例（`@Mod.InstanceFactory` 或构造）→ 注入 `@SidedProxy` / `@Mod.Instance` → 按 preInit/init/postInit/loadComplete/serverAboutToStart/serverStarting/serverStarted 调 `@Mod.EventHandler`；`fireServerStopping()` 给 shutdown hook |
| `src/main/java/net/minecraftforge/**` | Forge 1.12.2 最小 shim（`@Mod` 生命周期、事件总线、`@SidedProxy`、`@Mod.Instance`、`Loader`、`Configuration`、注册表、网络），纯 JDK、与 MC 版本无关 |
| `src/main/java/.../fabric/FabricSelfCheck.java` | 无头自检（14 条翻译 + 2 条回退 + 9 条成员名，其中 6 条是 1.14.4 后改名的成员），每个宿主 jar 各跑一遍 |
| `tools/fabric/build_fabric.py` | 构建脚本：canonical 表 → 宿主过滤 → 编译 → 打 jar → 自检 → 演示 legacy mod jar |
| `tools/fabric/smoke_server.py` | 真实 Fabric 服务端冒烟测试（`--mc`） |

## 这一版的边界（实话）

- **成员名只覆盖 `func_*` / `field_*`（SRG）**：MCP 反混淆名（`getItem`）不翻（生产环境的 1.12.2 Forge 字节码写的就是 SRG id）。
  SRG → canonical 1.21.1 已走 1.16.5/1.14.4 双路线（共 21,640 个 id 拿到 1.21.1 名），仍有 13,341 个 id 只能用 1.14.4 名；
  描述符改形（如 1.12.2 实例方法 `ItemStack.isSame` 在 1.21.1 变成静态 `isSameItem(ItemStack,ItemStack)`）的成员查不到宿主行，保持原名。
- **宿主删掉的符号回退原名**：1.21.11 宿主下，1.21.1 有而 1.21.11 没有的 552 个类、9,156 条成员（2,404 条 owner 类已删 + 6,752 条成员消失/改形）查不到 → 保持原名，需要后续 stand-in / 迁移层。
- **1.12.2 里被 1.13/1.14 删掉或改形的类**（约 799 个）没有 1.14.4 对应物，保持 1.12.2 原名不猜；需要 stand-in / migrate 层。
  `forward/1.12.2/mc-classes.tsv` 2,374 → 2,443 行：新增 69 个内部类 `Outer$Inner` 由外层规则推导（`Mojang(Outer)$Inner`），且必须在 1.14.4 客户端类宇宙里存在才写出（`join_1122.py` 第三腿 fixpoint）。
- **只含 legacy 时代别名的类**（如 1.6.4 `net/minecraft/util/Icon` → 规范名 `net/minecraft/util/IIcon`）在 Fabric 绑定里保持规范名不变，不猜 intermediary 名。
- **Forge API 是最小 shim**：生命周期（含 loadComplete 与服务器事件）+ 事件总线 + `@SidedProxy` / `@Mod.Instance` / `Loader`（含模组列表）+ `Configuration` + 内存级注册表/网络 + 纯类型类（`ForgeVersion`、`ForgeModContainer`、`Constants.NBT`、`RegistryEvent`、`TickEvent`、`ModContainer`、`FMLLog`）；不创建真实游戏方块/物品/实体，网络不跨端发字节；`RegistryEvent.Register` / `TickEvent` 只提供类型与接口（由模组或调用方自行 `post`），未做 Forge 的注册事件自动派发、`cpw.mods.fml.*`（1.7/1.8 旧包名）、`FMLEventChannel`、依赖排序、配置 GUI、mod 专用总线、`FMLServerStartingEvent.registerServerCommand`（要 MC 命令类型）；`FMLServerStoppingEvent` 只在 JVM shutdown hook 里尽力派发；`IForgeRegistryEntry` / `IForgeRegistry` 签名已是 `ResourceLocation`，但注册表仍是占位字符串键的内存注册表（不是真实游戏对象）。
- **`Signature` 属性与 `InvokeDynamic` 不改写**；`ClassFileRemapper` 只动常量池里的类引用、描述符、成员引用名，以及（上述）类自身描述符与构造器重定向（含分支参数，栈图随之改写）；参数表达式里嵌套另一个 `new` 的构造、把构造器引用当方法句柄用的写法尚未覆盖。
- **只在专用服务端验证过**（Fabric 1.21.1 + Fabric 1.21.11，离线平坦世界）；客户端（含 mixin 环境）未实跑。
- `Class.forName` 探针只用于自测（`probe.txt` 由演示 jar 自带），不是模组入口机制。
- 新宿主（1.21.2 … 1.21.10、26.x 等，只要该版本有 Yarn mergedv2）：加 `fabric/hosts/<mc>/fabric.mod.json` 并 `--mc <mc>` 即可出 jar；若该版本的 Fabric 不再是 intermediary 命名空间（未验证）则需另做。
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
| `legacyconnector/fabric/host-intermediary-members.tsv` | canonical `owner\|name\|desc` → 宿主 intermediary 成员名 | 84,487 行（全保留） | 70,131 行（3,223 条 owner 类已删、11,133 条成员消失/改形） |
| `legacyconnector/fabric/host.txt` | 宿主 MC 版本（日志/自检读它） | `1.21.1` | `1.21.11` |
| `legacyconnector/fabric/host-supers.tsv`（提交在 `loader/.../resources`） | canonical 1.21.1 类 → 直接超类 + 接口（继承成员回溯用；服务端 jar + 客户端 jar 合并，含客户端类 `LocalPlayer → AbstractClientPlayer → Player`） | 8,262 类（全部 canonical 类） | 同左（按宿主成员表命中） |
| `legacyconnector/forward/1.12.2/srg-canonical.tsv`（提交在 `loader/.../resources`） | SRG id → **canonical 1.21.1** Mojang 成员名（含 `srg@canonicalOwner` 消歧行） | 40,387 行 | 同左（再经宿主成员表过滤） |
| `legacyconnector/forward/1.12.2/srg-canonical-extra.tsv`（提交） | 真实 1.12.2 模组探针发现的少量手工补行（覆盖/补充生成行） | 8 行 | 同左 |
| `legacyconnector/forward/1.12.2/field-getters.tsv`（提交） | canonical `owner\|field\|desc` → canonical getter 名（字段读改调用 getter 用：`Entity.x:D → getX`、`Entity.removed:Z → isRemoved`） | 4 行 | 同左（按宿主成员表命中） |

`srg-canonical.tsv` 由 `tools/compat/srg_canonical.py` 生成（输入：MCPConfig 1.16.5 + intermediary-1.16.5-v2、MCPConfig 1.14.4 + intermediary-1.14.4-v2、Mojang 1.21.1 `client.txt`、Yarn 1.21.1 mergedv2、旧 `srg-mojang.tsv` 回退）：

```
SRG id ──1.16.5 joined.tsrg──▶ obf 成员 ──intermediary-1.16.5-v2──▶ interOwner|interName|interDesc
       └─1.14.4 路线（同样两步，补 1.14.4 才有的 id）─┘                    │
                                                                   Mojang 1.21.1 client.txt + Yarn 1.21.1 mergedv2（按 obf 对齐）
                                                                           ▼
                                              canonical 1.21.1 owner|name|descriptor（取 name 列）
```

- 40,387 行里 28,384 个 SRG id 由双路线解析到 canonical 1.21.1 名（848 个相对 1.14.4 是真改名，如
  `func_70093_af isSneaking→isShiftKeyDown`、`func_77639_j getMaxStackSize→getDefaultMaxStackSize`、
  `func_70685_l canSee→hasLineOfSight`、`field_150349_c GRASS→SHORT_GRASS`）；其余 11,201 行沿用 `srg-mojang.tsv` 的 1.14.4 名（多为 1.17+ 已删/改形的成员）。
- 一个 SRG id 是全局键（按 obf 名 + 描述符分配），可能同时指多个类的成员：这类 id 写出 `id@canonicalOwner` 消歧行（144 个冲突 id），
  bare 行优先保留 1.14.4 旧名；同一 owner 内仍歧义的（如 `field_77170_d` = `LevelSettings.hardcore`/`allowCommands`）只留 bare 行。
- **第五轮修了两个生成器的单趟解析丢行**：`mojang_intermediary.py` 与 `srg_canonical.py` 解析 Mojang `client.txt` 时一边读类声明一边解析成员，
  描述符里引用了**文件后面才声明的类**（例如 Mob 顶部的 `lookControl` 字段在 LookControl 类声明之前）就退化成 Mojang 点名，
  对不上 Yarn tiny 的 obf 键被静默丢掉。改成两趟（先收齐类名表再解析成员）后 canonical 成员表 62,538 → **84,487** 行
  （Yarn 方法 46,811 条里命中 46,776 = 99.9%，字段 37,711 条全中），`srg-canonical.tsv` 35,290 → **40,387** 行。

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
     `mcversion` 只写小版本线的（`"1.12"`、`"1.8"`、`"1.16"`，如 AI Improvements 的 mcmod.info）由 `normalizeMcVersion` 归一到该线在版本序里最新的发行版（`1.12` → `1.12.2`、`1.8` → `1.8.9`、`1.16` → `1.16.5`）。
   - **重映射**：`ClassFileRemapper`（纯 Java、无 ASM）改写每个 `.class` 的常量池：
     - 类：`CONSTANT_Class` 名字、`CONSTANT_NameAndType` / `CONSTANT_MethodType` 描述符全部走 `layer.translate(mcversion, 类名)`；类自己的 `this_class` 不动；
     - 成员：`Fieldref` / `Methodref` / `InterfaceMethodref` 的 owner 先规范成 canonical，`FabricHostMembers.remapMember(mcversion, owner, name, desc)` 查
       `SRG 名 → canonical 1.21.1 Mojang 名`（`func_*`/`field_*`，冲突 id 用 `id@canonicalOwner` 行）→ `canonical owner|canonical 名|canonical desc` → 宿主 intermediary 成员名；
       命中时**按引用复制**一个 `NameAndType`（不原地改共享项）。`InvokeDynamic` 与 `Signature` 不改。
       **继承成员回溯**：1.12.2 字节码常把继承成员写在子类 owner 上（`EntityLiving.field_70714_bg`、`World.getBlockEntity`、`IBlockState.getBlock`），而宿主表键在声明类上；
       直接查不到时沿 `host-supers.tsv` 的 canonical 超类/接口链 BFS 查（`Mob → LivingEntity → Entity`、`Level → LevelAccessor → BlockGetter`、`BlockState → BlockBehaviour$BlockStateBase`、`LocalPlayer → AbstractClientPlayer → Player`）。
       **字段读 → getter 重定向**（`FabricHostMembers.remapFieldGetter`）：字段在宿主没有字段但有同值类型的 getter 时（`Entity.field_70165_t posX:D → getX()D = method_23317`、`field_70128_L dead:Z → isRemoved()Z = method_31481`），
       `ClassFileRemapper` 把引用该 Fieldref 的 `getfield` / `getstatic` 指令**原地**改成 `invokevirtual` / `invokestatic`（指令长度、栈效果都不变，栈图帧无需改），原 Fieldref 留给可能的 `putfield`；查找同样沿继承链（`EntityLiving.posX` / `Player.posX` 落在 `Entity` 的行）。
       **覆写改名**（`OwnMethodRenamer`）：模组类自己声明的 SRG 方法若与 MC 超类方法同名同描述符（`FixedEntityLookHelper.func_75649_a()V` = `EntityLookHelper.tick/ LookControl.tick = method_6231`），
       把 `method_info.name_index` 改成宿主名并让类内 `this` 调用跟着改（静态/私有方法不改）；这样它才真的覆写宿主方法，而不是只藏在模组类里。
       **自身类 owner 的继承成员**：模组类继承 MC 类并用自己的名字引用受保护成员（`FixedEntityLookHelper.field_75659_a` = `EntityLookHelper.entity`）时，
       `FabricLegacyMods.memberMapperFor` 用 `ClassFileRemapper.superName` 拿到源超类，交给 `FabricHostMembers.remapInheritedMember` 按超类的 canonical 链解析；
       该类自己声明的方法（`declaredMethodNames`）保持原名（覆写重命名尚未做，见边界）。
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
| `common/config/Config`、`common/config/ConfigManager`、`fml/client/event/ConfigChangedEvent` | `@Config` 注解族（`modid/name/category/type` + `Comment/LangKey/Name/RangeInt/RangeDouble/RequiresMcRestart/RequiresWorldRestart/Ignore/Invoke/ListType`，只提供类型，字段保持 Java 默认值）；`ConfigManager.sync(modid, Config.Type)` 打印一行日志的空操作；`ConfigChangedEvent` + `OnConfigChangedEvent`（`getModID/getConfigID/isWorldRunning/requiresMcRestart`，不派发） |
| `event/entity/living/LivingSpawnEvent`、`event/world/BlockEvent` | 类型 shim：`LivingSpawnEvent.SpecialSpawn.getWorld(): class_1937`、`getSpawner(): class_1917`（BaseSpawner）；`BlockEvent.BreakEvent.getWorld(): class_1937`、`getPos(): class_2338`（BlockPos）；新编译期 stub `class_1917`、`class_2338`（不打进 jar），不派发 |
| `fml/common/Mod` | `@Mod` 完整 1.12.2 注解面：`modid, name, version, mcversion, acceptableRemoteVersions, acceptedMinecraftVersions, certificateFingerprint, updateJSON, guiFactory, dependencies, customProperties, canBeDeactivated, clientSideOnly, serverSideOnly` + 嵌套 `@Mod.EventHandler`、`@Mod.InstanceFactory`、`@Mod.Instance`、`@Mod.EventBusSubscriber` |
| `fml/common/Loader` | `Loader.isModLoaded(String)`（Fabric 模组 / 本次服务的 legacy 模组 / `minecraft` / `forge` = true）、`instance()`、`isDedicatedServer()`、模组列表 `getIndexedModList()` / `getActiveModList()` / `getModContainer(String)`（`minecraft` 版本读宿主 jar 的 `host.txt`，`forge` = `ForgeVersion.version`，Fabric 模组来自 FabricLoader，legacy 来自本次服务的模组） |
| `fml/common/ModMetadata` | `modId` / `name` / `version` / `description` 的 getter/setter + Forge 1.12.2 公开字段 `updateJSON`、`parentMod`、`requiredMods`、`childMods`、`authorList`、`credits`、`url`、`logoFile`、`screenshots`、`clientSideOnly`、`serverSideOnly`、`autogenerated` |
| `fml/common/ModContainer` | 1.12.2 `ModContainer` 接口 shim：`getModId()` / `getName()` / `getVersion()` / `getMod()` / `getMetadata()`（`Loader` 的模组列表元素） |
| `fml/common/FMLLog` | 1.12.2 `FMLLog`：`log`（log4j2 `Logger`，`LogManager.getLogger("ForgeMod")`）+ `info`/`warning`/`severe`/`bigWarning`/`log(Level,...)`；log4j-api 仅编译期依赖（Minecraft 运行时自带），不打进 jar |
| `fml/common/SidedProxy`、`fml/relauncher/{Side,SideOnly}`、`FMLCommonHandler` | 侧面 / 代理 shim：服务端取 `serverSide`，`getSide()` 返回 `SERVER`；`computeBranding` / `processWindowMessages` / `fireKeyInput` / `fireMouseInput` / `reloadRenderers` / `handleExit` 为空操作，`stripSpecialChars(String)` 去 `§` 格式码 |
| `fml/common/event/FMLStateEvent`、`FMLConstructionEvent`、`FMLPreInitializationEvent`、`FMLInitializationEvent`、`FMLPostInitializationEvent`、`FMLLoadCompleteEvent`、`FMLServerAboutToStartEvent`、`FMLServerStartingEvent`、`FMLServerStartedEvent`、`FMLServerStoppingEvent`、`FMLModDisabledEvent` | 生命周期事件；`FMLStateEvent.getSide()` 返回到达事件的侧面；`FMLPreInitializationEvent.getSuggestedConfigurationFile()` → `<gameDir>/config/<modid>.cfg`，`getModConfigurationDirectory()` → 该文件的父目录（`config/`），`getSourceFile()` → `mods/` 里的原始模组 jar（不是 remapped 副本）；`FMLModDisabledEvent` 是类型 shim（`@Mod.canBeDeactivated` 模组可声明它的处理器，当前不派发）；服务器事件只提供事件对象（`registerServerCommand` 等需要 MC 命令类型的 API 未提供） |
| `event/entity/EntityJoinWorldEvent` | 1.12.2 `EntityJoinWorldEvent extends Event`（`@Cancelable`）：`getEntity()` 返回 `class_1297`（Entity）、`getWorld()` 返回 `class_1937`（Level），两个 intermediary 名在 1.21.1 / 1.21.11 相同（编译期 stub `fabric/compile-stubs/java/net/minecraft/class_1297.java`、`class_1937.java`，不打进 jar）；只提供事件类型，不派发实体入世界事件 |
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
[legacyconnector-fabric] served forgedemo (legacy-demo-forge-1.12.2.jar, mcversion 1.12.2): 2/10 classes remapped -> legacy-demo-forge-1.12.2-1.12.2-remapped.jar [on Knot classpath]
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

1.21.1 宿主日志同形（`legacyconnector-fabric 1.21.1-0.1.0`、`host Fabric 1.21.1 (intermediary)`）。

### 真实 1.12.2 模组验收（第五轮）：AI Improvements 0.0.1b3

从 Modrinth 取真实 1.12.2 Forge 模组 **AI Improvements**（`AIImprovements-1.12-0.0.1b3.jar`，7,266 字节，server_side=required；
`https://cdn.modrinth.com/data/DSVgwcji/versions/kOyZhvg3/AIImprovements-1.12-0.0.1b3.jar`，jar 不提交进仓库）放进 `mods/` 一起起服：

```
curl -L -o /tmp/realmods/ai-improvements.jar https://cdn.modrinth.com/data/DSVgwcji/versions/kOyZhvg3/AIImprovements-1.12-0.0.1b3.jar
JAVA_HOME=/path/to/jdk-21 python3 tools/fabric/smoke_server.py --mc 1.21.1 --extra-jar /tmp/realmods/ai-improvements.jar \
    --expect "[legacyconnector-fabric] served AI-Improvements (ai-improvements.jar, mcversion 1.12.2): 2/3 classes remapped" \
    --expect "forge lifecycle: aiimprovements (com.builtbroken.ai.improvements.AIImprovements, version 0.0.1.3, mcversion ): preInit>init>postInit (4 handlers" \
    --expect-file config/bbm/AI_Improvements.cfg
# 1.21.11 同样跑一遍：--mc 1.21.11（--expect "served AI-Improvements ..." 前缀即可）
```

模组内容与这次验收真正走到的路径：

| 模组元素 | 1.12.2 写法 | 走通需要什么 |
|---|---|---|
| `mcmod.info` | `mcversion: "1.12"`、modid `AI-Improvements` | `normalizeMcVersion` 归一 `1.12` → `1.12.2`（否则整包被跳过） |
| `@Mod(acceptableRemoteVersions="*", canBeDeactivated=true, acceptedMinecraftVersions="[1.12]", ...)` | 完整注解面 | `Mod` shim 补齐 7 个注解元素（含默认值），`canBeDeactivated` 落在 `FMLModDisabledEvent` 类型 shim 上 |
| `preInit(FMLPreInitializationEvent)` | `event.getModConfigurationDirectory()` + `new Configuration(new File(dir, "bbm/AI_Improvements.cfg"))` + `getBoolean(...)`×3 + `load()` / `save()` | `FMLPreInitializationEvent.getModConfigurationDirectory()` 新 getter；`Configuration` shim 真实写出 **`config/bbm/AI_Improvements.cfg`**（3 个键：`ReplaceLookHelper.general=true`、其余两项 `=false`） |
| `init` / `postInit` | 空 / `FastTrig.init()` + `MinecraftForge.EVENT_BUS.register(this)` | 普通类引用 + 事件总线注册（`@SubscribeEvent onEntityJoinWorld(EntityJoinWorldEvent)` 通过参数类型解析） |
| `FixedEntityLookHelper extends EntityLookHelper` | `super(EntityLiving)`；读父类 `field_75659_a`(entity)/`wantedX..`，写 `field_75655_d` 等 | 自身类 owner 的继承成员解析（`remapInheritedMember`）→ `LookControl.mob = field_6361` 等；`EntityLookHelper` → `class_1333` |
| `onEntityJoinWorld` 遍历 `goalSelector.availableGoals` | `EntityLiving.field_70714_bg`(goalSelector)、`GoalSelector.field_75782_a`(availableGoals)、`WrappedGoal.field_75733_a`(goal)、`func_70671_ap`(getLookControl)、`func_70661_as`(getNavigation) | 生成器修复后 `Mob.goalSelector = field_6201`、`getLookControl = method_5988`、`getNavigation = method_5942` 自动命中；`availableGoals`/`goal` 两行由 `srg-canonical-extra.tsv` 补 |

两个宿主上实际日志（1.21.1 节选）：

```
[legacyconnector-fabric] member translation: 40392 SRG -> canonical rows, 84487 canonical -> intermediary rows, 6143 canonical class hierarchy rows
[legacyconnector-fabric] served AI-Improvements (ai-improvements.jar, mcversion 1.12.2): 2/3 classes remapped -> ai-improvements-1.12.2-remapped.jar [on Knot classpath]
[legacyconnector-fabric] forge lifecycle: aiimprovements (com.builtbroken.ai.improvements.AIImprovements, version 0.0.1.3, mcversion ): preInit>init>postInit (4 handlers, 0 proxy fields, 0 instance fields on SERVER)
[Server thread/INFO]: Done (...)! For help, type "help"
```

`config/bbm/AI_Improvements.cfg` 在 1.21.1 与 1.21.11 两个冒烟服务器上都由模组自己的 `Configuration.save()` 写出（smoke 的 `--expect-file` 校验）。
`2/3 classes remapped` 中未改写的是 `FastTrig`（纯数学表，无 MC 引用）。`FixedEntityLookHelper` 的 `func_75649_a` 是覆写候选（`LookControl.tick`），当前保持声明名不改（见边界）。
同一套探针（`/tmp` 里的离线重映射 + 未解析引用统计）对 15 个小型 1.12.2 模组跑下来：AI Improvements 未解析引用 40 → 7，Ageing Spawners 17 → 2，
Better Than Mending 51 → 6，Jump Over Fences 19 → 4；剩下的都是宿主已删/改形的成员（见边界）。

### 第二轮真实模组验收（第六轮）：AI Improvements 覆写生效 + Ageing Spawners

第六轮补了客户端继承链、字段读→getter、模组覆写改名和 `@Config`/生命事件 shim 后，两个真实 1.12.2 模组同时在 **1.21.1 与 1.21.11** 真服务端通过：

```
JAVA_HOME=/path/to/jdk-21 python3 tools/fabric/smoke_server.py --mc 1.21.1 \
    --extra-jar /tmp/realmods/ageing-spawners.jar --extra-jar /tmp/realmods/ai-improvements.jar \
    --expect "served ageingspawners (ageing-spawners.jar, mcversion 1.12.2)" \
    --expect "forge lifecycle: ageingspawners (com.mrbysco.ageingspawners.AgeingSpawners, version 1.0.0, mcversion ): preInit>init>postInit (3 handlers, 1 proxy fields, 1 instance fields on SERVER)" \
    --expect "[legacyconnector-fabric] served AI-Improvements (ai-improvements.jar, mcversion 1.12.2): 2/3 classes remapped" \
    --expect-file config/bbm/AI_Improvements.cfg
# 1.21.11 同样通过（--mc 1.21.11）
```

- **AI Improvements**：`FixedEntityLookHelper.func_75649_a()V` 重映射后声明为 `method_6231()`（= `LookControl.tick()`），类内 `func_75652_a` 调用变 `method_6229`（`rotateTowards`），
  `field_75659_a`/`wantedX..Z`/`xRot/yRot` 变 `field_6361/field_6364..6362/field_5965/field_6241`，`entity.posX/posY/posZ` 读变 `method_23317/23318/23321`（`getX/Y/Z`）；
  离线探针未解析引用 7 → **3**（剩 `field_75655_d hasWanted`（`LookControl` 已无此布尔）与 `MathHelper.sqrt(D)F`（1.21.1 `Mth.sqrt` 只有 `(F)F`））。
  注意：`onEntityJoinWorld` 的 `putfield EntityLiving.field_70749_g`（`lookControl`，1.21.1 为 `final`）只在宿主派发 `EntityJoinWorldEvent` 时才有机会执行，本宿主不派发，保持休眠。
- **Ageing Spawners** 1.0.0（Modrinth 真实 1.12.2 模组）：`@Config` 配置类静态初始化 + `EVENT_BUS.register` + `@Mod.EventBusSubscriber`（`SpawnerConfig$EventHandler`，`OnConfigChangedEvent` 处理器）+
  `LivingSpawnEvent$SpecialSpawn` / `BlockEvent$BreakEvent` 订阅方法签名解析全部通过；`served ageingspawners: 2/14 classes remapped`、`preInit>init>postInit (3 handlers, 1 proxy fields, 1 instance fields on SERVER)`。
  离线未解析引用 2（`MobSpawnerBaseLogic.getEntityId()/getPos()`，1.21.1 `BaseSpawner` 已无这两个 getter）——只在其 `SpecialSpawn` 处理器真被调用时才会触发，宿主不派发生成事件。
- 其余真实模组探针：Better Than Mending 6 → **3**（`ClientPlayerEntity` 的 `experienceLevel/totalExperience`、`getHeldItem` 经客户端继承链修好）、Jump Over Fences 4 → **1**（坐标 getter 修好，剩 `motionY`）、Mob Sunscreen 3 → **2**（`Entity.getPosition → blockPosition` 修好）。

### 第三轮真实模组验收（第七轮）：钩子重定向 + 14 个 1.12.2 模组全量同挂

第七轮新增**钩子重定向**（`invokevirtual/invokespecial/invokeinterface` 与 `getfield/getstatic/putfield/putstatic` 等长改写为 `invokestatic LegacyHooks.*`，共 33 条规则）、
描述符级 `IForgeRegistryEntry$Impl → Object` 擦除、字段→getter 补行（`RangedAttribute.maxValue/minValue`）、签名 jar 去签名、mcmod.info 无 mcversion/占位符兜底，
以及专用服务端对纯客户端模组（缺失 `class_310/437/638/3042`）的显式跳过。真实 **Fabric 1.21.1 与 1.21.11** 服务端 14 个真实 1.12.2 Forge 模组全量同挂均 `smoke test: ok`：

```
JAVA_HOME=/path/to/jdk-21 python3 tools/fabric/smoke_server.py --mc 1.21.1 \
    --extra-jar /tmp/realmods/ageing-spawners.jar --extra-jar /tmp/realmods/ai-improvements.jar \
    --extra-jar /tmp/realmods/attributefix.jar --extra-jar /tmp/realmods/bad-mobs.jar \
    --extra-jar /tmp/realmods/better-than-mending.jar --extra-jar /tmp/realmods/clear-water.jar \
    --extra-jar /tmp/realmods/clumps.jar --extra-jar /tmp/realmods/enchantment-descriptions.jar \
    --extra-jar /tmp/realmods/jump-over-fences.jar --extra-jar /tmp/realmods/lmd.jar \
    --extra-jar /tmp/realmods/map-tooltip.jar --extra-jar /tmp/realmods/mob-sunscreen.jar \
    --extra-jar /tmp/realmods/nmpr.jar --extra-jar /tmp/realmods/particle-culling.jar
# 1.21.11 同样通过（--mc 1.21.11）
```

| 真实 1.12.2 模组 | 1.21.1 / 1.21.11 结果 |
|---|---|
| Ageing Spawners、AI Improvements、Clear Water、Clumps、Jump Over Fences、Mob Sunscreen、NoPoisonRegen、Particle Culling | 完整生命周期 `preInit>init>postInit`（各模组阶段按自身 handler 数） |
| AttributeFix 1.0.12 | `preInit` 通过（`Attributes` 常量 get 钩子 + `RangedAttribute` 字段 getter/put 钩子 + `Configuration.hasCategory/getFloat`） |
| Bad Mobs 1.1.40 | `preInit>postInit` 通过（旧包名 `fml.common.registry.ForgeRegistries` 别名） |
| Better Than Mending 1.1.2 | `preInit>init>postInit` 通过（`IThreadListener.addScheduledTask` invokeinterface 钩子；`PlayerInteractEvent$RightClickItem` 监听注册） |
| Map Tooltip 1.0 | 生命周期通过（0 handler）；客户端 `Tooltip` 监听器因 `ClientLevel` 在专用服务端 skip |
| Enchantment Descriptions 1.1.20 | 描述符 Impl 擦除修掉 VerifyError；专用服务端显式跳过（`TooltipHandler.<clinit>` 需 `Minecraft`=class_310） |
| Let Me Despawn 1.0 | 专用服务端显式跳过（缺 Mixin 警告 GUI 需 `Screen`=class_437；本移植层不含 Forge Mixin） |

构建自检输出：`fabric 1.21.1 self-check: ok (14 translations + 2 fallbacks + 20 members + 3 field getters + 27 hook assertions, 45 hook rules)`（1.21.11：`2 field getters`）。
纯客户端模组的实际工具提示/GUI 行为仍需在 Fabric 客户端实跑验证；本仓库当前只在专用服务端验收。

### 第四轮真实模组验收（第八轮）：1.21.11 改形/被删成员钩子

钩子规则 33 → 45：新增 `EntityList` / `Material` 宿主缺失类 shim（`fabric/src/main/java/net/minecraft/...`，仅白名单类入 jar）、
`ExperienceOrb.value` 字段钩子（1.21.11 `setValue` 反射）、`PotionEffect` 构造器重定向（`ConstructorRedirect` 支持第三项 hostOwner）与药水 Holder 转换、
附魔按位置查找 / 物品附魔等级读取、`LookControl.hasWanted`、`BlockState.getMaterial`、`Biome.getMobs`。14 个真实模组在 1.21.1 / 1.21.11 服务端全量同挂均 `smoke test: ok`，生命周期分布同第七轮。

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
| `src/main/java/.../fabric/FabricHostMembers.java` | 成员名腿：SRG → canonical 1.21.1（读 `forward/1.12.2/srg-canonical.tsv` + `srg-canonical-extra.tsv`）→ 宿主 intermediary（读 `host-intermediary-members.tsv`，直接查不到时沿 `host-supers.tsv` 超类/接口链 BFS）；`remapInheritedMember` 解析模组类从 MC 超类继承、却用自身类名引用的成员；`remapFieldGetter` 读 `forward/1.12.2/field-getters.tsv` 把宿主没有的字段读改到同值类型 getter；`METHOD_HOOKS/FIELD_GET_HOOKS/FIELD_PUT_HOOKS` 81 条形状变更钩子（`hook()` 查表，支持 SRG 与 Forge MCP 名） |
| `tools/compat/srg_canonical.py` | 生成 `srg-canonical.tsv`：SRG → 1.16.5/1.14.4 intermediary → canonical 1.21.1 Mojang 名（带 `@owner` 消歧与 1.14.4 回退；两趟解析 client.txt） |
| `tools/compat/host_supers.py` | 生成 `fabric/host-supers.tsv`：读 1.21.1 服务端 jar + 客户端 jar（做额外 jar 参数传入）类头 + Mojang client mappings + Yarn，写出 8,262 个 canonical 类 → 直接超类/接口 |
| `src/main/java/.../fabric/FabricLegacyMods.java` | legacy Forge 模组发现（`mcmod.info`）、重映射 jar（类 + 成员）、挂 Knot 类加载器 |
| `src/main/java/.../fabric/ClassFileRemapper.java` | 纯 Java 类文件常量池重写（类引用 + 描述符；类自身 field/method 描述符；owner 感知的成员名替换，按引用复制 NameAndType）；`ConstructorRedirect` 回调做 `new X; dup; ...; invokespecial X.<init>` → `nop; nop; ...; invokestatic 工厂` 的等长改写（直线与分支参数都支持，分支时同步改写 `StackMapTable` 并重建 `Code` 属性）；`FieldGetterRedirect` 把 `getfield/getstatic` 原地改成 `invokevirtual/invokestatic`（追加 getter Methodref；等长、栈效果不变）；`OwnMethodRenamer` 改 `method_info.name_index` 让覆写生效；`HookRedirect` 把改形/被删成员调用原地改写为 `invokestatic LegacyHooks.*`（含 `invokeinterface` 5→3+2nop、`InterfaceMethodref`→`Methodref`、字段读写钩子）；独立 `descriptorMapper` 只擦除描述符里的 `IForgeRegistryEntry$Impl`，无 ASM 依赖 |
| `src/main/java/.../fabric/FabricMod.java` | `ModInitializer`：打印服务结果、跑 Forge 生命周期、跑 probe 自测 |
| `src/main/java/.../fabric/FabricForgeLifecycle.java` | 注册 `@Mod.EventBusSubscriber`（按侧面）→ 找 `@Mod` 类 → 造实例（`@Mod.InstanceFactory` 或构造）→ 注入 `@SidedProxy` / `@Mod.Instance` → 按 preInit/init/postInit/loadComplete/serverAboutToStart/serverStarting/serverStarted 调 `@Mod.EventHandler`；`fireServerStopping()` 给 shutdown hook；生命周期抛客户端专属类缺失（class_310/437/638/3042）时记 `client-only on dedicated server, skipped at <phase>` 并继续 |
| `src/main/java/net/minecraftforge/**` | Forge 1.12.2 最小 shim（`@Mod` 生命周期、事件总线、`@SidedProxy`、`@Mod.Instance`、`Loader`、`Configuration`、注册表、网络），纯 JDK、与 MC 版本无关 |
| `src/main/java/.../fabric/FabricSelfCheck.java` | 无头自检（14 条翻译 + 2 条回退 + 20 条成员名 + 2/3 条字段 getter + 27 条钩子断言、81 条钩子规则：改名成员、继承链回溯（含客户端类）、真实模组补行、自身类继承成员、字段→getter、钩子路由；两条 1.21.11 已删成员按宿主版本跳过），每个宿主 jar 各跑一遍 |
| `tools/fabric/build_fabric.py` | 构建脚本：canonical 表 → 宿主过滤 → 编译 → 打 jar → 自检 → 演示 legacy mod jar |
| `tools/fabric/smoke_server.py` | 真实 Fabric 服务端冒烟测试（`--mc`；`--extra-jar PATH` 注入下载的真实旧版模组、`--expect TEXT` / `--expect-file PATH` 追加断言） |

## 这一版的边界（实话）

- **成员名只覆盖 `func_*` / `field_*`（SRG）**：MCP 反混淆名（`getItem`）不翻（生产环境的 1.12.2 Forge 字节码写的就是 SRG id）。
  SRG → canonical 1.21.1 已走 1.16.5/1.14.4 双路线（共 28,384 个 id 拿到 1.21.1 名），仍有 11,201 个 id 只能用 1.14.4 名；
  描述符改形（如 1.12.2 实例方法 `ItemStack.isSame` 在 1.21.1 变成静态 `isSameItem(ItemStack,ItemStack)`）的成员查不到宿主行，保持原名。
- **真实 1.12.2 模组撞到的“改形/已删成员”是下一层要做的**（第五/六轮探针实测，保持原名不猜）：
  已修：`Entity.posX/posY/posZ`（字段读 → `getX/getY/getZ`）、`Entity.dead`（→ `isRemoved()`）、`Entity.getPosition()`（→ `Entity.blockPosition()`，`EntityAccess` 接口方法）；
  仍缺：`Entity.motionY`（需拆成 `getDeltaMovement().y` 两条指令、会变长代码）、`LookControl.hasWanted`（已无等价）、`Mth.sqrt(D)F`（需 `d2f` 插入）、
  `World.isBlockFullCube`（`func_175678_i`）、`EntityList.getKey(Entity)` / `ItemMonsterPlacer.getEntityIdFromItem`、`World.removeEntity(Entity)`、`ItemStack.hurtAndBreak` 1.12.2 签名、`Enchantment` 旧注册表 API、`BaseSpawner.getEntityId()/getPos()`、
  `LookControl.hasWanted`（`field_75655_d`，1.21.1 已无此布尔）；`Mth.sqrt(double)` 在 1.21.1 只有 `sqrt(float)`；`MobSpawnerBaseLogic.getEntityId()/getPos()`（`func_190895_g` / `func_177221_b`，已无）；
  `IBlockState.getMaterial()`（Flattening 删了 `Material`）；`SharedMonsterAttributes.MAX_HEALTH` 等静态字段（1.21.1 改为 `Attributes` 的 `Holder`）；药水 API（`Potion` → `Holder<MobEffect>`）；
  `World.getTileEntity()` 的 `TileEntity` 参数、`IBlockState.getBlock()` 等**名字/描述符同形的已由继承链回溯修好**。
- **模组类覆写宿主方法**：`FixedEntityLookHelper.func_75649_a()` 当前保持原名声明（不改写到宿主 `tick`），所以这类覆写在 1.21.1 不会真的顶替原方法；类内自身调用与继承字段访问是通的。
- **宿主删掉的符号回退原名**：1.21.11 宿主下，1.21.1 有而 1.21.11 没有的 552 个类、14,356 条成员（3,223 条 owner 类已删 + 11,133 条成员消失/改形）查不到 → 保持原名，需要后续 stand-in / 迁移层。
- **1.12.2 里被 1.13/1.14 删掉或改形的类**（约 799 个）没有 1.14.4 对应物，保持 1.12.2 原名不猜；需要 stand-in / migrate 层。
  `forward/1.12.2/mc-classes.tsv` 2,374 → 2,443 行：新增 69 个内部类 `Outer$Inner` 由外层规则推导（`Mojang(Outer)$Inner`），且必须在 1.14.4 客户端类宇宙里存在才写出（`join_1122.py` 第三腿 fixpoint）。
- **只含 legacy 时代别名的类**（如 1.6.4 `net/minecraft/util/Icon` → 规范名 `net/minecraft/util/IIcon`）在 Fabric 绑定里保持规范名不变，不猜 intermediary 名。
- **Forge API 是最小 shim**：生命周期（含 loadComplete 与服务器事件）+ 事件总线 + `@SidedProxy` / `@Mod.Instance` / `Loader`（含模组列表）+ `Configuration` + 内存级注册表/网络 + 纯类型类（`ForgeVersion`、`ForgeModContainer`、`Constants.NBT`、`RegistryEvent`、`TickEvent`、`ModContainer`、`FMLLog`）+ `EntityJoinWorldEvent` / `FMLModDisabledEvent` 类型（不派发）；还没有 `@Config` 注解配置系统 + `ConfigManager` / `LivingSpawnEvent` / `BlockEvent` / `ConfigChangedEvent`（Ageing Spawners 这类模组就卡在这几个 shim 上）；不创建真实游戏方块/物品/实体，网络不跨端发字节；`RegistryEvent.Register` / `TickEvent` 只提供类型与接口（由模组或调用方自行 `post`），未做 Forge 的注册事件自动派发、`cpw.mods.fml.*`（1.7/1.8 旧包名）、`FMLEventChannel`、依赖排序、配置 GUI、mod 专用总线、`FMLServerStartingEvent.registerServerCommand`（要 MC 命令类型）；`FMLServerStoppingEvent` 只在 JVM shutdown hook 里尽力派发；`IForgeRegistryEntry` / `IForgeRegistry` 签名已是 `ResourceLocation`，但注册表仍是占位字符串键的内存注册表（不是真实游戏对象）。
- **`Signature` 属性与 `InvokeDynamic` 不改写**；`ClassFileRemapper` 只动常量池里的类引用、描述符、成员引用名，以及（上述）类自身描述符与构造器重定向（含分支参数，栈图随之改写）；参数表达式里嵌套另一个 `new` 的构造、把构造器引用当方法句柄用的写法尚未覆盖。
- **只在专用服务端验证过**（Fabric 1.21.1 + Fabric 1.21.11，离线平坦世界）；客户端（含 mixin 环境）未实跑。
- `Class.forName` 探针只用于自测（`probe.txt` 由演示 jar 自带），不是模组入口机制。
- 新宿主（1.21.2 … 1.21.10、26.x 等，只要该版本有 Yarn mergedv2）：加 `fabric/hosts/<mc>/fabric.mod.json` 并 `--mc <mc>` 即可出 jar；若该版本的 Fabric 不再是 intermediary 命名空间（未验证）则需另做。

## Fapcraft 1.12.2 适配（第九轮）

真实 1.12.2 Forge 模组 `Fapcraft 1.12.2 v1.1.jar`（`sexmod` + 内置 `geckolib3`）在 Fabric 1.21.1 / 1.21.11 专用服务端均完成 Forge 生命周期
（`sexmod: preInit>init>postInit>serverStarting`，`geckolib3: preInit>init`），冒烟 `smoke test: ok`。新增：`Item/Block/SoundEvent` 构造与注册钩子、
护甲材料常量兼容、1.21.11 `DirectionProperty→EnumProperty` 回退与 `InteractionResultHolder` shim、`launchwrapper/Launch`、Unsafe `DedicatedServer`
启动探测、Forge 事件类型 shim 全量补齐（事件总线无 `listener skipped`）。自检 `81 hook rules / 27 hook assertions`。
详细清单见 `docs/TRANSLATION-LAYER.md`「1.12.2 修补（第九轮）」。

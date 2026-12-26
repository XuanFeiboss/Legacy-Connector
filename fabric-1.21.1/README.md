# Legacy Connector · Fabric 1.21.1

Minecraft **1.21.1** 的 **Fabric** 模组形态：把加载期翻译层（单一类规则）接到 Fabric 运行时，并在 `preLaunch` 跑通"发现旧版本 Forge 模组 → 类名重映射 → 挂进 Knot 类加载器"的最小闭环。

```
(源版本, 写出的类名) ──① 单一类规则 SingleClassRule──▶ 规范名（1.21.1 Mojang 名）──② Fabric 1.21.1 宿主绑定──▶ intermediary 名
```

- **① 第一段**：与 NeoForge 版同一份规则代码（`loader/.../loader/rule/`）和同一批类表（`legacy/.../notch.txt`、`forward/.../class-renames.tsv`、`mc-classes.tsv` 等）。
- **② 第二段**：`HostBinding.fabric1211(Map)` —— 规范名查 **1.21.1 Mojang → intermediary** 类表，得到 Fabric 生产环境认的名字
  （`net/minecraft/world/level/block/Block` → `net/minecraft/class_2248`）；表里没有的名字（模组自己的类、库）原样返回。
- **加载时机**：Fabric `preLaunch` 入口（`Fabric1211PreLaunch.onPreLaunch()`，在游戏类被读取之前），一次建好 `TranslationLayer`，之后只读。

## 翻译管线（preLaunch）

`Fabric1211PreLaunch.onPreLaunch()`：

1. `Fabric1211TranslationLayer.load()`：建 `TranslationLayer`（规则 + Fabric 宿主绑定）。
2. `Fabric1211LegacyMods.serveAll(gameDir, layer)`：
   - **发现**：扫 `mods/` 下的 jar，有 `mcmod.info` 且没有 `fabric.mod.json` 的算 legacy Forge 模组，从 `mcmod.info` 读 `mcversion`（如 `1.12.2`、`1.15.2`、`1.20.1`）；版本不在单一规则版本序（`RuleVersions`）里的跳过并打日志。
   - **重映射**：`ClassFileRemapper`（纯 Java、无 ASM）改写每个 `.class` 的常量池：`CONSTANT_Class` 名字、`CONSTANT_NameAndType` 描述符、`CONSTANT_MethodType` 描述符全部走 `layer.translate(mcversion, 类名)`；类自己的 `this_class` 不动。
     结果写到 `<gameDir>/.legacyconnector-fabric/remapped/<原jar名>-<mcversion>-remapped.jar`。
   - **挂上类加载器**：`FabricLauncher.addToClassPath(remappedJar)` + 反射调用 Knot 的 `addUrlFwd(URL)`，让游戏类加载器（Knot）能加载重映射后的类。
3. Fabric `main` 入口 `Fabric1211Mod.onInitialize()`：
   - `Fabric1211ForgeLifecycle.run(...)`：扫服务过的 legacy jar，找带 `@Mod`（`net/minecraftforge/fml/common/Mod`）的类，无参构造实例，
     按 Forge 顺序调用 `@Mod.EventHandler` 方法：`FMLPreInitializationEvent` → `FMLInitializationEvent` → `FMLPostInitializationEvent`
     （事件对象与 `ModMetadata` 由本模组里的 Forge 1.12.2 最小 shim 提供）；
   - 若重映射 jar 里有 `META-INF/legacyconnector/probe.txt`（每行 `类名#无参静态方法`，自测用），反射调用并打印返回值。

### Forge 1.12.2 最小 shim（`fabric-1.21.1/src/main/java/net/minecraftforge/fml/common/...`）

| 类 | 内容 |
|---|---|
| `Mod` | `@Mod(modid, name, version, mcversion, ...)` + 嵌套 `@Mod.EventHandler`、`@Mod.InstanceFactory` |
| `ModMetadata` | `modId` / `name` / `version` / `description` 的 getter/setter |
| `event.FMLStateEvent` | 基类，`getModMetadata()` |
| `event.FMLPreInitializationEvent` | `getSuggestedConfigurationFile()`（`<gameDir>/config/<modid>.cfg`） |
| `event.FMLInitializationEvent` / `event.FMLPostInitializationEvent` | 生命周期事件 |
| `net.minecraftforge.common.MinecraftForge` | 静态 `EVENT_BUS` |
| `fml.common.eventhandler.EventBus` | `register(listener)` / `unregister` / `post(event)`：调用已注册监听器上参数类型匹配事件的 `@SubscribeEvent` 方法，返回事件是否被取消 |
| `fml.common.eventhandler.Event` | `isCanceled` / `setCanceled` / `getResult` / `setResult`；`isCancelable()` 看类上有没有 `@Cancelable`，不可取消事件 `setCanceled(true)` 抛 `UnsupportedOperationException`（同 Forge） |
| `fml.common.eventhandler.SubscribeEvent`、`Cancelable` | 事件处理方法注解、可取消事件类注解 |

## 实跑验证（真实 Fabric 1.21.1 服务端）

`tools/fabric-1.21.1/smoke_server.py` 会用 Fabric 官方服务端安装器（MC 1.21.1 + Fabric Loader 0.20.1）起一个离线平坦世界服，
`mods/` 放本模组 + 两个演示用 legacy mod jar（`build_fabric.py` 生成）：

| 演示 legacy mod | mcversion | 探针字节码引用 | 经规则 → 宿主绑定 | 服务端实际返回 |
|---|---|---|---|---|
| `legacy-demo-block-1.20.1.jar` | 1.20.1 | `net/minecraft/world/level/block/Block` | 规范名不变 → intermediary | `net.minecraft.class_2248` |
| `legacy-demo-context-1.15.2.jar` | 1.15.2 | `net/minecraft/world/item/UseOnContext` | 改名 `world/item/context/UseOnContext` → intermediary | `net.minecraft.class_1838` |
| `legacy-demo-forge-1.12.2.jar` | 1.12.2 | `@Mod` + 3 个 `@Mod.EventHandler`；preInit 里 `MinecraftForge.EVENT_BUS.register(this)`，init 里 `post(new PingEvent("hello-bus"))`，`@SubscribeEvent` 收到 | 类名不动（无规则行）；`@Mod` 走 Forge 生命周期；事件总线走 shim | `modid=forgedemo lifecycle=preInit(Legacy Forge Demo)>init>postInit config=forgedemo.cfg bus=hello-bus` |

2026-12-26 实测日志（节选）：

```
Loading 5 mods:
	- legacyconnector-fabric 1.21.1-0.1.0
[main/WARN]: Found 2 non-fabric mods:
	- legacy-demo-block-1.20.1.jar
	- legacy-demo-context-1.15.2.jar
[legacyconnector-fabric] translation layer loaded at preLaunch: single class rule 4883 classes (439 modern era, 4444 legacy era), 20758 aliases; host Fabric 1.21.1 (intermediary)
[legacyconnector-fabric] check: 1.21.1 net/minecraft/world/level/block/Block -> net/minecraft/class_2248
[legacyconnector-fabric] served legacydemoblock (legacy-demo-block-1.20.1.jar, mcversion 1.20.1): 1/1 classes remapped -> legacy-demo-block-1.20.1-1.20.1-remapped.jar [on Knot classpath]
[legacyconnector-fabric] served legacydemocontext (legacy-demo-context-1.15.2.jar, mcversion 1.15.2): 1/1 classes remapped -> legacy-demo-context-1.15.2-1.15.2-remapped.jar [on Knot classpath]
[legacyconnector-fabric] game init: 2 legacy mod(s) served by the translation layer
[legacyconnector-fabric] probe demo.LegacyProbe#blockClassName -> net.minecraft.class_2248
[legacyconnector-fabric] probe demo.old.OldContextProbe#contextClassName -> net.minecraft.class_1838
[legacyconnector-fabric] forge lifecycle: forgedemo (demo.forgedemo.LegacyForgeDemo, version 1.2, mcversion 1.12.2): preInit>init>postInit (3 handlers)
[legacyconnector-fabric] probe demo.forgedemo.LegacyForgeDemo#report -> modid=forgedemo lifecycle=preInit(Legacy Forge Demo)>init>postInit config=forgedemo.cfg bus=hello-bus
[Server thread/INFO]: Done (1.308s)! For help, type "help"
```

重映射后的 `demo/LegacyProbe.class` 常量池：`#7 = Class #22 // net/minecraft/class_2248`、`0: ldc #7 // class net/minecraft/class_2248`。

## 装法

1. Fabric Loader ≥ 0.15.11、Java 21、Minecraft 1.21.1。
2. 把 `legacyconnector-fabric-1.21.1-0.1.0.jar` 放进 `mods/`；旧版本 Forge 模组（带 `mcmod.info`）也放 `mods/`。
3. 启动日志里能看到 `translation layer loaded at preLaunch` 与 `served <modid> ...`。

## 构建 / 测试

需要 JDK 21 与 Python 3（首次联网下载 fabric-loader 0.20.1 jar、Mojang 1.21.1 client mappings、Yarn 1.21.1 mergedv2）：

```
JAVA_HOME=/path/to/jdk-21 python3 tools/fabric-1.21.1/build_fabric.py   # 生成映射表 → 编译 → 打 jar → jar 内自检 → 演示 legacy mod jar
JAVA_HOME=/path/to/jdk-21 python3 tools/fabric-1.21.1/smoke_server.py   # 真实 Fabric 1.21.1 服务端冒烟测试（首次下载 MC 服务端 jar）
```

说明：`smoke_server.py` 会清掉子进程环境里的空代理变量（Fabric 安装器的 HTTP 客户端会被空 `http_proxy=` 弄崩），并用
`/etc/ssl/certs/java/cacerts` 作为 truststore（若存在）。

## 源文件

| 文件 | 职责 |
|---|---|
| `src/main/resources/fabric.mod.json` | 模组元数据：id `legacyconnector-fabric`，`preLaunch` + `main` 入口，`minecraft ~1.21.1` |
| `.../fabric/Fabric1211PreLaunch.java` | `PreLaunchEntrypoint.onPreLaunch()`：建翻译层、调 `Fabric1211LegacyMods.serveAll` |
| `.../fabric/Fabric1211TranslationLayer.java` | 用 `HostBinding.fabric1211` 构建 `TranslationLayer` 并单例持有（DCL） |
| `.../fabric/Fabric1211Names.java` | 读 jar 内 `legacyconnector/fabric/1.21.1-intermediary.tsv`（8,262 个类） |
| `.../fabric/Fabric1211LegacyMods.java` | legacy Forge 模组发现（`mcmod.info`）、重映射、挂 Knot 类加载器 |
| `.../fabric/ClassFileRemapper.java` | 纯 Java 类文件常量池重写（类引用 + 描述符），无 ASM 依赖 |
| `.../fabric/Fabric1211Mod.java` | `ModInitializer`：打印服务结果、跑 Forge 生命周期、跑 probe 自测 |
| `.../fabric/Fabric1211ForgeLifecycle.java` | 先注册 `@Mod.EventBusSubscriber` 静态监听类 → 找 `@Mod` 类 → 实例化 → 注入 `@SidedProxy` 字段 → 按 preInit/init/postInit 调 `@Mod.EventHandler` |
| `net/minecraftforge/fml/common/{Mod,ModMetadata,SidedProxy,FMLCommonHandler}.java`、`fml/relauncher/{Side,SideOnly}.java`、`event/FML*.java` | Forge 1.12.2 最小 shim（注解含 `@Mod.EventBusSubscriber`、元数据、三个生命周期事件、侧面/代理） |
| `net/minecraftforge/common/MinecraftForge.java`、`fml/common/eventhandler/{Event,EventBus,SubscribeEvent,Cancelable,EventPriority}.java` | Forge 1.12.2 事件总线 shim：对象或 `Class` 监听器、`EventPriority` 排序、取消后仅 `receiveCanceled` 处理器 |
| `fml/common/registry/{GameRegistry,IForgeRegistry,IForgeRegistryEntry}.java`、`registries/ForgeRegistries.java` | Forge 注册表 shim：String 键的内存注册表，`findRegistry`/`register`/`ForgeRegistries.BLOCKS` 等入口（真实游戏方块/物品注册在 stand-in 层） |
| `fml/common/network/{NetworkRegistry}.java`、`fml/common/network/simpleimpl/{SimpleNetworkWrapper,IMessage,IMessageHandler,MessageContext}.java` | Forge 1.12.2 网络 shim：`newSimpleChannel` + `registerMessage` + `sendToAll`/`sendToServer` 等，服务端线程内存分发（字节级跨端在 Fabric 网络移植） |
| `.../fabric/Fabric1211SelfCheck.java` | 无头自检（11 条翻译 + 3 条回退） |
| `tools/fabric-1.21.1/build_fabric.py` | 构建脚本（含演示 legacy mod jar 生成） |
| `tools/fabric-1.21.1/smoke_server.py` | 真实 Fabric 服务端冒烟测试 |

## 这一版的边界（实话）

- **只翻译类名**：方法/字段名（SRG / MCP 成员名）还没接。
- **Forge API 只是最小生命周期 + 事件总线 + 侧面 shim**：`@Mod`、`@Mod.EventHandler`、`@Mod.EventBusSubscriber`（自动注册静态监听类，
  不校验 modid/`value()` 侧过滤）、`ModMetadata`、三个生命周期事件类；`MinecraftForge.EVENT_BUS`（`register` 接受实例或 `Class`、`unregister`、`post`，
  `@SubscribeEvent` 的 `priority()` 排序与 `receiveCanceled()`、`@Cancelable` 取消短路）；`@SidedProxy` 字段注入（专用服务端取 `serverSide`）、
  `FMLCommonHandler.instance().getSide()`、`Side`/`SideOnly` 注解。
  未模拟：泛型事件过滤（父类监听器会收到子类事件，与 Forge 一致）、`IConfigurable`/配置 GUI、依赖排序、`IEventBus`/mod 专用总线。
  仍缺的 Forge API：`cpw.mods.fml.*`（1.7/1.8 时代的旧 FML 包名）、`FMLEventChannel`（1.12.2 的另一种网络通道）、依赖排序、`IConfigurable`/配置 GUI。
- **注册表 / 网络 shim 是“名字 + 内存分发”级**：`GameRegistry`/`ForgeRegistries` 只记录 `name -> value`，不创建真实游戏方块/物品（真实注册需要 MC 类 stand-in + 类/成员翻译齐备后再接）；  `SimpleNetworkWrapper` 只在服务端线程内存分发（`sendToServer` 跑 SERVER 侧处理器、`sendToAll` 跑 CLIENT 侧处理器），没有真正跨端字节流。
- **1.12.2 的 MC 类名已经连上**：`forward/1.12.2/mc-classes.tsv`（1.12.2 MCP → 1.14.4 Mojang，2374 类，由 `tools/compat/join_1122.py` 生成）把 1.12.2 的 `net/minecraft/block/Block` 扁平化到 `net/minecraft/world/level/block/Block`、`EntityPlayer` → `Player`、`World` → `Level` 等，再经 intermediary 表到 `class_*`。
- **只含 legacy 时代别名的类**（如 1.6.4 `net/minecraft/util/Icon` → 规范名 `net/minecraft/util/IIcon`）在 Fabric 绑定里保持规范名不变，不猜 intermediary 名。
- **1.12.2 里被 1.13/1.14 删掉或改形的类**（约 799 个）没有 1.14.4 对应物，保持 1.12.2 原名不猜；这些类的真实行为需要 stand-in/migrate 层再接。
- **泛型 `Signature` 属性不改写**；`ClassFileRemapper` 只动常量池里的类引用与描述符。
- **只在真实 Fabric 1.21.1 专用服务端验证过**（无客户端环境）；客户端（含 mixin 环境）未实跑。
- `Class.forName` 探针只用于自测（`probe.txt` 由演示 jar 自带），不是模组入口机制。
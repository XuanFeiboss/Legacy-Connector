# Legacy Connector · Fabric 1.21.1

Minecraft **1.21.1** 的 **Fabric** 模组形态：把加载期翻译层（单一类规则）带进 Fabric 宿主。

```
(源版本, 写出的类名) ──① 单一类规则 SingleClassRule──▶ 规范名（1.21.1 Mojang 名）──② Fabric 1.21.1 宿主绑定──▶ intermediary 名
```

- **① 第一段**：与 NeoForge 版完全同一份规则代码（`loader/.../loader/rule/`）和同一批类表（`loader/src/main/resources/legacyconnector/` 里的 notch / flat / class-renames / mc-classes）。
- **② 第二段**：`HostBinding.fabric1211(Map)` —— 规范名查 **1.21.1 Mojang → intermediary** 类表，得到 Fabric 生产环境真正认的名字
  （`net/minecraft/world/level/block/Block` → `net/minecraft/class_2248`）；表里没有的名字（模组自己的类、库）原样返回。
- **加载时机**：Fabric `preLaunch` 入口（`Fabric1211PreLaunch.onPreLaunch()`，在游戏类被读取之前），
  调 `Fabric1211TranslationLayer.load()`：一次建好 `TranslationLayer`，之后只读。

## 装法

1. 装好 Fabric Loader（≥ 0.15.11，Java 21）和 Minecraft 1.21.1。
2. 把 `legacyconnector-fabric-1.21.1-0.1.0.jar` 放进 `mods/`。
3. 启动后在日志里能看到：
   ```
   [legacyconnector-fabric] translation layer loaded at preLaunch: single class rule 4883 classes (439 modern era, 4444 legacy era), 20758 aliases; host Fabric 1.21.1 (intermediary)
   ```

## 构建

需要 JDK 21 与 Python 3（首次运行联网下载 fabric-loader 0.20.1 jar、Mojang 1.21.1 client mappings、Yarn 1.21.1 mergedv2）：

```
JAVA_HOME=/path/to/jdk-21 python3 tools/fabric-1.21.1/build_fabric.py
```

脚本做的事：下载 → 用**混淆名（official）**把 Mojang 客户端映射与 Yarn mergedv2 连接，生成
`build/fabric-1.21.1/generated-resources/legacyconnector/fabric/1.21.1-intermediary.tsv`（生成物，不入库）→
`javac --release 21` 编译规则包 + 本模组源码（classpath 只有 fabric-loader jar）→ 打 jar
（`fabric-1.21.1/build/legacyconnector-fabric-1.21.1-0.1.0.jar`）→ 跑 jar 内自检
`Fabric1211SelfCheck`（11 条翻译 + 3 条回退）。

## 源文件

| 文件 | 职责 |
|---|---|
| `src/main/resources/fabric.mod.json` | 模组元数据：id `legacyconnector-fabric`，`entrypoints.preLaunch`，`minecraft ~1.21.1` |
| `.../fabric/Fabric1211PreLaunch.java` | `PreLaunchEntrypoint.onPreLaunch()`：构建/获取翻译层并打印统计 |
| `.../fabric/Fabric1211TranslationLayer.java` | 用 `HostBinding.fabric1211` 构建 `TranslationLayer` 并单例持有（DCL） |
| `.../fabric/Fabric1211Names.java` | 读 jar 内 `legacyconnector/fabric/1.21.1-intermediary.tsv`（8,262 个类） |
| `.../fabric/Fabric1211SelfCheck.java` | 无头自检 main（退出码 1 表示失败） |

## 这一版的边界（实话）

- 这是**翻译层切片 1 的 Fabric 宿主绑定**：类名两段都通了，但还没接 Fabric 端的翻译管线（mixin 改写 / 引用重写 / 注册表桥），
  也还没有 Fabric 端的 legacy shim 槽——所以**还不能直接让 1.12.2 模组在 Fabric 上跑起来**；装进游戏能看到的是 preLaunch
  加载翻译层成功。
- **只含 legacy 时代别名的类**（NeoForge 绑定会送到 `legacyconnector/<family>/...` 的那些，如 1.6.4 `net/minecraft/util/Icon`
  → 规范名 `net/minecraft/util/IIcon`）在 Fabric 绑定里保持规范名不变，不猜 intermediary 名。
- **规则表的断点**同样原样保留：如 1.12.2 的 `net/minecraft/block/Block` 在单一规则里还没有连到 1.13.2+ 的
  `net/minecraft/world/level/block/Block`，所以 Fabric 绑定输出仍是 `net/minecraft/block/Block`（等 Slice 4 回填 1.12.2 → 1.13.2 别名行）。
- **未在真实 Fabric 客户端里启动验证**（云主机没有 MC 客户端环境）：验证 = 对 fabric-loader 0.20.1 API 编译通过 +
  在 fabric-loader jar 在 classpath 上时 `Fabric1211PreLaunch` 是 `PreLaunchEntrypoint` 实例且 `onPreLaunch()` 正常执行 +
  jar 内自检通过。
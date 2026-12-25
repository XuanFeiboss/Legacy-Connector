# 1.7 → 26.3 全覆盖路线图（fork 专用）

> 基线：`KyleBeep/Legacy-Connector` master `82fc3ef`（2026-12-23，v0.6.2 快照）。
> Fork：`XuanFeiboss/Legacy-Connector`。本文件只属于 fork，不是 upstream wiki 的一部分。
> 状态日期：2026-12-24。
>
> **2026-12-24 口径补充**：目标是**全版本互操作（all-to-all）**——任意宿主版本都能加载任意源版本的模组。
> 37 个节点的矩阵与顺序见 [`docs/UNIVERSAL-MATRIX.md`](UNIVERSAL-MATRIX.md)；本文件的 Phase 计划是其中"1.21.1 宿主 + 源版本补齐"的落地段。
>
> **2026-12-25 架构改动**：双 hub 作废，改为**加载期翻译层 · 单一类规则**——所有版本的类名规则归成一张表（别名 → 规范名 → 宿主绑定 → 加载器名字），细则见 [`docs/TRANSLATION-LAYER.md`](TRANSLATION-LAYER.md)。已落 Slice 1（`loader/.../loader/rule/` 6 个文件 + `LegacyModLocator` 1 行接线，独立 javac + 自检 ok）；Slice 2 接进翻译 pass 仍需先修 gate 环境（Phase 0）。

## 0. 先把"1.7 到 26.3 全部兼容"拆成三条可独立验收的轴

| 轴 | 含义 | 现状（2026-12-24） |
|---|---|---|
| **S · 源版本** | 能加载哪个年代编译的模组（1.7.10 … 1.20.1） | 全部版本都有入口（0.4–0.6 陆续建的），但成熟度从 Beta 到"groundwork"不等；没有一个版本叫"完成" |
| **H · 宿主版本** | 连接器自己跑在哪个 Minecraft / NeoForge 上 | **只有 MC 1.21.1 / NeoForge 21.1.268（Java 21）**。1.21.2 之后的宿主完全没开工 |
| **M · 现代模组** | 1.21.2 … 26.3 编译的模组装到同一个宿主 | 未开始。in-place 管线（1.20.1）只做到 1.20.1 → 1.21.1 这一级 |

"全部兼容"的验收口径按项目自己的评级体系（README 的 Maturity 列 + `docs/data/mods.json` / 兼容站）：

- 一个源版本算"兼容" = README 状态为 **Beta**：代表性内容模组在真实客户端可玩、服务端自测通过、已知问题有清单。
- "1.7 到 26.3 全部" = 每个版本 S 轴 ≥ Beta，**并且** H 轴有 26.3 的宿主构建，**并且** M 轴能装载 1.21.2–26.3 的模组。
- 提醒：即使 upstream 的 Beta 版本，兼容率也不是 100%（兼容站上 1.12.2 "works or better" 约 86 个模组，1.7.10 约 202 个）。所以"全部兼容"是**覆盖率目标**，不是绝对保证。

## 1. 现状清单

### 1.1 S 轴（源版本）

来自 README 的 Maturity 列（2026-12-24）：

| 版本 | 成熟度 | 备注 |
|---|---|---|
| 1.7.10 | **Beta**（最完整） | Thaumcraft 4、Witchery、HBM、Reika 系列、Galacticraft、GTNH 的大部分模组 |
| 1.12.2 | **Beta** | Atum 2、The Midnight、The Betweenlands、Scape and Run: Parasites、Abyssalcraft |
| 1.6.4 | **Beta** | Tinkers' Construct、Mo' Creatures、Twilight Forest、Forestry |
| 1.5.2 | **Beta** | Twilight Forest、AE1、BuildCraft、ComputerCraft、Forestry |
| 1.4.7 | **Beta** | RedPower 2、BuildCraft、ComputerCraft、AE1 |
| 1.20.1 | Alpha | in-place remap 到 1.21.1；108 模组 ATM 9 子集服务端可加载；客户端尚未整体进世界 |
| 1.19.2 | Alpha | 服务端 ATM 8 子集；未在客户端玩过 |
| 1.18.2 | Alpha | 服务端 ATM 7 子集；未在客户端玩过 |
| 1.17.1 | Alpha | 仅离线 link-check 268 个 jar；没跑过游戏 |
| 1.16.5 | Alpha | 133 个 ATM 6 jar 的专用服务端可启动并生成世界；未在客户端玩过 |
| 1.15.2 | Alpha（started） | 5 个小模组服务端加载；未在客户端玩过 |
| 1.14.4 | Alpha（started），nightly only | 6 个模组服务端加载（196 方块 / 200 物品）；`.obj` 模型缺 |
| 1.13.2 | 开发中（groundwork），nightly only | 约一半 1.13.2 模组可完整翻译；没有任何模组进过游戏 |
| 1.11.2 | Alpha（started） | 仅离线检查 + 服务端测试 |
| 1.10.2 | Alpha（started） | 同上 |
| 1.9.4 | Alpha（started） | 同上 |
| 1.8.9 | Alpha（started） | 部分模组服务端可加载（BoP、BuildCraft Energy 还不行）；客户端未测 |
| 1.7.2 | Alpha | 1.7.10 shim 的 source 版本；17 个 jar 离线检查；没跑过服务端/客户端 |
| 1.3.2 | Alpha | 翻译到 1.4.7 层；只在服务端测过 |
| 1.2.5 | Alpha | 十来个小编组模组客户端可注册并渲染；6 个小模组生存可玩 |
| 1.1 / 1.0 | Alpha（started），nightly only | 小 ModLoader 模组可进服务端；没在客户端玩过 |
| Beta 1.7.3 | Alpha（contributor-maintained） | ModLoader / Forge 1.0；实体与世界生成不完整 |

结论：**S 轴 1.7 → 1.20.1 没有真空区**，但只有 5 个版本到 Beta；1.13.2 是唯一真正只有 groundwork 的版本；1.16.5–1.20.1 与 1.8.9–1.11.2 是 Alpha（离线/服务端级）。

### 1.2 H 轴（宿主版本）

- 当前：`gradle.properties`：`minecraft_version=1.21.1`、`neo_version=21.1.268`、Java 21。
- upstream 的离线测量（`tools/dev/agent-tasks/host-*-symbol-diff.tsv`，2026-11-24，见 `docs/wiki/Host-1.21.4-Estimate.md`）：

  | 宿主 | 失效成员引用（占 10,110） | 说明 |
  |---|---|---|
  | 1.21.4 | 684（6.8%） | 165 个 override 断、38 个 new abstract 未实现、25 个 mixin selector 断 |
  | 1.21.5 | 1,171（11.6%） | 新增渲染管线大改（GlStateManager 状态类消失，131 条 blaze3d 引用） |
  | 1.21.8 | 1,319（13.0%） | |
  | 1.21.11 | 2,298（22.7%） | Mojang 改名（ResourceLocation → Identifier）、148 个类移动 |

- upstream 估算：**首次 bump 到 1.21.4 约 10–14 周（单人）**，大头在客户端渲染（3–5 周）、配方重写、item/block/entity 构造、1.20.1 in-place 表、144 个 mixin。
- **26.x（26.1 / 26.2 / 26.3）upstream 还没量过**：现有的 `host_symbol_diff.py` 只跑到 1.21.11。要支持 26.3，第一件事就是把它量出来。
- upstream 已经做了 7 个隔离步骤（`HostRegistries`、`HostProperties` 等，见 `core/host/`）；`Host-Version-Upgrades.md` 里还有 6 个"proposed next"没收尾（11 个 shim 站点、`HostResourceLocations`、`HostRecipes`、`HostRenderers`、`HostTools`、`HostVersion` 常量 + per-host source set）。

### 1.3 M 轴（现代模组跨版本）

- 现有 in-place 管线是 1.20.1 → 1.21.1 的：`Forge1201Transformer`、`Mc1201Migration`、`CallRewrites1201`、`SoftLink1201`、`Mc1201Tables`（138 个文件，1044 个现代 import）。
- 要装载 1.21.2 … 26.3 的模组，需要把这条管线泛化成"N → N+1 阶段表"链（1.21.1 → 1.21.4 → … → 26.3）。目前**没有设计文档、没有代码**。
- 与 H 轴共用宿主适配层（`core/host`）与 `HostVersion` 双代码路径。

### 1.4 代码规模（`82fc3ef`）

- 14,750 次提交；`src/main/java` 10,321 个 Java 文件（其中约 5,200 是手写 shim 类）；`loader` 601 个；测试 2,682 个。
- upstream 每天仍在合并（12-23、12-24 都有 batch merge）。fork 必须定期 `merge upstream/master`。

## 2. 阶段计划（可验收的里程碑）

### Phase 0 — fork 基线与工具链（本次）

- [x] fork 到 `XuanFeiboss/Legacy-Connector`，clone 到云主机，加 `upstream` remote。
- [x] 本文件 + `universal/1.7-26.3` 分支。
- [~] 云主机可复现构建：JDK 21（`/home/user/jdk/jdk-21.0.13.1+2`）、Gradle 9.9.0 分发包、
  `GRADLE_USER_HOME=/home/user/.cache/lc-gradle-home`、`~/.cache/lc-gradle-home/init.d/redirect-neoforged.gradle`
  把被墙的 `maven.neoforged.net` 重定向到可达的 `maven.creeperhost.net` 镜像，
  `JAVA_TOOL_OPTIONS=-Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts`（沙箱 CA）。
- [ ] `bash tools/dev/gate.sh` 输出 `gate: ok`（compile + generateShimIndex + check）。

  **2026-12-24 实测：卡在 NeoForm 的 `decompile` 步骤，云主机内存不够。**
  - 云主机 cgroup `memory.max = 4 GiB`，无 swap（`swapon` 被容器策略拒绝 `Operation not permitted`），`memory.max` 只读不能调。
  - NeoForm 1.21.1 的 `config.json` 给 decompile 步骤写了 `-Xmx4G`；实测把它改到 `-Xmx2G` 并把 Gradle 堆压到 768M 后，
    vineflower 开始跑约 1 分钟内整台机器重启（`uptime` 归零）。上一会话在别的项目里同样死在这一步（`BUILD FAILED in 8m 17s`，`decompile` 节点失败）。
  - 结论：**这个 4G 云主机跑不完 `createMinecraftArtifacts`**；要过 gate 需要 ≥8G 内存的机器，或在能跑 NeoForge 工具链的本机/CI 上跑。
    已经验证可用的部分：Gradle 9.9.0 启动、插件解析（fooJay / moddev）、仓库镜像重定向、依赖下载、NFRT 的 download/strip/merge/rename 全部走了缓存。

### Phase 1 — 宿主隔离收尾（在 1.21.1 上纯重构，零行为变化）

依据 `docs/wiki/Host-Version-Upgrades.md` §Isolation steps 的 "Proposed next"：

1. ~~11 个 shim 站点改走 `HostRegistries`。~~ **已做（2026-12-24，commit `cb81028`）**：实测 `legacyconnector/` 下还有 18 处直接 `BuiltInRegistries.X.get(`，已全部改走 `HostRegistries.get(...)`（12 个文件，1.21.1 上语义相同）。**未过 gate 验证**（4G 云主机编译被 decompile 卡住，见 Phase 0）。
2. `HostResourceLocations`（或 bump 时直接 sed：`ResourceLocation` → `Identifier`，770 文件）。
3. `HostRecipes` 适配器（RecipeManager / RecipeHolder / Ingredient 读取，约 347 处）。
4. `HostRenderers` 门面（EntityRenderersEvent / EntityRenderer 基类，隔离 render state 拆分）。
5. `HostTools` 适配器（Tier / ArmorMaterial，约 385 处）。
6. `HostVersion` 常量 + per-host source set（`src/host/1.21.1`、`src/host/1.21.4`）。

验收：`gate: ok` + 回归套件通过；`core/host` 之外不新增直接 host API 调用。

### Phase 2 — Host 1.21.4（第一次宿主升级）

按 upstream 的测量与估算拆包（10–14 周单人，可多 worker 并行）：

- 1.21.2/1.21.4 item/block 构造（`setId(ResourceKey)`、data-driven item model definitions、`Item.use` 返回值）。
- 配方系统重写（`RecipeHolder` / `RecipeInput` / `placementInfo` / `RecipeDisplay`）。
- 实体渲染 render state（`EntityRenderer<T, S extends EntityRenderState>`）。
- Registry access（`Optional<Holder.Reference<T>>` / `getValue`）。
- `hurtServer(ServerLevel, ...)`、显式 `ServerLevel`。
- 144 个 mixin + 94 行 access transformer 逐条 retarget（`MixinSelfCheckHook` 会大声报错）。
- 1.21.4 阶段渲染管线还不用动（1.21.5 才炸 `GlStateManager` 状态类）。

验收：`host/1.21.4` 分支上 1.7.10 与 1.12.2 各 ≥1 个内容模组在客户端进世界；`host_symbol_diff` 对 1.21.4 归零或白名单化；gate + 冒烟通过。

### Phase 3 — Host 1.21.5 → 1.21.8 → 1.21.11 → 26.x → 26.3

宿主链条（NeoForge Maven 元数据，经 `maven.creeperhost.net` 镜像确认，2026-12-24）：
21.2 → 21.3 → 21.4 → 21.5 → 21.6 → 21.7 → 21.8 → 21.9 → 21.10 → 21.11 → 26.1 → 26.2 → **26.3**（最新 26.3.0.119；镜像上已有 26.4）。
也就是从 1.21.1 到 26.3 共 **12 个宿主大版本**要跨。

每一步固定循环：

1. `tools/dev/host_symbol_diff.py` 对新宿主量出 TSV（先补：**26.3 还没测**，先拿到 NeoForge 26.3 的 compile classpath）。
2. 按子系统分类：mechanical / signature_changed / removed / override / new_abstract / mixin selector。
3. 按子系统分批（entities → items → rendering → recipes → blocks → client core → …）。
4. 同 Phase 2 的验收。

已知难点：1.21.5 的 render pipeline 与 NBT `Optional` getter（35 处）；1.21.11 的 Mojang 改名（148 个类移动，22.7% 引用破）；26.x 尚未测量。

### Phase 4 — 源版本补全（S 轴）

沿用 `CLAUDE.md` 的次序（除非明确点名，不跳跃）：

1. 1.11.2 → 1.10.2 → 1.9.4 → 1.8.9：Alpha → Beta。
2. 1.13.2：groundwork → Alpha（先让一个模组进服务端）→ Beta；顺带 1.14.4 / 1.15.2 从 "started" 推到 Beta。
3. 1.16.5 → 1.17.1 → 1.18.2 → 1.19.2 → 1.20.1：Alpha → Beta。
4. 1.7.10 / 1.12.2：清已知问题清单；1.2.5 / 1.3.2 / 1.1 / 1.0 / b1.7.3 收尾。

### Phase 5 — 现代模组（M 轴）

- 把 1.20.1 的 in-place 管线（`Mc1201Migration` / `CallRewrites1201` / `SoftLink1201` / Forge facade）从"单跳 1.20.1→1.21.1"泛化为"逐级阶段表"。
- 第一刀：1.21.1 → 1.21.4 的 in-place 迁移可行性 probe（`gap` 工具链的 1.21.4 版）。
- 与 H 轴共用 `HostVersion` / per-host source set；到 26.3 需要一串阶段表。

## 3. 估算与风险（照抄 upstream 数字，不另拍脑袋）

| 项 | 来源 | 数字 |
|---|---|---|
| 首次 bump 到 1.21.4（单人） | `Host-Version-Upgrades.md` | 10–14 周 |
| 1.18.2 | `Version-Roadmap.md` | 14–18 agent-days（4–5 天 wall-clock） |
| 1.16.5 | `Version-Roadmap.md` | 35–50 agent-days（10–14 天 wall-clock） |
| 1.19.2 Alpha | `Version-Roadmap.md` | 10–14 天（5 agents） |
| 1.21.4 符号差 | `Host-1.21.4-Estimate.md` | 684 / 10,110 引用（6.8%） |
| 1.21.11 符号差 | 同上 | 2,298 / 10,110（22.7%） |

风险：

- **这是多季度工程，不是一次提交。** fork 不是"改完就能发"的补丁仓库；它需要长期维护、持续 merge upstream（upstream 每天都有提交）。
- **26.x 未测量**；NeoForge 26.3 的 classpath 在云主机上还没拿到（`maven.neoforged.net` 被墙，镜像 `maven.creeperhost.net` 是否提供 26.3 待查）。
- **"全部兼容"没有终点**：upstream 自己说 per-version 覆盖率也只是部分模组（Beta 层 1.7.10 约 202 个、1.12.2 约 86 个 "works or better"）。目标改成"逐版本把 Beta 线抬到 1.0 质量 + 宿主跟到 26.3"更现实。
- upstream 的单维护者节奏很快（14,750 commits / 5,553 个它自己统计的类）；fork 的分支要积极 rebase/merge，别偏离。

## 4. fork 的工作约定

- 分支：`universal/1.7-26.3`（路线图/主干）、`host/1.21.4`（第一次宿主升级）、`src/<version>`（源版本补齐）。
- 遵守 upstream 的设计规则：`AGENTS.md` / `CLAUDE.md` / `tools/dev/agent-tasks/BRIEF.md`（通用优先、native extension points、`gate.sh`、测试三层）。
- 每次推进后更新本文件的状态表与 `README.md` 的 Maturity 列（fork 自己的）。
- 与 upstream 同步：`git fetch upstream && git merge upstream/master`（merge，不 rebase/不强推）。

## 5. 参考

- `docs/wiki/Version-Roadmap.md` — 源版本顺序与理由、估算、mod 数量证据。
- `docs/wiki/Host-Version-Upgrades.md` — host 改动清单、估算、隔离步骤。
- `docs/wiki/Host-1.21.4-Estimate.md` — 1.21.4 / 1.21.5 / 1.21.8 / 1.21.11 实测符号差。
- `docs/wiki/Compatibility-and-Status.md` — 逐版本状态与已知问题。
- `README.md` — 状态表（Maturity）。
- `CLAUDE.md` — 路线图规则与各版本入口。
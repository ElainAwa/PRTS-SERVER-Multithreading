# PRTS Server

> English: [README.md](README.md)

[![Release](https://img.shields.io/github/v/release/ElainAwa/PRTS-SERVER-Multithreading?include_prereleases&label=Release&color=5865F2)](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/releases) [![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-62B47A.svg)](#平台与许可) [![NeoForge](https://img.shields.io/badge/NeoForge-21.1.x-D97736.svg)](#平台与许可) [![Java](https://img.shields.io/badge/Java-21-5382A1.svg)](#快速上手) [![Status](https://img.shields.io/badge/Status-预发布版-E05D44.svg)](#稳定性说明与问题反馈) [![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

**PRTS** 是基于 **Arclight** 与 **NeoForge 21.1.x** 构建的实验性 **Minecraft 1.21.1** 多线程混合服务端，面向 NeoForge 模组与 Bukkit / Spigot / **Paper 1.21.1** 插件并存的多核运行场景。

PRTS 不采用有损近似计算，也不采用强行割裂世界导致模组大面积失效的硬分区模式，而是将真实服务端 tick 工作迁移到按依赖划分的多核并行内核，同时保留模组与插件语义。**所有并行开关默认均为 `false`**，未显式开启时行为与上游 Arclight 保持一致。

> **预发布提示：** PRTS 仍处于活跃开发期，受限于维护者精力与测试资源，无法覆盖庞大的 NeoForge 模组生态。**当前不保证生产稳定性**——开启多线程前请务必做好存档备份；如遇 Bug、模组冲突或卡顿，欢迎通过 [GitHub Issues](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/issues/new/choose) 附上日志或 Spark 报告反馈。

---

## 架构概览

PRTS 将服务端 tick 计算卸载至独立工作线程池，主线程专注于调度协调、网络与事件边界以及确定性收敛：

```text
主线程（帧调度协调 · 网络与事件边界 · 确定性收敛）
 ├──► 统一区域 DAG 与独立工作线程池
 │      ├── 实体与 AI ───────── 冲突分片并发波次 + 并发 POI / Brain 结构
 │      ├── 方块实体与模组 ──── 有界互不相交的拓扑岛屿
 │      ├── 世界刻与爆炸 ────── 计划刻 / 随机刻、自然刷怪、并行爆炸
 │      └── 多世界与玩家区域 ── 多维度并发 + 32×32 玩家区域批处理
 │
 ├──► 过载区域预算隔离
 │      └── 按扇区公平切片，仅限流超载基地，健康区域保持流畅
 │          （玩家、村民与 Create 列车 / 动态结构全程豁免）
 │
 └──► 并发区块生成、光照与区域 I/O 管线
        └── 逐位一致的多核地形生成、去重光照求解、后台并发存档
            与工作线程冷区块非阻塞读取
```

- **主线程卸载执行**：每帧按真实交互与区块边界划分为有界互不相交的岛屿交由工作线程池并发执行，并支持在实体波次期间提前并行启动适格原版与模组方块实体；主线程不再代工工作线程任务，专注于调度协调与帧末收敛。
- **可选过载区域隔离**：统计各扇区 tick 开销，开启 `region-budget-slicing` 后按 `kernel.yml` 中的可调阈值仅对超载的 128×128 基地或工业区执行轮转限流，在不破坏跨区域模组机制的前提下避免单点拖垮全服；玩家、村民与 Create 列车/动态结构全程豁免。
- **非阻塞区块与 I/O 管线**：区块生成、去重光照求解、并发区域文件 I/O 与后台存档均在工作线程并发完成，地形与生物群系逐位一致；工作线程访问冷区块时不阻塞等待磁盘 I/O。
- **基座深度重构与低侵入 Mixin**：实体分区、POI 存储、Brain/AI 表、区块缓存与追踪网格均重构为无锁读或并发结构；核心热路径优先采用可组合的 `MixinExtras` 包装器，避免高冲突 `@Redirect` 与破坏性 `@Overwrite`。

---

## 模组与插件兼容

### 当前模组适配范围
受限于精力与测试条件，**目前仅对以下模组做过深入的字节码审计与实服并发加固**：

- **机械动力（Create）**（动力学、物流、动态结构与并发碰撞，以及 Factory Controller、More Machines、Connected、Blazing Hot、Aeronautics / Sable 等常见附属）
- **模拟殖民地（MineColonies）**
- 实服整合包中遇到的若干针对性兼容修复（如 SophisticatedCore / Backpacks、FunctionalStorage、RTS Building、Hundred Years War）

**其余模组（如 AE2、Mekanism、Refined Storage 以及更广泛的 NeoForge 生态）尚未进行专门的深度适配。** 在 `mod-parallel: true` 下，它们依赖 PRTS 的通用兼容层运行，仍需社区实测与反馈逐步完善：

- **加载期自动安全分析**：通过字节码 ASM 分析识别可安全并行的无状态模组类与 NeoForge tick 监听器（`EntityTickEvent` / `PlayerTickEvent`），并在开服时扫描提示潜在的第三方静态状态钩子风险；工作线程触发的世界与广播回调确定性延后回主线程，保留事件取消语义。
- **按类渐进式故障隔离**：跨岛冲突按「足迹吸收 → 邻域扩展 → 局部回退 → 带冷却探活的通道隔离」逐级收紧；运行时异常仅隔离问题类本身，不影响同模组内其余健康类的并行执行。
- **零代码运维覆盖**：遇到不兼容模组，无需改代码，在 `prts-config/mod-topology.yml` 中按模组 ID 或 Java 包前缀将其固定回主线程，执行 `/prts reload` 即可热生效。

### Paper 1.21.1 与 Bukkit / Spigot 插件
- 集成官方 **`paper-api:1.21.1`**，支持纯 **`paper-plugin.yml`** 生命周期（`PluginLoader`、`PluginBootstrap` 与 Mojang 映射插件），同时兼容标准 Bukkit 与 Spigot 插件。

---

## 快速上手

### 环境要求与下载 / 构建
环境要求：**Java 21**（Minecraft `1.21.1` / NeoForge `21.1.x`；精确锁定的 NeoForge 构建号见 [gradle/libs.versions.toml](gradle/libs.versions.toml)）。

- **直接下载预构建发行版**：前往 [GitHub Releases](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/releases) 下载最新的 `PRTS-neoforge-1.21.1-*.jar`。
- **从源码自行构建**：

```bash
# 构建 NeoForge 服务端核心
# 快照产物位于 bootstrap/build/libs/，带提交哈希与校验记录的归档产物位于 bootstrap/build/artifacts/
./gradlew :bootstrap:neoforgeJar
```

### 启动服务端
首次启动会自动下载 NeoForge 运行依赖（需联网）。200+ 重型整合包建议使用 **分代 ZGC**（或调优的 **G1GC**）以控制停顿时间：

```bash
java -Xms4G -Xmx12G -XX:+UseZGC -XX:+ZGenerational \
  -jar PRTS-neoforge-1.21.1-<version>.jar nogui
```

目录结构：
- `mods/` — NeoForge 1.21.1 模组
- `plugins/` — Bukkit / Spigot / Paper 1.21.1 插件（支持 `plugin.yml` 与纯 `paper-plugin.yml`）
- `prts-config/` — 首次启动自动生成（`kernel.yml`、`fixes.yml`、`modsupport.yml`，以及可选的 `mod-topology.yml`）

### 开启多线程模式
编辑 `prts-config/kernel.yml`（所有并行开关默认均为 `false`），保存后执行 `/prts reload` 或重启服务端生效：

```yaml
enabled: true

features:
  # === Core Parallel Switches ===
  # 实体、AI、方块实体、计划刻/随机刻与多世界并行执行
  entity-parallel: true
  # 区块生成、光照计算与并发区域 I/O / 存档
  chunk-parallel: true
  # 模组与插件并行执行（需先开启 entity-parallel）
  mod-parallel: true
  # 工作线程数（0 = 按 CPU 核数自动配置，范围 0..32）
  worker-count: 0

  # === Overload Protection ===
  # 过载 128x128 区域时间片限流（默认关闭）
  region-budget-slicing: false
  # 触发过载限流的全局 MSPT 阈值（ms，超过 45ms 时同步等比放宽域阈值，范围 25..100）
  region-budget-trigger-ms: 45
  # 过载下单个域的扇区时间片预算（ms，范围 6..40）
  region-budget-slice-ms: 16
  # 单个岛屿/扇区触发重负载冷却的耗时阈值（ms，范围 8..50）
  region-budget-offender-ms: 15

  # === Diagnostics ===
  # 可选：周期性内核诊断与卡顿归因日志
  diagnostics-logging: false
```

### 零代码固定不兼容模组
若某模组在 `mod-parallel: true` 下出现报错或行为异常，可创建或编辑 `prts-config/mod-topology.yml` 并执行 `/prts reload` 热生效（无需重启）：

```yaml
l0-pinned-mods:
  - example_mod_id

l0-pinned-packages:
  - com.example.mod.unsafe
```

### 常用命令

| 命令 | 说明 |
|---|---|
| `/prts status` | 查看实时 TPS、MSPT、堆内存、CPU 与各线程组占用 |
| `/prts status workers` | 查看各工作线程 CPU 占用 |
| `/prts status cores` | 查看 CPU 分核利用率 |
| `/prts kernel` | 查看内核概览、已启用并行域与区域预算状态 |
| `/prts kernel modcompat` | 查看模组调度分级、熔断状态、生效的预算阈值与已加载拓扑规则 |
| `/prts perf [start [5-30]]` | 内置双通道（主线程 + Worker）热点剖析器（玩家可用；无缓存时自动采样 10 秒） |
| `/prts perf chunks\|blocks\|entities\|types [main\|worker] [页]` | 查看按区块、方块实体、实体或类型分页的交互式热点榜单 |
| `/prts perf near [main\|worker] [半径]` | 查看当前位置周边的卡顿热点 |
| `/prts perf glow [main\|worker\|off] [半径]` | 游戏内 3D 发光高亮框 + 悬浮耗时标注（无需客户端模组） |
| `/prts reload` | 热重载 `prts-config/` 配置（含区域预算阈值）与 `mod-topology.yml`（无需重启） |

---

## 稳定性说明与问题反馈

PRTS 目前仍处于实验阶段，**不保证生产环境稳定性**。完善更多模组适配与消除边缘卡顿非常依赖社区的实际反馈：

- **遇到崩溃、并发 Bug 或模组机制异常**：请提交 [错误报告](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/issues/new?template=bug-report-cn.yml) 或 [模组兼容反馈](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/issues/new?template=mod-compat-cn.yml)，并附上完整 `logs/latest.log`、崩溃报告、`prts-config/kernel.yml` 与 `/prts kernel modcompat` 输出。
- **遇到卡顿或 TPS 下降**：请在卡顿期间抓取**全线程 Spark 剖析报告**：
  ```text
  /spark profiler start --thread *
  # 等待卡顿持续 1–2 分钟后执行：
  /spark profiler stop
  ```
  将生成的 Spark 链接连同 `/prts status` 和 `/prts kernel modcompat` 输出一并提交至 [性能与卡顿反馈](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/issues/new?template=performance-report-cn.yml)。

### 早期受控测试参考
> *注：早期在 i9-14900KF 上的受控测试（以合成载荷或无真实玩家强加载存档为主，非最新构建的真实在线基准）曾测得 8,000 正常 AI 实体 20.00 TPS、三维度 450 模拟玩家 ~40.1 ms MSPT、以及 5×–7× 逐位一致区块生成提速。重型整合包实服表现因模组组合与基地形态差异很大，请以自身环境的 Spark 实测为准。*

### 验证工具与路线图
- **动态审计工具链**：[tools/mixin-dynamic-test/](tools/mixin-dynamic-test/README.md) 提供独立于生产制品的 Mixin 清单提取、导出字节码 ASM 校验、多配置矩阵检查与真实 tick 行为冒烟测试（生产 jar 不含任何测试探针）。
- **后续方向**：持续修复实服稳定性问题并联合社区逐步扩展模组适配 → 评估默认开启资格 → 面向计算密集型热路径探索可选 C++20 原生加速 → 探索多实例逻辑服务端扩展。

---

## 平台与许可

- **支持平台**：**仅支持 NeoForge 21.1.x（Minecraft 1.21.1）**。仓库保留上游 `arclight-fabric` 目录但不做维护与适配，不支持 Forge。
- **分支说明**：`base/new-kernel`（活跃开发主线）· `legacy/old-framework`（历史原型归档）。
- **相关链接**：[GitHub 仓库](https://github.com/ElainAwa/PRTS-SERVER-Multithreading) · [问题反馈](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/issues) · [发布页](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/releases) · [贡献指南](CONTRIBUTING.md) · [行为准则](CODE_OF_CONDUCT.md)
- **许可协议**：**GPL-3.0**（[LICENSE](LICENSE)），归属与上游声明见 [NOTICE.zh.md](NOTICE.zh.md)、[THIRD-PARTY.md](THIRD-PARTY.md)、[UPSTREAM.zh.md](UPSTREAM.zh.md)。

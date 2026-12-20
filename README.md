# PRTS Server

> 中文版：[README_zh.md](README_zh.md)

A multithreaded **Minecraft 1.21.1** server built on Arclight and **NeoForge 21.1.250**, running NeoForge mods and Bukkit/Spigot plugins side by side. PRTS migrates real server tick work domain by domain onto a multi-core parallel kernel while keeping hot-path allocations and steady-state heap footprint low:

- **450 dispersed active players** across Overworld, Nether, and End: **`40.08 ms`** avg / **`36.10 ms`** P50 MSPT at **`51.7%`** total CPU, zero Full GC.
- **204-mod production save (9.0 GB, 5 active MineColonies + mega Create bases)**: **`35.37 ms`** avg / **`31.6 ms`** 10s med MSPT (**`20.00 TPS`**, **`~9.9 GB`** steady RSS, **`6.7%`** CPU) with `mod-parallel: true`, cutting **`11.5 ms/tick` (`-24.6%`)** off the `46.89 ms` mod-parallel-off baseline.
- **8,000 normal-AI entities** (10-minute soaks across 1,400–2,300+ loaded chunks): **`20.00 TPS`** with **~1.1–1.6 GB** post-GC live heap, zero Full GC.
- **Multi-core worldgen & saves**: **`430.9 chunks/s`** pure NeoForge (`5.2×–5.7×`) and **`182.5 chunks/s`** steady on a 204-mod pack (`7.19×`), bit-identical terrain and biomes.

Currently at `0.1.0-SNAPSHOT` — core parallel domains and the mod/plugin parallel compatibility layer are implemented; the project is now entering broad stability, heavy-modpack, and plugin verification.

## Architecture

### Parallel Kernel
Vanilla Minecraft executes entities, AI, chunks, lighting, block entities, scheduled ticks, and networking on a single main thread, dropping TPS long before multi-core CPUs approach saturation. Rather than bolting on simplified off-thread approximations, PRTS moves real game execution and state commits onto a unified parallel kernel.

Each tick, the main thread freezes due work and partitions actors deterministically by real dependencies (interactions, combat, POI targets, chunk/device islands). Disjoint work runs concurrently across a work-stealing pool while conflicting groups execute in small ordered components. World mutations converge deterministically with per-actor and per-domain fault isolation, bounded wait points, and per-domain tick budgets.

### Deep Base Integration & Compatibility
Wrapping a single-threaded host in coarse locks introduces contention, extra copies, and memory bloat. PRTS refactors hot host structures—entity lookups and sections, chunk visibility caches, POI storage, Brain/AI tables, lighting, and tracking grids—into lock-free snapshots and concurrent primitive structures to keep GC pauses low.

Modded entities, block entities, scheduled ticks, and custom AI are governed by an opt-in **Mod & Plugin Parallel Compatibility Layer** (`mod-parallel: false` by default). A read-only method-level ASM safety analyzer automatically proves stateless local mod classes for spatial/topology parallel waves (`L1_5_TOPOLOGY`), declarative base-class rules cover major multi-block/network mods (Create, AE2, MineColonies, Mekanism, Refined Storage, FunctionalStorage, plus operator-configurable `prts-config/mod-topology.yml`), and per-class circuit breakers with adaptive chunk footprints automatically isolate unexpected concurrent faults without demoting healthy classes. NeoForge and Bukkit/Spigot event semantics remain intact, and parallel kernel features stay opt-in (`enabled: false` by default) so out-of-the-box behavior matches upstream.

### Optional Long-Term Extensions
- **C++20 Native Acceleration**: Optional native offload for well-bounded, compute-heavy vanilla hot paths where benchmarks show clear net gain, keeping the pure-JVM path self-contained.
- **Multi-Instance Logical Server**: Coordinating multiple server instances into a single logical world/server to scale past single-host limits toward 1,000+ concurrent players.

## Milestones

| Period | Milestone | Status | Summary |
|---|---|---|---|
| 2026-07 – 09 | **Legacy Exploration** (`legacy/old-framework`) | Archived | Earlier multithreading prototype archived for historical reference |
| 2026-11 | **New Kernel Foundation** (`base/new-kernel`) | Done | Rebuilt per-tick planner, job graph, commit log, wait/budget controls, and write guards on Arclight + NeoForge 21.1.250 |
| 2026-11 – 12 | **Full Entity & AI Domain Takeover** | Done | Conflict-partitioned parallel entity/AI write waves, concurrent entity/POI/Brain structures, conservative mod admission & circuit breakers; passed 8,000-entity 10-minute soaks and chain TNT stress tests |
| 2026-12 | **Chunk, Lighting, Save & Explosion Parallelism** | Done | Parallel chunk generation, region I/O, deduplicated lighting, background saves, bit-identical worldgen optimizations, and parallel explosion raycasts/exposure |
| 2026-12 | **Block Entities, Scheduled Ticks, Multi-World & Player Regions** | Done | Island-partitioned block/fluid scheduled ticks and random ticks, device-graph parallel block entities, concurrent multi-world ticking, and 32×32 parallel player-region moves/ticks |
| 2026-12 | **Throughput Tuning & Heavy-Modpack Hardening** | Done | Lock-free primitive caches, zero-alloc worldgen/fluid hot paths, full-speed high-speed flight chunk loading, `minecraft:` command aliases, grouped `prts-config/`, and 200+ modpack stability hardening; 450-player 3-dim MSPT down to `40.08 ms` |
| 2026-12 | **Mod & Plugin Parallel Compatibility Layer** | Done | Opt-in `mod-parallel` tiered wave runtime (`L0`/`L1`/`L1.5`/`L2`), method-level ASM safety prover, per-class circuit breakers, adaptive footprints, declarative network rules (Create/AE2/MineColonies/Mekanism/RS/FunctionalStorage), per-section hard-collision index, and vanilla/mod concurrency hardening (`Ingredient`, `CapabilityListenerHolder`, Alternate Current); 9.0 GB 204-mod save down from `46.89 ms` to `35.37 ms` |
| Current | **Broad Stability Verification & Default-On Qualification** | In Progress | Long-duration multi-dimension soaks, diverse production modpack/plugin regression testing, and qualifying verified domains for default-on promotion |
| In Progress | **Modular Paper API 1.21.1 Compatibility** | In Progress | Transitioning from temporary Spigot-patched shims to an official `paper-api:1.21.1-R0.1-SNAPSHOT` base under an isolated, kernel-decoupled compatibility module |
| Optional | **C++20 Native Acceleration & Multi-Instance Logical Server** | Optional | Optional native hot-path offload and multi-instance scaling toward 1,000+ players |

## Benchmarks

Measured on an **i9-14900KF (32 logical threads)**, **real Overworld / Nether / End (not superflat)**, and **normal AI (no NoAI/Marker shortcuts)**.

### 450 Dispersed Active Players Across 3 Dimensions (Real Protocol Bots, G1GC)

270 Overworld / 100 Nether / 80 End (`view-distance=4`, `simulation-distance=4`, 24K–25K live entities, >1.06M moves, >678K digs, >714K swings, >85K teleports, 180 respawns):

| Configuration | Steady MSPT Avg (Min Window) | Steady P50 (Min P50) | Server CPU | GC & RSS | Full GC / Disconnects / Errors |
|---|---|---|---|---|---|
| Single-World Serial Baseline | `~289.6 ms` | `218.4 ms` | — | `save-all 34.1 s` | 0 / 0 / 0 |
| Initial Multi-World + Player-Region | `~73.6 ms` | `66.9 ms` | ~55% | — | 0 / 0 / 0 |
| **Current (24w)** | **`40.08 ms`** (**`37.30 ms`**) | **`36.10 ms`** (**`32.70 ms`**) | **`51.7%`** (16.5c) | **G1GC `8.57 s` · RSS `16.0 GB`** | **0 / 0 / 0** (`Exit code: 0`) |

- **Worker Scaling (same build, 3 dimensions, G1GC)**: `4w = 75.00 ms` → `8w = 51.97 ms` (`1.44×`) → `16w = 43.07 ms` (`1.74×`) → **`24w = 40.08 ms`** (**`1.87×`**, pre-generated world reference `39.53 ms` avg / `35.37 ms` P50).
- **Regression Verification**: `1,563` unit tests (`1,562` passed, `0` failures, `1` skipped); live verified cobblestone generators, pistons, `448/448` hopper-furnace item conservation, `/reload` safe-point recovery, 204-modpack 200-bot soak (`0` errors), and `0` Mixin injection errors under `-Dmixin.debug.countInjections=true` (both default-off and parallel-on).

### Heavy Modpack Production Save · Mod/Plugin Parallel Compatibility (Generational ZGC)

Real **9.0 GB, 204-mod** production archive with 5 active MineColonies colonies and multiple mega Create bases force-loaded simultaneously (`-Xms4G -Xmx12G -XX:SoftMaxHeapSize=8G -XX:+UseZGC -XX:+ZGenerational`):

| Configuration | 3-Point Mean MSPT | Spark 10s / 1m Med | Steady TPS | Steady RSS & CPU | ASM Stateless Proof | Crashes / Exit |
|---|---|---|---|---|---|---|
| PRTS (`mod-parallel: false`) | `46.89 ms` | `—` / `42.8 ms` | **20.00** | — | — | 0 / `rc=0` |
| **PRTS (`mod-parallel: true`)** | **`35.37 ms`** (`34.43 / 36.20 / 35.47 ms`) | **`31.6 ms` / `33.4 ms`** (min `18.6 ms`) | **20.00** | **`~9.9 GB` · `6.7%` (2.13c)** | **`134 / 162` (`82.7%`)** | **0 / `rc=0`** |

- Spark all-thread breakdown (`40s` window): main-thread sampled tick mean **`32.70 ms/t`**, `13,320` waves / `397,200` islands / `58.63M` mod units executed with `0` whole-mod demotions and `0` leaks.

### Full Entity Domain · 10-Minute Soaks & Explosion Acceleration

Entity soaks measured with Generational ZGC (`-Xms8G -Xmx14G -XX:+UseZGC -XX:+ZGenerational`):

| Scenario | Workload & Loaded Chunks | Duration | Steady TPS | Avg Tick (P50 / P95 / P99) | Total CPU | Max GC Pause / Full GC | Faults |
|---|---|---|---|---|---|---|---|
| 4,000 mixed entities | All entity types / 1,296 chunks (24w) | 45s | **20.02** | **17.5 ms** (14.1 / — / —) | 12.4% | **0.03 ms** / 0 | 0 |
| 8,000 mixed entities | All entity types / 1,444 chunks (28w) | **10 min** (102.1M updates) | **20.00** | **29.6 ms** (29.1 / 38.2 / 45.0) | 24.3% | **1.85 ms** / 0 | 0 |
| 8,000 villagers (dispersed) | 8-block / 2,376 chunks (28w) | **10 min** (103.2M updates) | **20.00** | **39.1 ms** (38.3 / 49.0 / —) | 35.6% | **0.06 ms** / 0 | 0 |

- **Explosion Acceleration (ON vs OFF, G1GC, `maxTntTicksPerTick=10000`)**:
  - **500 simultaneous `PrimedTnt` burst**: peak tick `2,014.2 ms` → **`363.3 ms`** (**`5.54×`**), total tick sum `2,038.0 ms` → **`444.1 ms`** (**`4.59×`**), 0 errors.
  - **1,000-TNT (`10×10×10`) enclosed chain**: avg tick `83.69 ms` (`11.95 TPS`) → **`31.05 ms` (`20.00 TPS`)** (**`2.70×`**), max tick `441.68 ms` → **`99.94 ms`** (**`4.42×`**), 0 errors.

### Chunk / Light / Save Domain · Worldgen & I/O Throughput (G1GC)

Identical Overworld seed (`42424242`), async concurrent requests, zero skipped features, **100% bit-identical** pure terrain and biomes (`4,096/4,096` verified):

| Scenario | Workload & Heap | Vanilla (`chunk-parallel: false`) | PRTS (`chunk-parallel: true`) | Speedup & Integrity |
|---|---|---|---|---|
| **Pure NeoForge · Cold Worldgen** | `4,096` chunks (`64×64`) | `49.62s` (`82.5 chunks/s`) · `save-all 5.71s` | **`12.78s`** (**`320.4` avg / `385–391` steady `chunks/s`**) · `save-all 2.71s` | **`3.88×`** gen · **`2.11×`** save · bit-identical |
| **Pure NeoForge · Sustained** | `24,576` chunks (`192×128`, 18G) | `75.8` avg / `79.5` steady `chunks/s` | **`57.03s`** (**`430.9` avg / `523–567` steady `chunks/s`**) · **`save-all 0.16s`** | **`5.22×`–`5.68×`** · `24,576/24,576` ok · 0 errors |
| **204-Mod Pack · Cold Worldgen** | `6,144` chunks (`96×64`, 18G; Tectonic, Create, MineColonies, Quark, ModernFix, etc.) | `25.4 chunks/s` | **`42.07s`** (**`146.0` avg / `182.5` steady / `244.0` peak `chunks/s`**) · **`save-all 0.44s`** | **`5.75×` avg / `7.19×` steady** · `6,144/6,144` ok · 0 errors |
| **204-Mod Pack · Warm Reload** | `6,144` chunks after restart | — | **`13.22s`** (**`464.7` avg / `626.2` steady / `1,233.6` peak `chunks/s`**) | Concurrent multi-region I/O · 0 errors |

### Normal-AI Villager Scaling Baseline (60s Steady-State, G1GC)

The 8,000 and dispersed runs used `-Xms8G -Xmx14G`, stayed at `8G` committed heap, and recorded **0 Full GC**:

| Scenario | Layout & Loaded Chunks | Steady TPS | Avg Tick (P50 / P95) | Total CPU | Post-GC Live Heap | Faults |
|---|---|---|---|---|---|---|
| Vanilla · 4,096 villagers | Dense 3-block / 144 chunks | 3.80 | 246.6 ms | 1 core maxed | — | 0 |
| PRTS · 4,096 villagers (dense) | 3-block / 144 chunks (24w) | **20.00** | **27.8 ms** (27.6 / 36.8) | ~16.6% | — | 0 |
| PRTS · 4,096 villagers (dispersed) | 12-block / 2,704 chunks (24w) | **19.99** | **25.2 ms** (24.8 / 33.1) | 17.1% | **~1.39 GB** | 0 |
| PRTS · 8,000 villagers (dense) | 3-block / 285 chunks (28w) | **20.01** | **34.9 ms** (34.2 / 42.8) | 35.5% | **~1.18 GB** | 0 |
| PRTS · 8,000 villagers (dispersed) | 8-block / 2,376 chunks (28w) | **19.99** | **39.7 ms** (39.5 / 49.7) | 35.9% | **~1.59 GB** | 0 |

> `—` indicates a metric was not collected on that run. Mixed-entity workloads combine normal-AI villagers, passive/hostile mobs, items, XP orbs, projectiles, and vehicles.

## Platform & Branches

- **NeoForge 21.1.250 only** (Minecraft 1.21.1). `arclight-fabric` stays in the tree from upstream but is not targeted; Forge is not supported.
- `base/new-kernel`: active development branch.
- `legacy/old-framework`: archived legacy multithreading prototype.

## Build & Run

Requires **Java 21**.

```bash
# Build the NeoForge server jar (outputs to bootstrap/build/artifacts/)
./gradlew :bootstrap:neoforgeJar
```

Start the server:

```bash
java -Xms2G -Xmx6G -jar PRTS-neoforge-1.21.1-*.jar nogui
```

- Put Bukkit / Spigot plugins in `plugins/`
- Put NeoForge mods in `mods/`
- Configuration files live in `prts-config/` (`fixes.yml`, `modsupport.yml`, `kernel.yml`, and optional `mod-topology.yml` for custom mod network rules); all parallel switches in `kernel.yml` (`enabled`, `entity-parallel`, `chunk-parallel`, `mod-parallel`) default to `false` until opted in.
- For heavy modpacks (200+ mods), **Generational ZGC** (`-XX:+UseZGC -XX:+ZGenerational -XX:SoftMaxHeapSize=...`) is recommended to keep pause times low and steady RSS compact.

## Links & License

- Repository: https://github.com/ElainAwa/PRTS-SERVER-Multithreading
- Releases: https://github.com/ElainAwa/PRTS-SERVER-Multithreading/releases
- License: **GPL-3.0** (`LICENSE`). Attribution and third-party notices: `NOTICE`, `THIRD-PARTY.md`, `UPSTREAM.md`.

# PRTS Server

> 中文版：[README_zh.md](README_zh.md)

A multithreaded **Minecraft 1.21.1** server built on Arclight and **NeoForge 21.1.250**, running NeoForge mods and Bukkit/Spigot plugins side by side. PRTS migrates real server tick work domain by domain onto a multi-core parallel kernel while keeping hot-path allocations and steady-state heap footprint low (~1.1–1.4 GB post-GC live heap with 8,000 normal-AI villagers across 2,300+ loaded chunks, zero Full GC; 8,000-entity 10-minute soaks at 20.00 TPS; **450 dispersed active players across Overworld, Nether, and End sustaining ~40.1 ms avg / ~36.1 ms P50 under ~51.7% total CPU with zero Full GC**). Currently at `0.1.0-SNAPSHOT` under active development.

## Kernel & Base Integration

### Parallel Kernel Architecture

Vanilla Minecraft runs entities, AI, chunks, lighting, block entities, and networking on a single main thread, causing TPS drops long before multi-core CPUs approach saturation. Rather than offloading simplified approximations or running shadow simulations beside the main loop, PRTS moves real game execution and state commits onto a unified parallel kernel.

Each tick, the main thread freezes the due work window and hands it to the kernel planner. Instead of wrapping the world in coarse locks, the kernel partitions actors deterministically using real dependencies such as interaction, combat, and POI targets. Disjoint actors execute their full native tick and AI concurrently across a dynamic work-stealing pool, while conflicting actors run in small ordered components. All world-state mutations converge through a deterministic commit log in plan order, and faults are isolated per actor or domain so a single exception cannot corrupt sibling state or stall the whole tick. Explicit wait-point bounds and per-domain budgets keep any stalling subsystem from silently blocking the main thread.

### Deep Base Integration & Memory Discipline

Bolting a thread pool outside the host server introduces shadow queues, extra copies, and double scheduling, while vanilla and Arclight structures built around single-thread assumptions break, contend, or bloat memory under concurrent workers. PRTS treats the host layer as part of the kernel and refactors hot paths in place.

Ownership binds directly at the real tick entry so claimed entities never run twice on the host path. High-frequency runtime structures—entity lookups, entity section storage, worker chunk visibility caches, POI section storage and distance tracking, Brain memory indices, behavior tables, and pathfinding caches—are refactored into lock-free snapshots or concurrent primitive structures. Along the commit and dispatch hot paths, ring-backed ledgers, reused scratch arrays, inlined execution witnesses, and dense integer tables eliminate per-tick boxed maps and short-lived allocations so GC pauses do not eat into tick budgets. Modded entities and custom mod AI goals/behaviors are admitted conservatively—unsafe overrides route cleanly to the host path, and a per-type runtime circuit breaker isolates any unexpected concurrent fault automatically. External behavior stays intact: NeoForge and Bukkit/Spigot event ordering, cancellation, damage calculation, and exception semantics remain unchanged. Until a domain clears full equivalence and scale validation, its parallel path stays opt-in and default configuration matches upstream.

### Optional Long-Term Extensions (C++20 & Multi-Instance Logical Server)

Once the pure-JVM parallel kernel matures across core domains, the roadmap leaves room for two optional extensions aimed at extreme throughput and player scale. The first is **C++20 native acceleration**, offloading well-bounded, compute-heavy Minecraft hot paths into optional C++20 native code to further cut CPU and GC overhead while keeping the pure-JVM path self-contained and gating native adoption on measured net gain. The second is a **multi-instance logical server** architecture, coordinating multiple server instances into a single logical world/server to scale beyond single-machine CPU and memory ceilings toward 1,000+ concurrent players.

## Milestones (Chronological)

| Period | Milestone | Status | Summary |
|---|---|---|---|
| 2026-07 – 09 | **Legacy Multithreading Exploration** (`legacy/old-framework`) | Archived | Previous multithreading framework and mod-compatibility work, archived for historical reference |
| Early 2026-11 | **New Kernel Foundation** (`base/new-kernel`) | Done | Rebuilt per-tick planner, job graph, commit log, wait/budget controls, and write guards on a clean Arclight + NeoForge 21.1.250 base |
| Mid–Late 2026-11 to Early 12 | **Villager Pilot · Native Ownership & Correctness** | Done | Wired native read waves, ownership leases, real POI ticket control, and per-domain fault isolation; passed 96-villager event and 1:1 identity parity checks |
| 2026-12 | **Villager Pilot · Parallel Write Waves & Base De-taxing** | Done | Added conflict-partitioned parallel write waves, fused batch commits, dynamic chunk stealing, and 15+ concurrent entity/AI/POI host refactors; passed 4,096 / 8,000 dense and dispersed steady-state runs |
| 2026-12 | **Full Entity Domain Takeover** | Done | Expanded conflict-partitioned parallel write waves and commit gates across all living and non-living entities (villagers, passive/hostile mobs, items, XP orbs, projectiles, vehicles/jockeys, TNT); added conservative mod entity/AI admission & runtime circuit breaker; passed 10-minute 8,000-entity mixed & villager soaks and 2,000+ chain TNT stress tests |
| 2026-12 | **Chunk / Light / Save Domain & Explosion Acceleration** | Done | Parallelized chunk generation stages, region file I/O, dual-engine deduplicated lighting, and background/unload save serialization; added bit-identical worldgen hotspot optimizations (noise, aquifers, climate R-tree, splines, placement modifiers) and cached/parallel explosion raycasts & entity exposure; verified on 24,576 pure chunks (430.9 chunks/s avg) and a 204-mod pack (6,144 chunks, 7.19× steady speedup, 0 errors) |
| 2026-12 | **Block Entities / Redstone / Scheduled Ticks / Net & Commands** | Done | Island-partitioned parallel scheduled block/fluid ticks and 9-color random ticks; incremental device-graph parallel block entities (verified 448/448 hopper-furnace item conservation) with mod BE fallback & circuit breaker; spatial entity/block-break broadcasts, network publish store, and safe-point `/reload` coordination |
| 2026-12 | **Multi-World, Player-Region Parallelism & 450-Player 3-Dim 20 TPS** | Done | Concurrent multi-world ticking across standard `ServerLevel` dimensions (custom `ServerLevel` subclasses default safely to serial); 32×32 player-region parallel moves, connection ticks, and player ticks with fine-grained Bukkit/NeoForge event guards; zero-convoy work-stealing barriers, lock-free worker `Level.random`, fused parallel `tickChunks`, O(dirty) chunk broadcasts, and thread-local block drop & Arclight captures; verified on 450 dispersed active players across 3 dimensions (~24K–25K entities, 0 errors, 0 disconnects, 0 Full GC) |
| 2026-12 | **Serial-Bottleneck Removal, Lock-Free Caches & Worldgen/Fluid Optimization** | Done | Lock-free 64-shard primitive `long` maps (`ConcurrentLongObjectMap`) across entity sections, tracking grids, lighting, mob caps, and random streams; spatial `MovedPlayerGrid` tracking (`-65.7%`); creative/fly player admission and off-host cross-dimension `ServerPlayer` entity waves; zero-alloc worldgen/mailbox paths (`NoiseChunk`, `SurfaceRules`, `MaterialRuleList`, `ProcessorMailbox`, `PipelineBatchLedger`, cutting background allocations ~95%, G1GC pauses `-22.9%`, RSS `-2.8–3.6 GB`); high-priority async fluid waves, zero-alloc fluid wall checks, overlapped `tickChunks` scanning, bounded active chunk unloads, lock-free `ChunkStatus.FULL` border guards, adaptive background-pool balancing, zero-stream `PlayerChunkSender`, and `waveDone` fault hardening; 450-player steady MSPT cut to **`40.08 ms`** (`37.30 ms` min, `36.10 ms` P50, `1.87×` `4w→24w` scaling) and async-tracking modpack deadlock fixed |
| 2026-12 | **High-Speed Flight Pipeline, Heavy-Modpack Hardening & Tree Cleanup** | Done | Full-speed chunk loading with tiered forward admission and `FULL`-stage throttler release, grouped `prts-config/` (`fixes.yml`, `modsupport.yml`, `kernel.yml`) with inline per-key comments, `minecraft:` command alias registration and `PRTS Server` F3 branding; hardened 200+ modpack stability (nested worker read-demand deadlock, host chunk lifecycle event routing, mod scheduled-tick isolation, low-entity natural-spawner synchronization, dismounted passenger publish, long-run dirty-chunk broadcast recovery, failed generation refcount cleanup, and `SurfaceRules` AccessTransformer compatibility); removed legacy ServerCore journal, empty performance config, and unreferenced prototype classes |
| Up Next | **Long-Run Qualification & Default-On Promotion** | Planned | Extended multi-dimension soak qualification, broader modpack/plugin compatibility matrix, and promoting verified domains to default-on |
| Optional | **C++20 Native Acceleration** | Optional | Offload suitable compute-heavy vanilla hot paths to optional C++20 native modules where benchmarks show clear net gain |
| Optional | **Multi-Instance Logical Server (1,000+ Players)** | Optional | Coordinate multiple server instances into a single logical server to scale past single-host limits |

## Benchmarks

Measured on an **i9-14900KF (32 logical threads)**, **real Overworld / Nether / End (not superflat)**, **normal AI (no NoAI/Marker shortcuts)**.

### Multi-World & 450 Dispersed Active Players (Overworld + Nether + End, Real Protocol Bots)

450 real-protocol active player bots dispersed across all 3 dimensions (**270 Overworld / 100 Nether / 80 End**, `view-distance=4`, `simulation-distance=4`, **24,185–25,003 live entities**, >1.06M moves, >678K digs, >714K swings, >85K teleports, 180 respawns), G1GC:

| Stage / Configuration | Steady MSPT Avg (Min Window) | Steady P50 (Min P50) | Server CPU (`<80%` Gate) | Live `save-all flush` / GC & RSS | Full GC / Disconnects / Errors |
|---|---|---|---|---|---|
| Earlier Single-World Serial Baseline | `~289.6 ms` | `218.4 ms` | — | `save-all 34.1 s` | 0 / 0 / 0 |
| Multi-World + Player-Region Initial Framework | `~73.6 ms` | `66.9 ms` | ~55% | — | 0 / 0 / 0 |
| Multi-World + Zero-Convoy + Fused `tickChunks` | `50.75 ms` (`48.7 ms`) | `46.38 ms` (`43.8 ms`) | `47.2–50.9%` (15.1–16.3c) | `save-all 14.8–17.7 s` · RSS `19.6 GB` | 0 / 0 / 0 (`Exit code: 0`) |
| Spawn Contention & Cache Collision Pass | `46.62 ms` (`42.5 ms`) | `42.31 ms` | `~47%` | RSS `19.0 GB` | 0 / 0 / 0 (`Exit code: 0`) |
| Lock-Free `long` Maps + Tracking/Barrier Pass | `42.86 ms` (`41.4 ms`) | `40.08 ms` | `49.2%` (15.7c) | G1GC `11.12 s` · RSS `18.8 GB` | 0 / 0 / 0 (`Exit code: 0`) |
| **Current (Worldgen/Fluid/Critical-Path Pass, 24w)** | **`40.08 ms`** (**`37.30 ms`**) | **`36.10 ms`** (**`32.70 ms`**) | **`51.7%`** (16.5c) | **G1GC `8.57 s` (`-22.9%`) · RSS `16.0 GB` (`-3.6 GB`)** | **0 / 0 / 0** (`Exit code: 0`) |

- **450-Player Worker Scaling Curve (same build, 3 dimensions, G1GC)**: `4w = 75.00 ms` (`8.9c`) → `8w = 51.97 ms` (`11.6c`, `1.44×`) → `16w = 43.07 ms` (`15.6c`, `1.74×`) → **`24w = 40.08 ms`** (`16.5c`, **`1.87×`**, pre-generated world reference `39.53 ms` avg / `35.37 ms` P50 / `7.88 s` GC; all runs `0` Full GC, `0` errors, `Exit code: 0`).
- **Functional & Compatibility Regression**: `1,517` unit tests (`1,516` passed, `0` failures, `0` errors, `1` skipped); live regression verified `8/8` cobblestone generators, `8/8` piston updates, `448/448` (`420` raw iron + `28` smelted iron ingots) hopper-furnace chain item conservation under concurrent mid-run block breaks, `/reload` safe-point recovery, 204-modpack 200-bot and async tracking regressions (`0` errors), and `0` Mixin injection errors under `-Dmixin.debug.countInjections=true` (both parallel-on and default-off).

### Full Entity Domain · 10-Minute Soak & Stress Validation (Generational ZGC)

JVM flags: `-Xms8G -Xmx14G -XX:+UseZGC -XX:+ZGenerational`.

| Scenario | Workload & Loaded Chunks | Duration | Steady TPS | Avg Tick (P50 / P95 / P99) | Total CPU | Max GC Pause / Full GC | Faults / Crashes |
|---|---|---|---|---|---|---|---|
| PRTS · 4,000 mixed entities | All entity types / 1,296 chunks (24w) | 45s | **20.02** | **17.5 ms** (14.1 / — / —) | 12.4% | **0.03 ms** / 0 | 0 |
| PRTS · 8,000 mixed entities | All entity types / 1,444 chunks (28w) | **10 min** (102.1M updates) | **20.00** | **29.6 ms** (29.1 / 38.2 / 45.0) | 24.3% | **1.85 ms** / 0 | 0 |
| PRTS · 8,000 villagers (dispersed) | 8-block / 2,376 chunks (28w) | **10 min** (103.2M updates) | **20.00** | **39.1 ms** (38.3 / 49.0 / —) | 35.6% | **0.06 ms** / 0 | 0 |

- **Massive TNT Chain-Reaction & Burst Acceleration (ON vs OFF, G1GC, `maxTntTicksPerTick=10000`)**:
  - **500 simultaneous `PrimedTnt` burst**: peak explosion tick dropped from `2,014.2 ms` (OFF) to **`363.3 ms`** (**`5.54×` faster**, `-82.0%`), total tick sum `2,038.0 ms` → **`444.1 ms`** (**`4.59×`**), 0 errors.
  - **1,000-TNT (`10×10×10`) enclosed chain detonation**: avg tick dropped from `83.69 ms` (`11.95 TPS`, OFF) to **`31.05 ms` (`20.00 TPS`)** (**`2.70×`**), P95 `190.78 ms` → **`85.95 ms`**, P99/max `441.68 ms` → **`99.94 ms`** (**`4.42×`**), 0 faults / 0 crashes.
  - Earlier 16w ZGC stress run (500 primed TNT + 40 mobs + 2,016-block `12×12×14` TNT cube, `168K+` entity updates): **0 faults, 0 crashes**, post-blast steady tick **1.8–2.4 ms/tick** (vs vanilla `2.1–3.9 ms/tick`).

### Chunk / Light / Save Domain · Multi-Core Worldgen & Save Throughput (G1GC)

Measured on the same **i9-14900KF (32 threads)** with identical Overworld seed (`42424242`), async concurrent chunk requests, and zero skipped vanilla/mod features. All pure-worldgen terrain and biomes remain **100% bit-identical** (`4,096/4,096` biomes verified).

| Scenario | Workload & Heap | Vanilla Baseline (`chunk-parallel: false`) | PRTS (`chunk-parallel: true`) | Speedup & Integrity |
|---|---|---|---|---|
| **Pure NeoForge · Cold Worldgen** | `4,096` chunks (`64×64`) | `49.62s` (`82.5 chunks/s`) · `save-all 5.71s` | **`12.78s`** (**`320.4` avg / `385–391` steady `chunks/s`**, peak 97.2% CPU) · `save-all 2.71s` | **`3.88×`** gen · **`2.11×`** save · **4,096/4,096 biomes bit-identical** |
| **Pure NeoForge · Large-Scale Sustained** | `24,576` chunks (`192×128`, 18G) | `75.8` avg / `79.5` steady `chunks/s` | **`57.03s`** (**`430.9` avg / `523–567` steady `chunks/s`**, P90 90.9% / peak 95.0% CPU) · **`save-all 0.16s`** | **`5.22×`–`5.68×`** · `24,576/24,576` ok · 0 quarantines / 0 errors |
| **204-Mod Pack · Cold Worldgen** | `6,144` chunks (`96×64`, 18G; Tectonic, Lithostitched, Create, Steam 'n' Rails, MineColonies, Quark, ModernFix, FerriteCore, etc.) | `25.4 chunks/s` | **`42.07s`** (**`146.0` avg / `182.5` steady / `244.0` peak-window `chunks/s`**, P90 95.0% / peak 99.8% CPU) · **`save-all 0.44s`** | **`5.75×` avg / `7.19×` steady / `9.6×` peak window** · `6,144/6,144` ok · 0 quarantines / 0 errors |
| **204-Mod Pack · Warm Disk Reload** | `6,144` chunks after restart | — | **`13.22s`** (**`464.7` avg / `626.2` steady / `1,233.6` peak `chunks/s`**) | Multi-region concurrent I/O · 0 errors |

### Normal-AI Villager Scaling Baseline (60s Steady-State, G1GC)

The 8,000 and dispersed runs used `-Xms8G -Xmx14G` (G1GC), stayed at `8G` committed heap throughout without expanding, and recorded **0 Full GC**.

| Scenario | Layout & Loaded Chunks | Steady TPS | Avg Tick (P50 / P95) | Total CPU | Steady Live Heap (Post-GC) | Faults / Crashes |
|---|---|---|---|---|---|---|
| Vanilla Baseline · 4,096 villagers | Dense 3-block / 144 chunks | 3.80 | 246.6 ms | 1 core maxed | — | 0 |
| PRTS · 4,096 villagers (dense) | 3-block / 144 chunks (24w) | **20.00** | **27.8 ms** (27.6 / 36.8) | ~16.6% | — | 0 |
| PRTS · 4,096 villagers (dispersed) | 12-block / 2,704 chunks (24w) | **19.99** | **25.2 ms** (24.8 / 33.1) | 17.1% | **~1.39 GB** (Young GC ~28 ms) | 0 |
| PRTS · 8,000 villagers (dense) | 3-block / 285 chunks (28w) | **20.01** | **34.9 ms** (34.2 / 42.8) | 35.5% | **~1.18 GB** (Young GC 24–27 ms) | 0 |
| PRTS · 8,000 villagers (dispersed) | 8-block / 2,376 chunks (28w) | **19.99** | **39.7 ms** (39.5 / 49.7) | 35.9% | **~1.59 GB** (Young GC 23–30 ms) | 0 |

> 1. `—` indicates that metric was not collected on that run.
> 2. Mixed-entity workloads combine normal-AI villagers, passive/farm mobs, hostile/combat mobs, dropped items, XP orbs, projectiles, and vehicles.
> 3. In the 8,000 dispersed villager runs, the extra ~4.8 ms and ~410 MB live heap over the dense run come primarily from 2,000+ additional force-loaded Overworld chunks and underground vanilla block entities (covered by the upcoming Chunk and Block Entity milestones); the parallel entity kernel time itself stays well under budget and sustains full 20 TPS.

## Platform & Branches

- **NeoForge 21.1.250 only** (Minecraft 1.21.1). `arclight-fabric` stays in the tree from upstream but is not targeted yet; Forge is not supported.
- `base/new-kernel`: active development branch.
- `legacy/old-framework`: archived legacy multithreading framework.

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
- Configuration lives in `prts-config/` (`fixes.yml`, `modsupport.yml`, `kernel.yml`); parallel kernel switches default to `false` to match upstream behavior until opted in.

## Links & License

- Repository: https://github.com/ElainAwa/PRTS-SERVER-Multithreading
- Releases: https://github.com/ElainAwa/PRTS-SERVER-Multithreading/releases
- License: **GPL-3.0** (`LICENSE`). Attribution and third-party notices: `NOTICE`, `THIRD-PARTY.md`, `UPSTREAM.md`.

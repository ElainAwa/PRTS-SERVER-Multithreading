# PRTS Server

> 中文版：[README_zh.md](README_zh.md)

A multithreaded **Minecraft 1.21.1** server built on Arclight and **NeoForge 21.1.250**, running NeoForge mods and Bukkit/Spigot plugins side by side. PRTS migrates real server tick work domain by domain onto a multi-core parallel kernel while keeping hot-path allocations and steady-state heap footprint low (~1.1–1.4 GB post-GC live heap with 8,000 normal-AI villagers across 2,300+ loaded chunks, zero Full GC). Currently at `0.1.0-SNAPSHOT` under active development.

## Kernel & Base Integration

### Parallel Kernel Architecture

Vanilla Minecraft runs entities, AI, chunks, lighting, block entities, and networking on a single main thread, causing TPS drops long before multi-core CPUs approach saturation. Rather than offloading simplified approximations or running shadow simulations beside the main loop, PRTS moves real game execution and state commits onto a unified parallel kernel.

Each tick, the main thread freezes the due work window and hands it to the kernel planner. Instead of wrapping the world in coarse locks, the kernel partitions actors deterministically using real dependencies such as interaction, combat, and POI targets. Disjoint actors execute their full native tick and AI concurrently across a dynamic work-stealing pool, while conflicting actors run in small ordered components. All world-state mutations converge through a deterministic commit log in plan order, and faults are isolated per actor or domain so a single exception cannot corrupt sibling state or stall the whole tick. Explicit wait-point bounds and per-domain budgets keep any stalling subsystem from silently blocking the main thread.

### Deep Base Integration & Memory Discipline

Bolting a thread pool outside the host server introduces shadow queues, extra copies, and double scheduling, while vanilla and Arclight structures built around single-thread assumptions break, contend, or bloat memory under concurrent workers. PRTS treats the host layer as part of the kernel and refactors hot paths in place.

Ownership binds directly at the real tick entry so claimed entities never run twice on the host path. High-frequency runtime structures—entity lookups, entity section storage, worker chunk visibility caches, POI section storage and distance tracking, Brain memory indices, behavior tables, and pathfinding caches—are refactored into lock-free snapshots or concurrent primitive structures. Along the commit and dispatch hot paths, ring-backed ledgers, reused scratch arrays, inlined execution witnesses, and dense integer tables eliminate per-tick boxed maps and short-lived allocations so GC pauses do not eat into tick budgets. External behavior stays intact: NeoForge and Bukkit/Spigot event ordering, cancellation, damage calculation, and exception semantics remain unchanged. Until a domain clears full equivalence and scale validation, its parallel path stays opt-in and default configuration matches upstream.

### Optional Long-Term Extensions (C++20 & Multi-Instance Logical Server)

Once the pure-JVM parallel kernel matures across core domains, the roadmap leaves room for two optional extensions aimed at extreme throughput and player scale. The first is **C++20 native acceleration**, offloading well-bounded, compute-heavy Minecraft hot paths into optional C++20 native code to further cut CPU and GC overhead while keeping the pure-JVM path self-contained and gating native adoption on measured net gain. The second is a **multi-instance logical server** architecture, coordinating multiple server instances into a single logical world/server to scale beyond single-machine CPU and memory ceilings toward 1,000+ concurrent players.

## Milestones (Chronological)

| Period | Milestone | Status | Summary |
|---|---|---|---|
| 2026-07 – 09 | **Legacy Multithreading Exploration** (`legacy/old-framework`) | Archived | Previous multithreading framework and mod-compatibility work, archived for historical reference |
| Early 2026-11 | **New Kernel Foundation** (`base/new-kernel`) | Done | Rebuilt per-tick planner, job graph, commit log, wait/budget controls, and write guards on a clean Arclight + NeoForge 21.1.250 base |
| Mid–Late 2026-11 to Early 12 | **Villager Pilot · Native Ownership & Correctness** | Done | Wired native read waves, ownership leases, real POI ticket control, and per-domain fault isolation; passed 96-villager event and 1:1 identity parity checks |
| 2026-12 | **Villager Pilot · Parallel Write Waves & Base De-taxing** | Done | Added conflict-partitioned parallel write waves, fused batch commits, dynamic chunk stealing, and 15+ concurrent entity/AI/POI host refactors; passed 4,096 / 8,000 dense and dispersed steady-state runs |
| Next | **Full Entity Domain Takeover** | Up Next | Expand the validated parallel write-wave and commit pipeline from villagers to all mobs and non-living entities (items, projectiles, cross-entity interactions) |
| Upcoming | **Chunk / Light / Save Domain** | Planned | Parallelize chunk loading/generation pipelines, lighting updates, and world saves to cut main-thread chunk overhead under wide dispersed loads |
| Upcoming | **Block Entities / Redstone / Scheduled Ticks / Net & Commands** | Planned | Move block entities and high-frequency block updates onto the kernel and optimize command/network paths |
| Upcoming | **Multi-World Soak & Default-On Release** | Planned | Multi-dimension long-run stress tests, mod/plugin compatibility hardening, and promoting verified domains to default-on |
| Optional | **C++20 Native Acceleration** | Optional | Offload suitable compute-heavy vanilla hot paths to optional C++20 native modules where benchmarks show clear net gain |
| Optional | **Multi-Instance Logical Server (1,000+ Players)** | Optional | Coordinate multiple server instances into a single logical server to scale past single-host limits |

## Pilot Benchmarks (Normal-AI Villagers)

Measured on an **i9-14900KF (32 logical threads)**, **real Overworld (not superflat)**, **normal-AI villagers (no NoAI/Marker shortcuts)**, entity activation range disabled, 60s steady-state window. The 8,000 and dispersed runs used `-Xms8G -Xmx14G` (G1GC), stayed at `8G` committed heap throughout without expanding, and recorded **0 Full GC**.

| Scenario | Layout & Loaded Chunks | Steady TPS | Avg Tick (P50 / P95) | Total CPU | Steady Live Heap (Post-GC) | Faults / Crashes |
|---|---|---|---|---|---|---|
| Vanilla Baseline · 4,096 villagers | Dense 3-block / 144 chunks | 3.80 | 246.6 ms | 1 core maxed | — | 0 |
| PRTS · 4,096 villagers (dense) | 3-block / 144 chunks (24w) | **20.00** | **27.8 ms** (27.6 / 36.8) | ~16.6% | — | 0 |
| PRTS · 4,096 villagers (dispersed) | 12-block / 2,704 chunks (24w) | **19.99** | **25.2 ms** (24.8 / 33.1) | 17.1% | **~1.39 GB** (Young GC ~28 ms) | 0 |
| PRTS · 8,000 villagers (dense) | 3-block / 285 chunks (28w) | **20.01** | **34.9 ms** (34.2 / 42.8) | 35.5% | **~1.18 GB** (Young GC 24–27 ms) | 0 |
| PRTS · 8,000 villagers (dispersed) | 8-block / 2,376 chunks (28w) | **19.99** | **39.7 ms** (39.5 / 49.7) | 35.9% | **~1.59 GB** (Young GC 23–30 ms) | 0 |

> 1. `—` indicates GC logging was not enabled on that run.
> 2. In the 8,000 dispersed run, the extra ~4.8 ms and ~410 MB live heap over the dense run come primarily from 2,000+ additional force-loaded Overworld chunks and underground vanilla block entities (covered by the upcoming Chunk and Block Entity milestones); the parallel entity kernel time itself stays well under budget and sustains full 20 TPS.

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

## Links & License

- Repository: https://github.com/ElainAwa/PRTS-SERVER-Multithreading
- Releases: https://github.com/ElainAwa/PRTS-SERVER-Multithreading/releases
- License: **GPL-3.0** (`LICENSE`). Attribution and third-party notices: `NOTICE`, `THIRD-PARTY.md`, `UPSTREAM.md`.

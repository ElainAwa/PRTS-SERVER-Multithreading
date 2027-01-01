# PRTS Server

> 中文版：[README_zh.md](README_zh.md)

[![Release](https://img.shields.io/github/v/release/ElainAwa/PRTS-SERVER-Multithreading?include_prereleases&label=Release&color=5865F2)](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/releases) [![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-62B47A.svg)](#platform--license) [![NeoForge](https://img.shields.io/badge/NeoForge-21.1.x-D97736.svg)](#platform--license) [![Java](https://img.shields.io/badge/Java-21-5382A1.svg)](#quick-start) [![Status](https://img.shields.io/badge/Status-Pre--Release-E05D44.svg)](#stability--feedback) [![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

**PRTS** is an experimental multithreaded **Minecraft 1.21.1** hybrid server built on **Arclight** and **NeoForge 21.1.x**, designed to run NeoForge modpacks alongside Bukkit, Spigot, and **Paper 1.21.1** plugins on multi-core hardware.

PRTS moves real server tick work onto a dependency-partitioned parallel kernel without lossy approximations or hard world-splitting silos, preserving mod and plugin semantics. **All parallel switches default to `false`**, matching upstream Arclight behavior until you explicitly opt in.

> **Pre-Release Notice:** PRTS is under active development with limited testing resources across the vast NeoForge mod ecosystem. **Stability is not guaranteed** — always back up your world before enabling parallel features, and please report bugs, mod conflicts, or lag spikes (with a Spark profile) via [GitHub Issues](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/issues/new/choose).

---

## Architecture

PRTS splits server tick workloads onto a dedicated worker pool while keeping the main thread focused on coordination, network/event boundaries, and deterministic convergence:

```text
Main Thread (Tick Coordination · Network & Event Boundary · Deterministic Convergence)
 ├──► Unified Region DAG & Dedicated Worker Pool
 │      ├── Entities & AI ────────── conflict-partitioned waves + concurrent POI / Brain
 │      ├── Block Entities & Mods ── bounded non-overlapping topology islands
 │      ├── World Ticks & Combat ─── scheduled/random ticks, natural spawning, explosions
 │      └── Multi-World & Players ── concurrent dimensions + 32×32 player-region batches
 │
 ├──► Overloaded-Region Budget Isolation
 │      └── Per-sector fair slicing throttles laggy bases alone; healthy areas stay
 │          responsive (players, villagers & Create trains/contraptions exempted)
 │
 └──► Concurrent Worldgen, Lighting & Region I/O Pipeline
        └── Bit-identical multi-core generation, deduplicated lighting, async saves,
            and non-blocking cold-chunk reads on worker threads
```

- **Host-Offloaded Execution**: Each tick partitions actors and chunks into bounded, non-overlapping islands executed across the worker pool—pre-launching eligible vanilla and mod block entities alongside entity waves—while the main thread stays offloaded from worker work and handles scheduling and frame-end convergence.
- **Opt-In Overloaded-Region Isolation**: Tracks per-sector tick cost and, when enabled (`region-budget-slicing: true`), applies configurable round-robin slicing strictly to overloaded 128×128 bases or industrial hubs without breaking cross-region mod mechanics, while exempting players, villagers, and Create trains/contraptions.
- **Non-Blocking Chunk & I/O Pipeline**: Runs chunk generation, deduplicated lighting, concurrent region file I/O, and background saves across workers with bit-identical terrain and biomes; workers never block on cold or partially loaded chunks during disk I/O.
- **Deep Base Integration & Low-Intrusion Mixins**: Core host structures (entity sections, POI storage, Brain/AI tables, chunk caches, tracking grids) are refactored for lock-free reads and concurrent access, while core hot paths use composable `MixinExtras` wrappers rather than destructive `@Redirect` or high-conflict `@Overwrite` mixins.

---

## Mod & Plugin Compatibility

### Current Mod Adaptation Scope
Because maintainer time and testing hardware are limited, **deep mod-specific bytecode auditing and live-server hardening have so far focused on**:

- **Create** (kinetics, logistics, contraptions/collision, and common addons such as Factory Controller, More Machines, Connected, Blazing Hot, and Aeronautics / Sable)
- **MineColonies**
- Targeted fixes for specific issues encountered in real modpacks (such as SophisticatedCore / Backpacks, FunctionalStorage, RTS Building, and Hundred Years War)

**Other mods (e.g., AE2, Mekanism, Refined Storage, and the broader NeoForge ecosystem) have NOT undergone dedicated deep adaptation yet.** Under `mod-parallel: true`, they rely on PRTS's generic compatibility layer and need community testing and feedback to mature:

- **Automated Bytecode Safety Analysis**: Load-time ASM inspection identifies stateless mod classes and NeoForge tick listeners (`EntityTickEvent` / `PlayerTickEvent`) safe for worker execution, while a startup scanner warns about potentially unsafe third-party static-state hooks. Off-thread world and broadcast callbacks are deterministically deferred back to the main thread with event cancellation semantics intact.
- **Graduated Per-Class Fault Isolation**: Cross-island conflicts escalate progressively (footprint absorption → halo expansion → local fallback → cooldown-probed lane isolation), and unexpected runtime faults isolate only the offending class while healthy classes in the same mod continue running in parallel.
- **Zero-Code Operator Overrides**: Any incompatible mod or Java package can be pinned to the main thread via `prts-config/mod-topology.yml` and reloaded live with `/prts reload`—no code changes required.

### Paper 1.21.1 & Bukkit / Spigot Plugins
- Integrates official **`paper-api:1.21.1`** with pure **`paper-plugin.yml`** lifecycle support (`PluginLoader`, `PluginBootstrap`, and Mojang-mapped plugins) alongside standard Bukkit and Spigot plugins.

---

## Quick Start

### Requirements & Download / Build
Requires **Java 21** (Minecraft `1.21.1` / NeoForge `21.1.x`; see [gradle/libs.versions.toml](gradle/libs.versions.toml) for the exact pinned NeoForge build).

- **Pre-built JAR**: Download the latest `PRTS-neoforge-1.21.1-*.jar` directly from [GitHub Releases](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/releases).
- **Build from source**:

```bash
# Build the NeoForge server jar
# Outputs snapshot jar to bootstrap/build/libs/ and revision-stamped jar + checksum to bootstrap/build/artifacts/
./gradlew :bootstrap:neoforgeJar
```

### Run the Server
First launch downloads NeoForge runtime dependencies (internet access required). For heavy modpacks (200+ mods), **Generational ZGC** (or tuned **G1GC**) is recommended to keep pause times low:

```bash
java -Xms4G -Xmx12G -XX:+UseZGC -XX:+ZGenerational \
  -jar PRTS-neoforge-1.21.1-<version>.jar nogui
```

Directory layout:
- `mods/` — NeoForge 1.21.1 mods
- `plugins/` — Bukkit, Spigot, and Paper 1.21.1 plugins (`plugin.yml` or pure `paper-plugin.yml`)
- `prts-config/` — Auto-generated on first boot (`kernel.yml`, `fixes.yml`, `modsupport.yml`, plus optional `mod-topology.yml`)

### Enable Multithreading
Edit `prts-config/kernel.yml` (all parallel switches default to `false`), then run `/prts reload` or restart the server:

```yaml
enabled: true

features:
  # === Core Parallel Switches ===
  # Parallel entities, AI, block entities, scheduled/random ticks, and multi-world execution
  entity-parallel: true
  # Parallel chunk generation, lighting, and concurrent region I/O / saving
  chunk-parallel: true
  # Mod & plugin parallel execution (requires entity-parallel)
  mod-parallel: true
  # Worker pool size (0 = auto from CPU count, range 0..32)
  worker-count: 0

  # === Overload Protection ===
  # Skip ticks in overloaded 128x128 sectors when MSPT exceeds threshold (off by default)
  region-budget-slicing: false
  # Global MSPT threshold in ms to engage overload slicing and scale domain triggers above 45ms (range 25..100)
  region-budget-trigger-ms: 45
  # Per-domain sector time-slice budget in ms under overload (range 6..40)
  region-budget-slice-ms: 16
  # Single island/sector cost threshold in ms before offender cooldown (range 8..50)
  region-budget-offender-ms: 15

  # === Diagnostics ===
  # Optional periodic diagnostics & stall attribution logging
  diagnostics-logging: false
```

### Pinning Incompatible Mods (Zero-Code)
If a mod causes errors or misbehavior under `mod-parallel: true`, create or edit `prts-config/mod-topology.yml` and run `/prts reload` (no restart required):

```yaml
l0-pinned-mods:
  - example_mod_id

l0-pinned-packages:
  - com.example.mod.unsafe
```

### Commands

| Command | Description |
|---|---|
| `/prts status` | Live TPS, MSPT, heap usage, CPU, and thread-group utilization |
| `/prts status workers` | Per-worker thread CPU utilization |
| `/prts status cores` | Per-core CPU utilization |
| `/prts kernel` | Kernel overview, active parallel domains, and budget state |
| `/prts kernel modcompat` | Mod scheduling tiers, circuit-breaker state, active budget thresholds, and loaded topology rules |
| `/prts perf [start [5-30]]` | Built-in dual-lane (main + worker) hotspot profiler (accessible to players; auto-samples 10s when empty) |
| `/prts perf chunks\|blocks\|entities\|types [main\|worker] [page]` | Paginated interactive hotspot rankings by chunk, block entity, entity, or class |
| `/prts perf near [main\|worker] [radius]` | Inspect performance hotspots around your current position |
| `/prts perf glow [main\|worker\|off] [radius]` | In-game 3D glowing hotspot frames + floating timing labels (no client mod required) |
| `/prts reload` | Hot-reload `prts-config/` files (including budget thresholds) and `mod-topology.yml` without restarting |

---

## Stability & Feedback

PRTS is still experimental and **does not guarantee production stability yet**. Expanding mod compatibility and eliminating edge-case bottlenecks rely heavily on community feedback:

- **Found a crash, concurrency bug, or broken mod mechanic?** Open a [Bug Report](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/issues/new?template=bug-report-en.yml) or [Mod Compatibility Report](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/issues/new?template=mod-compat-en.yml) with `logs/latest.log`, crash reports, `prts-config/kernel.yml`, and `/prts kernel modcompat` output.
- **Experiencing lag or low TPS?** Run Spark across **all threads** during the lag window:
  ```text
  /spark profiler start --thread *
  # Wait 1–2 minutes while the lag occurs, then:
  /spark profiler stop
  ```
  Submit the Spark URL together with `/prts status` and `/prts kernel modcompat` output via the [Performance / Lag Report](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/issues/new?template=performance-report-en.yml) template.

### Early Reference Measurements
> *Note: Earlier pre-release runs (mostly synthetic loads or force-loaded archives without live players on an i9-14900KF; not latest-build production benchmarks) showed `20.00 TPS` at 8,000 normal-AI entities, `~40.1 ms` MSPT at 450 simulated bots across 3 dimensions, and `5×–7×` faster bit-identical chunk generation. Real modded server performance varies significantly by modpack and base design—always profile your own workload with Spark.*

### Verification Toolkit & Roadmap
- **Audit Toolkit**: [tools/mixin-dynamic-test/](tools/mixin-dynamic-test/README.md) provides out-of-tree scripts for Mixin manifest extraction, exported bytecode ASM verification, multi-profile compatibility matrices, and real-tick behavior smoke tests (production jars contain zero test probes).
- **Roadmap**: Ongoing live-server stability fixes and community mod adaptation → default-on evaluation → optional C++20 native offload for compute-heavy hot paths → multi-instance logical server scaling.

---

## Platform & License

- **Target Platform**: **NeoForge 21.1.x (Minecraft 1.21.1) only**. Upstream's `arclight-fabric` module remains in the tree unmaintained; Forge is not supported.
- **Branches**: `base/new-kernel` (active development) · `legacy/old-framework` (archived prototype).
- **Links**: [GitHub](https://github.com/ElainAwa/PRTS-SERVER-Multithreading) · [Issues](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/issues) · [Releases](https://github.com/ElainAwa/PRTS-SERVER-Multithreading/releases) · [Contributing](CONTRIBUTING.md) · [Code of Conduct](CODE_OF_CONDUCT.md)
- **License**: **GPL-3.0** ([LICENSE](LICENSE)). Attribution and upstream notices: [NOTICE](NOTICE), [THIRD-PARTY.en.md](THIRD-PARTY.en.md), [UPSTREAM.md](UPSTREAM.md).

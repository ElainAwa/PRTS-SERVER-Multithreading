# PRTS Dynamic Mixin Audit & Behavior Regression Toolkit

Out-of-tree self-check toolkit for verifying PRTS Server NeoForge artifacts without modifying production jars or repository sources. Every server run executes inside an isolated temporary sandbox and verifies artifact MD5 before and after execution.

## Environment Variables

```bash
export JAVA_HOME=/path/to/jdk-21
export GRADLE_USER_HOME=/path/to/gradle-home
export PRTS_STAGING_LIBS=/path/to/server/libraries
export PRTS_STAGING_ARCLIGHT=/path/to/server/.arclight
export PRTS_STAGING_MODS=/path/to/mods
```

## 1. Three-Track Dynamic Mixin & ASM Bytecode Audit

Extracts the full Mixin target manifest from a built `PRTS-neoforge-*.jar`, force-loads all targets across vanilla and modded server sandboxes, and verifies exported `.mixin.out` bytecode with ASM `SimpleVerifier` (backed by `tools/ManifestAndVerifyTool.java`):

```bash
python3 tools/mixin-dynamic-test/run_mixin_audit.py \
  --jar bootstrap/build/artifacts/PRTS-neoforge-1.21.1-<version>.jar \
  --track all \
  --out-dir tools/mixin-dynamic-test/reports/audit
```

## 2. Multi-Profile Compatibility Matrix & Static Preflight

Runs static preflight checks, Lambda drift inspection, and multi-profile compatibility runs across vanilla, Create, MineColonies, and full modded configurations:

```bash
python3 tools/mixin-dynamic-test/run_mixin_matrix.py \
  --jar bootstrap/build/artifacts/PRTS-neoforge-1.21.1-<version>.jar \
  --out-dir tools/mixin-dynamic-test/reports/matrix
```

## 3. Real-Tick Behavior Regression Smoke Suite

Runs real server ticks driven by `Bukkit.getScheduler().runTaskTimer` to verify core parallel-kernel invariants across three default profiles (`vanilla-enabled`, `modded-enabled`, `vanilla-disabled`):

- **S-1**: Villager real-AI POI lazy binding under parallel entity ticks
- **S-2**: Chunk load/unload memory bounds (500 chunks across 25 ticks)
- **S-3 / S-5**: Modded Create item-conservation & parallel block-entity behavior
- **S-4**: Cross-chunk spatial navigation & path invalidation
- **S-6**: Serial baseline (`enabled: false`) parity
- **S-7** (opt-in via `--incremental-save`): Periodic incremental save spanning ticks with forced-save interplay inside `WorldSaveEvent`

```bash
python3 tools/mixin-dynamic-test/run_behavior_smoke.py \
  --jar bootstrap/build/artifacts/PRTS-neoforge-1.21.1-<version>.jar \
  --out-dir tools/mixin-dynamic-test/reports/smoke
```

Each run reads the report produced inside its own temporary directory and validates profile and scenario IDs before accepting the result. Run `python3 tools/mixin-dynamic-test/test_behavior_reports.py` to check stale, incomplete, and mismatched reports without starting Minecraft.

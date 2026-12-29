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

Extracts the full Mixin target manifest from a built `PRTS-neoforge-*.jar`, force-loads all targets across vanilla and modded server sandboxes, and verifies exported `.mixin.out` bytecode with ASM `SimpleVerifier`:

```bash
python3 tools/mixin-dynamic-test/run_mixin_audit.py \
  --jar bootstrap/build/artifacts/PRTS-neoforge-1.21.1-0.1.0-<sha>.jar \
  --track all \
  --out-dir tools/mixin-dynamic-test/reports/audit
```

## 2. Multi-Profile Compatibility Matrix & Static Preflight

Runs static preflight checks, Lambda drift inspection, and multi-profile compatibility runs across vanilla, Create, MineColonies, and full modded configurations:

```bash
python3 tools/mixin-dynamic-test/run_mixin_matrix.py \
  --jar bootstrap/build/artifacts/PRTS-neoforge-1.21.1-0.1.0-<sha>.jar \
  --out-dir tools/mixin-dynamic-test/reports/matrix
```

## 3. Real-Tick Behavior Regression Smoke Suite

Runs real server ticks driven by `Bukkit.getScheduler().runTaskTimer` to verify POI lazy binding, chunk unload memory bounds, Create arm/vault/packager item conservation, spatial navigation invalidation, and parallel kernel parity:

```bash
python3 tools/mixin-dynamic-test/run_behavior_smoke.py \
  --jar bootstrap/build/artifacts/PRTS-neoforge-1.21.1-0.1.0-<sha>.jar \
  --out-dir tools/mixin-dynamic-test/reports/smoke
```

Append `--incremental-save` to run S-7 on a fourth temporary server. It checks that a periodic save
spans ticks, then requests a forced save inside the next `WorldSaveEvent`. Only the first periodic
session may count as complete. The default three profiles retain S-1 through S-6.

Each run reads the report produced inside its own temporary directory. The runner checks the
profile and scenario IDs before accepting the result. Run `python3 tools/mixin-dynamic-test/test_behavior_reports.py`
to check stale, incomplete and mismatched reports without starting Minecraft.

# Contributing to PRTS Server

PRTS Server targets **Minecraft 1.21.1 / NeoForge 21.1.x** with Bukkit/Spigot/Paper plugin compatibility and a multithreaded tick kernel. Contributions targeting bug fixes, mod compatibility, Paper API coverage, and concurrency improvements are welcome.

## Scope & Branches

- **Target branch**: Open pull requests against `base/new-kernel`.
- **Platform scope**: **NeoForge only**. The upstream `arclight-fabric` module remains in the tree unmaintained; do not add Fabric-only workarounds that complicate NeoForge paths.
- **Conservative defaults**: All parallel kernel toggles default to `false` in `prts-config/kernel.yml`. Do not change default-off behavior without prior discussion.

## Building Locally

JDK 21 is required:

```bash
./gradlew :bootstrap:neoforgeJar
```

Verify that your server jar boots cleanly on NeoForge with Mixin injection counting enabled:

```bash
java -Dmixin.debug.countInjections=true -jar bootstrap/build/libs/PRTS-neoforge-1.21.1-*.jar nogui
```

Avoid `-Dmixin.debug=true` (it can trigger debug-only `VerifyError`s). To inspect transformed bytecode, use `-Dmixin.debug.export=true` or the out-of-tree toolkit in `tools/mixin-dynamic-test/`.

## Code & Mixin Guidelines

### Style & Layout

- 4 spaces per indent level, no tabs, K&R braces. No strict column-width cap—optimize for natural readability.
- Organize code by responsibility into focused packages with a short `package-info.java`. Keep package dependencies acyclic.
- Prefer composable `MixinExtras` wrappers (`@WrapOperation`, `@WrapMethod`) over destructive `@Redirect` or `@Overwrite` mixins in hot paths.
- Do not introduce hidden global mutable state or new main-thread-only assumptions in concurrent paths; document thread ownership clearly when shared state is unavoidable.

### Comments & Javadoc

- Write source code comments in **English**. Keep them self-contained—do not reference private local paths, personal build directories, or unpublished documents.
- Use `//` for line comments and Javadoc only for public/protected types and cross-package APIs.
- Explain **why** (invariants, concurrency assumptions, failure semantics, and mixin target choices), not what the code literally does.
- No commented-out code, no changelog-style date comments, and no `@author` tags (attribution belongs in `NOTICE` and `THIRD-PARTY.md`).
- Standard markers: `// TODO(owner): <what> — <why>`, `// FIXME(owner): ...`, `// NOTE:`, `// THREAD-SAFETY:`, `// PERF:`.

### License & Provenance Headers

- Modified upstream Arclight files must keep their original copyright header and carry `SPDX-License-Identifier: GPL-3.0-or-later`.
- Ported third-party code must state its source project and upstream commit in the file header and be attributed in `THIRD-PARTY.md` / `THIRD-PARTY.en.md`.
- New PRTS files carry `/* SPDX-License-Identifier: GPL-3.0-or-later */`.

## Commit Messages

Use concise English conventional commits:

```text
type(scope): imperative summary (<= 72 chars)
```

For example: `fix(entity): guard concurrent dragonParts snapshot updates` or `feat(kernel): expose region budget thresholds in kernel.yml`.

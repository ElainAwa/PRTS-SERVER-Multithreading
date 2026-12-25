# Contributing to PRTS Server

PRTS Server targets **Minecraft 1.21.1 / NeoForge 21.1.x** with Paper/Bukkit plugin compatibility and a multithreaded tick kernel. Please build and test locally with JDK 21 before opening a pull request.

## Code comment policy

These rules are enforced by the `Comment hygiene (hard gate)` step of the build workflow.

### A. Language and shape

- Comments in source files are written in **English**. Chinese stays in README/docs and in
  configuration file comments.
- Use `//` for line comments. Use `/* */` only when a block comment is genuinely needed.
- Use Javadoc **only** for public and protected classes and members.

### B. Javadoc

- The first sentence is a summary in the third person and ends with a period; details follow in a
  new paragraph introduced by `<p>`.
- Tag order: `@param` then `@return` then `@throws` then `@since` then `@see`.
- Do **not** write `@author`; attribution lives in `NOTICE` and `THIRD-PARTY.md`.
  Exception: files ported from upstream or third-party projects **must keep their original
  copyright header** and additionally name the source project and upstream commit.

### C. Content

- Explain **why**: intent, reason, constraints, boundary conditions, concurrency and ownership
  assumptions. Do not restate what the code literally says.
- **No commented-out code** — history belongs to git.
- **No log-style comments** ("changed on 2026-09-28 ...") — that is what commit messages are for.
- A comment that no longer matches the code is a defect: changing code requires changing its
  comments in the same commit.

### D. Markers

- `// TODO(owner): <what> — <why/issue>` and `// FIXME(owner): ...`. Bare `TODO`/`FIXME` fail
  the gate.
- `// NOTE:` known limitation, `// THREAD-SAFETY:` concurrency assumption,
  `// PERF:` performance trade-off (state the evidence: measurement, upstream implementation or
  source commit).

### E. Licence and provenance headers

- Upstream files keep their original copyright header and carry
  `SPDX-License-Identifier: GPL-3.0-or-later`.
- Ported third-party code names the source project and the upstream commit in the file header, and
  is listed in `THIRD-PARTY.md`.
- New files of this project carry only `/* SPDX-License-Identifier: GPL-3.0-or-later */` and no
  author name.

### F. Formatting baseline

- 4 spaces per indent level, no tab characters; maximum line length 120 columns; K&R braces
  (opening brace on the same line).
- Member order: static constants, fields, constructors, public, protected, private.

### G. Comments must be self-contained

Anything that is not part of this repository must not be referenced from a code comment: a reader
who only has this repository has to understand the comment.

The gate rejects, **inside comment lines only**:

- paths that are not published here — internal working directories, absolute paths of a build
  machine, Windows drive paths;
- internal document identifiers and section numbers of unpublished documents;
- internal code names for work streams, wait points, counters or experiment axes;
- the former project name of this fork: attribution belongs in `NOTICE`/`THIRD-PARTY.md`, not in
  comments.

Allowed: the upstream project name and its commit sha (required for GPL attribution), public URLs,
and ordinary technical vocabulary (mixin, tick loop, chunk system, SRG, Javadoc, ...).

When background is needed, write one self-contained English sentence stating the reason or the
constraint instead of pointing at an unpublished document.

### Scope

Upstream Arclight sources that predate this policy are grandfathered through a baseline kept
outside the published tree. The gate therefore fails on any **new** violation; extending that
baseline is a reviewed act and must be justified in the pull request.

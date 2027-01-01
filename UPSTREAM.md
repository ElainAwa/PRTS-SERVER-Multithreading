# Upstream Policy (Arclight)

> 中文版：[`UPSTREAM.zh.md`](UPSTREAM.zh.md)

PRTS is an **independent derivative project** licensed under **GPL-3.0**. [Arclight](https://github.com/IzzelAliz/Arclight) is treated as a **read-only reference upstream**, not as a branch continuously merged into this repository.

## Remote Layout

| Remote | Repository | Allowed Operations |
| --- | --- | --- |
| `origin` | `ElainAwa/PRTS-SERVER-Multithreading` | Normal development and releases |
| `upstream` | `https://github.com/IzzelAliz/Arclight` | Fetch / diff / read-only reference — never merge blindly or push |

## Principles

1. **License & Attribution**: Upstream Arclight code is used under **GPL-3.0**; original copyright notices and license headers are preserved (see `LICENSE`, `NOTICE`, and `THIRD-PARTY.en.md`).
2. **Selective On-Demand Porting**: Relevant upstream fixes or version updates are evaluated individually and ported via clean commits rather than continuous merges.
3. **No Rewriting Published History**: Published branches (`base/new-kernel`) are never rebased or force-pushed.
4. **Independent Maintenance**: Branding, releases, documentation, and issue tracking are maintained independently by PRTS so upstream Arclight maintainers are not burdened with PRTS-specific reports.

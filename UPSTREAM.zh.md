# 上游策略（Arclight）

> English: [`UPSTREAM.md`](UPSTREAM.md)

PRTS 是基于 **GPL-3.0** 发布的**独立衍生项目**。[Arclight](https://github.com/IzzelAliz/Arclight) 被视为**只读参考上游**，而非持续合并的开发分支。

## 远端布局

| 远端 | 仓库 | 允许的操作 |
| --- | --- | --- |
| `origin` | `ElainAwa/PRTS-SERVER-Multithreading` | 正常开发与发布 |
| `upstream` | `https://github.com/IzzelAliz/Arclight` | 仅 fetch / diff / 只读参考，不做盲目合并或推送 |

## 原则

1. **许可与署名**：上游 Arclight 代码按 **GPL-3.0** 使用，完整保留原作者版权与许可声明（见 `LICENSE`、`NOTICE.zh.md` 与 `THIRD-PARTY.md`）。
2. **按需选择性移植**：仅对有价值的上游修复或版本更新逐条评估并通过独立提交移植，不做无差别跟进或持续合并。
3. **不改写公开历史**：公开分支（`base/new-kernel`）不执行 rebase 或强制推送。
4. **独立维护**：品牌、发布、文档与 Issue 追踪均由 PRTS 独立承担，不向 Arclight 上游转嫁 PRTS 专属问题。

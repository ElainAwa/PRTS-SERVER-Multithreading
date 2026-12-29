#!/usr/bin/env python3
"""Multi-profile offline Mixin compatibility matrix, static preflight, and Lambda health audit."""
import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

from extract_mixin_manifest import JAVA_HOME, ROOT, ensure_tool_compiled, extract_manifest
from run_mixin_audit import (
    CLEAN19_PATTERNS,
    FULL_EXTRA_PATTERNS,
    STAGING_LIBS,
    ensure_harness_plugin_jar,
    populate_mods,
    run_track,
)

CREATE_ONLY_PATTERNS = [
    "create-1.21.1-*.jar",
    "stellarcreateoptimization-*.jar",
    "deployer-*.jar",
    "fluidlogistics-*.jar",
    "createimp-*.jar",
    "extra_gauges-*.jar",
    "cloth-config-*.jar",
    "create_rns-*.jar",
]

MINECOLONIES_ONLY_PATTERNS = [
    "minecolonies-*.jar",
    "colonypathingedition-*.jar",
    "MineColonies_Tweaks-*.jar",
    "MineColonies_Compatibility-*.jar",
    "structurize-*.jar",
    "blockui-*.jar",
    "domum-ornamentum-*.jar",
    "multipiston-*.jar",
]

ALT_VERSION_EXTRA_PATTERNS = [
    "create_rns_plus-*.jar",
]


def run_preflight(manifest_json: Path, prts_jar: Path, mods_dir: Path | None, out_json: Path) -> dict:
    classes_dir, asm_jars = ensure_tool_compiled()
    java_bin = JAVA_HOME / "bin" / "java"
    extra_jars = [
        str(p)
        for p in sorted(STAGING_LIBS.glob("org/apache/logging/log4j/log4j-api/*/log4j-api-*.jar"))
        + sorted(STAGING_LIBS.glob("org/apache/logging/log4j/log4j-core/*/log4j-core-*.jar"))
    ]
    cp = os.pathsep.join([str(classes_dir)] + asm_jars + extra_jars)
    subprocess.run(
        [
            str(java_bin),
            "-Xmx2G",
            "-cp",
            cp,
            "ManifestAndVerifyTool",
            "preflight",
            str(manifest_json),
            str(prts_jar),
            str(STAGING_LIBS),
            str(mods_dir) if mods_dir is not None else "-",
            str(out_json),
        ],
        check=True,
    )
    return json.loads(out_json.read_text(encoding="utf-8"))


def evaluate_profile(
    profile_id: str,
    prts_jar: Path,
    manifest_json: Path,
    harness_jar: Path,
    patterns: list[str],
    count_injections: bool,
    strict_guard: bool,
    port: int,
    out_dir: Path,
) -> dict:
    print(f"\n>>> [{profile_id}] Fast-track preflight + Runtime audit (ci={count_injections}, strictGuard={strict_guard})", flush=True)
    tmp_mods = None
    try:
        if patterns:
            tmp_mods = Path(tempfile.mkdtemp(prefix=f"prts-pf-{profile_id}-"))
            populate_mods(tmp_mods, patterns)
        preflight_out = out_dir / profile_id / "preflight-report.json"
        preflight_out.parent.mkdir(parents=True, exist_ok=True)
        pf = run_preflight(manifest_json, prts_jar, tmp_mods, preflight_out)
    finally:
        if tmp_mods is not None:
            shutil.rmtree(tmp_mods, ignore_errors=True)

    rt = run_track(profile_id, prts_jar, manifest_json, harness_jar, patterns, count_injections, port, out_dir)

    core_clean = (
        rt["rc"] == 0
        and rt["log"]["done"]
        and rt["log"]["prtsInjectionErrorCount"] == 0
        and rt["runtime"]["hardFailCount"] == 0
        and rt["runtime"]["errorStateTrippedCount"] == 0
        and rt["runtime"]["prtsSeams"].get("kernelSeamGapCount") == 0
        and rt["runtime"]["prtsSeams"].get("prtsPluginUnappliedCount") == 0
        and rt["verify"]["missingExportCount"] == 0
        and rt["verify"]["asmHardFailureCount"] == 0
        and rt["jarMd5Match"]
    )
    guard_skips = rt["runtime"]["guardSkippedCount"]
    if not core_clean:
        verdict = "HARD_FAIL"
        ok = False
    elif strict_guard:
        if guard_skips == 0 and pf["incompatibleCount"] == 0:
            verdict = "PASS"
            ok = True
        else:
            verdict = "HARD_FAIL"
            ok = False
    else:
        if guard_skips > 0 or pf["incompatibleCount"] > 0:
            verdict = "SAFE_FALLBACK_WARN"
            ok = True
        else:
            verdict = "PASS"
            ok = True

    return {
        "profile": profile_id,
        "strictGuard": strict_guard,
        "verdict": verdict,
        "ok": ok,
        "preflight": pf,
        "runtimeTrack": rt,
    }


def render_matrix_markdown(prts_jar: Path, manifest_meta: dict, entries: list[dict]) -> str:
    lines = [
        "# PRTS Phase 2 Offline Mixin Compatibility Matrix Report",
        "",
        f"- **Artifact**: `{prts_jar}`",
        f"- **NeoForge Manifest**: `{manifest_meta['configCount']} configs / {manifest_meta['mixinCount']} mixins`",
        "",
        "## 1. Multi-Profile Matrix Summary",
        "",
        "| Profile | Mods | `countInj` | Preflight (ms / compat / incompat) | Runtime Targets (`ok/cli/opt`) | `hardFail` | `guardSkip` | `missingExport` | ASM (`methods/fail`) | `PrtsSeams` (23/214) | Lambda (`checked/drift`) | MD5 | Verdict |",
        "|---|---:|---|---|---|---:|---:|---:|---|---|---|---|---|",
    ]
    for e in entries:
        pf = e["preflight"]
        rt = e["runtimeTrack"]
        r = rt["runtime"]
        v = rt["verify"]
        sm = r["prtsSeams"]
        lines.append(
            f"| `{e['profile']}` | {rt['modCount']} | `{rt['countInjections']}` | "
            f"{pf['elapsedMs']}ms / {pf['compatibleCount']} / {pf['incompatibleCount']} | "
            f"{r['mustLoadTargetCount']} (`{r['loadOkCount']}/{r['clientDescSkipCount']}/{r.get('optDepDescSkipCount', 0)}`) | "
            f"{r['hardFailCount']} | {r['guardSkippedCount']} | {v['missingExportCount']} | "
            f"{v['asmMethodsChecked']} / {v['asmHardFailureCount']} | "
            f"`gaps={sm.get('kernelSeamGapCount')} unap={sm.get('prtsPluginUnappliedCount')}` | "
            f"{pf['lambdaTotalChecked']} / {pf['lambdaDriftCount']} | "
            f"{'OK' if rt['jarMd5Match'] else 'FAIL'} | **{e['verdict']}** |"
        )

    lines.extend([
        "",
        "## 2. Lambda Injection Health Table (Consolidated Across All Profiles)",
        "",
        "| Profile | Config | Mixin | Target | Lambda Method | Status |",
        "|---|---|---|---|---|---|",
    ])
    seen_lambda = set()
    for e in entries:
        for lc in e["preflight"].get("lambdaChecks", []):
            key = (e["profile"], lc["mixinClass"], lc["targetClass"], lc["lambda"])
            if key in seen_lambda:
                continue
            seen_lambda.add(key)
            lines.append(
                f"| `{e['profile']}` | `{lc['config']}` | `{lc['mixinClass'].split('.')[-1]}` | "
                f"`{lc['targetClass'].split('.')[-1]}` | `{lc['lambda']}` | **{lc['status']}** |"
            )

    lines.extend([
        "",
        "## 3. Alt-Version & Guard-Skip Drift Details",
        "",
    ])
    any_drift = False
    for e in entries:
        pf_incompat = e["preflight"].get("incompatibleDetails", [])
        rt_skips = e["runtimeTrack"]["runtime"].get("guardSkippedMixins", {})
        if pf_incompat or rt_skips:
            any_drift = True
            lines.append(f"### `{e['profile']}` (`{e['verdict']}`)")
            for item in pf_incompat:
                lines.append(
                    f"- **[Preflight]** `{item['mixinClass']}` -> `{item['targetClass']}` (`mods={item['modIds']}`): {item['reason']}"
                )
            for k, reason in rt_skips.items():
                lines.append(f"- **[Runtime Guard]** `{k}`: {reason}")
            lines.append("")
    if not any_drift:
        lines.append("- None (0 guard skips / 0 preflight incompatibilities across all profiles).")
    return "\n".join(lines) + "\n"


def main() -> int:
    ap = argparse.ArgumentParser(description="Run multi-profile offline Mixin compatibility matrix")
    ap.add_argument("--jar", required=True, help="Path to production PRTS-neoforge-*.jar")
    ap.add_argument("--out-dir", default=str(ROOT / "reports" / "matrix-latest"))
    args = ap.parse_args()

    prts_jar = Path(args.jar).resolve()
    out_dir = Path(args.out_dir).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    harness_jar = ensure_harness_plugin_jar()
    manifest_json = out_dir / "targets-manifest.json"
    extract_manifest(prts_jar, manifest_json)
    manifest_meta = json.loads(manifest_json.read_text(encoding="utf-8"))

    profiles = [
        ("profile-0-vanilla", [], True, True, 25601),
        ("profile-1-create-only", CREATE_ONLY_PATTERNS, True, True, 25602),
        ("profile-2-minecolonies-only", MINECOLONIES_ONLY_PATTERNS, True, True, 25603),
        ("profile-3-prod-core", CLEAN19_PATTERNS, True, True, 25604),
        ("profile-3b-full-connected", CLEAN19_PATTERNS + FULL_EXTRA_PATTERNS, False, True, 25605),
        ("profile-4-alt-versions", CLEAN19_PATTERNS + ALT_VERSION_EXTRA_PATTERNS, True, False, 25606),
    ]

    entries = []
    for pid, pats, ci, strict_g, port in profiles:
        entries.append(evaluate_profile(pid, prts_jar, manifest_json, harness_jar, pats, ci, strict_g, port, out_dir))

    all_ok = all(e["ok"] for e in entries)
    summary = {
        "artifact": str(prts_jar),
        "manifestConfigs": manifest_meta["configCount"],
        "manifestMixins": manifest_meta["mixinCount"],
        "allOk": all_ok,
        "profiles": entries,
    }
    (out_dir / "matrix-summary.json").write_text(json.dumps(summary, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    md = render_matrix_markdown(prts_jar, manifest_meta, entries)
    (out_dir / "matrix-report.md").write_text(md, encoding="utf-8")
    print("\n" + md)
    return 0 if all_ok else 1


if __name__ == "__main__":
    sys.exit(main())

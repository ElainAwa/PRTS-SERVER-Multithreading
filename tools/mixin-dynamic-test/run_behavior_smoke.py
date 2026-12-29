#!/usr/bin/env python3
"""Out-of-tree real-tick behavior regression smoke suite."""
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile
from pathlib import Path

from extract_mixin_manifest import JAVA_HOME, ROOT
from run_mixin_audit import (
    CLEAN19_PATTERNS,
    FLAT_WORLD_PROPERTIES,
    STAGING_LIBS,
    find_spigot_api_jar,
    md5_file,
    populate_mods,
    stage_path,
)

KERNEL_ENABLED_YML = """# PRTS Phase 3 smoke test sandbox config (enabled)
version: 4
enabled: true

features:
  entity-parallel: true
  chunk-parallel: true
  mod-parallel: true
  worker-count: 4
  diagnostics-logging: false
"""

NEOFORGE_REMOVE_ERRORING_BE_TOML = """removeErroringBlockEntities = true
"""


PROFILE_SCENARIOS = {
    "vanilla-enabled": ["S-1", "S-2", "S-4"],
    "modded-enabled": ["S-3", "S-5"],
    "vanilla-disabled": ["S-6"],
    "incremental-save": ["S-7"],
}


def ensure_smoke_plugin_jar() -> Path:
    plugin_src = ROOT / "smoke-plugin" / "src" / "main" / "java" / "io/izzel/arclight/prts/smoke/PrtsBehaviorSmokePlugin.java"
    plugin_yml = ROOT / "smoke-plugin" / "src" / "main" / "resources" / "plugin.yml"
    manifest_mf = ROOT / "smoke-plugin" / "src" / "main" / "resources" / "META-INF" / "MANIFEST.MF"
    out_jar = ROOT / "build" / "prts-behavior-smoke.jar"
    newest_src = max(plugin_src.stat().st_mtime, plugin_yml.stat().st_mtime, manifest_mf.stat().st_mtime)
    if out_jar.exists() and out_jar.stat().st_mtime >= newest_src:
        return out_jar

    bukkit_jar = find_spigot_api_jar()
    classes_dir = ROOT / "build" / "smoke-classes"
    if classes_dir.exists():
        shutil.rmtree(classes_dir)
    classes_dir.mkdir(parents=True, exist_ok=True)
    javac = JAVA_HOME / "bin" / "javac"
    subprocess.run(
        [str(javac), "-encoding", "UTF-8", "-cp", str(bukkit_jar), "-d", str(classes_dir), str(plugin_src)],
        check=True,
    )
    out_jar.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(out_jar, "w", compression=zipfile.ZIP_DEFLATED) as zf:
        zf.write(manifest_mf, "META-INF/MANIFEST.MF")
        zf.write(plugin_yml, "plugin.yml")
        for p in sorted(classes_dir.rglob("*.class")):
            zf.write(p, str(p.relative_to(classes_dir)))
    return out_jar


def run_smoke_profile(
    profile_id: str,
    prts_jar: Path,
    smoke_jar: Path,
    patterns: list[str],
    enable_kernel: bool,
    remove_erroring_be: bool,
    port: int,
    out_dir: Path,
) -> dict:
    t0 = time.monotonic()
    sandbox = Path(tempfile.mkdtemp(prefix=f"prts-smoke-{profile_id}-"))
    prof_out = out_dir / profile_id
    prof_out.mkdir(parents=True, exist_ok=True)
    # A prior run may have left a passing report in the persistent output directory.
    report_json = sandbox / "smoke-report.json"
    server_log = prof_out / "server.log"

    try:
        stage_path(STAGING_LIBS, sandbox / "libraries")
        (sandbox / "eula.txt").write_text("eula=true\n", encoding="utf-8")
        (sandbox / "server.properties").write_text(
            f"server-ip=127.0.0.1\nonline-mode=false\n"
            f"server-port={port}\n"
            f"level-name=world\n"
            f"{FLAT_WORLD_PROPERTIES}"
            f"spawn-protection=0\n"
            f"view-distance=6\n"
            f"simulation-distance=6\n"
            f"max-tick-time=120000\n"
            f"enable-command-block=false\n"
            f"motd=PRTS Behavior Smoke {profile_id}\n",
            encoding="utf-8",
        )
        plugins_dir = sandbox / "plugins"
        plugins_dir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(smoke_jar, plugins_dir / smoke_jar.name)

        if enable_kernel:
            cfg_dir = sandbox / "prts-config"
            cfg_dir.mkdir(parents=True, exist_ok=True)
            (cfg_dir / "kernel.yml").write_text(KERNEL_ENABLED_YML, encoding="utf-8")

        if remove_erroring_be:
            for rel in ("defaultconfigs/neoforge-server.toml", "world/serverconfig/neoforge-server.toml"):
                p = sandbox / rel
                p.parent.mkdir(parents=True, exist_ok=True)
                p.write_text(NEOFORGE_REMOVE_ERRORING_BE_TOML, encoding="utf-8")

        mods_installed = []
        if patterns:
            mods_installed = populate_mods(sandbox / "mods", patterns)

        md5_before = md5_file(prts_jar)
        cmd = [
            str(JAVA_HOME / "bin" / "java"),
            "-Xms1G",
            "-Xmx3G",
            f"-Dprts.smoke.profile={profile_id}",
            f"-Dprts.smoke.output={report_json}",
            "-jar",
            str(prts_jar),
            "nogui",
        ]
        with server_log.open("wb") as logf:
            proc = subprocess.run(
                cmd,
                cwd=sandbox,
                stdin=subprocess.DEVNULL,
                stdout=logf,
                stderr=subprocess.STDOUT,
                timeout=300,
                check=False,
            )
        md5_after = md5_file(prts_jar)
        elapsed = round(time.monotonic() - t0, 2)

        if report_json.is_file():
            report_data = json.loads(report_json.read_text(encoding="utf-8"))
        else:
            report_data = {"profile": profile_id, "allPass": False, "scenarios": [], "error": "Missing report"}
        (prof_out / report_json.name).write_text(json.dumps(report_data, indent=2), encoding="utf-8")
        scenarios = report_data.get("scenarios", [])
        complete = (
            report_data.get("profile") == profile_id
            and sorted(item.get("id", "") for item in scenarios) == PROFILE_SCENARIOS[profile_id]
            and all(item.get("pass") is True for item in scenarios)
        )
        log_text = server_log.read_text(encoding="utf-8", errors="replace")
        has_watchdog = "Watching Server" in log_text or "A single server tick took" in log_text
        has_done = "Done (" in log_text

        return {
            "profile": profile_id,
            "rc": proc.returncode,
            "elapsedSec": elapsed,
            "modsCount": len(mods_installed),
            "md5Before": md5_before,
            "md5After": md5_after,
            "md5Match": md5_before == md5_after,
            "done": has_done,
            "watchdog": has_watchdog,
            "report": report_data,
            "pass": (
                proc.returncode == 0
                and has_done
                and not has_watchdog
                and md5_before == md5_after
                and complete
                and report_data.get("allPass") is True
            ),
        }
    finally:
        shutil.rmtree(sandbox, ignore_errors=True)


def write_markdown(summary: dict, md_path: Path) -> None:
    lines = [
        "# PRTS Real-Tick Behavior Regression Report",
        "",
        f"- Artifact: `{summary['jar']}`",
        f"- Artifact MD5: `{summary['md5']}` (integrity preserved across all runs: `{summary['allMd5Match']}`)",
        f"- Overall Verdict: **`{'PASS' if summary['allPass'] else 'FAIL'}`** ({summary['passedScenarios']}/{summary['totalScenarios']} scenarios PASS)",
        f"- Total Elapsed: `{summary['totalElapsedSec']}s`",
        "",
        "## Run Profiles",
        "",
        "| Profile | Mods | Kernel Enabled | RC | Watchdog | Elapsed | MD5 | Status |",
        "|---|---:|---|---:|---|---:|---|---|",
    ]
    for run in summary["runs"]:
        lines.append(
            f"| `{run['profile']}` | {run['modsCount']} | `{run['profile'] != 'vanilla-disabled'}` | "
            f"{run['rc']} | {run['watchdog']} | {run['elapsedSec']}s | "
            f"{'OK' if run['md5Match'] else 'MISMATCH'} | **{'PASS' if run['pass'] else 'FAIL'}** |"
        )

    lines.extend([
        "",
        "## Scenario Results",
        "",
        "| Scenario | Profile | Description | Verdict | Key Readings |",
        "|---|---|---|---|---|",
    ])
    for run in summary["runs"]:
        for sc in run["report"].get("scenarios", []):
            sid = sc.get("id", "?")
            name = sc.get("name", "")
            verdict = "**PASS**" if sc.get("pass") else "**FAIL**"
            kv = [f"{k}={v}" for k, v in sc.items() if k not in ("id", "name", "pass", "error")]
            if "error" in sc:
                kv.append("error=" + str(sc["error"]).splitlines()[0][:120])
            lines.append(f"| `{sid}` | `{run['profile']}` | {name} | {verdict} | `{', '.join(kv[:8])}` |")
    lines.append("")
    md_path.write_text("\n".join(lines), encoding="utf-8")


def main() -> int:
    ap = argparse.ArgumentParser(description="Run real-tick behavior regression smoke suite")
    ap.add_argument("--jar", required=True, help="Path to PRTS-neoforge-*.jar")
    ap.add_argument("--out-dir", required=True, help="Output directory for smoke reports")
    ap.add_argument("--incremental-save", action="store_true", help="Test forced saves inside WorldSaveEvent")
    args = ap.parse_args()

    prts_jar = Path(args.jar).resolve()
    out_dir = Path(args.out_dir).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)
    smoke_jar = ensure_smoke_plugin_jar()
    t0 = time.monotonic()

    runs = [
        run_smoke_profile("vanilla-enabled", prts_jar, smoke_jar, [], True, False, 35711, out_dir),
        run_smoke_profile("modded-enabled", prts_jar, smoke_jar, CLEAN19_PATTERNS, True, True, 35712, out_dir),
        run_smoke_profile("vanilla-disabled", prts_jar, smoke_jar, [], False, False, 35713, out_dir),
    ]

    if args.incremental_save:
        runs.append(run_smoke_profile("incremental-save", prts_jar, smoke_jar, [], True, False, 35714, out_dir))

    all_scenarios = [sc for r in runs for sc in r["report"].get("scenarios", [])]
    passed_scenarios = sum(1 for sc in all_scenarios if sc.get("pass"))
    expected = sum(len(PROFILE_SCENARIOS[r["profile"]]) for r in runs)
    all_pass = all(r["pass"] for r in runs) and expected == passed_scenarios == len(all_scenarios)

    summary = {
        "jar": str(prts_jar),
        "md5": md5_file(prts_jar),
        "allMd5Match": all(r["md5Match"] for r in runs),
        "totalElapsedSec": round(time.monotonic() - t0, 2),
        "totalScenarios": len(all_scenarios),
        "passedScenarios": passed_scenarios,
        "allPass": all_pass,
        "runs": runs,
    }
    (out_dir / "smoke-summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    write_markdown(summary, out_dir / "smoke-report.md")

    print("\n================ PHASE 3 SMOKE SUMMARY ================", flush=True)
    for sc in all_scenarios:
        print(f"  {sc.get('id'):4s} | {'PASS' if sc.get('pass') else 'FAIL'} | {sc.get('name')}", flush=True)
    print(f"OVERALL: {'PASS' if all_pass else 'FAIL'} ({passed_scenarios}/{len(all_scenarios)}) in {summary['totalElapsedSec']}s", flush=True)
    print(f"Report: {out_dir / 'smoke-report.md'}", flush=True)
    return 0 if all_pass else 1


if __name__ == "__main__":
    sys.exit(main())

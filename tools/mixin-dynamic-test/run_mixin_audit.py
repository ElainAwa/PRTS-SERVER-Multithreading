#!/usr/bin/env python3
"""Out-of-tree 3-track dynamic Mixin force-load and ASM bytecode audit orchestrator."""
import argparse
import glob
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path

from extract_mixin_manifest import GRADLE_HOME, JAVA_HOME, ROOT, extract_manifest
from verify_exported_bytecode import verify_exports

STAGING_LIBS = Path(os.environ.get("PRTS_STAGING_LIBS", "libraries"))
STAGING_ARCLIGHT = Path(os.environ.get("PRTS_STAGING_ARCLIGHT", ".arclight"))
STAGING_MODS = Path(os.environ.get("PRTS_STAGING_MODS", "mods"))

FLAT_WORLD_PROPERTIES = (
    "level-type=minecraft\\:flat\n"
    'generator-settings={"layers":[{"block":"minecraft:bedrock","height":1},'
    '{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}],'
    '"biome":"minecraft:plains"}\n'
)

CLEAN19_PATTERNS = [
    "create-1.21.1-*.jar",
    "stellarcreateoptimization-*.jar",
    "deployer-*.jar",
    "fluidlogistics-*.jar",
    "createimp-*.jar",
    "extra_gauges-*.jar",
    "cloth-config-*.jar",
    "create_rns-*.jar",
    "minecolonies-*.jar",
    "colonypathingedition-*.jar",
    "MineColonies_Tweaks-*.jar",
    "MineColonies_Compatibility-*.jar",
    "structurize-*.jar",
    "blockui-*.jar",
    "domum-ornamentum-*.jar",
    "multipiston-*.jar",
    "guardvillagers-*.jar",
    "polymorph-*.jar",
    "ferritecore-*.jar",
    "modernfix-*.jar",
    "citadel-*.jar",
    "alexsmobs-*.jar",
]

FULL_EXTRA_PATTERNS = [
    "create_connected-*.jar",
    "curios-*.jar",
]


def md5_file(path: Path) -> str:
    h = hashlib.md5()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def find_spigot_api_jar() -> Path:
    base = GRADLE_HOME / "caches/modules-2/files-2.1/org.spigotmc/spigot-api"
    matches = sorted(glob.glob(str(base / "**" / "spigot-api-1.21.1-*.jar"), recursive=True))
    if not matches:
        raise FileNotFoundError(f"Cached spigot-api jar not found under {base}")
    return Path(matches[0])


def ensure_harness_plugin_jar() -> Path:
    plugin_root = ROOT / "harness-plugin"
    src_java = plugin_root / "src/main/java/io/izzel/arclight/prts/audit/PrtsMixinAuditPlugin.java"
    plugin_yml = plugin_root / "src/main/resources/plugin.yml"
    manifest_mf = plugin_root / "src/main/resources/META-INF/MANIFEST.MF"
    out_jar = ROOT / "build/prts-mixin-audit-harness.jar"
    classes_dir = ROOT / "build/harness-classes"

    newest_src = max(src_java.stat().st_mtime, plugin_yml.stat().st_mtime, manifest_mf.stat().st_mtime)
    if out_jar.exists() and out_jar.stat().st_mtime >= newest_src:
        return out_jar

    if classes_dir.exists():
        shutil.rmtree(classes_dir)
    classes_dir.mkdir(parents=True, exist_ok=True)
    out_jar.parent.mkdir(parents=True, exist_ok=True)

    spigot_api = find_spigot_api_jar()
    javac = JAVA_HOME / "bin" / "javac"
    jar_bin = JAVA_HOME / "bin" / "jar"
    subprocess.run(
        [str(javac), "-encoding", "UTF-8", "-cp", str(spigot_api), "-d", str(classes_dir), str(src_java)],
        check=True,
    )
    shutil.copy2(plugin_yml, classes_dir / "plugin.yml")
    subprocess.run(
        [
            str(jar_bin), f"-J-Djava.io.tmpdir={out_jar.parent}", "cfm", str(out_jar),
            str(manifest_mf), "-C", str(classes_dir), ".",
        ],
        check=True,
    )
    return out_jar


def stage_path(source: Path, dest: Path) -> None:
    # The link resolves from the temporary server directory, so it needs an absolute target.
    source = source.resolve(strict=True)
    try:
        dest.symlink_to(source, target_is_directory=source.is_dir())
    except OSError:
        if source.is_dir():
            shutil.copytree(source, dest)
        else:
            shutil.copy2(source, dest)


def populate_mods(mods_dir: Path, patterns: list[str]) -> list[str]:
    mods_dir.mkdir(parents=True, exist_ok=True)
    linked = []
    for pat in patterns:
        for match in sorted(glob.glob(str(STAGING_MODS / pat))):
            src = Path(match)
            dst = mods_dir / src.name
            if not dst.exists():
                stage_path(src, dst)
                linked.append(src.name)
    return linked


def scan_server_log(log_text: str) -> dict:
    done_match = re.search(r"Done \(([0-9.]+s)\)!", log_text)
    prts_loaded_match = re.search(r"PRTS loaded successfully \(([0-9.]+s)\)", log_text)
    prts_inj_errors = []
    third_party_inj_errors = []
    for line in log_text.splitlines():
        if re.search(r"InvalidInjectionException|InjectionError|MixinApplyError|VerifyError", line, re.I):
            if re.search(r"prts|arclight", line, re.I):
                prts_inj_errors.append(line.strip())
            else:
                third_party_inj_errors.append(line.strip())
    return {
        "done": done_match is not None,
        "doneTime": done_match.group(1) if done_match else None,
        "prtsLoadedTime": prts_loaded_match.group(1) if prts_loaded_match else None,
        "prtsInjectionErrorCount": len(prts_inj_errors),
        "prtsInjectionErrors": prts_inj_errors[:50],
        "thirdPartyInjectionErrorCount": len(third_party_inj_errors),
        "thirdPartyInjectionErrors": third_party_inj_errors[:20],
    }


def run_track(
    track_name: str,
    prts_jar: Path,
    manifest_json: Path,
    harness_jar: Path,
    mod_patterns: list[str],
    count_injections: bool,
    port: int,
    out_dir: Path,
    timeout_sec: int = 300,
) -> dict:
    pre_md5 = md5_file(prts_jar)
    rundir = Path(tempfile.mkdtemp(prefix=f"prts-dyn-{track_name}-"))
    t0 = time.time()
    try:
        stage_path(STAGING_LIBS, rundir / "libraries")
        if STAGING_ARCLIGHT.exists():
            shutil.copytree(STAGING_ARCLIGHT, rundir / ".arclight")
        (rundir / "eula.txt").write_text("eula=true\n", encoding="utf-8")
        (rundir / "server.properties").write_text(
            f"server-ip=127.0.0.1\nonline-mode=false\nserver-port={port}\n{FLAT_WORLD_PROPERTIES}spawn-protection=0\n",
            encoding="utf-8",
        )
        plugins_dir = rundir / "plugins"
        plugins_dir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(harness_jar, plugins_dir / harness_jar.name)

        mods_dir = None
        linked_mods = []
        if mod_patterns:
            mods_dir = rundir / "mods"
            linked_mods = populate_mods(mods_dir, mod_patterns)

        runtime_out = rundir / "runtime-audit.json"
        server_log = rundir / "server.log"

        java_cmd = [
            str(JAVA_HOME / "bin" / "java"),
            "-Xms1G",
            "-Xmx3G",
            "-Dmixin.debug.export=true",
            f"-Dprts.audit.manifest={manifest_json}",
            f"-Dprts.audit.output={runtime_out}",
        ]
        if count_injections:
            java_cmd.append("-Dmixin.debug.countInjections=true")
        java_cmd.extend(["-jar", str(prts_jar), "nogui"])

        with server_log.open("wb") as logf:
            proc = subprocess.run(
                java_cmd,
                cwd=str(rundir),
                stdin=subprocess.DEVNULL,
                stdout=logf,
                stderr=subprocess.STDOUT,
                timeout=timeout_sec,
            )
        rc = proc.returncode
        log_text = server_log.read_text(encoding="utf-8", errors="replace")
        log_summary = scan_server_log(log_text)

        track_out_dir = out_dir / track_name
        track_out_dir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(server_log, track_out_dir / "server.log")

        if not runtime_out.exists():
            raise RuntimeError(
                f"Track {track_name}: runtime-audit.json was not produced (rc={rc}). "
                f"Saved log at {track_out_dir / 'server.log'}. Log tail:\n"
                + "\n".join(log_text.splitlines()[-40:])
            )

        runtime_data = json.loads(runtime_out.read_text(encoding="utf-8"))
        verify_out = rundir / "verify-report.json"
        verify_exports(
            manifest_json,
            runtime_out,
            rundir / ".mixin.out",
            prts_jar,
            STAGING_LIBS,
            mods_dir,
            verify_out,
        )
        verify_data = json.loads(verify_out.read_text(encoding="utf-8"))

        # Persist per-track raw JSONs for independent re-inspection.
        shutil.copy2(runtime_out, track_out_dir / "runtime-audit.json")
        shutil.copy2(verify_out, track_out_dir / "verify-report.json")

        post_md5 = md5_file(prts_jar)
        elapsed = round(time.time() - t0, 2)

        seams = runtime_data.get("prtsSeams", {})
        passed = (
            rc == 0
            and log_summary["done"]
            and log_summary["prtsInjectionErrorCount"] == 0
            and runtime_data["hardFailCount"] == 0
            and runtime_data["errorStateTrippedCount"] == 0
            and runtime_data["guardSkippedCount"] == 0
            and seams.get("kernelSeamGapCount") == 0
            and seams.get("prtsPluginUnappliedCount") == 0
            and verify_data["missingExportCount"] == 0
            and verify_data["asmHardFailureCount"] == 0
            and pre_md5 == post_md5
        )

        return {
            "track": track_name,
            "passed": passed,
            "elapsedSec": elapsed,
            "rc": rc,
            "countInjections": count_injections,
            "modCount": len(linked_mods),
            "mods": linked_mods,
            "jarMd5Pre": pre_md5,
            "jarMd5Post": post_md5,
            "jarMd5Match": pre_md5 == post_md5,
            "log": log_summary,
            "runtime": {
                "totalMixinsInManifest": runtime_data["totalMixinsInManifest"],
                "mustApplyMixinCount": runtime_data["mustApplyMixinCount"],
                "platformSkippedMixinCount": runtime_data["platformSkippedMixinCount"],
                "modAbsentSkippedMixinCount": runtime_data["modAbsentSkippedMixinCount"],
                "mustLoadTargetCount": runtime_data["mustLoadTargetCount"],
                "loadOkCount": runtime_data["loadOkCount"],
                "clientDescSkipCount": runtime_data["clientDescSkipCount"],
                "optDepDescSkipCount": runtime_data.get("optDepDescSkipCount", 0),
                "descSkipDetails": runtime_data.get("descSkipDetails", []),
                "hardFailCount": runtime_data["hardFailCount"],
                "errorStateTrippedCount": runtime_data["errorStateTrippedCount"],
                "guardSkippedCount": runtime_data["guardSkippedCount"],
                "guardSkippedMixins": runtime_data["guardSkippedMixins"],
                "prtsSeams": seams,
                "hardFailures": runtime_data["hardFailures"][:50],
            },
            "verify": {
                "exportedTotalInMixinOut": verify_data["exportedTotalInMixinOut"],
                "checkedMustLoadTargets": verify_data["checkedMustLoadTargets"],
                "exportFoundCount": verify_data["exportFoundCount"],
                "missingExportCount": verify_data["missingExportCount"],
                "noWeaveTraceCount": verify_data["noWeaveTraceCount"],
                "asmMethodsChecked": verify_data["asmMethodsChecked"],
                "asmHardFailureCount": verify_data["asmHardFailureCount"],
                "asmExternalWarningCount": verify_data["asmExternalWarningCount"],
                "failures": verify_data["failures"][:50],
                "warnings": verify_data["warnings"][:30],
            },
        }
    finally:
        shutil.rmtree(rundir, ignore_errors=True)


def render_markdown_report(prts_jar: Path, manifest_meta: dict, results: list[dict]) -> str:
    lines = [
        f"# PRTS Phase 1 Mixin Dynamic Audit Report",
        "",
        f"- **Artifact**: `{prts_jar}`",
        f"- **Configs / Mixins in Manifest**: `{manifest_meta['configCount']} configs / {manifest_meta['mixinCount']} mixins`",
        "",
        "| Track | Mods | countInjections | RC | Done | mustApply Mixins | MUST_LOAD Targets | loadOk / client / optDep | hardFail | errorState | guardSkip | missingExport | asmMethods / asmHardFail | PrtsSeams (23 / 214) | PRTS InjErr | MD5 | Verdict |",
        "|---|---:|---|---:|---|---:|---:|---|---:|---:|---:|---:|---|---:|---:|---|---|",
    ]
    for r in results:
        rt = r["runtime"]
        vf = r["verify"]
        sm = rt["prtsSeams"]
        seams_str = f"gaps={sm.get('kernelSeamGapCount')} unapplied={sm.get('prtsPluginUnappliedCount')}"
        lines.append(
            f"| `{r['track']}` | {r['modCount']} | `{r['countInjections']}` | {r['rc']} | "
            f"`{r['log']['doneTime']}` | {rt['mustApplyMixinCount']} | {rt['mustLoadTargetCount']} | "
            f"{rt['loadOkCount']} / {rt['clientDescSkipCount']} / {rt.get('optDepDescSkipCount', 0)} | {rt['hardFailCount']} | "
            f"{rt['errorStateTrippedCount']} | {rt['guardSkippedCount']} | {vf['missingExportCount']} | "
            f"{vf['asmMethodsChecked']} / {vf['asmHardFailureCount']} | {seams_str} | "
            f"{r['log']['prtsInjectionErrorCount']} | {'OK' if r['jarMd5Match'] else 'FAIL'} | "
            f"**{'PASS' if r['passed'] else 'FAIL'}** |"
        )
    lines.append("")
    for r in results:
        if r["runtime"]["hardFailures"] or r["verify"]["failures"] or r["runtime"]["guardSkippedMixins"] or r["verify"]["warnings"]:
            lines.append(f"## Track `{r['track']}` Findings / Notes")
            if r["runtime"]["hardFailures"]:
                lines.append(f"- Runtime hard failures ({len(r['runtime']['hardFailures'])}):")
                for f in r["runtime"]["hardFailures"][:20]:
                    lines.append(f"  - `{f.get('targetClass')}` [{f.get('phase')}]: `{f.get('exception')}` {f.get('message')}")
            if r["verify"]["failures"]:
                lines.append(f"- Verify failures ({len(r['verify']['failures'])}):")
                for f in r["verify"]["failures"][:20]:
                    lines.append(f"  - `{f.get('targetClass')}` `{f.get('method', '')}` [{f.get('reason')}]: {f.get('detail')}")
            if r["runtime"]["guardSkippedMixins"]:
                lines.append(f"- Guard-skipped mixins ({len(r['runtime']['guardSkippedMixins'])}):")
                for k, v in r["runtime"]["guardSkippedMixins"].items():
                    lines.append(f"  - `{k}`: {v}")
            if r["verify"]["warnings"]:
                lines.append(f"- Verify warnings ({len(r['verify']['warnings'])}, showing up to 10):")
                for w in r["verify"]["warnings"][:10]:
                    lines.append(f"  - `{w.get('targetClass')}` `{w.get('method', '')}` [{w.get('reason')}]: {w.get('detail')}")
            lines.append("")
    return "\n".join(lines) + "\n"


def main() -> int:
    ap = argparse.ArgumentParser(description="Run 3-track dynamic Mixin audit")
    ap.add_argument("--jar", required=True, help="Path to production PRTS-neoforge-*.jar")
    ap.add_argument("--track", choices=["vanilla", "clean19", "full21", "all"], default="all")
    ap.add_argument("--out-dir", default=str(ROOT / "reports" / "latest"))
    args = ap.parse_args()

    prts_jar = Path(args.jar).resolve()
    out_dir = Path(args.out_dir).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    harness_jar = ensure_harness_plugin_jar()
    manifest_json = out_dir / "targets-manifest.json"
    extract_manifest(prts_jar, manifest_json)
    manifest_meta = json.loads(manifest_json.read_text(encoding="utf-8"))

    tracks = []
    if args.track in ("vanilla", "all"):
        tracks.append(("track1-vanilla", [], True, 25591))
    if args.track in ("clean19", "all"):
        tracks.append(("track2-clean-modded", CLEAN19_PATTERNS, True, 25592))
    if args.track in ("full21", "all"):
        tracks.append(("track3-full-modded", CLEAN19_PATTERNS + FULL_EXTRA_PATTERNS, False, 25593))

    results = []
    for name, pats, ci, port in tracks:
        print(f"=== Running {name} (countInjections={ci}) ===", flush=True)
        res = run_track(name, prts_jar, manifest_json, harness_jar, pats, ci, port, out_dir)
        results.append(res)
        print(
            f"=== {name}: passed={res['passed']} elapsed={res['elapsedSec']}s "
            f"mustLoad={res['runtime']['mustLoadTargetCount']} loadOk={res['runtime']['loadOkCount']} "
            f"clientDescSkip={res['runtime']['clientDescSkipCount']} hardFail={res['runtime']['hardFailCount']} "
            f"missingExport={res['verify']['missingExportCount']} asmHardFail={res['verify']['asmHardFailureCount']} "
            f"guardSkip={res['runtime']['guardSkippedCount']} ===",
            flush=True,
        )

    summary = {
        "artifact": str(prts_jar),
        "manifestConfigs": manifest_meta["configCount"],
        "manifestMixins": manifest_meta["mixinCount"],
        "allPassed": all(r["passed"] for r in results),
        "tracks": results,
    }
    (out_dir / "audit-summary.json").write_text(json.dumps(summary, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    md = render_markdown_report(prts_jar, manifest_meta, results)
    (out_dir / "audit-report.md").write_text(md, encoding="utf-8")
    print(md)
    return 0 if summary["allPassed"] else 1


if __name__ == "__main__":
    sys.exit(main())

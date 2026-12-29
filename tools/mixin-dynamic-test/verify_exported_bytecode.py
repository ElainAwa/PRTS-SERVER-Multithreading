#!/usr/bin/env python3
"""Verify .mixin.out exported classes with pure-bytecode ASM SimpleVerifier (zero Class.forName)."""
import argparse
import os
import subprocess
import sys
from pathlib import Path

from extract_mixin_manifest import JAVA_HOME, ensure_tool_compiled


def verify_exports(
    manifest_json: Path,
    runtime_audit_json: Path,
    mixin_out_dir: Path,
    prts_jar: Path,
    libraries_dir: Path,
    mods_dir: Path | None,
    out_json: Path,
) -> None:
    classes_dir, asm_jars = ensure_tool_compiled()
    java_bin = JAVA_HOME / "bin" / "java"
    cp = os.pathsep.join([str(classes_dir)] + asm_jars)
    subprocess.run(
        [
            str(java_bin),
            "-Xmx2G",
            "-cp",
            cp,
            "ManifestAndVerifyTool",
            "verify",
            str(manifest_json),
            str(runtime_audit_json),
            str(mixin_out_dir),
            str(prts_jar),
            str(libraries_dir),
            str(mods_dir) if mods_dir is not None else "-",
            str(out_json),
        ],
        check=True,
    )


def main() -> int:
    ap = argparse.ArgumentParser(description="Verify .mixin.out classes using pure-bytecode ASM verifier")
    ap.add_argument("--manifest", required=True)
    ap.add_argument("--runtime", required=True)
    ap.add_argument("--mixin-out", required=True)
    ap.add_argument("--jar", required=True)
    ap.add_argument("--libraries", default=os.environ.get("PRTS_STAGING_LIBS", "libraries"))
    ap.add_argument("--mods", default="-")
    ap.add_argument("--out", required=True)
    args = ap.parse_args()
    mods = None if args.mods == "-" else Path(args.mods).resolve()
    verify_exports(
        Path(args.manifest).resolve(),
        Path(args.runtime).resolve(),
        Path(args.mixin_out).resolve(),
        Path(args.jar).resolve(),
        Path(args.libraries).resolve(),
        mods,
        Path(args.out).resolve(),
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())

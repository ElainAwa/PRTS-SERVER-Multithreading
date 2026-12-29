#!/usr/bin/env python3
"""Extract NeoForge-side Mixin target manifest directly from a production PRTS jar."""
import argparse
import glob
import os
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent


def _resolve_java_home() -> Path:
    env = os.environ.get("JAVA_HOME", "").strip()
    if env:
        return Path(env)
    java_exe = shutil.which("java")
    if java_exe:
        return Path(java_exe).resolve().parent.parent
    raise RuntimeError("JAVA_HOME is not set and java was not found on PATH")


JAVA_HOME = _resolve_java_home()
GRADLE_HOME = Path(os.environ.get("GRADLE_USER_HOME", str(Path.home() / ".gradle")))


def find_asm_jars() -> list[str]:
    needed = ["asm-9.10.1.jar", "asm-tree-9.10.1.jar", "asm-analysis-9.10.1.jar", "asm-util-9.10.1.jar", "asm-commons-9.10.1.jar"]
    found = []
    base = GRADLE_HOME / "caches/modules-2/files-2.1/org.ow2.asm"
    for name in needed:
        matches = glob.glob(str(base / "**" / name), recursive=True)
        if not matches:
            raise FileNotFoundError(f"Cached ASM jar not found: {name} under {base}")
        found.append(sorted(matches)[0])
    return found


def ensure_tool_compiled() -> tuple[Path, list[str]]:
    asm_jars = find_asm_jars()
    classes_dir = ROOT / "build" / "tools"
    src = ROOT / "tools" / "ManifestAndVerifyTool.java"
    cls = classes_dir / "ManifestAndVerifyTool.class"
    if not cls.exists() or cls.stat().st_mtime < src.stat().st_mtime:
        classes_dir.mkdir(parents=True, exist_ok=True)
        javac = JAVA_HOME / "bin" / "javac"
        cp = os.pathsep.join(asm_jars)
        subprocess.run(
            [str(javac), "-encoding", "UTF-8", "-cp", cp, "-d", str(classes_dir), str(src)],
            check=True,
        )
    return classes_dir, asm_jars


def extract_manifest(prts_jar: Path, out_json: Path) -> None:
    classes_dir, asm_jars = ensure_tool_compiled()
    java_bin = JAVA_HOME / "bin" / "java"
    cp = os.pathsep.join([str(classes_dir)] + asm_jars)
    subprocess.run(
        [str(java_bin), "-cp", cp, "ManifestAndVerifyTool", "manifest", str(prts_jar), str(out_json)],
        check=True,
    )


def main() -> int:
    ap = argparse.ArgumentParser(description="Extract Mixin target manifest from a PRTS jar")
    ap.add_argument("--jar", required=True, help="Path to PRTS-neoforge-*.jar")
    ap.add_argument("--out", required=True, help="Output targets-manifest.json path")
    args = ap.parse_args()
    extract_manifest(Path(args.jar).resolve(), Path(args.out).resolve())
    return 0


if __name__ == "__main__":
    sys.exit(main())

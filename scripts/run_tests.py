"""Compile and run the standalone JVM unit tests in tests/ with UTF-8 encoding."""
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parent.parent


def find_android_jar() -> Path:
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk:
        raise SystemExit("ANDROID_HOME / ANDROID_SDK_ROOT is not set")
    jar = Path(sdk) / "platforms" / "android-35" / "android.jar"
    if not jar.is_file():
        raise SystemExit(f"android.jar not found: {jar}")
    return jar


def find_kotlin_stdlib() -> Path:
    candidates = []
    gradle_homes = [
        os.environ.get("GRADLE_USER_HOME"),
        str(Path.home() / ".gradle"),
        str(ROOT.parent / ".gradle-user-codex"),
    ]
    for home in gradle_homes:
        if not home:
            continue
        caches = Path(home) / "caches" / "modules-2" / "files-2.1" / "org.jetbrains.kotlin" / "kotlin-stdlib"
        if not caches.is_dir():
            continue
        for jar in caches.rglob("kotlin-stdlib-*.jar"):
            if re.fullmatch(r"kotlin-stdlib-\d+\.\d+\.\d+\.jar", jar.name):
                candidates.append(jar)
    if not candidates:
        raise SystemExit("kotlin-stdlib jar not found in Gradle caches; run :app:compileReleaseKotlin first")
    candidates.sort(key=lambda p: p.name, reverse=True)
    return candidates[0]


def main() -> None:
    classes = ROOT / "app" / "build" / "tmp" / "kotlin-classes" / "release"
    if not classes.is_dir():
        raise SystemExit(f"Compiled Kotlin classes not found: {classes}")
    android_jar = find_android_jar()
    kotlin_stdlib = find_kotlin_stdlib()
    test_files = sorted((ROOT / "tests").glob("*.java"))
    if not test_files:
        raise SystemExit("No test files found under tests/")

    sep = os.pathsep
    cp = sep.join(str(p) for p in (classes, kotlin_stdlib, android_jar))
    with tempfile.TemporaryDirectory(prefix="fanqiehook-tests-") as out_dir:
        subprocess.check_call(
            ["javac", "-encoding", "UTF-8", "-cp", cp, "-d", out_dir, *(str(f) for f in test_files)]
        )
        run_cp = sep.join((out_dir, cp))
        for test_file in test_files:
            cls_name = test_file.stem
            subprocess.check_call(["java", "-cp", run_cp, cls_name])


if __name__ == "__main__":
    main()

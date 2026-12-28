"""Validate the final APK, update feed and release notes before either upload."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import zipfile


PACKAGE = "io.github.lovest20018.fanqiehook"
REPO = "https://github.com/Lovest20018/FanqiePure"
# Certificate of the GitHub and Xposed-Modules-Repo v1.0.0 APK.
CERT = "740ad89013ec8027aa149c25b0b4ac0c280bd46ecd6d491bd4018676b9fcbe52"


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def verify(apk, tools):
    signer = tools / ("apksigner.bat" if os.name == "nt" else "apksigner")
    aapt = tools / ("aapt.exe" if os.name == "nt" else "aapt")
    report = subprocess.check_output(
        [signer, "verify", "--print-certs", apk], encoding="utf-8", errors="replace"
    )
    certs = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})\s*$", report, re.M)
    require(certs, "Could not parse apksigner certificate digest. Check the Build Tools version.")
    require([s.lower() for s in certs] == [CERT], f"Unexpected signing certificate(s): {certs}")
    print(f"Verified signing certificate SHA-256 {CERT}")
    info = subprocess.check_output([aapt, "dump", "badging", apk], encoding="utf-8", errors="replace")
    with zipfile.ZipFile(apk) as archive:
        prop = archive.read("META-INF/xposed/module.prop").decode("utf-8")
    meta = dict(line.split("=", 1) for line in prop.splitlines() if "=" in line)
    version = meta["version"].removeprefix("v")
    code = int(meta["versionCode"])
    require(re.fullmatch(r"\d+\.\d+\.\d+", version) and code > 0, "Invalid version")
    require(meta["id"] == PACKAGE and info.startswith(
        f"package: name='{PACKAGE}' versionCode='{code}' versionName='{version}'"
    ), "Manifest and module.prop disagree")
    tag = f"v{version}"
    name = f"FanqiePure-{tag}.apk"
    feed = json.loads(Path("update.json").read_text(encoding="utf-8"))
    require(feed["version"] == tag and feed["versionCode"] == code and
            feed["zipUrl"] == f"{REPO}/releases/download/{tag}/{name}" and
            feed["changelog"] == f"{REPO}/releases/tag/{tag}", "Invalid update.json")
    if os.environ.get("GITHUB_REF_TYPE") == "tag":
        require(os.environ.get("GITHUB_REF_NAME") == tag, "Tag and APK version disagree")
    text = Path("CHANGELOG.md").read_text(encoding="utf-8")
    sections = re.findall(rf"^## {re.escape(version)}[ \t]*\n(.*?)(?=^## |\Z)", text, re.M | re.S)
    require(len(sections) == 1 and sections[0].strip(), "Missing or duplicate release notes")
    print(f"Verified {PACKAGE} {tag} ({code})")
    return name, version, code, sections[0].strip()


if __name__ == "__main__":
    apk, tools = map(Path, sys.argv[1:3])
    name, version, code, notes = verify(apk, tools)
    if "--prepare" in sys.argv[3:]:
        sha = subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip()
        require(re.fullmatch("[0-9a-f]{40}", sha), "Invalid source commit")
        data = apk.read_bytes()
        out = Path("build/release")
        out.mkdir(parents=True, exist_ok=True)
        (out / name).write_bytes(data)
        (out / "SHA256SUMS.txt").write_bytes(f"{hashlib.sha256(data).hexdigest()}  {name}\n".encode())
        (out / "RELEASE_NOTES.md").write_text(
            f"## 番茄净化（FanqiePure）v{version}\n\n{notes}\n\nBuilt from `{sha}`\n", encoding="utf-8")
        print(f"Prepared {out} for v{version} and {code}-{version}")

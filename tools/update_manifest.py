#!/usr/bin/env python3
"""Generate or check the public PitStop update metadata from the signed APK."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
from zipfile import ZipFile

from prepare_apks import release_targets, verify_contents

ROOT = Path(__file__).resolve().parents[1]
APP = "io.github.panizzutti.pitstop"
OFFICIAL_CERT = "4e3cb914216f1964a2b9954c5715d13005f0a4007e0b89fa518a0c18e5edc579"


def read_info(apk):
    certs = subprocess.check_output(
        ["apksigner", "verify", "--verbose", "--print-certs", str(apk)], text=True
    )
    signers = re.findall(
        r"^(?:Signer #\d+|V\d+(?:\.\d+)? Signer:) certificate SHA-256 digest: ([0-9a-f]{64})$",
        certs, re.M
    )
    if not re.search(r"^Number of signers: 1$", certs, re.M) or set(signers) != {OFFICIAL_CERT}:
        raise ValueError("The APK does not have the official release signing identity")
    manifest = subprocess.check_output(["aapt2", "dump", "badging", str(apk)], text=True)
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='(\d+\.\d+\.\d+)'",
                        manifest, re.M)
    sdk = re.search(r"^(?:minSdk|sdk)Version:'(\d+)'", manifest, re.M)
    if not package or package[1] != APP or not sdk or int(sdk[1]) < 26:
        raise ValueError("Unexpected application ID, version or minimum SDK")
    if "name='android.permission.REQUEST_INSTALL_PACKAGES'" not in manifest:
        raise ValueError("Update installation is missing from the manifest")
    if not 0 < apk.stat().st_size <= 128 * 1024 * 1024:
        raise ValueError("Unexpected APK size")
    return dict(applicationId=APP, versionCode=int(package[2]), versionName=package[3],
                minSdk=int(sdk[1]), bytes=apk.stat().st_size,
                sha256=hashlib.sha256(apk.read_bytes()).hexdigest())


def update_files(base, info, notes, check):
    metadata = base / "update.json"
    old = json.loads(metadata.read_text(encoding="utf-8")) if metadata.exists() else {}
    if not check and (old.get("versionCode", 0) > info["versionCode"] or (
        old.get("versionCode") == info["versionCode"] and old.get("sha256") != info["sha256"]
    )):
        raise ValueError(f"{base}: increase the version code before publishing a different APK")
    # Keep the strict schema for updates from 1.4 and 1.5, plus the 1.6.1 fallback.
    extra = dict(sha256=info["sha256"], fr=notes[1], de=notes[1])
    release = dict(info, it=notes[0], en=notes[1])
    return {
        metadata: json.dumps(release, indent=2, ensure_ascii=False) + "\n",
        base / "notes.json": json.dumps(extra, indent=2, ensure_ascii=False) + "\n",
        base / "PitStop.apk.sha256": info["sha256"] + "  PitStop.apk\n",
    }


def publish(base, check, notes, *, all_abis=False):
    if check:
        current = json.loads((base / "update.json").read_text(encoding="utf-8"))
        notes = [current.get(key, "") for key in ("it", "en")]
    if not all(isinstance(s, str) and 0 < len(s.encode("utf-16le")) <= 960 for s in notes):
        raise ValueError("Provide --it and --en notes of up to 480 characters")
    version = None
    files = {}
    for target, abis in release_targets(all_abis).items():
        folder = base if target == "arm64-v8a" else base / target
        apk = folder / "PitStop.apk"
        info = read_info(apk)
        with ZipFile(apk) as archive:
            verify_contents(archive, abis)
        identity = (info["versionCode"], info["versionName"], info["minSdk"])
        if version and identity != version:
            raise ValueError(f"{target}: all downloads must use the same release")
        version = identity
        files.update(update_files(folder, info, notes, check))
        print("PitStop", info["versionName"], target, info["bytes"], "bytes", info["sha256"])

    # Check every archive before changing any metadata.
    for path, content in files.items():
        if check:
            if path.read_text(encoding="utf-8") != content:
                raise ValueError(f"{path}: APK and metadata disagree")
        else:
            path.write_text(content, encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="compare without changing files")
    parser.add_argument("--it", help="short Italian release notes")
    parser.add_argument("--en", help="short English release notes")
    parser.add_argument("--all-abis", action="store_true", help="also process ARM32 and Intel channels")
    args = parser.parse_args()
    try:
        publish(ROOT / "downloads", args.check, [args.it, args.en], all_abis=args.all_abis)
    except ValueError as exc:
        parser.error(str(exc))


if __name__ == "__main__":
    main()

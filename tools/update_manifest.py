#!/usr/bin/env python3
"""Generate or check the public PitStop update metadata from the signed APK."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess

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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="compare without changing files")
    parser.add_argument("--it", help="short Italian release notes")
    parser.add_argument("--en", help="short English release notes")
    parser.add_argument("--fr", help="short French release notes")
    parser.add_argument("--de", help="short German release notes")
    args = parser.parse_args()
    base = ROOT / "downloads"
    info = read_info(base / "PitStop.apk")
    metadata = base / "update.json"
    translations = base / "notes.json"
    hashes = base / "PitStop.apk.sha256"
    old = json.loads(metadata.read_text(encoding="utf-8")) if metadata.exists() else {}
    if args.check:
        supplement = json.loads(translations.read_text(encoding="utf-8")) if translations.exists() else {}
        notes = [old.get(key, "") for key in ("it", "en")]
        notes += [supplement.get(key, "") for key in ("fr", "de")]
    else:
        notes = [args.it, args.en, args.fr, args.de]
        if old.get("versionCode", 0) > info["versionCode"] or (
            old.get("versionCode") == info["versionCode"] and old.get("sha256") != info["sha256"]
        ):
            parser.error("Increase the version code before publishing a different APK")
    if not all(isinstance(s, str) and 0 < len(s.encode("utf-16le")) <= 960 for s in notes):
        parser.error("Provide --it, --en, --fr and --de notes of up to 480 characters")
    # Keep the original strict schema for updates from 1.4 and 1.5.
    info.update(it=notes[0], en=notes[1])
    extra = json.dumps(dict(sha256=info["sha256"], fr=notes[2], de=notes[3]),
                       indent=2, ensure_ascii=False) + "\n"
    raw = json.dumps(info, indent=2, ensure_ascii=False) + "\n"
    expected = info["sha256"] + "  PitStop.apk\n"
    if args.check:
        if (metadata.read_text(encoding="utf-8") != raw or hashes.read_text() != expected or
                translations.read_text(encoding="utf-8") != extra):
            parser.error("APK, update manifest, translated notes or checksum disagree")
    else:
        translations.write_text(extra, encoding="utf-8")
        metadata.write_text(raw, encoding="utf-8")
        hashes.write_text(expected, encoding="ascii")
    print("PitStop", info["versionName"], info["bytes"], "bytes", info["sha256"])


if __name__ == "__main__":
    main()

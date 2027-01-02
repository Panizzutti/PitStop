#!/usr/bin/env python3
"""Separate the unsigned Gradle APK by processor before alignment and signing."""
import argparse
from copy import copy
from pathlib import Path
import re
from zipfile import ZipFile

# Paths are relative to downloads/. Keep the original URL for 64-bit ARM phones.
TARGETS = {
    "arm64-v8a": {"arm64-v8a"},
    "armeabi-v7a": {"armeabi-v7a"},
    "x86_64": {"x86_64"},
    "x86": {"x86"},
}
ALL_ABIS = set().union(*TARGETS.values())


def release_targets(all_abis=False):
    return TARGETS if all_abis else {"arm64-v8a": TARGETS["arm64-v8a"]}


def abi(name):
    if not name.startswith("lib/"):
        return None
    parts = name.split("/")
    if len(parts) != 3 or parts[1] not in ALL_ABIS or not parts[2].endswith(".so"):
        raise ValueError(f"Unexpected native library path: {name}")
    return parts[1]


def verify_contents(apk, expected):
    names = apk.namelist()
    if len(set(names)) != len(names):
        raise ValueError("Duplicate APK entries")
    if not {"AndroidManifest.xml", "classes.dex", "resources.arsc"} <= set(names):
        raise ValueError("Incomplete Android package")
    found = {abi(name) for name in names if name.startswith("lib/")}
    if found != expected:
        raise ValueError(f"Expected {sorted(expected)} but found {sorted(found)}")
    for cpu in found:
        needed = {"libmaplibre.so", "libmlkit_google_ocr_pipeline.so"}
        if cpu in ("x86_64", "arm64-v8a"):
            needed.update({"libonnxruntime.so", "libonnxruntime4j_jni.so", "liblitertlm_jni.so"})
        for lib in needed:
            if f"lib/{cpu}/{lib}" not in names:
                raise ValueError(f"Missing library for {cpu}: {lib}")


def prepare(src, dest, *, all_abis=False):
    with ZipFile(src) as original:
        verify_contents(original, ALL_ABIS)
        # Reject JAR signatures and the v2+ APK Signing Block.
        original.fp.seek(original.start_dir - 16)
        if original.fp.read(16) == b"APK Sig Block 42" or any(
            re.fullmatch(r"META-INF/[^/]+\.(SF|RSA|DSA|EC)", name, re.I)
            for name in original.namelist()
        ):
            raise ValueError("Use the unsigned APK from Gradle")
        dest.mkdir(parents=True, exist_ok=False)
        for target, abis in release_targets(all_abis).items():
            path = dest / target / "gradle.apk"
            path.parent.mkdir()
            entries = [item for item in original.infolist() if abi(item.filename) in abis | {None}]
            with ZipFile(path, "x") as result:
                for item in entries:
                    result.writestr(copy(item), original.read(item))
            with ZipFile(path) as result:
                verify_contents(result, abis)
                if result.namelist() != [i.filename for i in entries]:
                    raise ValueError(f"Unexpected entries in {path}")
                for item in entries:
                    if (result.getinfo(item.filename).compress_type != item.compress_type
                            or result.read(item.filename) != original.read(item)):
                        raise ValueError(f"Changed content in {path}: {item.filename}")
            print(f"{target}: {path} (unsigned, needs zipalign)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("unsigned_apk", type=Path)
    parser.add_argument("new_directory", type=Path)
    parser.add_argument("--all-abis", action="store_true", help="also prepare ARM32 and Intel APKs")
    args = parser.parse_args()
    prepare(args.unsigned_apk, args.new_directory, all_abis=args.all_abis)

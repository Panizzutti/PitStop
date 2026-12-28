"""Replay a fuel stop on a dedicated Android emulator with PitStop already running.

Run with --preview to inspect the scenario without contacting adb. The real run
changes the test emulator's GPS and can add sample photos and logbook entries.
"""

import argparse
from pathlib import Path
import re
import subprocess
import sys
import time
from uuid import uuid4

PACKAGE = "io.github.panizzutti.pitstop"
SAMPLES = Path(__file__).resolve().parents[1] / "docs" / "samples"
# MIMIT site 31523, Landriano. Published prices and labels vary between days.
LON, LAT = 9.25653129816, 45.32509212772
PHOTOS = ("pump-a.jpg", "unrelated.jpg", "pump-b.jpg", "odometer.jpg")
SCENARIOS = ("visit", "long", "park", "pass")


def events(scenario):
    """Yield (seconds since start, action, metres north of the pump)."""
    if scenario == "pass":
        for step in range(13):
            yield step * 6, "drive", (step - 6) * 90
        return
    if scenario not in SCENARIOS:
        raise ValueError("Unknown scenario")
    picture_time = 21 * 60 if scenario == "long" else 48
    departure = picture_time + 72
    for seconds in range(0, departure, 6):
        yield seconds, "parked", 0
        if seconds == picture_time and scenario != "park":
            yield seconds, "photos", 0
    for step in range(8):
        yield departure + step * 6, "drive", 120 * (step + 1)


def adb(serial, *args):
    result = subprocess.run(
        ["adb", "-s", serial, *args],
        check=True, stdout=subprocess.PIPE, text=True, timeout=60,
    )
    return result.stdout.strip()


def check_emulator(serial):
    if not re.fullmatch(r"emulator-[0-9]{1,5}", serial):
        raise ValueError("Specify a dedicated Android emulator, such as emulator-5554")
    if adb(serial, "shell", "getprop", "ro.kernel.qemu") != "1":
        raise ValueError("This device is not an Android emulator")
    if "OK" not in adb(serial, "emu", "avd", "name").splitlines():
        raise ValueError("The Android emulator console did not respond")
    if ".stops.StopService" not in adb(serial, "shell", "dumpsys", "activity", "services", PACKAGE):
        raise ValueError("Enable Fuel stop detection in the test garage first")


def insert_samples(serial):
    prefix = "PitStop-test-" + uuid4().hex[:12]
    print(f"Adding four synthetic photos named {prefix}-* in DCIM/Camera", flush=True)
    for name in PHOTOS:
        target = f"/sdcard/DCIM/Camera/{prefix}-{name}"
        adb(serial, "push", str(SAMPLES / name), target)
        adb(serial, "shell", "touch", target)
        adb(serial, "shell", "am", "broadcast", "-a",
            "android.intent.action.MEDIA_SCANNER_SCAN_FILE", "-d", "file://" + target)


def replay(serial, scenario, preview):
    if not preview:
        check_emulator(serial)
        if scenario in ("visit", "long") and not all((SAMPLES / name).is_file() for name in PHOTOS):
            raise FileNotFoundError("Run from the PitStop sources with docs/samples present")
    start = time.monotonic()
    previous = None
    for second, action, offset in events(scenario):
        if not preview:
            time.sleep(max(0, start + second - time.monotonic()))
        if action != previous:
            label = {"parked": "At the pump", "drive": "Driving", "photos": "Camera samples"}
            print(f"{second // 60:02}:{second % 60:02}  {label[action]}", flush=True)
        previous = action
        if preview:
            continue
        if action == "photos":
            insert_samples(serial)
        else:
            result = adb(serial, "emu", "geo", "fix", str(LON), f"{LAT + offset / 111_111:.8f}",
                         "130", "10", "20" if action == "drive" else "0")
            if "OK" not in result.splitlines():
                raise RuntimeError("The emulator rejected a GPS fix")
    if preview:
        print(f"{second // 60:02}:{second % 60:02}  End of route")
    else:
        print("Route finished. Allow time for departure confirmation and check PitStop.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("scenario", choices=SCENARIOS)
    target = parser.add_mutually_exclusive_group(required=True)
    target.add_argument("--preview", action="store_true", help="show timings without adb")
    target.add_argument("--emulator", metavar="SERIAL", help="test emulator listed by adb devices")
    args = parser.parse_args()
    try:
        replay(args.emulator, args.scenario, args.preview)
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as err:
        sys.exit(f"Replay stopped. {err}")


if __name__ == "__main__":
    main()

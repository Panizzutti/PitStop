#!/usr/bin/env python3
"""Check active Android strings or list outstanding work in a paused locale."""
import argparse
import hashlib
import json
from pathlib import Path
import re
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
PARKED = ROOT / "translations/parked"
RES = ROOT / "mobile/src/main/res"
EN = PARKED / "android/english-baseline.json"
# Android format arguments can be indexed and decorated with flags, width or precision.
SLOTS = re.compile(r"%(?:(\d+)\$)?[-#+ 0,(<]*\d*(?:\.\d+)?([tT][a-zA-Z]|[bBhHsScCdoxXeEfgGaA])")


def arguments(text):
    implicit = 0
    slots = []
    # A literal percentage in prose such as “60% of” has no argument.
    format_text = re.sub(r"(?<=\d)\s*%(?=\s|$)", "", text.replace("%%", ""))
    for index, kind in SLOTS.findall(format_text):
        if not index:
            implicit += 1
        slots.append((int(index) if index else implicit, kind))
    return sorted(slots)


def catalogue(folder):
    result = {}
    for filename in sorted(folder.glob("*.xml")):
        for item in ElementTree.parse(filename).getroot():
            if item.tag not in ("string", "plurals") or item.get("translatable") == "false":
                continue
            key = item.attrib["name"]
            if key in result:
                raise ValueError(f"Duplicate translation key {key} in {filename}")
            if item.tag == "string":
                result[key] = {"text": "".join(item.itertext())}
            else:
                forms = {}
                for node in item:
                    quantity = node.attrib["quantity"]
                    if quantity not in {"zero", "one", "two", "few", "many", "other"} or quantity in forms:
                        raise ValueError(f"Unknown or duplicate quantity {quantity} for {key} in {filename}")
                    forms[quantity] = "".join(node.itertext())
                # Keep the active languages complete for Android lint. Paused resources
                # can be reviewed and repaired with --pending when translation resumes.
                required = {"values": {"one", "other"}, "values-it": {"one", "many", "other"}}
                missing = required.get(folder.name, set()) - forms.keys()
                if missing:
                    raise ValueError(f"Missing plural quantities {sorted(missing)} for {key} in {filename}")
                result[key] = forms
    return result


def signatures(entries):
    return {key: hashlib.sha256(json.dumps(values, sort_keys=True).encode()).hexdigest()[:16]
            for key, values in sorted(entries.items())}


def slots_ok(english, target):
    if not set(english).issubset(target):
        return False
    return all(text.strip() and
               arguments(english.get(quantity, english.get("other", ""))) == arguments(text)
               for quantity, text in target.items())


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pending", choices=["fr", "de"], help="Report only, no changes to Android")
    args = parser.parse_args()
    try:
        check(args, parser)
    except (ValueError, ElementTree.ParseError, OSError) as exc:
        parser.error(str(exc))


def check(args, parser):
    english = catalogue(RES / "values")
    if not english:
        parser.error("Main string resources are incomplete")
    if args.pending:
        target = catalogue(PARKED / "android/res" / ("values-" + args.pending))
        if not target:
            parser.error(f"No archived Android strings for {args.pending}")
        baseline = json.loads(EN.read_text())
        current = signatures(english)
        report = {
            "missing": sorted(english.keys() - target.keys()),
            "retired": sorted(target.keys() - english.keys()),
            "source_changed": sorted(k for k in english.keys() & target.keys() if baseline.get(k) != current[k]),
            "check_arguments": sorted(k for k in english.keys() & target.keys() if not slots_ok(english[k], target[k])),
        }
        print(json.dumps(report, indent=2))
        return
    italian = catalogue(RES / "values-it")
    if english.keys() != italian.keys():
        parser.error(f"Missing or extra keys: {sorted(english.keys() ^ italian.keys())}")
    problems = [k for k in english if not slots_ok(english[k], italian[k])]
    if problems:
        parser.error(f"Translation or arguments missing: {sorted(problems)}")
    print(f"Checked {len(english)} English and Italian resource keys.")


if __name__ == "__main__":
    main()

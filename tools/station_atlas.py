#!/usr/bin/env python3
"""Build a small offline index from OSM fuel extracts. No personal data or prices as inputs.

Run on the directory of raw UTF-8 TSVs described in docs/StationAtlas.md.
Output database © OpenStreetMap contributors, ODbL 1.0.
"""
import argparse
import collections
import gzip
import math
from pathlib import Path
import re
import unicodedata


def clean(text, limit):
    value = " ".join(
        "".join(ch for ch in unicodedata.normalize("NFC", text)
                if unicodedata.category(ch)[0] != "C").split())
    if (re.search(r"@|https?:|www\.|\d{7}", value, re.I) or
            value.startswith(("=", "+", "-", "%", "_"))):
        return ""
    return value[:limit]


def read(source, stats):
    country = None
    with source.open(encoding="utf-8") as file:
        header = next(file).rstrip("\n").split("\t")
        assert len(header) == 18 and header[4] == "ISO3166-1", source
        for line in file:
            fields = line.rstrip("\n").split("\t")
            if fields[0] == "area":
                country = fields[4]
                assert re.fullmatch("[A-Z]{2}", country)
                continue
            assert country and country not in {"UK", "GB"}
            assert len(fields) == 18, (source, len(fields))
            kind, key, lat, lon, _, name, brand, _, access, city, street, *products = fields
            assert kind in ("node", "way", "relation") and key.isdecimal()
            if access not in ("", "yes", "permissive", "customers", "destination"):
                stats["restricted"] += 1
                continue
            if not lat or not lon:
                stats["missing"] += 1
                continue
            y, x = float(lat), float(lon)
            if not (27 <= y <= 82 and -32 <= x <= 61):
                stats["outside"] += 1
                continue
            # A missing tag means unverified, never a positive HVO or diesel claim.
            diesel, hvo, hvo100, hvo_upper, petrol, lpg, e85 = products
            flags = "".join(f for f, exists in (
                ("D", diesel == "yes"), ("H", "yes" in (hvo, hvo100, hvo_upper)),
                ("P", petrol == "yes"), ("L", lpg == "yes"), ("E", e85 == "yes")
            ) if exists)
            label = clean(brand, 60) or clean(name, 60)
            address = " · ".join(filter(None, (clean(street, 56), clean(city, 44))))
            yield (round(y * 100000), round(x * 100000), country,
                   kind[0] + key, flags, label, address)


def build(directory, path):
    stats = collections.Counter()
    stations = {}
    locations = set()
    for source in sorted(directory.glob("eu-*.tsv")):
        for record in read(source, stats):
            if record[3] in stations or record[:2] in locations:
                stats["duplicates"] += 1
                continue
            locations.add(record[:2])
            stations[record[3]] = record
    assert stations
    countries = collections.Counter(p[2] for p in stations.values())
    print(*sorted(countries.items()))
    print("Omitted:", dict(stats))
    with path.open("wb") as file:
        with gzip.GzipFile(filename="", mode="wb", fileobj=file, mtime=0) as compressed:
            for record in sorted(stations.values()):
                compressed.write(("\t".join(map(str, record)) + "\n").encode())
    print(len(stations), "stations across", len(countries), "regions in", path.stat().st_size, "bytes")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    build(args.directory, args.output)

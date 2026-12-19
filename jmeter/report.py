#!/usr/bin/env python3
"""Summarise JMeter .jtl files and fail when a threshold is missed.

    python3 jmeter/report.py results/load.jtl --p95 200 --errors 1
    python3 jmeter/report.py results/stress-*.jtl          # compare user levels, no pass/fail
"""
import argparse
import csv
import math
import sys
from collections import defaultdict
from pathlib import Path


def percentile(values, p):
    return sorted(values)[max(0, math.ceil(p / 100 * len(values)) - 1)]


def read(path):
    """Samples without the setup requests or JMeter's own non-HTTP steps."""
    with open(path, newline="") as f:
        return [r for r in csv.DictReader(f) if r["label"].startswith(("GET ", "POST "))]


def stats(rows):
    ms = [int(r["elapsed"]) for r in rows]
    start = min(int(r["timeStamp"]) for r in rows)
    end = max(int(r["timeStamp"]) + int(r["elapsed"]) for r in rows)
    failed = sum(r["success"] != "true" for r in rows)
    return {
        "users": max(int(r["allThreads"]) for r in rows), "requests": len(rows),
        "rps": len(rows) / max(0.001, (end - start) / 1000), "errors": 100 * failed / len(rows),
        "p50": percentile(ms, 50), "p95": percentile(ms, 95), "p99": percentile(ms, 99), "max": max(ms),
    }


def line(name, s):
    return (f"| {name} | {s['users']} | {s['requests']:,} | {s['rps']:.0f} | {s['p50']} | {s['p95']} "
            f"| {s['p99']} | {s['max']} | {s['errors']:.2f}% |")


def main():
    a = argparse.ArgumentParser()
    a.add_argument("files", nargs="+")
    a.add_argument("--p95", type=float, help="highest allowed p95 in ms")
    a.add_argument("--errors", type=float, help="highest allowed error rate in percent")
    a = a.parse_args()

    print("| Run | Users | Requests | Req/s | p50 ms | p95 ms | p99 ms | Max ms | Errors |")
    print("|---|---|---|---|---|---|---|---|---|")
    missed = []
    for path in a.files:
        rows = read(path)
        if not rows:
            sys.exit(f"{path}: no requests recorded")
        total = stats(rows)
        print(line(f"**{Path(path).stem}**", total))
        if len(a.files) == 1:
            groups = defaultdict(list)
            for r in rows:
                groups[r["label"]].append(r)
            for label in sorted(groups):
                print(line(label, stats(groups[label])))
        if a.p95 is not None and total["p95"] > a.p95:
            missed.append(f"{path}: p95 {total['p95']} ms is over {a.p95:g} ms")
        if a.errors is not None and total["errors"] > a.errors:
            missed.append(f"{path}: error rate {total['errors']:.2f}% is over {a.errors:g}%")
    if a.p95 is not None or a.errors is not None:
        print("\n" + ("Thresholds MISSED: " + "; ".join(missed) if missed else "Thresholds passed."))
    sys.exit(1 if missed else 0)


if __name__ == "__main__":
    main()

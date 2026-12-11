#!/usr/bin/env -S uv run python3
"""Read a local Sky47 log and summarize complete batches of raw ECS update intervals."""
from pathlib import Path
import argparse
from datetime import datetime
import math
import re

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("log", type=Path)
parser.add_argument("--switches", action="store_true",
                    help="estimate the largest raw gap ending within 150 ms of each state log")
args = parser.parse_args()
buckets = {"all": []}
switches = []
samples = []


def timestamp_us(line):
    # Read a single run of logcat threadtime. A leap year permits February 29.
    stamp = datetime.strptime("2000-" + line[:18], "%Y-%m-%d %H:%M:%S.%f")
    return (stamp - datetime(2000, 1, 1)) // datetime.resolution


for line in args.log.read_text().splitlines():
    if args.switches and (change := re.search(r"Sky47\s*:\s*phase=(\w+)", line)):
        switches.append((timestamp_us(line), change[1], line[6:18]))
    match = re.search(r"framesUS mark=(\d+) phase=(\w+) rails=(\d+) raw=([0-9,]+)", line)
    if not match:
        continue
    mark, phase, _, gaps = match.groups()
    values = [int(gap) for gap in gaps.split(",")]
    if len(values) != 150:
        raise ValueError("Truncated interval batch")
    if args.switches:
        end = timestamp_us(line)
        for gap in reversed(values):
            samples.append((end, gap))
            end -= gap
    if phase == "MOVING":
        buckets.setdefault("MOVING", []).extend(values)
        phase = next(name for end, name in [
            (130, "lift"), (245, "drop"), (516, "turn"), (593, "tunnel"),
            (765, "sea"), (965, "return"), (1041, "brake")
        ] if int(mark) < end)
    buckets["all"].extend(values)
    buckets.setdefault(phase, []).extend(values)

if not buckets["all"]:
    raise ValueError("No complete Sky47 batches")
print("batch-end    n   seconds  Hz    p50ms   p95ms   p99ms   maxms  >22.22ms  >50ms")
for key, gaps in buckets.items():
    gaps.sort()
    n = len(gaps)
    elapsed = sum(gaps) / 1e6
    quantiles = [gaps[math.ceil(q*n)-1]/1000 for q in [.5,.95,.99,1]]
    print(f"{key:9s} {n:5d} {elapsed:8.3f} {n/elapsed:5.2f}",
          *(f"{v:7.3f}" for v in quantiles),
          f"{sum(g>22222 for g in gaps):8d} {sum(g>50000 for g in gaps):6d}")

if args.switches:
    print("\nApproximate timing from batch-end stamps. Gaps are measured, offsets are estimates.")
    print("phase-end      entered       max_ms  end_offset_ms  >50ms")
    for start, phase, label in switches:
        window = [(gap, end-start) for end, gap in samples if start <= end <= start+150000]
        if not window:
            print(f"{phase:12s} {label}  no complete batch")
            continue
        gap, offset = max(window)
        print(f"{phase:12s} {label}  {gap/1000:7.3f}  {offset/1000:13.3f}",
              sum(value > 50000 for value, _ in window))

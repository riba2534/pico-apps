#!/usr/bin/env -S uv run python3
"""Read a local Sky47 log and summarize complete batches of raw ECS update intervals."""
from pathlib import Path
import argparse
import base64
from datetime import datetime
import math
import re
import struct

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("log", type=Path)
parser.add_argument("--switches", action="store_true",
                    help="estimate the largest raw gap ending within 150 ms of each state log")
parser.add_argument("--work", action="store_true",
                    help="align measured callback work with the next update interval")
args = parser.parse_args()
buckets = {"all": []}
switches = []
samples = []
work = []


def timestamp_us(line):
    # Read a single run of logcat threadtime. A leap year permits February 29.
    stamp = datetime.strptime("2000-" + line[:18], "%Y-%m-%d %H:%M:%S.%f")
    return (stamp - datetime(2000, 1, 1)) // datetime.resolution


for line in args.log.read_text().splitlines():
    if args.work and (payload := re.search(r"batch=(\d+) workUS=(\S+)", line)):
        data = base64.b64decode(payload[2], validate=True)
        if int(payload[1])*150 != len(work) or len(data) != 150*17:
            raise ValueError("Missing, repeated or incomplete work batch")
        work.extend(struct.iter_unpack(">BIIII", data))
    if args.switches and (change := re.search(r"Sky47\s*:\s*phase=(\w+)", line)):
        switches.append((timestamp_us(line), change[1], line[6:18]))
    match = re.search(r"framesUS mark=(\d+) phase=(\w+) rails=(\d+) raw=([0-9,]+)", line)
    if not match:
        continue
    mark, phase, _, gaps = match.groups()
    values = [int(gap) for gap in gaps.split(",")]
    if len(values) != 150:
        raise ValueError("Truncated interval batch")
    if args.work:
        index = re.search(r"batch=(\d+) ", line)
        if not index or int(index[1])*150 != len(buckets["all"]):
            raise ValueError("Expected consecutive numbered interval batches from one run")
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
if args.work:
    if len(work) != len(buckets["all"]):
        raise ValueError("Work and interval batch counts differ")
    # Gap i measures the time *before* callback i. Preserve order across batch boundaries.
    rows = [(i, *item, gap) for i, (item, gap) in enumerate(zip(work, buckets["all"][1:]))]
    moving = [r for r in rows if r[1] & 3 == 1]
    groups = {"switch": [r for r in rows if r[1] & 2], "moving": moving,
              "long-follow": [r for r in moving if r[-1] > 22222]}
    for bit, label in [(4, "panel-due"), (8, "panel-changed"), (16, "mix-queued"), (32, "properties")]:
        groups[label] = [r for r in moving if r[1] & bit]
        groups["no-"+label] = [r for r in moving if not r[1] & bit]
    print("Work by callback (us). Overlapping groups. Next gap starts at this callback.")
    print("group                  n   >22222  >50000  p50/p95/p99/max: total scene mix panel next-gap")
    for name, group in groups.items():
        if not group:
            continue
        print(f"{name:18s} {len(group):5d} {sum(r[-1]>22222 for r in group):8d}",
              f"{sum(r[-1]>50000 for r in group):7d}", end="")
        for col in range(2, 7):
            ordered = sorted(r[col] for r in group)
            print(" " + "/".join(str(ordered[math.ceil(q*len(group))-1]) for q in (.5,.95,.99,1)), end="")
        print()
    print("Switch callback, flags, total, scene, mix, panel, next-gap (us)")
    for row in groups["switch"]:
        print(*row)
    print()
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

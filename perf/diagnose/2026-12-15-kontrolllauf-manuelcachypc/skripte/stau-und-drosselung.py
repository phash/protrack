#!/usr/bin/env python3
"""Control run after fstrim (task 62, E-G3-13): stall phases of the NVMe and CPU throttling.

    python3 -I skripte/stau-und-drosselung.py <diagnosis dir> <label>  > stau-und-drosselung.txt

Stall second: mean flush time of the disk in that second (flush_ms / flushes from /sys/block/<dev>/stat) above 50 ms (threshold of
option D in the task-61 finding); also reported above 10 ms. A stall phase is a run of stall seconds with gaps of at most 2 s.
Throttling: nr_throttled / nr_periods of the PostgreSQL cgroup and of the load driver JVM in the measuring window
[startedAt + 120 s, startedAt + durationSec], as in tasks 59 to 61. Second part: the per-second WAL sync time of the client backends.
"""
import glob, json, os, sys
from datetime import datetime, timezone

D, label = sys.argv[1], sys.argv[2]
suite = label.split("-warm")[0][2:]
r = json.load(open(glob.glob(os.path.join(D, "results", "*", f"{suite}-S-warm-1.json"))[0]))
s = r["startedAt"].rstrip("Z"); base, frac = s.split("."); start = datetime.fromisoformat(base + "." + frac[:6]).replace(tzinfo=timezone.utc).timestamp()
w0, w1 = start + 120, start + r["durationSec"]
hms = lambda t: datetime.fromtimestamp(t, timezone.utc).strftime("%H:%M:%S")

disk = {}
disk_dev = open(os.path.join(D, f"{label}-devices.txt")).read().strip().split("disk: ")[1].strip()
for line in open(os.path.join(D, f"{label}-io.tsv")):
    p = line.rstrip("\n").split("\t")
    if len(p) > 2 and p[0].isdigit() and p[1] == "block-" + disk_dev:
        disk[int(p[0]) / 1000] = [int(x) for x in p[2].split()]
ts = sorted(disk)
sec = []
for a, b in zip(ts, ts[1:]):
    fl = disk[b][15] - disk[a][15]; fms = disk[b][16] - disk[a][16]
    sec.append((b, fl, fms, fms / fl if fl else 0.0))

def phases(th):
    out, cur = [], None
    for t, fl, fms, m in sec:
        if m > th:
            if cur and t - cur[1] <= 3: cur[1] = t; cur[2].append(m)
            else:
                cur = [t, t, [m]]; out.append(cur)
    return out

print(f"{label}: startedAt {r['startedAt']}, Messfenster {hms(w0)}-{hms(w1)} UTC, Sekunden mit Plattenzählern {len(sec)}")
for th in (50, 10):
    ph = phases(th)
    inwin = [p for p in ph if p[1] >= w0 and p[0] <= w1]
    print(f"-- Stauphasen (mittlere Flush-Zeit je Sekunde > {th} ms): ganzer Lauf {len(ph)}, im Messfenster {len(inwin)}")
    for a, b, ms in ph:
        where = "im Fenster" if (b >= w0 and a <= w1) else "vor dem Fenster" if b < w0 else "nach dem Fenster"
        print(f"   {hms(a)}-{hms(b)} (+{a - start:.0f} s, {b - a + 1:.0f} s, {where}): Sekunden {len(ms)}, Flush je Vorgang max {max(ms):.1f} ms, Mittel {sum(ms) / len(ms):.1f} ms")
win = [x for x in sec if w0 <= x[0] <= w1]
print(f"-- Flush je Sekunde im Fenster: max {max(x[3] for x in win):.2f} ms; ganzer Lauf: max {max(x[3] for x in sec):.2f} ms bei {hms(max(sec, key=lambda x: x[3])[0])}")

zc = []
for line in open(os.path.join(D, f"{label}-pg-zaehler.tsv")):
    p = line.rstrip("\n").split("\t")
    if len(p) == 23 and p[0].isdigit(): zc.append((int(p[0]) / 1000, float(p[7]), float(p[8])))
ws = [(b[0], (b[2] - a[2]) / (b[1] - a[1])) for a, b in zip(zc, zc[1:]) if b[1] > a[1]]
print("-- WAL-Sync Client je Sekunde, ganzer Lauf: Sekunden > 10 ms: " + ", ".join(f"{hms(t)} {v:.1f}" for t, v in ws if v > 10))

cpu = {}
for line in open(os.path.join(D, f"{label}-cpu.tsv")):
    p = line.rstrip("\n").split("\t")
    if p[0].isdigit() and p[3] != "-":
        cpu.setdefault(p[1], []).append((int(p[0]) / 1000, int(p[3]), int(p[4])))
for src, v in cpu.items():
    v = [x for x in v if w0 <= x[0] <= w1]
    if len(v) > 1:
        per = v[-1][1] - v[0][1]; thr = v[-1][2] - v[0][2]
        print(f"-- Drosselung {src} im Fenster: {thr} von {per} Perioden = {100 * thr / per if per else 0:.1f} %")

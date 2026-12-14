#!/usr/bin/env python3
"""Trial run after the rebuild E-1a (G3 plan task 48, repetition): evaluation of gate 3.

    python3 -I skripte/auswertung.py <diagnosis dir> <run log> <budgets.json> [<old results dir>]  > auswertung.txt

Valid runs are the labels with a line "VALID <label>" in the run log. Per run: operations against 80 % of the budget (ADR 0002,
perf/budgets.json), errors, throughput (all samples / 300 s window, as in the trial run 2026-12-12), throttling nr_throttled/nr_periods
of the PostgreSQL cgroup in the window [startedAt + 120 s, startedAt + durationSec], host /proc/pressure/cpu and io (some avg10),
foreign slots in the tb-status samples, disk stalls (mean flush time per second above 50 ms, also above 10 ms, from
/sys/block/<disk>/stat, fields 15/16, as task 62). Gate 3 on S: maximum over the three runs per kind, as BudgetCheck does.
"""
import glob, json, os, re, statistics, sys
from datetime import datetime, timezone

D, LOG, BUD = sys.argv[1], sys.argv[2], sys.argv[3]
OLD = sys.argv[4] if len(sys.argv) > 4 else None
budgets = json.load(open(BUD))["profiles"]
valid = re.findall(r"VALID (\S+) \(", open(LOG).read())
invalid = re.findall(r"INVALID (\S+):", open(LOG).read())
hms = lambda t: datetime.fromtimestamp(t, timezone.utc).strftime("%H:%M:%S")


def ts(s):
    s = s.rstrip("Z"); base, frac = s.split(".")
    return datetime.fromisoformat(base + "." + frac[:6]).replace(tzinfo=timezone.utc).timestamp()


def pct(v, q):
    v = sorted(v); return v[min(len(v) - 1, int(round(q * (len(v) - 1))))] if v else float("nan")


def run_info(label):
    f = glob.glob(os.path.join(D, "results", label, "*", "*.json"))[0]
    r = json.load(open(f)); start = ts(r["startedAt"]); w0, w1 = start + 120, start + r["durationSec"]
    info = {"label": label, "file": os.path.relpath(f, D), "r": r, "w0": w0, "w1": w1, "start": start}
    info["rate"] = sum(o["samples"] for o in r["operations"]) / 300
    info["errors"] = sum(o["errors"] for o in r["operations"])
    cpu = []
    for line in open(os.path.join(D, f"{label}-cpu.tsv")):
        p = line.rstrip("\n").split("\t")
        if p[0].isdigit() and p[1] == "postgres" and p[3] != "-":
            cpu.append((int(p[0]) / 1000, int(p[3]), int(p[4]), int(p[6])))
    c = [x for x in cpu if w0 <= x[0] <= w1]
    info["thr"] = 100 * (c[-1][2] - c[0][2]) / (c[-1][1] - c[0][1]) if c[-1][1] > c[0][1] else 0.0
    info["pgcpu"] = (c[-1][3] - c[0][3]) / 1e6 / (c[-1][0] - c[0][0])
    pr = []
    for line in open(os.path.join(D, f"{label}-pressure.tsv")):
        p = line.rstrip("\n").split("\t")
        if p[0].isdigit() and p[1].startswith("some"):
            pr.append((int(p[0]) / 1000, float(p[1].split()[1].split("=")[1])))
    pw = [v for t, v in pr if w0 <= t <= w1]
    info["cpu_p"] = (statistics.mean(pw), pct(pw, .95), max(pw))
    disk, iop = {}, []
    for line in open(os.path.join(D, f"{label}-io.tsv")):
        p = line.rstrip("\n").split("\t")
        if len(p) > 2 and p[0].isdigit():
            t = int(p[0]) / 1000
            if p[1].startswith("block-nvme"): disk[t] = [int(x) for x in p[2].split()]
            elif p[1] == "pressure-io" and p[2].startswith("some"): iop.append((t, float(p[2].split()[1].split("=")[1])))
    k = sorted(disk); sec = []
    for a, b in zip(k, k[1:]):
        fl = disk[b][15] - disk[a][15]; fms = disk[b][16] - disk[a][16]
        sec.append((b, fl, fms / fl if fl else 0.0))
    info["flush_win_max"] = max(m for t, _, m in sec if w0 <= t <= w1)
    info["flush_all_max"] = max(sec, key=lambda x: x[2])
    info["flush_win_mean"] = statistics.mean(m for t, fl, m in sec if w0 <= t <= w1 and fl)
    for th in (50, 10):
        info[f"stall{th}"] = [(t, m) for t, _, m in sec if m > th]
    iw = [v for t, v in iop if w0 <= t <= w1]
    info["io_p"] = (statistics.mean(iw), pct(iw, .95), max(iw))
    tb = open(os.path.join(D, f"{label}-tb-status.txt")).read()
    info["foreign"] = [l.strip() for l in tb.splitlines() if "LÄUFT" in l and " protrack:sperre " not in l and " protrack:probelauf-e1a (cachytop)" not in l]
    info["tb_samples"] = tb.count("# 20")
    return info


runs = [run_info(l) for l in valid]
print(f"Gültige Läufe: {', '.join(valid)}")
print(f"Ungültige Versuche: {', '.join(invalid) if invalid else 'keine'}")
print()
print("== Je Lauf")
for i in runs:
    r = i["r"]
    print(f"{i['label']}: startedAt {r['startedAt']}, Fenster {hms(i['w0'])}-{hms(i['w1'])} UTC, gitCommit {r['gitCommit'][:7]}, Datei {i['file']}")
    print(f"   Durchsatz {i['rate']:.2f} Op/s, Fehler {i['errors']}, Drosselung PG {i['thr']:.1f} %, PG-CPU im Fenster {i['pgcpu']:.2f}")
    print(f"   Host cpu some avg10 im Fenster Mittel/p95/max {i['cpu_p'][0]:.1f}/{i['cpu_p'][1]:.1f}/{i['cpu_p'][2]:.1f} %, io some avg10 {i['io_p'][0]:.1f}/{i['io_p'][1]:.1f}/{i['io_p'][2]:.1f} %")
    fa = i["flush_all_max"]
    print(f"   Flush je Sekunde: Fenster Mittel {i['flush_win_mean']:.2f} ms, max {i['flush_win_max']:.2f} ms; ganzer Lauf max {fa[2]:.2f} ms bei {hms(fa[0])} (+{fa[0] - i['start']:.0f} s)")
    for th in (50, 10):
        s = i[f"stall{th}"]
        print(f"   Sekunden mit Flush > {th} ms: {len(s)}" + (": " + ", ".join(f"{hms(t)} (+{t - i['start']:.0f} s) {m:.1f}" for t, m in s[:20]) if s else ""))
    print(f"   tb-status-Proben {i['tb_samples']}, fremde Slots: {len(i['foreign'])}" + (" " + "; ".join(i["foreign"]) if i["foreign"] else ""))
    for o in r["operations"]:
        b = budgets[r["hardwareProfile"]]["operations"].get(o["name"])
        flag = ""
        if b:
            if o["p95"] > .8 * b["p95Ms"]: flag += " p95>80%"
            if o["p99"] > .8 * b["p99Ms"]: flag += " p99>80%"
        print(f"     {o['name']:24} n={o['samples']:5} err={o['errors']} p95={o['p95']:9.1f} p99={o['p99']:9.1f} max={o['max']:9.1f}{flag}")
    for g in r["gauges"]:
        print(f"     gauge {g['name']} = {g['value']}")
    print()

print("== Durchsatz je Art (±20 % um den Median)")
kinds = {}
for i in runs: kinds.setdefault((i["r"]["hardwareProfile"], i["r"]["suite"]), []).append(i)
for (p, s), v in kinds.items():
    med = statistics.median(x["rate"] for x in v)
    print(f"{p} {s}: " + ", ".join(f"{x['rate']:.2f} ({100 * (x['rate'] - med) / med:+.1f} %)" for x in v) + f", Median {med:.2f}, " +
          ("ok" if all(abs(x["rate"] - med) <= .2 * med for x in v) else "NICHT ok"))
print()


def table(profile, rs):
    agg = {}
    for i in rs:
        for o in i["r"]["operations"]:
            a = agg.setdefault(o["name"], [0, 0, 0, []])
            a[0] = max(a[0], o["p95"]); a[1] = max(a[1], o["p99"]); a[2] += o["errors"]; a[3].append(o["p95"])
    return agg


old = {}
if OLD:
    for f in glob.glob(os.path.join(OLD, "*-S-warm-*.json")):
        for o in json.load(open(f))["operations"]:
            a = old.setdefault(o["name"], [0, 0]); a[0] = max(a[0], o["p95"]); a[1] = max(a[1], o["p99"])

for profile in ("S", "M"):
    rs = [i for i in runs if i["r"]["hardwareProfile"] == profile]
    if not rs: continue
    print(f"== Profil {profile}: Maximum über {len(rs)} Läufe (beide Suiten), ms")
    ok = True
    for name, (p95, p99, err, _) in table(profile, rs).items():
        b = budgets[profile]["operations"][name]
        f95, f99 = p95 > .8 * b["p95Ms"], p99 > .8 * b["p99Ms"]
        ok &= not (f95 or f99 or err)
        o = old.get(name)
        print(f"{name:24} Budget {b['p95Ms']}/{b['p99Ms']} 80% {.8 * b['p95Ms']:.0f}/{.8 * b['p99Ms']:.0f}  gemessen {p95:.1f}/{p99:.1f}"
              f" ({100 * p95 / b['p95Ms']:.0f} %/{100 * p99 / b['p99Ms']:.0f} % des Budgets) Fehler {err} {'ÜBER' if (f95 or f99 or err) else 'ok'}"
              + (f"  | 2026-12-12: {o[0]:.1f}/{o[1]:.1f}" if (o and profile == 'S') else ""))
    for g, gb in budgets[profile]["gauges"].items():
        vals = [x["value"] for i in rs for x in i["r"]["gauges"] if x["name"] == g]
        print(f"gauge {g:32} Grenze {gb['max']}  gemessen max {max(vals) if vals else 'nicht gemessen'}")
    print(f"-> Profil {profile}: alle p95/p99 ≤ 80 % und 0 Fehler: {'ja' if ok else 'nein'}")
    print()

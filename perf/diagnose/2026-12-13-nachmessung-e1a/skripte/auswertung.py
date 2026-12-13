#!/usr/bin/env python3
"""Evaluation of the diagnosis after the rebuild E-1a (rebuild plan E-1a, task 59).

usage: python3 -I auswertung.py <directory of the run files> [top]

Per run (S-<suite>-warm-1): measuring window = [startedAt + 120 s, startedAt + durationSec] from the result file; cpu.stat of the
PostgreSQL container and the JVM over the window and over the whole run; host CPU and pressure over the window; pg_stat_statements
deltas over the window (snapshots every 15 s, nearest snapshot to each window edge) and over the whole run, top N by total_exec_time.
"""
import csv
import glob
import gzip
import json
import os
import sys
from datetime import datetime, timezone

D = sys.argv[1]
TOP = int(sys.argv[2]) if len(sys.argv) > 2 else 15
WARMUP_S = 120


def opentext(path):
    """Opens path, or path.gz if only the compressed file exists (files above 300 KB are stored compressed)."""
    if not os.path.exists(path) and os.path.exists(path + ".gz"):
        return gzip.open(path + ".gz", "rt", newline="")
    return open(path, newline="")


def read_tsv(path):
    with opentext(path) as f:
        return list(csv.DictReader(f, delimiter="\t"))


def epoch_ms(iso):
    iso = iso.rstrip("Z")
    head, _, frac = iso.partition(".")
    dt = datetime.fromisoformat(head + "+00:00")
    return int(dt.timestamp() * 1000) + int((frac + "000")[:3] or 0)


def nearest(rows, t, key="epoch_ms"):
    return min(rows, key=lambda r: abs(int(r[key]) - t))


def num(v):
    return None if v in ("-", "", None) else float(v)


def cpu_delta(rows, a, b):
    ra, rb = nearest(rows, a), nearest(rows, b)
    dt = (int(rb["epoch_ms"]) - int(ra["epoch_ms"])) / 1000
    out = {"from": int(ra["epoch_ms"]), "to": int(rb["epoch_ms"]), "seconds": dt}
    for k in ("nr_periods", "nr_throttled", "throttled_usec", "usage_usec", "proc_cpu_usec"):
        x, y = num(ra.get(k)), num(rb.get(k))
        out[k] = None if x is None or y is None else y - x
    return out


def host_cpu(path, a, b):
    rows = read_tsv(path)
    ra, rb = nearest(rows, a), nearest(rows, b)
    def parse(r):
        v = [int(x) for x in r["line"].split()[1:]]
        idle = v[3] + v[4]
        return sum(v[:8]), idle
    ta, ia = parse(ra)
    tb, ib = parse(rb)
    hz = os.sysconf("SC_CLK_TCK")
    secs = (int(rb["epoch_ms"]) - int(ra["epoch_ms"])) / 1000
    busy_cpu = ((tb - ta) - (ib - ia)) / hz / secs
    return busy_cpu, secs


def pressure(path, a, b):
    vals = []
    for r in read_tsv(path):
        t = int(r["epoch_ms"])
        if a <= t <= b and r["line"].startswith("some"):
            vals.append(float(r["line"].split()[1].split("=")[1]))
    if not vals:
        return None
    vals.sort()
    return sum(vals) / len(vals), vals[len(vals) // 2], vals[-1]


def statements(label, a, b):
    rows = read_tsv(os.path.join(D, f"{label}-statements-snapshots.tsv"))
    times = sorted({int(r["epoch_ms"]) for r in rows})
    ta = min(times, key=lambda t: abs(t - a))
    tb = min(times, key=lambda t: abs(t - b))
    first, last = times[0], times[-1]
    by = {}
    for r in rows:
        by.setdefault(int(r["epoch_ms"]), {})[(r["dbid"], r["queryid"])] = r
    texts = {}
    with opentext(os.path.join(D, f"{label}-statements-texts.tsv")) as f:
        for line in f:
            p = line.rstrip("\n").split("\t", 3)
            if len(p) == 4:
                texts[(p[0], p[1])] = (p[2], p[3])
    def delta(t0, t1, from_zero=False):
        res = []
        s0, s1 = by[t0], by[t1]
        for k, r1 in s1.items():
            r0 = None if from_zero else s0.get(k)
            d = {f: float(r1[f]) - (float(r0[f]) if r0 else 0.0)
                 for f in ("calls", "total_exec_ms", "shared_blks_hit", "shared_blks_read", "rows", "wal_records")}
            if d["calls"] > 0:
                d["key"] = k
                d["db"], d["query"] = texts.get(k, ("?", "?"))
                res.append(d)
        res.sort(key=lambda d: -d["total_exec_ms"])
        return res
    return {"window": delta(ta, tb), "window_edges": (ta, tb), "run": delta(first, last, from_zero=True),
            "run_edges": (first, last)}


def fmt(x, nd=1):
    return "-" if x is None else f"{x:,.{nd}f}".replace(",", " ")


for res in sorted(glob.glob(os.path.join(D, "results", "*", "*-S-warm-1.json"))):
    data = json.load(open(res))
    suite = data["suite"]
    label = f"S-{suite}-warm-1"
    start = epoch_ms(data["startedAt"])
    w0, w1 = start + WARMUP_S * 1000, start + int(data["durationSec"] * 1000)
    print(f"\n######## {label}  startedAt={data['startedAt']} durationSec={data['durationSec']:.1f} commit={data['gitCommit'][:7]}")
    print(f"window {datetime.fromtimestamp(w0/1000, timezone.utc):%H:%M:%S}–{datetime.fromtimestamp(w1/1000, timezone.utc):%H:%M:%S} UTC")
    print("\n## operations (p50 / p95 / p99 ms, samples, errors)")
    for op in sorted(data["operations"], key=lambda o: o["name"]):
        print(f"{op['name']:24s} {fmt(op.get('p50'))} / {fmt(op.get('p95'))} / {fmt(op.get('p99'))}  n={op.get('samples')} err={op.get('errors')}")
    for k in ("gauges",):
        if k in data:
            print(k, json.dumps(data[k])[:600])
    cpu = read_tsv(os.path.join(D, f"{label}-cpu.tsv"))
    pg = [r for r in cpu if r["source"] == "postgres"]
    jvm = [r for r in cpu if r["source"] == "jvm"]
    print("\n## cpu.stat")
    for name, rows in (("postgres", pg), ("jvm", jvm)):
        if not rows:
            print(name, "no samples"); continue
        for span, a, b in (("window", w0, w1), ("run", int(rows[0]["epoch_ms"]), int(rows[-1]["epoch_ms"]))):
            d = cpu_delta(rows, a, b)
            thr = None if not d["nr_periods"] else 100 * d["nr_throttled"] / d["nr_periods"]
            use = None if d["usage_usec"] is None else d["usage_usec"] / 1e6 / d["seconds"]
            proc = None if d["proc_cpu_usec"] is None else d["proc_cpu_usec"] / 1e6 / d["seconds"]
            print(f"{name:8s} {span:6s} {d['seconds']:.0f}s periods={fmt(d['nr_periods'],0)} throttled={fmt(d['nr_throttled'],0)} "
                  f"({fmt(thr)} %) throttled_s={fmt(None if d['throttled_usec'] is None else d['throttled_usec']/1e6)} "
                  f"usage_s={fmt(None if d['usage_usec'] is None else d['usage_usec']/1e6)} cpu={fmt(use,2)} proc_cpu={fmt(proc,2)}")
            if name == "postgres" and span == "window":
                pg_window_usage_ms = d["usage_usec"] / 1000
                pg_window_s = d["seconds"]
    hc = os.path.join(D, "host-cpu.tsv")
    if os.path.exists(hc) or os.path.exists(hc + ".gz"):
        busy, secs = host_cpu(hc, w0, w1)
        print(f"host busy CPU in window: {busy:.2f} of 6 ({secs:.0f} s)")
    p = pressure(os.path.join(D, f"{label}-pressure.tsv"), w0, w1)
    if p:
        print(f"host cpu some avg10 in window: mean {p[0]:.1f} %, median {p[1]:.1f} %, max {p[2]:.1f} %")
    st = statements(label, w0, w1)
    for span in ("window", "run"):
        rows = st[span]
        e0, e1 = st[f"{span}_edges"]
        tot = sum(r["total_exec_ms"] for r in rows)
        print(f"\n## pg_stat_statements {span}: snapshots {datetime.fromtimestamp(e0/1000, timezone.utc):%H:%M:%S}–"
              f"{datetime.fromtimestamp(e1/1000, timezone.utc):%H:%M:%S} UTC ({(e1-e0)/1000:.0f} s), sum total_exec {tot/1000:.1f} s"
              + (f", PG usage in window {pg_window_usage_ms/1000:.1f} s" if span == "window" else ""))
        print("rank\tcalls\tmean_ms\ttotal_s\tshare_exec_%\tshare_pg_cpu_%\thit\tread\twal\tdb\tquery")
        for i, r in enumerate(rows[:TOP], 1):
            share = 100 * r["total_exec_ms"] / tot if tot else 0
            share_cpu = 100 * r["total_exec_ms"] / pg_window_usage_ms if span == "window" else None
            print(f"{i}\t{r['calls']:.0f}\t{r['total_exec_ms']/r['calls']:.3f}\t{r['total_exec_ms']/1000:.1f}\t{share:.1f}\t"
                  f"{fmt(share_cpu)}\t{r['shared_blks_hit']:.0f}\t{r['shared_blks_read']:.0f}\t{r['wal_records']:.0f}\t{r['db']}\t{r['query'][:230]}")

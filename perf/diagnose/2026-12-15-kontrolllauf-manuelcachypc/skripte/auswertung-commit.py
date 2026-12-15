#!/usr/bin/env python3
"""Evaluation of the commit diagnosis (rebuild plan E-1a, task 61, decision E-G3-12).

    python3 -I skripte/auswertung-commit.py <diagnosis dir>  > auswertung.txt

Reads per run label S-<suite>-warm-1 the files written by skripte/diagnose-mit-io.sh and the result file of :perf:measure and prints:
pg_test_fsync, latencies of the write operations, checkpoint lines, WAL syncs (pg_stat_io with track_wal_io_timing), disk flushes
(/sys/block/<dev>/stat), IO pressure, dirty pages, wait events, slow statements from the server log (log_min_duration_statement=50ms),
lock waits; whole measuring window and a time series in 10 s buckets. Measuring window as in tasks 59 and 60:
[startedAt + 120 s, startedAt + durationSec].
"""
import glob
import json
import os
import re
import sys
from datetime import datetime, timezone

D = sys.argv[1]
WRITE_OPS = ["workitem.create", "workitem.update_title", "agile.rerank", "workflow.transition", "workflow.start",
             "workflow.migrate_batch", "db.lock_wait", "workitem.get", "workitem.list", "board.load"]


def ts_iso(s):
    s = s.rstrip("Z")
    if "." in s:
        base, frac = s.split(".")
        s = base + "." + frac[:6]
    return datetime.fromisoformat(s).replace(tzinfo=timezone.utc).timestamp()


def ts_log(s):  # "2026-12-13 19:03:54.470 UTC"
    return datetime.strptime(s.replace(" UTC", ""), "%Y-%m-%d %H:%M:%S.%f").replace(tzinfo=timezone.utc).timestamp()


def hms(t):
    return datetime.fromtimestamp(t, timezone.utc).strftime("%H:%M:%S")


def pct(values, p):
    if not values:
        return float("nan")
    v = sorted(values)
    k = max(0, min(len(v) - 1, int(round(p / 100 * len(v) + 0.5)) - 1))
    return v[k]


def fsync_report():
    print("== pg_test_fsync (Image postgres:18.7, Verzeichnis im Dateisystem von /var/lib/docker, 5 s je Test)")
    for f in sorted(glob.glob(os.path.join(D, "pg-test-fsync-*.txt"))):
        print(f"-- {os.path.basename(f)}")
        section = ""
        for line in open(f, encoding="utf-8", errors="replace"):
            line = line.rstrip()
            if line.startswith("#") or "/dev/" in line:
                print("   " + line)
            elif line and not line.startswith(" ") and not line.startswith("\t") and line.endswith(":"):
                section = line
                print("   " + section)
            elif "ops/sec" in line or "usecs/op" in line or "n/a" in line:
                print("     " + line.strip())


def load_tsv_rows(path):
    rows = []
    if not os.path.exists(path):
        return rows
    for line in open(path, encoding="utf-8", errors="replace"):
        parts = line.rstrip("\n").split("\t")
        if not parts or not parts[0].isdigit():
            continue
        rows.append(parts)
    return rows


def disk_name(label):
    """Physical disk of the run from <label>-devices.txt ("volume device: X, disk: Y")."""
    with open(os.path.join(D, f"{label}-devices.txt")) as f:
        return f.read().strip().split("disk: ")[1].strip()


def io_series(label):
    """Per sample time: block stats of disk and dm, io pressure totals, dirty/writeback, pg cgroup io pressure."""
    rows = load_tsv_rows(os.path.join(D, f"{label}-io.tsv"))
    by_t = {}
    for r in rows:
        t = int(r[0]) / 1000
        src, line = r[1], r[2] if len(r) > 2 else ""
        e = by_t.setdefault(t, {})
        if src.startswith("block-"):
            f = [int(x) for x in line.split()]
            e["disk" if src == "block-" + disk_name(label) else "dm"] = f
        elif src == "pressure-io":
            m = re.match(r"(some|full) avg10=([\d.]+) avg60=([\d.]+) avg300=([\d.]+) total=(\d+)", line)
            if m:
                e["io_" + m.group(1)] = int(m.group(5))
        elif src == "pressure-cpu":
            m = re.match(r"some avg10=([\d.]+) .* total=(\d+)", line)
            if m:
                e["cpu_some"] = int(m.group(2))
        elif src == "pressure-memory":
            m = re.match(r"some avg10=([\d.]+) .* total=(\d+)", line)
            if m:
                e["mem_some"] = int(m.group(2))
        elif src == "meminfo":
            m1 = re.search(r"Dirty: (\d+) kB", line)
            m2 = re.search(r"Writeback: (\d+) kB", line)
            if m1:
                e["dirty_kb"] = int(m1.group(1))
            if m2:
                e["wb_kb"] = int(m2.group(1))
        elif src == "pg-io.pressure":
            m = re.match(r"(some|full) avg10=([\d.]+) .* total=(\d+)", line)
            if m:
                e["pgio_" + m.group(1)] = int(m.group(3))
    ts = sorted(by_t)
    out = []
    for a, b in zip(ts, ts[1:]):
        ea, eb = by_t[a], by_t[b]
        dt = b - a
        s = {"t": b, "dt": dt}
        if "disk" in ea and "disk" in eb:
            fa, fb = ea["disk"], eb["disk"]
            d = [y - x for x, y in zip(fa, fb)]
            s["w_ops"] = d[4]
            s["w_mb"] = d[6] * 512 / 1e6
            s["w_ms"] = d[7]
            s["flush"] = d[15] if len(d) > 16 else 0
            s["flush_ms"] = d[16] if len(d) > 16 else 0
            s["busy_ms"] = d[9]
            s["inflight"] = fb[8]
        for k in ("io_some", "io_full", "cpu_some", "mem_some", "pgio_some", "pgio_full"):
            if k in ea and k in eb:
                s[k] = (eb[k] - ea[k]) / (dt * 1e6) * 100  # percent of the interval
        s["dirty_mb"] = eb.get("dirty_kb", 0) / 1024
        s["wb_mb"] = eb.get("wb_kb", 0) / 1024
        out.append(s)
    return out


ZCOLS = ["t", "wal_records", "wal_fpi", "wal_bytes", "wal_buffers_full",
         "cb_writes", "cb_write_time", "cb_fsyncs", "cb_fsync_time",
         "ww_writes", "ww_write_time", "ww_fsyncs", "ww_fsync_time",
         "ck_writes", "ck_write_time", "ck_fsyncs", "ck_fsync_time",
         "num_timed", "num_requested", "num_done", "c_write_time", "c_sync_time", "buffers_written"]


def pg_series(label):
    rows = load_tsv_rows(os.path.join(D, f"{label}-pg-zaehler.tsv"))
    vals = []
    for r in rows:
        if len(r) != len(ZCOLS):
            continue
        v = dict(zip(ZCOLS, [float(x) for x in r]))
        v["t"] /= 1000
        vals.append(v)
    out = []
    for a, b in zip(vals, vals[1:]):
        s = {"t": b["t"]}
        for k in ZCOLS[1:]:
            s[k] = b[k] - a[k]
        out.append(s)
    return vals, out


def waits(label):
    rows = load_tsv_rows(os.path.join(D, f"{label}-pg-warten.tsv"))
    out = []
    for r in rows:
        t = int(r[0]) / 1000
        ev = {}
        if len(r) > 2 and r[2]:
            for item in r[2].split():
                k, n = item.rsplit("=", 1)
                ev[k] = int(n)
        out.append((t, int(r[1]) if len(r) > 1 and r[1] else 0, ev))
    return out


def log_events(label):
    path = os.path.join(D, f"{label}-postgres.log")
    cps, slow, lockwaits = [], [], []
    if not os.path.exists(path):
        return cps, slow, lockwaits
    pat = re.compile(r"^(\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d+ UTC) \[(\d+)\] (\w+):\s+(.*)$")
    for line in open(path, encoding="utf-8", errors="replace"):
        m = pat.match(line.rstrip())
        if not m:
            continue
        t, pid, lvl, msg = ts_log(m.group(1)), m.group(2), m.group(3), m.group(4)
        if msg.startswith("checkpoint "):
            cps.append((t, msg))
        md = re.match(r"duration: ([\d.]+) ms\s+(?:statement|execute [^:]*|bind [^:]*|parse [^:]*|plan):\s*(.*)", msg)
        if md:
            q = re.sub(r"\s+", " ", md.group(2))[:80]
            slow.append((t, float(md.group(1)), pid, q))
        if "still waiting for" in msg or "acquired" in msg and "after" in msg:
            lockwaits.append((t, msg[:160]))
    return cps, slow, lockwaits


def classify(q):
    u = q.upper()
    if u.startswith("COMMIT"):
        return "COMMIT"
    if "WORK_ITEM_NUMBER_SEQ" in u:
        return "number_seq"
    if u.startswith("UPDATE") or u.startswith("INSERT") or u.startswith("DELETE"):
        return "DML " + u.split()[0] + " " + (u.split()[2] if u.startswith(("INSERT", "DELETE")) else u.split()[1])
    return "read/other"


def locks(label):
    path = os.path.join(D, f"{label}-locks.tsv")
    out = []
    if not os.path.exists(path):
        return out
    for line in open(path, encoding="utf-8", errors="replace"):
        p = line.rstrip("\n").split("\t")
        if p[0] == "ended_at" or len(p) < 4:
            continue
        try:
            out.append((ts_iso(p[2]), float(p[3]), p[-1][:60]))
        except ValueError:
            continue
    return out


def run_report(label):
    suite = label.split("-warm")[0][2:]
    res = glob.glob(os.path.join(D, "results", "*", f"{suite}-S-warm-1.json"))
    if not res:
        print(f"== {label}: keine Ergebnisdatei")
        return
    r = json.load(open(res[0]))
    start = ts_iso(r["startedAt"])
    w0, w1 = start + 120, start + r["durationSec"]
    print(f"\n==================== {label}")
    print(f"startedAt {r['startedAt']}, Dauer {r['durationSec']:.0f} s, Messfenster {hms(w0)}–{hms(w1)} UTC")
    print("-- Latenzen (ms, ganzer Lauf laut Ergebnisdatei): Operation Stichproben p50 p95 p99 max Fehler")
    for o in r["operations"]:
        if o["name"] in WRITE_OPS:
            print(f"   {o['name']:24} {o['samples']:6} {o['p50']:8.1f} {o['p95']:8.1f} {o['p99']:8.1f} {o['max']:8.1f} {o['errors']}")

    cps, slow, lockwaits = log_events(label)
    print("-- Checkpoint-Zeilen im Server-Log")
    for t, msg in cps:
        print(f"   {hms(t)} (+{t - start:5.0f} s) {msg[:400]}")

    pv, ps = pg_series(label)
    io = io_series(label)
    wt = waits(label)
    lk = locks(label)

    def win(seq, key=lambda x: x["t"]):
        return [x for x in seq if w0 <= key(x) <= w1]

    # whole-window figures
    psw = win(ps)
    iow = win(io)
    print("-- WAL (pg_stat_io, object wal, track_wal_io_timing) im Messfenster")
    for who, pre in (("client backend", "cb"), ("walwriter", "ww")):
        n = sum(x[pre + "_fsyncs"] for x in psw)
        tm = sum(x[pre + "_fsync_time"] for x in psw)
        wn = sum(x[pre + "_writes"] for x in psw)
        wtm = sum(x[pre + "_write_time"] for x in psw)
        print(f"   {who:15} fsyncs {n:7.0f}  fsync_time {tm:9.1f} ms  mittel {tm / n if n else float('nan'):6.2f} ms/sync;"
              f"  writes {wn:7.0f}  write_time {wtm:8.1f} ms")
    wb = sum(x["wal_bytes"] for x in psw)
    print(f"   WAL {wb / 1e6:.1f} MB, Datensätze {sum(x['wal_records'] for x in psw):.0f}, FPI {sum(x['wal_fpi'] for x in psw):.0f},"
          f" wal_buffers_full {sum(x['wal_buffers_full'] for x in psw):.0f}")
    print(f"   Checkpointer/Bgwriter Relation: writes {sum(x['ck_writes'] for x in psw):.0f}, write_time {sum(x['ck_write_time'] for x in psw):.0f} ms,"
          f" fsyncs {sum(x['ck_fsyncs'] for x in psw):.0f}, fsync_time {sum(x['ck_fsync_time'] for x in psw):.0f} ms")
    if pv:
        a, b = pv[0], pv[-1]
        print(f"   pg_stat_checkpointer ganzer Lauf: num_timed +{b['num_timed'] - a['num_timed']:.0f}, num_requested +{b['num_requested'] - a['num_requested']:.0f},"
              f" num_done +{b['num_done'] - a['num_done']:.0f}, buffers_written +{b['buffers_written'] - a['buffers_written']:.0f}")
    # per-second mean fsync time of client backends: distribution
    per_s = [x["cb_fsync_time"] / x["cb_fsyncs"] for x in psw if x["cb_fsyncs"] > 0]
    if per_s:
        print(f"   mittlere WAL-Sync-Zeit je Sekunde (Client): p50 {pct(per_s, 50):.2f}  p95 {pct(per_s, 95):.2f}  p99 {pct(per_s, 99):.2f}  max {max(per_s):.2f} ms"
              f"  (Sekunden mit Sync: {len(per_s)})")
    print("-- Platte (Hardware-Gerät) im Messfenster")
    fl = sum(x.get("flush", 0) for x in iow)
    flms = sum(x.get("flush_ms", 0) for x in iow)
    wo = sum(x.get("w_ops", 0) for x in iow)
    wms = sum(x.get("w_ms", 0) for x in iow)
    print(f"   Flushes {fl}, Flush-Zeit {flms} ms, mittel {flms / fl if fl else float('nan'):.2f} ms/Flush;"
          f" Schreibvorgänge {wo}, mittel {wms / wo if wo else float('nan'):.2f} ms/Schreibvorgang;"
          f" geschrieben {sum(x.get('w_mb', 0) for x in iow):.0f} MB")
    per_fl = [x["flush_ms"] / x["flush"] for x in iow if x.get("flush")]
    if per_fl:
        print(f"   mittlere Flush-Zeit je Sekunde: p50 {pct(per_fl, 50):.2f}  p95 {pct(per_fl, 95):.2f}  max {max(per_fl):.2f} ms")
    for k, name in (("io_some", "IO some"), ("io_full", "IO full"), ("cpu_some", "CPU some"), ("mem_some", "Speicher some"),
                    ("pgio_some", "PG-Cgroup IO some")):
        v = [x[k] for x in iow if k in x]
        if v:
            print(f"   {name:18} Mittel {sum(v) / len(v):5.1f} %  p95 {pct(v, 95):5.1f} %  max {max(v):5.1f} %")
    dm = [x["dirty_mb"] for x in iow]
    if dm:
        print(f"   Dirty Mittel {sum(dm) / len(dm):.0f} MB, max {max(dm):.0f} MB; Writeback max {max(x['wb_mb'] for x in iow):.0f} MB")

    print("-- Wartereignisse aktiver Client-Backends (Proben alle 0,2 s) im Messfenster")
    ww = [x for x in wt if w0 <= x[0] <= w1]
    tot = {}
    for _, _, ev in ww:
        for k, n in ev.items():
            tot[k] = tot.get(k, 0) + n
    print(f"   Proben {len(ww)}; Backend-Proben je Ereignis: " + ", ".join(f"{k} {n}" for k, n in sorted(tot.items(), key=lambda x: -x[1])))

    print("-- Langsame Anweisungen (Server-Log, >= 50 ms) im Messfenster, nach Art")
    sw = [x for x in slow if w0 <= x[0] <= w1]
    kinds = {}
    for t, ms, pid, q in sw:
        kinds.setdefault(classify(q), []).append(ms)
    for k, v in sorted(kinds.items(), key=lambda x: -len(x[1])):
        print(f"   {k:40} Anzahl {len(v):5}  p50 {pct(v, 50):7.1f}  max {max(v):7.1f} ms")
    sa = [x for x in slow if not (w0 <= x[0] <= w1)]
    print(f"   außerhalb des Fensters: {len(sa)}")

    lkw = [x for x in lk if w0 <= x[0] <= w1]
    print(f"-- Sperrwartefälle (Lasttreiber) im Fenster: {len(lkw)}, davon >= 50 ms: {sum(1 for x in lkw if x[1] >= 50)}")

    # time series, 10 s buckets over the whole run
    print("-- Zeitreihe in 10-s-Schritten (ganzer Lauf; * = im Messfenster; CP = Checkpoint läuft)")
    print("   Zeit     +s  | COMMIT>=50 max   | andere>=50 | WAL-Sync Client: n  mittel max/s | Flush n  mittel | Schreib MB | IO some full | Dirty MB | Warten WALSync WALWrite Lock | Sperr>=50")
    cp_spans = []
    st = None
    for t, msg in cps:
        if msg.startswith("checkpoint starting"):
            st = t
        elif msg.startswith("checkpoint complete") and st is not None:
            cp_spans.append((st, t))
            st = None
    if st is not None:
        cp_spans.append((st, float("inf")))
    t0 = start
    end = start + r["durationSec"]
    b = t0
    while b < end:
        e = b + 10
        cm = [ms for t, ms, _, q in slow if b <= t < e and classify(q) == "COMMIT"]
        ot = [ms for t, ms, _, q in slow if b <= t < e and classify(q) != "COMMIT"]
        pb = [x for x in ps if b <= x["t"] < e]
        n = sum(x["cb_fsyncs"] for x in pb)
        tm = sum(x["cb_fsync_time"] for x in pb)
        mx = max([x["cb_fsync_time"] / x["cb_fsyncs"] for x in pb if x["cb_fsyncs"] > 0] or [0])
        ib = [x for x in io if b <= x["t"] < e]
        fl = sum(x.get("flush", 0) for x in ib)
        flms = sum(x.get("flush_ms", 0) for x in ib)
        wmb = sum(x.get("w_mb", 0) for x in ib)
        ios = sum(x.get("io_some", 0) for x in ib) / len(ib) if ib else 0
        iof = sum(x.get("io_full", 0) for x in ib) / len(ib) if ib else 0
        dmb = max([x["dirty_mb"] for x in ib] or [0])
        wb_ = [x for x in wt if b <= x[0] < e]
        wsync = sum(ev.get("IO:WALSync", 0) for _, _, ev in wb_)
        wwrite = sum(ev.get("LWLock:WALWrite", 0) for _, _, ev in wb_)
        wlock = sum(n_ for _, _, ev in wb_ for k, n_ in ev.items() if k.startswith("Lock:"))
        lkn = sum(1 for x in lk if b <= x[0] < e and x[1] >= 50)
        mark = "*" if w0 <= b and e <= w1 + 10 else " "
        cp = "CP" if any(s <= b < f for s, f in cp_spans) else "  "
        print(f" {mark}{cp} {hms(b)} {b - t0:4.0f} | {len(cm):4} {max(cm) if cm else 0:7.0f}  | {len(ot):5}      |"
              f" {n:6.0f} {tm / n if n else 0:6.2f} {mx:7.2f}    | {fl:5} {flms / fl if fl else 0:6.2f} | {wmb:8.1f}   |"
              f" {ios:5.1f} {iof:5.1f} | {dmb:7.0f}  | {wsync:6} {wwrite:7} {wlock:4} | {lkn:3}")
        b = e


def main():
    fsync_report()
    labels = sorted({os.path.basename(f).split("-io.tsv")[0] for f in glob.glob(os.path.join(D, "S-*-io.tsv"))})
    for label in labels:
        run_report(label)


main()

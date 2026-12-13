#!/usr/bin/env python3
"""Summary of an explain-all.sql output (rebuild plan E-1a, task 60, step 5).

usage: python3 -I explain-auszug.py <explain file> [op prefix …]

One line per block "==== op=… user=… plan=… ====": execution and planning time, buffer hits of the top node, and the node form
(join and sort nodes with estimated / actual rows, index scans with their index). Without op prefixes all blocks are printed.
"""
import re
import sys

path = sys.argv[1]
prefixes = sys.argv[2:]
head = re.compile(r"^==== op=(\S+) user=(\S+) plan=(\S+) ====")
node = re.compile(r"^\s*(?:->\s+)?([A-Z][A-Za-z ]+?)(?: using (\S+))?(?: on (\S+(?: \S+)?))?\s+\(cost=[^)]*rows=(\d+)[^)]*\)"
                  r"(?: \(actual time=[^)]*rows=([\d.]+) loops=(\d+)\))?")
blocks, cur = [], None
for line in open(path, encoding="utf-8"):
    m = head.match(line)
    if m:
        cur = {"op": m.group(1), "user": m.group(2), "plan": m.group(3), "nodes": [], "exec": None, "planning": None, "hit": None}
        blocks.append(cur)
        continue
    if cur is None:
        continue
    if line.startswith(" Execution Time:"):
        cur["exec"] = float(line.split()[2])
    elif line.startswith(" Planning Time:"):
        cur["planning"] = float(line.split()[2])
    elif cur["hit"] is None and "Buffers: shared hit=" in line:
        cur["hit"] = int(re.search(r"hit=(\d+)", line).group(1))
    else:
        n = node.match(line)
        if n:
            kind, index, rel, est, act, loops = n.groups()
            kind = kind.strip()
            if any(k in kind for k in ("Join", "Nested Loop", "Sort", "Scan", "Gather", "Limit", "Aggregate")):
                txt = kind + (f" {index}" if index else "") + (f" on {rel}" if rel and not index else "")
                txt += f" est={est}" + (f" act={act}x{loops}" if act else "")
                cur["nodes"].append(txt)

for b in blocks:
    if prefixes and not any(b["op"].startswith(p) for p in prefixes):
        continue
    print(f"{b['op']:34s} {b['user']:4s} {b['plan']:7s} exec={b['exec']} ms planning={b['planning']} ms hit={b['hit']}")
    for t in b["nodes"]:
        if not any(s in t for s in ("role_", "group_member", "project_role", "security_level", "workflow_status_pkey")):
            print("    " + t)

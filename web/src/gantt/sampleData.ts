import type { GanttLink, GanttLinkType, GanttTask, GanttTaskKind } from './types';

const MAX_DEPTH = 4;
const BASE_START_MS = Date.UTC(2027, 0, 4, 7, 0, 0);
const MINUTE_MS = 60_000;
const MAX_START_OFFSET_HOURS = 300 * 24;
const LINK_TYPES: readonly GanttLinkType[] = ['FS', 'SS', 'FF', 'SF'];
const LINK_WINDOW = 25;

/** mulberry32: small seeded PRNG, returns floats in [0, 1). */
function mulberry32(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function intBetween(rand: () => number, min: number, max: number): number {
  return min + Math.floor(rand() * (max - min + 1));
}

function iso(ms: number): string {
  return new Date(ms).toISOString().replace('.000Z', 'Z');
}

interface Node {
  parent: number | null;
  outline: string;
  childCount: number;
}

/**
 * Deterministic sample project for the GANTT spike: same arguments, same data.
 * Tasks are in display order (parent before child, depth at most 4).
 */
export function makeSampleProject(
  taskCount: number,
  seed: number,
): { tasks: GanttTask[]; links: GanttLink[] } {
  const rand = mulberry32(seed);
  const nodes: Node[] = [];
  const path: number[] = [];
  const containerLimit = Math.floor(taskCount / 4);
  let containers = 0;
  let rootCount = 0;

  for (let i = 0; i < taskCount; i++) {
    let parent: number | null;
    const last = path.length > 0 ? path[path.length - 1] : null;
    const canGoDeeper =
      last !== null &&
      path.length < MAX_DEPTH &&
      (i === 1 || (nodes[last].childCount === 0 ? containers < containerLimit : true));
    if (canGoDeeper && (i === 1 || rand() < 0.2)) {
      parent = last;
    } else if (path.length === 0) {
      parent = null;
    } else {
      // sibling of the node at a level between 1 and the current depth, mostly the current one
      const level = rand() < 0.75 ? path.length : intBetween(rand, 1, path.length);
      path.length = level - 1;
      parent = path.length > 0 ? path[path.length - 1] : null;
    }

    let outline: string;
    if (parent === null) {
      rootCount++;
      outline = String(rootCount);
    } else {
      const p = nodes[parent];
      if (p.childCount === 0) containers++;
      p.childCount++;
      outline = `${p.outline}.${p.childCount}`;
    }
    nodes.push({ parent, outline, childCount: 0 });
    path.push(i);
  }

  // leaf kinds and dates
  const kinds: GanttTaskKind[] = nodes.map((n) => (n.childCount > 0 ? 'container' : 'task'));
  const startMs: number[] = new Array<number>(taskCount).fill(0);
  const endMs: number[] = new Array<number>(taskCount).fill(0);
  const duration: number[] = new Array<number>(taskCount).fill(0);
  const percent: number[] = new Array<number>(taskCount).fill(0);
  let firstLeaf = true;
  let lastLeaf = -1;
  let milestones = 0;
  for (let i = 0; i < taskCount; i++) {
    percent[i] = intBetween(rand, 0, 100);
    if (kinds[i] === 'container') continue;
    const offsetHours = firstLeaf ? 0 : intBetween(rand, 0, MAX_START_OFFSET_HOURS);
    firstLeaf = false;
    lastLeaf = i;
    startMs[i] = BASE_START_MS + offsetHours * 60 * MINUTE_MS;
    if (rand() < 0.08) {
      kinds[i] = 'milestone';
      milestones++;
      duration[i] = 0;
    } else {
      duration[i] = intBetween(rand, 60, 4800);
    }
    endMs[i] = startMs[i] + duration[i] * MINUTE_MS;
  }
  if (taskCount >= 50 && milestones === 0 && lastLeaf >= 0) {
    kinds[lastLeaf] = 'milestone';
    duration[lastLeaf] = 0;
    endMs[lastLeaf] = startMs[lastLeaf];
  }

  // containers span their children; children come after their parent, so walk backwards
  const spanStart: number[] = new Array<number>(taskCount).fill(Number.POSITIVE_INFINITY);
  const spanEnd: number[] = new Array<number>(taskCount).fill(Number.NEGATIVE_INFINITY);
  for (let i = taskCount - 1; i >= 0; i--) {
    if (kinds[i] === 'container') {
      startMs[i] = spanStart[i];
      endMs[i] = spanEnd[i];
      duration[i] = Math.round((endMs[i] - startMs[i]) / MINUTE_MS);
    }
    const parent = nodes[i].parent;
    if (parent !== null) {
      spanStart[parent] = Math.min(spanStart[parent], startMs[i]);
      spanEnd[parent] = Math.max(spanEnd[parent], endMs[i]);
    }
  }

  const tasks: GanttTask[] = nodes.map((n, i) => ({
    id: `t${i + 1}`,
    parentId: n.parent === null ? null : `t${n.parent + 1}`,
    outlineNumber: n.outline,
    title: `AP ${i + 1}`,
    start: iso(startMs[i]),
    end: iso(endMs[i]),
    durationMin: duration[i],
    percentDone: percent[i],
    kind: kinds[i],
  }));

  // links only between non-containers, predecessor first, at most one per pair
  const leaves: number[] = [];
  for (let i = 0; i < taskCount; i++) if (kinds[i] !== 'container') leaves.push(i);
  const possiblePairs = (leaves.length * (leaves.length - 1)) / 2;
  const target = Math.min(Math.floor(taskCount * 1.5), possiblePairs);
  const pairs: Array<[number, number]> = [];
  const seen = new Set<string>();
  const addPair = (a: number, b: number): void => {
    const key = `${a}>${b}`;
    if (seen.has(key)) return;
    seen.add(key);
    pairs.push([a, b]);
  };
  for (let attempt = 0; pairs.length < target && attempt < target * 20; attempt++) {
    const s = intBetween(rand, 1, leaves.length - 1);
    const p = intBetween(rand, Math.max(0, s - LINK_WINDOW), s - 1);
    addPair(leaves[p], leaves[s]);
  }
  // deterministic fill if random sampling did not reach the target
  for (let s = 1; s < leaves.length && pairs.length < target; s++) {
    for (let p = s - 1; p >= 0 && pairs.length < target; p--) addPair(leaves[p], leaves[s]);
  }

  const links: GanttLink[] = pairs.map(([p, s], j) => {
    const r = rand();
    const type: GanttLinkType =
      j < LINK_TYPES.length ? LINK_TYPES[j] : r < 0.7 ? 'FS' : LINK_TYPES[intBetween(rand, 1, 3)];
    const lagMin = rand() < 0.8 ? 0 : intBetween(rand, 1, 8) * 60;
    return {
      id: `l${j + 1}`,
      predecessorId: `t${p + 1}`,
      successorId: `t${s + 1}`,
      type,
      lagMin,
    };
  });

  return { tasks, links };
}

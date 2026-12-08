// Messprogramm für GANTT mit 5 000 Arbeitspaketen (Aufgabe 38, ADR 0005).
// Sechs Tests in fester Folge; die Laufnummer in der Datei ist die Nummer des Tests.
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { hostname, loadavg } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  chromium,
  expect,
  test,
  type Browser,
  type BrowserContextOptions,
  type Page,
} from '@playwright/test';
import { GANTT_SELECTORS as S } from '../../e2e/ganttSelectors';
import type { MeasurementResult, OperationStats } from '../result';
import { operationStats } from '../stats';
import { resultsRoot, writeResult } from './resultWriter';

const REPO_ROOT = fileURLToPath(new URL('../../../', import.meta.url));
const WEB = join(REPO_ROOT, 'web');
const THRESHOLDS_PATH = join(WEB, 'perf', 'gantt-thresholds.json');
const URL_5000 = '/?tasks=5000&seed=1';
const LIBRARY = '@svar-ui/react-gantt';

const IDLE_FRAMES = 120;
const LOAD_SAMPLES = 20;
const WARMUP_MS = 120_000;
const SCROLL_STEP_PX = 60;
const SCROLL_Y_MIN_INTERVALS = 1500;
const SCROLL_X_INTERVALS = 300;
const DRAG_BARS = 20;
const DRAG_MOVES = 60;
const DRAG_STEP_PX = 2;
const DROP_TIMEOUT_MS = 5000;

const RUNS: ReadonlyArray<{ state: 'cold' | 'warm'; run: number }> = [
  { state: 'cold', run: 1 },
  { state: 'cold', run: 2 },
  { state: 'cold', run: 3 },
  { state: 'warm', run: 1 },
  { state: 'warm', run: 2 },
  { state: 'warm', run: 3 },
];

test.describe.configure({ mode: 'serial' });

let gitCommit = '';
let thresholdsSha256 = '';
let library = '';

test.beforeAll(() => {
  const git = (...args: string[]): string =>
    execFileSync('git', args, { cwd: REPO_ROOT, encoding: 'utf8' });
  const dirty = git('status', '--porcelain', '--', '.', ':(exclude)perf/results');
  if (dirty.trim() !== '') {
    throw new Error(`working tree is not clean, measurement refused:\n${dirty}`);
  }
  gitCommit = git('rev-parse', 'HEAD').trim();
  thresholdsSha256 = createHash('sha256').update(readFileSync(THRESHOLDS_PATH)).digest('hex');
  const pkg = JSON.parse(readFileSync(join(WEB, 'package.json'), 'utf8')) as {
    dependencies: Record<string, string>;
  };
  library = `${LIBRARY}@${pkg.dependencies[LIBRARY]}`;
});

/** Measuring aid, injected into the page only by this program (no aid in production code). */
function installPerfAid(selectors: { bar: string; gridRow: string }): void {
  type Aid = {
    initialRenderMs: number | null;
    recording: boolean;
    stamps: number[];
    lastPointerUp: number | null;
    drops: number[];
    startFrames: () => void;
    stopFrames: () => number[];
  };
  const aid: Aid = {
    initialRenderMs: null,
    recording: false,
    stamps: [],
    lastPointerUp: null,
    drops: [],
    startFrames() {
      aid.stamps = [];
      aid.recording = true;
      const loop = (t: number): void => {
        if (!aid.recording) return;
        aid.stamps.push(t);
        requestAnimationFrame(loop);
      };
      requestAnimationFrame(loop);
    },
    stopFrames() {
      aid.recording = false;
      return aid.stamps.slice(1).map((t, i) => t - aid.stamps[i]);
    },
  };
  (window as unknown as { __perf: Aid }).__perf = aid;
  const afterTwoFrames = (done: () => void): void => {
    requestAnimationFrame(() => requestAnimationFrame(done));
  };

  document.addEventListener(
    'pointerup',
    (event) => {
      aid.lastPointerUp = event.timeStamp;
    },
    { capture: true },
  );

  const watchMoves = (): void => {
    const output = document.querySelector('[data-testid="move-count"]');
    if (output === null) return;
    let last = output.textContent;
    new MutationObserver(() => {
      if (output.textContent === last) return;
      last = output.textContent;
      const up = aid.lastPointerUp;
      afterTwoFrames(() => {
        if (up !== null) aid.drops.push(performance.now() - up);
      });
    }).observe(output, { childList: true, characterData: true, subtree: true });
  };

  const render = new MutationObserver(() => {
    if (document.querySelector(selectors.bar) && document.querySelector(selectors.gridRow)) {
      render.disconnect();
      afterTwoFrames(() => {
        aid.initialRenderMs = performance.now();
      });
      watchMoves();
    }
  });
  render.observe(document, { childList: true, subtree: true });
}

async function frame(page: Page): Promise<void> {
  await page.evaluate(() => new Promise<void>((resolve) => requestAnimationFrame(() => resolve())));
}

async function idleFrameMs(page: Page): Promise<number> {
  await page.goto('about:blank');
  const intervals = await page.evaluate(
    (frames) =>
      new Promise<number[]>((resolve) => {
        const stamps: number[] = [];
        const loop = (t: number): void => {
          stamps.push(t);
          if (stamps.length >= frames) resolve(stamps.slice(1).map((s, i) => s - stamps[i]));
          else requestAnimationFrame(loop);
        };
        requestAnimationFrame(loop);
      }),
    IDLE_FRAMES,
  );
  const sorted = [...intervals].sort((a, b) => a - b);
  const mid = Math.floor(sorted.length / 2);
  return sorted.length % 2 === 0 ? (sorted[mid - 1] + sorted[mid]) / 2 : sorted[mid];
}

async function loadOnce(page: Page, reload: boolean): Promise<number> {
  if (reload) await page.reload();
  else await page.goto(URL_5000);
  await page.waitForFunction(
    () =>
      (window as unknown as { __perf?: { initialRenderMs: number | null } }).__perf
        ?.initialRenderMs != null,
    undefined,
    { timeout: 60_000 },
  );
  return page.evaluate(
    () => (window as unknown as { __perf: { initialRenderMs: number } }).__perf.initialRenderMs,
  );
}

interface ScrollResult {
  intervals: number[];
  errors: number;
}

async function scroll(page: Page): Promise<ScrollResult> {
  const vertical = await page.evaluate(
    ({ selector, step, minIntervals }) =>
      new Promise<{ intervals: number[]; changed: boolean }>((resolve) => {
        const el = document.querySelector(selector) as HTMLElement;
        const stamps: number[] = [];
        let changed = false;
        const atEnd = (): boolean => el.scrollTop + el.clientHeight >= el.scrollHeight - 1;
        const loop = (t: number): void => {
          stamps.push(t);
          if (atEnd()) {
            if (stamps.length - 1 >= minIntervals) {
              resolve({ intervals: stamps.slice(1).map((s, i) => s - stamps[i]), changed });
              return;
            }
            el.scrollTop = 0;
          } else {
            const before = el.scrollTop;
            el.scrollTop += step;
            if (el.scrollTop !== before) changed = true;
          }
          requestAnimationFrame(loop);
        };
        requestAnimationFrame(loop);
      }),
    { selector: S.scrollContainerY, step: SCROLL_STEP_PX, minIntervals: SCROLL_Y_MIN_INTERVALS },
  );
  await frame(page);
  const lastVisible = await page.evaluate(
    ({ container, row }) => {
      const box = (document.querySelector(container) as HTMLElement).getBoundingClientRect();
      return [...document.querySelectorAll(row)].some((r) => {
        const rect = r.getBoundingClientRect();
        // cell texts of a row are concatenated without separator; compare single elements
        const hit = [...r.querySelectorAll('*')].some((c) => c.textContent?.trim() === 'AP 5000');
        return hit && rect.bottom > box.top && rect.top < box.bottom;
      });
    },
    { container: S.scrollContainerY, row: S.gridRow },
  );
  const horizontal = await page.evaluate(
    ({ selector, step, intervals }) =>
      new Promise<{ intervals: number[]; scrollLeft: number }>((resolve) => {
        const el = document.querySelector(selector) as HTMLElement;
        const stamps: number[] = [];
        const loop = (t: number): void => {
          stamps.push(t);
          if (stamps.length - 1 >= intervals) {
            resolve({
              intervals: stamps.slice(1).map((s, i) => s - stamps[i]),
              scrollLeft: el.scrollLeft,
            });
            return;
          }
          el.scrollLeft += step;
          requestAnimationFrame(loop);
        };
        requestAnimationFrame(loop);
      }),
    { selector: S.scrollContainerX, step: SCROLL_STEP_PX, intervals: SCROLL_X_INTERVALS },
  );
  let errors = 0;
  if (!lastVisible) errors++;
  if (!vertical.changed) errors++;
  if (!(horizontal.scrollLeft > 0)) errors++;
  return { intervals: [...vertical.intervals, ...horizontal.intervals], errors };
}

interface DragResult {
  frameIntervals: number[];
  drops: number[];
  errors: number;
}

async function moveCount(page: Page): Promise<number> {
  return Number(await page.getByTestId('move-count').textContent());
}

async function dragBars(page: Page): Promise<DragResult> {
  const chart = page.getByTestId('gantt-chart');
  await page.locator(S.scrollContainerY).evaluate((el) => {
    el.scrollTop = 0;
  });
  await page.locator(S.scrollContainerX).evaluate((el) => {
    el.scrollLeft = 0;
  });
  await frame(page);
  await frame(page);
  const frameIntervals: number[] = [];
  let errors = 0;
  const dropsBefore = await page.evaluate(
    () => (window as unknown as { __perf: { drops: number[] } }).__perf.drops.length,
  );
  let expectedDrops = 0;
  for (let i = 0; i < DRAG_BARS; i++) {
    const handle = await chart.locator(S.taskBar).nth(i).elementHandle();
    if (handle === null) throw new Error(`task bar ${i + 1} not found`);
    await handle.scrollIntoViewIfNeeded();
    await frame(page);
    const box = await handle.boundingBox();
    if (box === null) throw new Error(`task bar ${i + 1} has no box`);
    const before = await moveCount(page);
    const x = box.x + box.width / 2;
    const y = box.y + box.height / 2;
    await page.mouse.move(x, y);
    await page.evaluate(() =>
      (window as unknown as { __perf: { startFrames: () => void } }).__perf.startFrames(),
    );
    await page.mouse.down();
    for (let m = 1; m <= DRAG_MOVES; m++) {
      await page.mouse.move(x + m * DRAG_STEP_PX, y);
      await frame(page);
    }
    await page.mouse.up();
    frameIntervals.push(
      ...(await page.evaluate(() =>
        (window as unknown as { __perf: { stopFrames: () => number[] } }).__perf.stopFrames(),
      )),
    );
    const rose = await page
      .waitForFunction(
        (expected) =>
          Number(document.querySelector('[data-testid="move-count"]')?.textContent) === expected,
        before + 1,
        { timeout: DROP_TIMEOUT_MS },
      )
      .then(() => true)
      .catch(() => false);
    if (rose) {
      expectedDrops++;
      // the drop sample is taken two frames after the change
      await frame(page);
      await frame(page);
      await frame(page);
    } else {
      errors++;
    }
  }
  const allDrops = await page.evaluate(
    () => (window as unknown as { __perf: { drops: number[] } }).__perf.drops,
  );
  const drops = allDrops.slice(dropsBefore);
  if (drops.length !== expectedDrops) {
    throw new Error(`expected ${expectedDrops} drop samples but got ${drops.length}`);
  }
  return { frameIntervals, drops, errors };
}

function stats(name: string, samples: readonly number[], errors: number): OperationStats[] {
  // A file needs at least one sample per operation; a missing operation counts as `samples` 0.
  return samples.length === 0 ? [] : [operationStats(name, samples, errors)];
}

async function newPage(browser: Browser, options: BrowserContextOptions): Promise<Page> {
  const context = await browser.newContext(options);
  const page = await context.newPage();
  await page.addInitScript(installPerfAid, { bar: S.bar, gridRow: S.gridRow });
  return page;
}

for (const { state, run } of RUNS) {
  test(`${state}-${run}`, async ({ baseURL, viewport, locale, timezoneId, deviceScaleFactor }) => {
    const startedAt = new Date();
    const options: BrowserContextOptions = {
      baseURL,
      viewport,
      locale,
      timezoneId,
      deviceScaleFactor,
    };
    const loads: number[] = [];
    const browsers: Browser[] = [];
    const launch = async (): Promise<Browser> => {
      const browser = await chromium.launch({ headless: true });
      browsers.push(browser);
      return browser;
    };
    try {
      let page: Page | undefined;
      let idle: number;
      let browserVersion: string;
      if (state === 'cold') {
        const idleBrowser = await launch();
        idle = await idleFrameMs(await newPage(idleBrowser, options));
        browserVersion = idleBrowser.version();
        await idleBrowser.close();
        for (let i = 0; i < LOAD_SAMPLES; i++) {
          const browser = await launch();
          page = await newPage(browser, options);
          loads.push(await loadOnce(page, false));
          if (i < LOAD_SAMPLES - 1) await browser.close();
        }
      } else {
        const browser = await launch();
        browserVersion = browser.version();
        page = await newPage(browser, options);
        idle = await idleFrameMs(page);
        await loadOnce(page, false);
        const warmupEnd = Date.now() + WARMUP_MS;
        while (Date.now() < warmupEnd) {
          await scroll(page);
          await dragBars(page);
        }
        for (let i = 0; i < LOAD_SAMPLES; i++) loads.push(await loadOnce(page, true));
      }

      if (page === undefined) throw new Error('no page loaded');
      const scrolled = await scroll(page);
      const dragged = await dragBars(page);

      const result: MeasurementResult = {
        schemaVersion: 1,
        suite: 'gantt',
        task: 'S0-9',
        gitCommit,
        startedAt: startedAt.toISOString(),
        durationSec: (Date.now() - startedAt.getTime()) / 1000,
        hardwareProfile: 'browser',
        state,
        run,
        dataset: { name: 'gantt-5000', seed: 1, openWorkItems: 5000, networkTasks: 5000 },
        environment: {
          host: hostname(),
          cpuLimit: 'none',
          memoryLimit: 'none',
          thresholdsSha256,
          library,
          browser: `chromium ${browserVersion}`,
          viewport: `${viewport?.width}x${viewport?.height}`,
          headless: 'true',
          idleFrameMs: String(idle),
          loadAvg1: String(loadavg()[0]),
        },
        operations: [
          ...stats('gantt.initial_render', loads, 0),
          ...stats('gantt.scroll_frame', scrolled.intervals, scrolled.errors),
          ...stats('gantt.drag_frame', dragged.frameIntervals, dragged.errors),
          ...stats('gantt.drag_drop', dragged.drops, dragged.errors),
        ],
        gauges: [],
      };
      const path = writeResult(result, resultsRoot(process.env, REPO_ROOT));
      expect(path).toContain(`gantt-browser-${state}-${run}.json`);
    } finally {
      for (const browser of browsers) if (browser.isConnected()) await browser.close();
    }
  });
}

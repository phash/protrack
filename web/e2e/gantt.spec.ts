import { expect, test, type Page } from '@playwright/test';
import { makeSampleProject } from '../src/gantt/sampleData';
import { GANTT_SELECTORS as S } from './ganttSelectors';

async function open(page: Page, query: string): Promise<string[]> {
  const problems: string[] = [];
  page.on('console', (m) => {
    if (m.type() === 'error' || m.type() === 'warning') problems.push(m.text());
  });
  page.on('pageerror', (e) => problems.push(String(e)));
  await page.goto(`/${query}`);
  await expect(page.getByTestId('gantt-chart').locator(S.bar).first()).toBeVisible();
  return problems;
}

async function dragFirstTaskBar(page: Page, dx: number): Promise<void> {
  const box = (await page.getByTestId('gantt-chart').locator(S.taskBar).first().boundingBox())!;
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width / 2 + dx, box.y + box.height / 2, { steps: 12 });
  await page.mouse.up();
}

test('1 rendert ohne Fehler und Warnungen', async ({ page }) => {
  const problems = await open(page, '?tasks=50&seed=1');
  await expect(page.getByRole('region', { name: 'Projektplan' })).toBeVisible();
  expect(problems).toEqual([]);
});

test('2 zeigt Hierarchie, Meilensteine und Abhängigkeitslinien aller vier Arten', async ({
  page,
}) => {
  const sample = makeSampleProject(50, 1);
  const milestones = sample.tasks.filter((t) => t.kind === 'milestone').length;
  const child = sample.tasks.find((t) => t.parentId !== null)!;
  expect(milestones).toBeGreaterThan(0);
  expect(new Set(sample.links.map((l) => l.type)).size).toBe(4);
  await open(page, '?tasks=50&seed=1');
  const chart = page.getByTestId('gantt-chart');
  await expect(chart.locator(S.gridRow).first()).toContainText('AP 1');
  await expect(chart.locator(S.gridRow).first()).toContainText(/\d{2}\.\d{2}\.2027/);
  expect(await chart.locator(S.taskBar).count()).toBeGreaterThanOrEqual(1);
  await expect(
    chart.locator(S.gridRow).filter({ hasText: child.outlineNumber }).first(),
  ).toContainText(child.title);
  await page.setViewportSize({ width: 1920, height: 4000 }); // alle 50 Zeilen ohne Virtualisierung im Dokument
  // web-first: the library renders the rows of the larger viewport asynchronously
  await expect(chart.locator(S.milestone)).toHaveCount(milestones);
  await expect(chart.locator(S.link)).toHaveCount(sample.links.length);
});

test('3 Ziehen meldet genau ein onTaskMove mit unveränderter Dauer', async ({ page }) => {
  await open(page, '?tasks=50&seed=1');
  await expect(page.getByTestId('move-count')).toHaveText('0');
  await dragFirstTaskBar(page, 160);
  await expect(page.getByTestId('move-count')).toHaveText('1');
  const move = JSON.parse((await page.getByTestId('last-move').textContent())!);
  const task = makeSampleProject(50, 1).tasks.find((t) => t.id === move.id)!;
  expect(task.kind).toBe('task');
  expect(move.start).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{3})?Z$/);
  expect(Date.parse(move.start)).toBeGreaterThan(Date.parse(task.start));
  expect(Date.parse(move.end) - Date.parse(move.start)).toBe(task.durationMin * 60_000);
});

test('4 readOnly: Ziehen meldet nichts', async ({ page }) => {
  await open(page, '?tasks=50&seed=1&readOnly=1');
  await dragFirstTaskBar(page, 160);
  await expect(page.getByTestId('move-count')).toHaveText('0');
});

test('5 Spaltenköpfe und Zeitachse sind deutsch, kein Text der Bibliothek bleibt stehen', async ({
  page,
}) => {
  await open(page, '?tasks=50&seed=1');
  const chart = page.getByTestId('gantt-chart');
  for (const header of ['Nr.', 'Titel', 'Anfang', 'Ende']) {
    await expect(chart.getByText(header, { exact: true }).first()).toBeVisible();
  }
  await expect(chart.locator(S.scaleCell).filter({ hasText: 'Januar 2027' }).first()).toBeVisible();
  await expect(chart).not.toContainText(/Task name|Start date|Duration|January/);
});

test('6 Doppelklick auf eine Abhängigkeitslinie öffnet keinen Dialog und löscht sie nicht', async ({
  page,
}) => {
  const sample = makeSampleProject(50, 1);
  await open(page, '?tasks=50&seed=1');
  await page.setViewportSize({ width: 1920, height: 4000 }); // alle Linien im Dokument
  const chart = page.getByTestId('gantt-chart');
  await expect(chart.locator(S.link)).toHaveCount(sample.links.length);
  // Linienstücke sind wenige Pixel breit und oft von Balken überdeckt; das Ereignis geht direkt an
  // ein Linienstück und steigt wie ein echter Doppelklick zur Linie auf.
  await chart.locator(S.linkLine).first().dispatchEvent('dblclick');
  // the library opens its dialog after a timeout of 1 ms; give it time to appear
  await page.waitForTimeout(500);
  await expect(page.locator(S.dialog)).toHaveCount(0);
  await expect(chart.locator(S.link)).toHaveCount(sample.links.length);
});

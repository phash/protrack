import type { JSX } from 'react';
import { useEffect, useEffectEvent, useRef } from 'react';
import { useTranslation } from 'react-i18next';
import { Gantt, escapeHTML, type GanttStatic } from 'dhtmlx-gantt';
import 'dhtmlx-gantt/codebase/dhtmlxgantt.css';
import type { GanttChartProps, GanttLinkType, GanttTask, GanttTaskKind } from './types';

const MINUTE_MS = 60_000;
const WEEK_MS = 7 * 24 * 60 * MINUTE_MS;
// One week per scale cell keeps the year of the sample plan inside a 1920 px wide window.
const WEEK_WIDTH_PX = 28;
// An empty week before the earliest start keeps the first bars clear of the grid resizer, which
// lies over the left edge of the timeline; empty weeks after the latest end let it scroll.
const LEADING_WEEKS = 1;
const TRAILING_WEEKS = 12;
const COLUMN_WIDTH_PX = { outlineNumber: 70, title: 160, start: 110, end: 110 };
// The library renders only the rows in view (smart rendering). 28 px rows show 28 rows in a
// window 1080 px high, enough for the first 20 task bars of the measured sample plan.
const ROW_HEIGHT_PX = 28;
const SCALE_HEIGHT_PX = 50;

// Link types of the library: "0" finish to start, "1" start to start, "2" finish to finish,
// "3" start to finish.
const LINK_TYPES: Record<GanttLinkType, string> = { FS: '0', SS: '1', FF: '2', SF: '3' };

const TASK_TYPES: Record<GanttTaskKind, string> = {
  task: 'task',
  milestone: 'milestone',
  container: 'project',
};

/** Task in the format of the library, with the adapter task kept for the templates. */
interface LibraryTask {
  id: string;
  parent: string | number;
  text: string;
  start_date: Date;
  end_date: Date;
  progress: number;
  type: string;
  open: boolean;
  outlineNumber: string;
}

function toLibraryTask(task: GanttTask): LibraryTask {
  return {
    id: task.id,
    parent: task.parentId ?? 0,
    text: task.title,
    start_date: new Date(task.start),
    end_date: new Date(task.end),
    progress: task.percentDone / 100,
    type: TASK_TYPES[task.kind],
    open: true,
    outlineNumber: task.outlineNumber,
  };
}

/** Monday 00:00 UTC on or before the given time. */
function weekStartUtc(ms: number): number {
  const day = new Date(ms);
  const sinceMonday = (day.getUTCDay() + 6) % 7;
  return Date.UTC(day.getUTCFullYear(), day.getUTCMonth(), day.getUTCDate() - sinceMonday);
}

/** GANTT chart behind the adapter; the only file that imports the library. */
export function GanttChart(props: GanttChartProps): JSX.Element {
  const { t } = useTranslation(['gantt']);
  const { tasks, links, locale, readOnly = false, onTaskMove } = props;
  const container = useRef<HTMLDivElement>(null);

  const reportMove = useEffectEvent((id: string, start: Date) => {
    if (readOnly) return;
    const task = tasks.find((candidate) => candidate.id === id);
    if (task === undefined || task.kind === 'container') return;
    onTaskMove({
      id: task.id,
      start: start.toISOString(),
      end: new Date(start.getTime() + task.durationMin * MINUTE_MS).toISOString(),
    });
  });

  useEffect(() => {
    const element = container.current;
    if (element === null) return;
    const gantt: GanttStatic = Gantt.getGanttInstance();

    const date = new Intl.DateTimeFormat(locale, { dateStyle: 'medium' });
    const month = new Intl.DateTimeFormat(locale, { month: 'long', year: 'numeric' });
    const day = new Intl.DateTimeFormat(locale, { day: 'numeric' });
    const text = (value: string): string => escapeHTML(value);

    gantt.config.smart_rendering = true;
    gantt.config.readonly = readOnly;
    gantt.config.duration_unit = 'minute';
    gantt.config.round_dnd_dates = false;
    gantt.config.drag_move = true;
    gantt.config.drag_project = false;
    gantt.config.drag_resize = false;
    gantt.config.drag_progress = false;
    gantt.config.drag_links = false;
    gantt.config.details_on_dblclick = false;
    gantt.config.min_column_width = WEEK_WIDTH_PX;
    gantt.config.row_height = ROW_HEIGHT_PX;
    gantt.config.scale_height = SCALE_HEIGHT_PX;
    gantt.config.grid_width = Object.values(COLUMN_WIDTH_PX).reduce((sum, w) => sum + w, 0);
    gantt.config.columns = [
      {
        name: 'outlineNumber',
        label: text(t('gantt:column.outlineNumber')),
        width: COLUMN_WIDTH_PX.outlineNumber,
        template: (task: LibraryTask) => text(task.outlineNumber),
      },
      {
        name: 'text',
        label: text(t('gantt:column.title')),
        width: COLUMN_WIDTH_PX.title,
        tree: true,
        template: (task: LibraryTask) => text(task.text),
      },
      {
        name: 'start_date',
        label: text(t('gantt:column.start')),
        width: COLUMN_WIDTH_PX.start,
        template: (task: LibraryTask) => text(date.format(task.start_date)),
      },
      {
        name: 'end_date',
        label: text(t('gantt:column.end')),
        width: COLUMN_WIDTH_PX.end,
        template: (task: LibraryTask) => text(date.format(task.end_date)),
      },
    ];
    gantt.config.scales = [
      { unit: 'month', step: 1, format: (value: Date) => text(month.format(value)) },
      { unit: 'week', step: 1, format: (value: Date) => text(day.format(value)) },
    ];
    if (tasks.length > 0) {
      const first = Math.min(...tasks.map((task) => Date.parse(task.start)));
      const last = Math.max(...tasks.map((task) => Date.parse(task.end)));
      gantt.config.start_date = new Date(weekStartUtc(first) - LEADING_WEEKS * WEEK_MS);
      gantt.config.end_date = new Date(weekStartUtc(last) + (TRAILING_WEEKS + 1) * WEEK_MS);
    }
    // Templates return HTML; every text from the data is escaped.
    gantt.templates.task_text = (_start: Date, _end: Date, task: LibraryTask) => text(task.text);
    // The default puts both task texts unescaped into the confirm dialog for deleting a link.
    gantt.templates.link_description = (link: {
      source: string | number;
      target: string | number;
    }) => `${text(gantt.getTask(link.source).text)} – ${text(gantt.getTask(link.target).text)}`;
    // Links are not editable in stage 0: a double click would open an English confirm dialog
    // and delete the link without the adapter reporting it.
    gantt.attachEvent('onLinkDblClick', () => false);

    gantt.attachEvent('onAfterTaskDrag', (id: string | number, mode: string) => {
      if (mode !== gantt.config.drag_mode.move) return;
      const start = gantt.getTask(id).start_date;
      if (start instanceof Date) reportMove(String(id), start);
    });

    gantt.init(element);
    gantt.parse({
      data: tasks.map(toLibraryTask),
      links: links.map((link) => ({
        id: link.id,
        source: link.predecessorId,
        target: link.successorId,
        type: LINK_TYPES[link.type],
        lag: link.lagMin,
      })),
    });
    // The library notices a new container size only after a timeout; lay out at once instead.
    let size = `${element.clientWidth}x${element.clientHeight}`;
    const resize = new ResizeObserver(() => {
      const next = `${element.clientWidth}x${element.clientHeight}`;
      if (next === size) return;
      size = next;
      gantt.setSizes();
    });
    resize.observe(element);
    return () => {
      resize.disconnect();
      gantt.destructor();
    };
  }, [tasks, links, locale, readOnly, t]);

  return (
    <div
      data-testid="gantt-chart"
      role="region"
      aria-label={t('gantt:chart.label')}
      style={{ height: '80vh' }}
    >
      <div ref={container} style={{ width: '100%', height: '100%' }} />
    </div>
  );
}

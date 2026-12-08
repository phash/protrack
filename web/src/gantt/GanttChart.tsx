import type { JSX } from 'react';
import { useCallback, useMemo } from 'react';
import { useTranslation } from 'react-i18next';
import {
  Gantt,
  Willow,
  type IColumnConfig,
  type ILink,
  type IScaleConfig,
  type ITask,
  type TLinkType,
} from '@svar-ui/react-gantt';
import '@svar-ui/react-gantt/all.css';
import './GanttChart.css';
import type { GanttChartProps, GanttLinkType, GanttTask, GanttTaskKind } from './types';

const MINUTE_MS = 60_000;
// One week per scale cell keeps a year of plan (52 cells) inside a 1920 px wide window.
const WEEK_WIDTH_PX = 28;

const LINK_TYPES: Record<GanttLinkType, TLinkType> = {
  FS: 'e2s',
  SS: 's2s',
  FF: 'e2e',
  SF: 's2e',
};

const TASK_TYPES: Record<GanttTaskKind, string> = {
  task: 'task',
  milestone: 'milestone',
  container: 'summary',
};

/** End-of-drag event of the library (`update-task`), only the fields the adapter reads. */
interface UpdateTaskEvent {
  id: string | number;
  task: { start?: Date | null };
  diff?: number;
  inProgress?: boolean;
  segmentIndex?: number;
}

function toLibraryTask(task: GanttTask): ITask {
  return {
    id: task.id,
    parent: task.parentId ?? 0,
    text: task.title,
    start: new Date(task.start),
    end: new Date(task.end),
    progress: task.percentDone,
    type: TASK_TYPES[task.kind],
    open: true,
    outlineNumber: task.outlineNumber,
  };
}

/** GANTT chart behind the adapter; the only file that imports the library. */
export function GanttChart(props: GanttChartProps): JSX.Element {
  const { t } = useTranslation(['gantt']);
  const { tasks, links, locale, readOnly = false, onTaskMove } = props;

  const libraryTasks = useMemo(() => tasks.map(toLibraryTask), [tasks]);
  const libraryLinks = useMemo<ILink[]>(
    () =>
      links.map((link) => ({
        id: link.id,
        source: link.predecessorId,
        target: link.successorId,
        type: LINK_TYPES[link.type],
        lag: link.lagMin / 60,
      })),
    [links],
  );
  const byId = useMemo(() => new Map(tasks.map((task) => [task.id, task])), [tasks]);

  const columns = useMemo<IColumnConfig[]>(() => {
    const date = new Intl.DateTimeFormat(locale, { dateStyle: 'medium' });
    const formatDate = (value: unknown): string =>
      value instanceof Date ? date.format(value) : '';
    return [
      { id: 'outlineNumber', header: t('gantt:column.outlineNumber'), width: 70 },
      { id: 'text', header: t('gantt:column.title'), flexgrow: 1, treetoggle: true },
      { id: 'start', header: t('gantt:column.start'), width: 110, template: formatDate },
      {
        id: 'end',
        header: t('gantt:column.end'),
        width: 110,
        // the library keeps no end for a milestone; its end is its start
        template: (value: unknown, row: { [key: string]: unknown }) =>
          formatDate(value ?? row.start),
      },
    ];
  }, [locale, t]);

  const scales = useMemo<IScaleConfig[]>(() => {
    const month = new Intl.DateTimeFormat(locale, { month: 'long', year: 'numeric' });
    const day = new Intl.DateTimeFormat(locale, { day: 'numeric' });
    return [
      { unit: 'month', step: 1, format: (value: Date) => month.format(value) },
      { unit: 'week', step: 1, format: (value: Date) => day.format(value) },
    ];
  }, [locale]);

  const handleUpdateTask = useCallback(
    (event: UpdateTaskEvent) => {
      if (readOnly || event.inProgress || !event.diff || event.segmentIndex !== undefined) return;
      const task = byId.get(String(event.id));
      const start = event.task.start;
      if (task === undefined || !(start instanceof Date)) return;
      onTaskMove({
        id: task.id,
        start: start.toISOString(),
        end: new Date(start.getTime() + task.durationMin * MINUTE_MS).toISOString(),
      });
    },
    [byId, onTaskMove, readOnly],
  );

  return (
    <div
      data-testid="gantt-chart"
      className="protrack-gantt"
      role="region"
      aria-label={t('gantt:chart.label')}
      style={{ height: '80vh' }}
    >
      <Willow fonts={false}>
        <Gantt
          tasks={libraryTasks}
          links={libraryLinks}
          columns={columns}
          scales={scales}
          lengthUnit="week"
          cellWidth={WEEK_WIDTH_PX}
          durationUnit="hour"
          readonly={readOnly}
          onUpdateTask={handleUpdateTask}
        />
      </Willow>
    </div>
  );
}

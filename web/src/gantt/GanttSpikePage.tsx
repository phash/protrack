import type { JSX } from 'react';
import { useCallback, useMemo, useState } from 'react';
import { GanttChart } from './GanttChart';
import { makeSampleProject } from './sampleData';
import type { GanttTaskMove } from './types';

const MAX_TASKS = 20_000;
const DEFAULT_TASKS = 50;
const DEFAULT_SEED = 1;

function readInt(params: URLSearchParams, name: string, fallback: number): number {
  const raw = params.get(name);
  if (raw === null || !/^\d+$/.test(raw)) return fallback;
  return Number(raw);
}

/** Spike page for the GANTT adapter: sample project from the query string, moves as output. */
export function GanttSpikePage(): JSX.Element {
  const { taskCount, seed, readOnly } = useMemo(() => {
    const params = new URLSearchParams(window.location.search);
    return {
      taskCount: Math.min(readInt(params, 'tasks', DEFAULT_TASKS), MAX_TASKS),
      seed: readInt(params, 'seed', DEFAULT_SEED),
      readOnly: params.get('readOnly') === '1',
    };
  }, []);
  const project = useMemo(() => makeSampleProject(taskCount, seed), [taskCount, seed]);
  const [moves, setMoves] = useState<{ count: number; last: GanttTaskMove | null }>({
    count: 0,
    last: null,
  });
  const onTaskMove = useCallback((move: GanttTaskMove) => {
    setMoves((previous) => ({ count: previous.count + 1, last: move }));
  }, []);

  return (
    <>
      <GanttChart
        tasks={project.tasks}
        links={project.links}
        locale="de"
        readOnly={readOnly}
        onTaskMove={onTaskMove}
      />
      <output data-testid="move-count">{moves.count}</output>
      <output data-testid="last-move">
        {moves.last === null ? '' : JSON.stringify(moves.last)}
      </output>
    </>
  );
}

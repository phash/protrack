export type GanttTaskKind = 'task' | 'milestone' | 'container';
export type GanttLinkType = 'FS' | 'SS' | 'FF' | 'SF';

export interface GanttTask {
  id: string;
  parentId: string | null;
  outlineNumber: string; // z. B. "1.3.2"
  title: string;
  start: string; // ISO 8601 mit Zeitzone
  end: string;
  durationMin: number;
  percentDone: number; // 0 bis 100
  kind: GanttTaskKind;
}

export interface GanttLink {
  id: string;
  predecessorId: string;
  successorId: string;
  type: GanttLinkType;
  lagMin: number;
}

export interface GanttTaskMove {
  id: string;
  start: string;
  end: string;
}

export interface GanttChartProps {
  tasks: readonly GanttTask[];
  links: readonly GanttLink[];
  locale: string; // 'de'
  readOnly?: boolean; // die Bibliothek nennt die Eigenschaft `readonly`; der Adapter bildet ab
  onTaskMove: (move: GanttTaskMove) => void; // Ziehen eines Balkens; der Adapter rechnet nicht
}

import type { JSX } from 'react';
import { useTranslation } from 'react-i18next';

/**
 * Icons der Typen als Linien in einem Feld von 24 × 24. `key` ist der Schlüssel des Servers (`WorkItemTypes.ICONS`),
 * `label` der Schlüssel im Katalog `workitem:icons`, `path` das Bild.
 */
export const TYPE_ICONS = [
  { key: 'epic', label: 'epic', path: 'M4 18V7l4 4 4-6 4 6 4-4v11z' },
  { key: 'story', label: 'story', path: 'M6 3h12v18l-6-5-6 5z' },
  { key: 'task', label: 'task', path: 'M4 4h16v16H4z M8 12l3 3 5-6' },
  {
    key: 'bug',
    label: 'bug',
    path: 'M8 9h8v6a4 4 0 0 1-8 0z M9 9a3 3 0 0 1 6 0 M12 9v10 M4 7l4 3 M20 7l-4 3 M3 14h5 M21 14h-5 M5 20l4-3 M19 20l-4-3',
  },
  { key: 'subtask', label: 'subtask', path: 'M5 3v13h6 M5 7h6 M11 4h9v6h-9z M11 13h9v6h-9z' },
  { key: 'phase', label: 'phase', path: 'M3 6h12l6 6-6 6H3l5-6z' },
  { key: 'work_package', label: 'workPackage', path: 'M3 8h18v12H3z M9 8V4h6v4 M3 13h18' },
  { key: 'milestone', label: 'milestone', path: 'M12 3l9 9-9 9-9-9z' },
  { key: 'bolt', label: 'bolt', path: 'M13 2L5 14h6l-1 8 9-13h-6z' },
  { key: 'calendar', label: 'calendar', path: 'M4 5h16v16H4z M4 10h16 M8 2v5 M16 2v5' },
  { key: 'document', label: 'document', path: 'M6 2h8l5 5v15H6z M14 2v5h5 M9 12h7 M9 16h7' },
  { key: 'flag', label: 'flag', path: 'M5 22V3 M5 4h14l-4 5 4 5H5' },
  {
    key: 'gear',
    label: 'gear',
    path: 'M12 6a6 6 0 1 0 0 12 6 6 0 0 0 0-12z M12 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4z M12 2v4 M12 18v4 M2 12h4 M18 12h4 M5 5l3 3 M16 16l3 3 M19 5l-3 3 M8 16l-3 3',
  },
  {
    key: 'lightbulb',
    label: 'lightbulb',
    path: 'M9 17c0-3-3-4-3-8a6 6 0 0 1 12 0c0 4-3 5-3 8z M9 20h6 M11 22h2',
  },
  { key: 'package', label: 'package', path: 'M12 2l9 5v10l-9 5-9-5V7z M3 7l9 5 9-5 M12 12v10' },
  {
    key: 'question',
    label: 'question',
    path: 'M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20z M9 9a3 3 0 1 1 4 3c-1 .5-1 1-1 2 M12 17v1',
  },
  { key: 'shield', label: 'shield', path: 'M12 2l8 3v6c0 5-3 9-8 11-5-2-8-6-8-11V5z' },
  { key: 'star', label: 'star', path: 'M12 2l3 7 7 .5-5.5 4.5 2 7.5-6.5-4-6.5 4 2-7.5L2 9.5 9 9z' },
  {
    key: 'test',
    label: 'test',
    path: 'M9 2h6 M10 2v7L4 20a1.5 1.5 0 0 0 1 2h14a1.5 1.5 0 0 0 1-2L14 9V2 M7 15h10',
  },
  {
    key: 'wrench',
    label: 'wrench',
    path: 'M15 3a6 6 0 0 0-5 8l-7 7 3 3 7-7a6 6 0 0 0 8-6l-4 3-3-3z',
  },
] as const;

/** Icon eines Typs; `decorative` blendet es für Vorlesegeräte aus, wenn sein Name schon daneben steht. */
export function TypeIcon(props: { icon: string; decorative?: boolean }): JSX.Element | null {
  const { t } = useTranslation(['workitem']);
  const icon = TYPE_ICONS.find((candidate) => candidate.key === props.icon);
  if (icon === undefined) return null;
  const alternative =
    props.decorative === true
      ? { 'aria-hidden': true }
      : { role: 'img', 'aria-label': t(`workitem:icons.${icon.label}`) };
  return (
    <svg
      {...alternative}
      width="1em"
      height="1em"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="2"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <path d={icon.path} />
    </svg>
  );
}

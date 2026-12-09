// Einzige Stelle in Tests mit Klassennamen der GANTT-Bibliothek (Aufgabe 37).
// Abgelesen am DOM von dhtmlx-gantt 10.1.1 (Stylesheet codebase/dhtmlxgantt.css), ADR 0006.
// Die Bibliothek scrollt über eigene Scrollleisten; deren Elemente sind die Scrollcontainer.
export const GANTT_SELECTORS: {
  bar: string;
  taskBar: string;
  milestone: string;
  link: string;
  linkLine: string;
  dialog: string;
  gridRow: string;
  scrollContainerY: string;
  scrollContainerX: string;
  scaleCell: string;
} = {
  bar: '.gantt_task_line',
  taskBar: '.gantt_task_line.gantt_bar_task',
  milestone: '.gantt_task_line.gantt_milestone',
  link: '.gantt_task_link',
  linkLine: '.gantt_task_link .gantt_line_wrapper',
  dialog: '.gantt_modal_box',
  gridRow: '.gantt_grid_data .gantt_row',
  scrollContainerY: '.gantt_ver_scroll',
  scrollContainerX: '.gantt_hor_scroll',
  scaleCell: '.gantt_scale_cell',
};

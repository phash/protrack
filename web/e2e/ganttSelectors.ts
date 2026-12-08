// Einzige Stelle in Tests mit Klassennamen der GANTT-Bibliothek (Aufgabe 37).
// Abgelesen am DOM von @svar-ui/react-gantt 2.8.4 (Willow-Thema, Stylesheet all.css).
export const GANTT_SELECTORS: {
  bar: string;
  taskBar: string;
  milestone: string;
  link: string;
  gridRow: string;
  scrollContainerY: string;
  scrollContainerX: string;
  scaleCell: string;
} = {
  bar: '.wx-bar',
  taskBar: '.wx-bar.wx-task',
  milestone: '.wx-bar.wx-milestone',
  link: '.wx-links .wx-line',
  gridRow: '.wx-grid .wx-data .wx-row',
  scrollContainerY: '.wx-gantt',
  scrollContainerX: '.wx-chart',
  scaleCell: '.wx-scale .wx-cell',
};

import { screen } from '@testing-library/react';
import { expect, test } from 'vitest';
import workItemTypesKt from '../../../../app/src/main/kotlin/org/protrack/workitem/WorkItemTypes.kt?raw';
import { renderWithI18n } from '../../test/renderWithI18n';
import { TYPE_ICONS, TypeIcon } from './icons';

function serverIcons(): string[] {
  const block = /val ICONS: Set<String> =\s*setOf\(([^)]*)\)/.exec(workItemTypesKt)?.[1] ?? '';
  return Array.from(block.matchAll(/"([^"]+)"/g), (match) => match[1] ?? '');
}

test('die Oberfläche kennt genau die Icons des Servers', () => {
  expect(serverIcons().length).toBeGreaterThan(0);
  expect(TYPE_ICONS.map((icon) => icon.key).sort()).toEqual(serverIcons().sort());
});

test('jedes Icon hat ein eigenes Bild und eine eigene Textalternative', async () => {
  await renderWithI18n(
    <>
      {TYPE_ICONS.map((icon) => (
        <TypeIcon key={icon.key} icon={icon.key} />
      ))}
    </>,
  );
  const images = screen.getAllByRole('img');
  expect(images).toHaveLength(TYPE_ICONS.length);
  expect(new Set(images.map((i) => i.getAttribute('aria-label'))).size).toBe(TYPE_ICONS.length);
  expect(new Set(images.map((i) => i.innerHTML)).size).toBe(TYPE_ICONS.length);
});

test('neben sichtbarem Text ist das Icon für Vorlesegeräte ausgeblendet', async () => {
  await renderWithI18n(<TypeIcon icon="bug" decorative />);
  expect(screen.queryByRole('img')).toBeNull();
});

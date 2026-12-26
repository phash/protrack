import { expect, test } from 'vitest';
import { initI18n, NAMESPACES } from './index';

test('initI18n liefert eine deutsche Instanz mit allen Namensräumen', async () => {
  const i18n = await initI18n('de');
  expect(i18n.language).toBe('de');
  expect(NAMESPACES).toEqual([
    'common',
    'gantt',
    'auth',
    'errors',
    'admin',
    'project',
    'workitem',
    'workflow',
    'search',
    'token',
  ]);
  expect(i18n.t('common:app.title')).toBe('ProTrack');
  expect(i18n.t('gantt:chart.label')).toBe('Projektplan');
});

test('jeder Aufruf liefert eine eigene Instanz', async () => {
  expect(await initI18n('de')).not.toBe(await initI18n('de'));
});

test('ein fehlender Schlüssel wirft und fällt nicht still auf den Schlüsseltext zurück', async () => {
  const i18n = await initI18n('de');
  expect(() => i18n.t('common:app.doesNotExist' as never)).toThrow(
    'missing translation key: common:app.doesNotExist',
  );
  expect(() => i18n.t('gantt:app.title' as never)).toThrow(
    'missing translation key: gantt:app.title',
  );
});

test('unbekannter Schlüssel ist ein Typfehler', async () => {
  const i18n = await initI18n('de');
  // @ts-expect-error Schlüssel steht nicht im Katalog
  expect(() => i18n.t('common:app.titel')).toThrow();
});

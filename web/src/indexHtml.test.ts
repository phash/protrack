import indexHtml from '../index.html?raw';

import { expect, test } from 'vitest';

test('index.html sendet keinen Referrer (Token steht im Pfad von /passwort-setzen/:token)', () => {
  const html = indexHtml;
  expect(html).toMatch(/<meta\s+name="referrer"\s+content="no-referrer"\s*\/?>/);
});

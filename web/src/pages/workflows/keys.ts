const SPELLED_OUT: Record<string, string> = { ä: 'ae', ö: 'oe', ü: 'ue', ß: 'ss' };

function keyOf(
  name: string,
  fallback: string,
  separator: '_' | '-',
  length: { min: number; max: number },
  taken: ReadonlySet<string>,
): string {
  const slug = name
    .normalize('NFC')
    .toLowerCase()
    .replace(/[äöüß]/g, (letter) => SPELLED_OUT[letter] ?? letter)
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .replace(/[^a-z0-9]+/g, ' ')
    .trim()
    .replaceAll(' ', separator);
  const isValid = /^[a-z]/.test(slug) && slug.length >= length.min;
  const base = isValid ? slug : slug === '' ? fallback : `${fallback}${separator}${slug}`;
  for (let number = 1; ; number++) {
    const suffix = number === 1 ? '' : `${separator}${number}`;
    const start = base.slice(0, length.max - suffix.length);
    const key = (start.endsWith(separator) ? start.slice(0, -1) : start) + suffix;
    if (!taken.has(key)) return key;
  }
}

/** Freier Schlüssel eines Status oder Übergangs aus seinem Namen; [fallback] steht für Namen ohne brauchbaren Buchstaben. */
export const itemKey = (name: string, fallback: string, taken: ReadonlySet<string>): string =>
  keyOf(name, fallback, '_', { min: 1, max: 40 }, taken);

/** Freier Schlüssel eines Workflows: mit Bindestrich und mindestens zwei Zeichen. */
export const workflowKey = (name: string, taken: ReadonlySet<string>): string =>
  keyOf(name, 'workflow', '-', { min: 2, max: 32 }, taken);

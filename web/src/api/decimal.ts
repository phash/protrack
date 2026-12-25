/**
 * Dezimalzahl als Text. Eine Eingabe geht so Stelle für Stelle an den Server; als `number` würde sie vorher auf 53 Bit
 * gerundet, und der Server könnte zu viele Stellen nicht mehr ablehnen. `text` ist eine gültige JSON-Zahl.
 */
export class Decimal {
  readonly text: string;

  constructor(text: string) {
    this.text = text;
  }
}

/**
 * Liest eine Eingabe mit Komma als Dezimalzeichen; null, wenn sie keine Zahl ist. Ein Punkt gilt nie: `1.000` hieße je nach
 * Schreibweise tausend oder eins.
 */
export function parseDecimal(input: string): Decimal | null {
  const match = /^(-?)0*(\d+)(?:,(\d+))?$/.exec(input.trim());
  if (match === null) return null;
  const [, sign = '', whole = '', fraction] = match;
  return new Decimal(sign + whole + (fraction === undefined ? '' : `.${fraction}`));
}

/** Zahl des Servers (höchstens 15 Stellen, als `number` also genau) in deutscher Schreibweise. */
export function formatDecimal(value: number): string {
  return String(value).replace('.', ',');
}

/** Wie `JSON.stringify`, aber mit [Decimal] als Zahl. */
export function toJson(value: unknown): string {
  if (value instanceof Decimal) return value.text;
  if (Array.isArray(value)) return `[${value.map((item) => toJson(item ?? null)).join(',')}]`;
  if (typeof value === 'object' && value !== null) {
    const entries = Object.entries(value).filter(([, item]) => item !== undefined);
    return `{${entries.map(([name, item]) => `${JSON.stringify(name)}:${toJson(item)}`).join(',')}}`;
  }
  return JSON.stringify(value);
}

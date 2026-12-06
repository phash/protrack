import ts from 'typescript';

export type HardcodedTextRule = 'jsx-text' | 'jsx-expression' | 'jsx-attribute';

export interface HardcodedTextFinding {
  file: string;
  line: number; // 1-basiert
  rule: HardcodedTextRule;
  text: string;
}

export const TEXT_ATTRIBUTES: readonly string[] = [
  'alt',
  'title',
  'placeholder',
  'label',
  'aria-label',
  'aria-description',
  'aria-placeholder',
  'aria-roledescription',
  'aria-valuetext',
];

/** Erzeugte Testdaten, die nie in der Oberfläche als Text erscheinen. */
export const ALLOWED_FILES: readonly string[] = ['/src/gantt/sampleData.ts'];

const LETTER = /\p{L}/u;
const SHOW_TEXT = 4; // NodeFilter.SHOW_TEXT

function normalize(text: string): string {
  return text.replace(/\s+/g, ' ').trim();
}

function lineAt(source: string, position: number): number {
  let line = 1;
  for (let i = 0; i < position && i < source.length; i++) {
    if (source.charCodeAt(i) === 10) line++;
  }
  return line;
}

/**
 * Literale mit Text in einem Ausdruck, einschließlich der Zweige von ?:, &&, || und ??,
 * der Teile einer Verkettung mit + und der Einschübe eines Templates. Funktionsargumente
 * bleiben ausgenommen (Übersetzungsschlüssel).
 */
function literalsWithText(expression: ts.Expression): ts.Expression[] {
  if (ts.isStringLiteral(expression) || ts.isNoSubstitutionTemplateLiteral(expression)) {
    return LETTER.test(expression.text) ? [expression] : [];
  }
  if (ts.isTemplateExpression(expression)) {
    const literalText =
      expression.head.text + expression.templateSpans.map((span) => span.literal.text).join('');
    if (LETTER.test(literalText)) return [expression];
    return expression.templateSpans.flatMap((span) => literalsWithText(span.expression));
  }
  if (ts.isParenthesizedExpression(expression)) {
    return literalsWithText(expression.expression);
  }
  if (ts.isConditionalExpression(expression)) {
    return [...literalsWithText(expression.whenTrue), ...literalsWithText(expression.whenFalse)];
  }
  if (ts.isBinaryExpression(expression)) {
    const operator = expression.operatorToken.kind;
    if (
      operator === ts.SyntaxKind.AmpersandAmpersandToken ||
      operator === ts.SyntaxKind.BarBarToken ||
      operator === ts.SyntaxKind.QuestionQuestionToken ||
      operator === ts.SyntaxKind.PlusToken
    ) {
      return [...literalsWithText(expression.left), ...literalsWithText(expression.right)];
    }
  }
  return [];
}

function literalText(sourceFile: ts.SourceFile, literal: ts.Expression): string {
  if (ts.isStringLiteral(literal) || ts.isNoSubstitutionTemplateLiteral(literal)) {
    return normalize(literal.text);
  }
  return normalize(literal.getText(sourceFile).slice(1, -1));
}

export function findHardcodedText(file: string, source: string): HardcodedTextFinding[] {
  const sourceFile = ts.createSourceFile(
    file,
    source,
    ts.ScriptTarget.Latest,
    true,
    ts.ScriptKind.TSX,
  );
  const findings: HardcodedTextFinding[] = [];
  const line = (position: number): number =>
    sourceFile.getLineAndCharacterOfPosition(position).line + 1;
  const reportLiterals = (expression: ts.Expression, rule: HardcodedTextRule): void => {
    for (const literal of literalsWithText(expression)) {
      findings.push({
        file,
        line: line(literal.getStart(sourceFile)),
        rule,
        text: literalText(sourceFile, literal),
      });
    }
  };

  const visit = (node: ts.Node): void => {
    if (ts.isJsxText(node)) {
      if (!node.containsOnlyTriviaWhiteSpaces && LETTER.test(node.text)) {
        const leading = node.text.length - node.text.trimStart().length;
        findings.push({
          file,
          line: line(node.pos + leading),
          rule: 'jsx-text',
          text: normalize(node.text),
        });
      }
    } else if (
      ts.isJsxExpression(node) &&
      node.expression !== undefined &&
      (ts.isJsxElement(node.parent) || ts.isJsxFragment(node.parent))
    ) {
      reportLiterals(node.expression, 'jsx-expression');
    } else if (
      ts.isJsxAttribute(node) &&
      TEXT_ATTRIBUTES.includes(node.name.getText(sourceFile)) &&
      node.initializer !== undefined
    ) {
      const initializer = node.initializer;
      if (ts.isStringLiteral(initializer)) {
        reportLiterals(initializer, 'jsx-attribute');
      } else if (ts.isJsxExpression(initializer) && initializer.expression !== undefined) {
        reportLiterals(initializer.expression, 'jsx-attribute');
      }
      return;
    }
    ts.forEachChild(node, visit);
  };
  visit(sourceFile);
  return findings;
}

export function findHardcodedTextInHtml(file: string, html: string): HardcodedTextFinding[] {
  const document = new DOMParser().parseFromString(html, 'text/html');
  const findings: HardcodedTextFinding[] = [];
  const report = (rule: HardcodedTextRule, raw: string): void => {
    const text = normalize(raw);
    if (LETTER.test(text)) {
      findings.push({ file, line: lineAt(html, Math.max(0, html.indexOf(text))), rule, text });
    }
  };

  report('jsx-text', document.querySelector('title')?.textContent ?? '');
  const walker = document.createTreeWalker(document.body, SHOW_TEXT);
  for (let node = walker.nextNode(); node !== null; node = walker.nextNode()) {
    const parent = node.parentElement?.tagName.toLowerCase();
    if (parent !== 'script' && parent !== 'style') {
      report('jsx-text', node.textContent ?? '');
    }
  }
  for (const element of Array.from(document.querySelectorAll('*'))) {
    for (const attribute of TEXT_ATTRIBUTES) {
      const value = element.getAttribute(attribute);
      if (value !== null) report('jsx-attribute', value);
    }
  }
  return findings;
}

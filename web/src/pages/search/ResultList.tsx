import { useId, useLayoutEffect, useRef, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { ApiError } from '../../api/client';
import { pathOf, useQueryErrorText } from './searchText';
import type { Search } from './useSearch';

/** Ganze Zahl mit geschütztem Leerzeichen je Tausend, wie „10 000“. */
const grouped = (value: number): string => String(value).replace(/\B(?=(\d{3})+$)/g, '\u00a0');

/** Trefferliste, nur zu lesen. */
export function ResultList(props: {
  search: Search;
  /** Was über die Reihenfolge zu sagen ist; null, wenn sie gewählt ist. */
  order: string | null;
  /** Name der Bedingung oder Stelle, zu der ein Fehler gehört; null ohne eine. */
  placeOf(error: unknown): string | null;
  /** Sucht dieselbe Abfrage noch einmal von vorn. */
  onRetry(): void;
}): JSX.Element {
  const { t } = useTranslation(['search']);
  const errorText = useQueryErrorText();
  const headingId = useId();
  const { results, isSearching, loadMore } = props.search;
  const heading = useRef<HTMLHeadingElement>(null);
  const table = useRef<HTMLDivElement>(null);

  // „Weitere laden“ verschwindet mit der letzten Seite; der Fokus geht dann auf die Liste statt verloren.
  const hasAskedMore = useRef(false);
  useLayoutEffect(() => {
    if (!hasAskedMore.current || results?.isLoadingMore === true) return;
    hasAskedMore.current = false;
    if (document.activeElement === document.body) table.current?.focus();
  }, [results]);

  function status(): string | null {
    if (isSearching) return t('search:results.searching');
    if (results === null || results.error !== undefined) return null;
    const { count, rows, next } = results;
    if (rows.length === 0) return t('search:results.none');
    const shown = grouped(rows.length);
    const total = grouped(count?.value ?? rows.length);
    if (count?.more === true) return t('search:results.moreThan', { total, shown });
    return next === null
      ? t('search:results.all', { total: grouped(Math.max(count?.value ?? 0, rows.length)) })
      : t('search:results.shown', { total, shown });
  }

  /** Der Knopf verschwindet mit dem Fehler; der Fokus wartet an der Überschrift auf das Ergebnis. */
  function retry(): void {
    heading.current?.focus();
    props.onRetry();
  }

  function message(error: unknown): string {
    const place = props.placeOf(error);
    const text = errorText(error);
    return place === null ? text : t('search:results.errorAt', { place, text });
  }

  const error = results?.error;
  const moreError = results?.moreError;
  const mustRestart = moreError instanceof ApiError && moreError.key === 'query.cursorInvalid';
  return (
    <section aria-labelledby={headingId}>
      <h3 id={headingId} ref={heading} tabIndex={-1}>
        {t('search:results.title')}
      </h3>
      {/* Immer da: Manche Screenreader sagen einen Bereich nicht an, der erst mit seinem Text entsteht. */}
      <p role="status" data-testid="result-status">
        {status()}
      </p>
      {error !== undefined && (
        <>
          <p role="alert">{message(error)}</p>
          {/* Ein Fehler im Filter bliebe derselbe; ihn behebt nur eine Änderung. */}
          {pathOf(error) === null && (
            <p>
              <button type="button" onClick={retry}>
                {t('search:page.retry')}
              </button>
            </p>
          )}
        </>
      )}
      {props.order !== null && results !== null && results.rows.length > 0 && <p>{props.order}</p>}
      {results !== null && results.rows.length > 0 && (
        <div
          ref={table}
          className="search-table"
          role="region"
          aria-label={t('search:results.table')}
          tabIndex={0}
        >
          <table>
            <thead>
              <tr>
                <th scope="col">{t('search:results.ticket')}</th>
                <th scope="col">{t('search:fields.title')}</th>
                <th scope="col">{t('search:fields.type')}</th>
                <th scope="col">{t('search:fields.status')}</th>
                <th scope="col">{t('search:fields.priority')}</th>
                <th scope="col">{t('search:fields.owner')}</th>
                <th scope="col">{t('search:fields.parent')}</th>
              </tr>
            </thead>
            <tbody>
              {results.rows.map((row) => (
                <tr key={row.id}>
                  <th scope="row">{`${row.projectKey}-${row.number}`}</th>
                  <td>{row.title}</td>
                  <td>{row.type.name}</td>
                  <td>{row.status.name}</td>
                  <td>{row.priority}</td>
                  <td>{row.owner?.displayName}</td>
                  <td>{row.parent !== null && `${row.projectKey}-${row.parent.number}`}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {moreError !== undefined && <p role="alert">{errorText(moreError)}</p>}
      {results !== null && results.next !== null && (
        <p>
          {mustRestart ? (
            <button type="button" onClick={retry}>
              {t('search:results.restart')}
            </button>
          ) : (
            <button
              type="button"
              aria-disabled={results.isLoadingMore}
              onClick={() => {
                hasAskedMore.current = true;
                loadMore();
              }}
            >
              {results.isLoadingMore ? t('search:results.loadingMore') : t('search:results.more')}
            </button>
          )}
        </p>
      )}
    </section>
  );
}

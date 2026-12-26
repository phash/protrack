import {
  useCallback,
  useEffect,
  useId,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  type JSX,
} from 'react';
import { useTranslation } from 'react-i18next';
import { Link, useLocation, useNavigate, useParams, type Location } from 'react-router';
import { toJson } from '../../api/decimal';
import { ApiError } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import { fieldInputId, FilterBuilder, rowNumber, type Issue } from './FilterBuilder';
import {
  check,
  emptyDraft,
  isGroup,
  keyAt,
  MAX_SORTS,
  ME,
  newRow,
  newSort,
  readDraft,
  rowsOf,
  TEXT_KEY,
  writeDraft,
  type Draft,
  type Paths,
  type People,
  type Row,
  type SortRow,
} from './filterModel';
import {
  MAX_PEOPLE,
  queryApi,
  type Person,
  type QueryApi,
  type QueryField,
  type SearchRow,
} from './queryApi';
import { filterText, readAddress, writeAddress, type Filter } from './queryUrl';
import { ResultList } from './ResultList';
import { pathOf, useQueryErrorText } from './searchText';
import { useSearch } from './useSearch';

/** Suche über alle sichtbaren Projekte oder in einem. */
export function SearchPage(): JSX.Element {
  const { key } = useParams();
  // `key` setzt beim Wechsel des Projekts den gesamten Zustand zurück.
  return <Search key={key ?? ''} projectKey={key ?? null} />;
}

function Search({ projectKey }: { projectKey: string | null }): JSX.Element {
  const { t } = useTranslation(['search', 'project']);
  const errorText = useErrorText();
  const api = useMemo(() => queryApi(projectKey), [projectKey]);
  const [attempt, setAttempt] = useState(0);
  const [fields, setFields] = useState<QueryField[] | null>(null);
  const [failed, setFailed] = useState<{ attempt: number; error: unknown } | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    api
      .fields(signal)
      .then((loaded) => {
        if (!signal.aborted) setFields(loaded);
      })
      .catch((error: unknown) => {
        if (!signal.aborted) setFailed({ attempt, error });
      });
    return () => controller.abort();
  }, [api, attempt]);

  const error = failed?.attempt === attempt ? failed.error : undefined;
  return (
    <section className="search">
      <h2>
        {projectKey === null
          ? t('search:page.title')
          : t('search:page.titleFor', { key: projectKey })}
      </h2>
      <p>
        {projectKey === null ? (
          <Link to="/konto">{t('project:common.back')}</Link>
        ) : (
          <>
            <Link to="/projekte">{t('project:settings.backToProjects')}</Link>{' '}
            <Link to="/suche">{t('search:page.allProjects')}</Link>
          </>
        )}
      </p>
      {fields !== null ? (
        <SearchForm api={api} fields={fields} projectKey={projectKey} />
      ) : error === undefined ? (
        <p role="status">{t('project:common.loading')}</p>
      ) : (
        <>
          <p role="alert">{errorText(error)}</p>
          {!(error instanceof ApiError && error.status === 404) && (
            <p>
              <button type="button" onClick={() => setAttempt(attempt + 1)}>
                {t('search:page.retry')}
              </button>
            </p>
          )}
        </>
      )}
    </section>
  );
}

const UNKNOWN_PEOPLE: People = { names: {}, complete: null };

/** Filter, mit dem gesucht wird, und der Entwurf, aus dem er stammt. */
interface Sent {
  text: string;
  /** null: Die Adresse ist nicht lesbar oder der Filter so nicht ausführbar; dann wird nicht gesucht. */
  filter: Filter | null;
  paths: Paths;
  draft: Draft;
}

interface View {
  /** Eintrag des Verlaufs, zu dem alles hier gehört. */
  entry: string;
  sent: Sent;
  draft: Draft;
  isUnreadable: boolean;
  /** „Suchen“ ist an einer Bedingung gescheitert, die noch dasteht wie zuvor. */
  isRefused: boolean;
}

/** Kennung des Eintrags im Verlauf; die Adresse gehört dazu, weil von Hand geänderte Einträge denselben Schlüssel tragen. */
const entryOf = ({ key, hash }: Location): string => `${key} ${hash}`;

/** Ob der Entwurf so nicht gesucht werden kann. Unbekannte Konten sperren nie, deshalb genügt hier [UNKNOWN_PEOPLE]. */
const isBlocked = (draft: Draft, fields: QueryField[]): boolean =>
  rowsOf(draft).some((row) => check(row, fields, UNKNOWN_PEOPLE)?.blocks === true);

function openEntry(location: Location, fields: QueryField[]): View {
  const { text, filter } = readAddress(location);
  const entry = entryOf(location);
  if (filter === null) {
    const draft = emptyDraft();
    return {
      entry,
      draft,
      sent: { text, filter, paths: [], draft },
      isUnreadable: true,
      isRefused: false,
    };
  }
  const { draft, paths } = readDraft(filter, fields);
  // Gesucht wird mit dem Filter, wie er in der Adresse steht, nicht mit dem, was der Baukasten daraus machte.
  const sent = { text, filter: isBlocked(draft, fields) ? null : filter, paths, draft };
  return { entry, draft, sent, isUnreadable: false, isRefused: false };
}

/** Schnellfilter als Bedingungen, wie sie auch im Baukasten entstehen. */
const QUICK = {
  mine: { field: 'owner', op: 'in', input: { kind: 'people', ids: [ME] } },
  open: { field: 'statusCategory', op: 'in', input: { kind: 'ids', ids: ['open'] } },
  agents: {
    field: 'changed',
    op: 'matches',
    input: { kind: 'change', by: 'agent', principal: null, from: '', to: '' },
  },
} as const satisfies Record<string, Pick<Row, 'field' | 'op'> & { input: object }>;

type QuickName = keyof typeof QUICK;

function isQuick(row: Row, name: QuickName): boolean {
  const { field, op, input } = QUICK[name];
  return row.field === field && row.op === op && toJson(row.input) === toJson(input);
}

function quickRow(name: QuickName): Row {
  const quick = QUICK[name];
  const input: Row['input'] =
    'ids' in quick.input ? { ...quick.input, ids: [...quick.input.ids] } : quick.input;
  return { ...newRow(), field: quick.field, op: quick.op, input };
}

const checkedRow = (row: Row): Row => (row.checked ? row : { ...row, checked: true });

function SearchForm(props: {
  api: QueryApi;
  fields: QueryField[];
  projectKey: string | null;
}): JSX.Element {
  const { t } = useTranslation(['search']);
  const queryErrorText = useQueryErrorText();
  const { api, fields, projectKey } = props;
  const id = useId();
  const location = useLocation();
  const navigate = useNavigate();

  const [view, setView] = useState(() => openEntry(location, fields));
  /** Eigene Suche, deren Eintrag im Verlauf noch entsteht. */
  const [pending, setPending] = useState<Sent | null>(null);
  const entry = entryOf(location);
  if (view.entry !== entry) {
    // Zum eigenen Eintrag gehört der Entwurf, wie er dasteht; sonst verlören die Zeilen den Fokus.
    const isOwn = pending !== null && pending.text === readAddress(location).text;
    setView(
      isOwn
        ? { entry, sent: pending, draft: view.draft, isUnreadable: false, isRefused: false }
        : openEntry(location, fields),
    );
    setPending(null);
  }

  const { draft, sent } = view;
  const [retries, setRetries] = useState(0);
  const [people, setPeople] = useState(UNKNOWN_PEOPLE);
  const [tickets, setTickets] = useState<Record<string, string>>({});

  const learnRows = useCallback((rows: SearchRow[]) => {
    const owners = rows.flatMap(({ owner }) => (owner === null ? [] : [owner]));
    setPeople((old) => ({ ...old, names: withNames(old.names, owners) }));
    setTickets((old) => {
      const known = { ...old };
      for (const { projectKey: key, id: own, number, title, parent } of rows) {
        known[own] = `${key}-${number} ${title}`;
        if (parent !== null) known[parent.id] ??= `${key}-${parent.number}`;
      }
      return known;
    });
  }, []);
  const search = useSearch(api, sent.filter, `${view.entry} ${retries}`, learnRows);

  /** Die Liste ohne Suchtext brauchen alle Zeilen mit Konten; sie wird einmal geladen. */
  const everyone = useRef<Promise<Person[]> | null>(null);
  const loadPeople = useCallback(
    async (text: string, signal: AbortSignal) => {
      let request: Promise<Person[]>;
      if (text === '') {
        request = everyone.current ??= api.people('', new AbortController().signal);
      } else {
        request = api.people(text, signal);
      }
      try {
        const found = await request;
        setPeople((old) => ({
          names: withNames(old.names, found),
          complete: text === '' ? found.length < MAX_PEOPLE : old.complete,
        }));
        return found;
      } catch (error) {
        if (everyone.current === request) everyone.current = null;
        throw error;
      }
    },
    [api],
  );

  const focusTarget = useRef<string | null>(null);
  useLayoutEffect(() => {
    if (focusTarget.current === null) return;
    document.getElementById(focusTarget.current)?.focus();
    focusTarget.current = null;
  }, [view]);

  function edit(next: Draft): void {
    setView({ ...view, draft: next, isRefused: false });
  }

  function submit(from: Draft): void {
    const next: Draft = {
      ...from,
      items: from.items.map((item) =>
        isGroup(item) ? { ...item, rows: item.rows.map(checkedRow) } : checkedRow(item),
      ),
    };
    const wrong = rowsOf(next).find((row) => check(row, fields, people)?.blocks === true);
    setView({ ...view, draft: next, isRefused: wrong !== undefined });
    if (wrong !== undefined) {
      focusTarget.current = fieldInputId(id, wrong.key);
      return;
    }
    const { filter, paths } = writeDraft(next, fields);
    const text = filterText(filter);
    const { hash, state } = writeAddress(text);
    setPending({ text, filter, paths, draft: next });
    void navigate(
      { pathname: location.pathname, search: location.search, hash },
      // Dieselbe Suche noch einmal ist kein neuer Schritt im Verlauf.
      { state, replace: text === sent.text },
    );
  }

  const searchError = search.results?.error;
  const errorPath = pathOf(searchError);
  const errorKey = errorPath === null ? null : keyAt(sent.paths, errorPath);
  /** Der Fehler des Servers gilt, bis sich seine Zeile ändert. */
  const remoteText = (key: number, isUnchanged: boolean): string | null =>
    errorKey === key && isUnchanged ? queryErrorText(searchError) : null;

  function issueOf(row: Row): Issue | null {
    const found = check(row, fields, people);
    const isPending =
      found !== null && ['chooseField', 'missing', 'ticketMissing'].includes(found.code);
    const local = found !== null && (!isPending || row.checked) ? found : null;
    if (local?.blocks !== true) {
      const text = remoteText(row.key, rowsOf(sent.draft).includes(row));
      if (text !== null) return { text, blocks: true };
    }
    return local === null ? null : { text: t(`search:issues.${local.code}`), blocks: local.blocks };
  }

  function placeOf(error: unknown): string | null {
    const path = pathOf(error);
    if (path === null) return null;
    if (errorKey === null) return path === '' ? null : path;
    if (errorKey === TEXT_KEY) return t('search:text.label');
    const sort = sent.draft.sort.findIndex((row) => row.key === errorKey);
    if (sort !== -1) return t('search:sort.row', { number: sort + 1 });
    // Gelöscht oder verschoben zählt die Nummer von jetzt.
    const number = rowNumber(draft, errorKey);
    return number === null ? null : t('search:builder.row', { number });
  }

  const textIssue = remoteText(TEXT_KEY, draft.text === sent.draft.text);
  const isLocked = draft.combine === 'or' && draft.items.length > 0;
  const quickNames: Record<QuickName, string> = {
    mine: t('search:quick.mine'),
    open: t('search:quick.open'),
    agents: t('search:quick.agents'),
  };

  function toggleQuick(name: QuickName): void {
    if (isLocked) return;
    const kept = draft.items.filter((item) => isGroup(item) || !isQuick(item, name));
    const items = kept.length < draft.items.length ? kept : [...draft.items, quickRow(name)];
    submit({ ...draft, items });
  }

  return (
    <>
      <form
        role="search"
        onSubmit={(event) => {
          event.preventDefault();
          submit(draft);
        }}
      >
        {view.isUnreadable && <p role="alert">{t('search:page.unreadable')}</p>}
        {draft.tree !== null ? (
          <section aria-labelledby={`${id}-tree`}>
            <h3 id={`${id}-tree`}>{t('search:builder.treeTitle')}</h3>
            <p>{t('search:builder.treeHint')}</p>
            <pre>{toJson(draft.tree)}</pre>
          </section>
        ) : (
          <>
            <p>
              <label>
                {t('search:text.label')}{' '}
                <input
                  id={`${id}-text`}
                  type="search"
                  autoComplete="off"
                  aria-invalid={textIssue !== null || undefined}
                  aria-describedby={`${textIssue === null ? '' : `${id}-text-issue `}${id}-text-hint`}
                  value={draft.text}
                  onChange={(e) => edit({ ...draft, text: e.target.value })}
                />
              </label>
            </p>
            {textIssue !== null && (
              <p id={`${id}-text-issue`} className="search-issue">
                {textIssue}
              </p>
            )}
            <ul id={`${id}-text-hint`}>
              <li>{t('search:text.hintWords')}</li>
              <li>{t('search:text.hintPhrase')}</li>
              <li>{t('search:text.hintExclude')}</li>
              <li>{t('search:text.hintAddress')}</li>
            </ul>
            <div className="search-quick" role="group" aria-label={t('search:quick.title')}>
              {(Object.keys(QUICK) as QuickName[]).map((name) => (
                <button
                  key={name}
                  type="button"
                  aria-pressed={draft.items.some((item) => !isGroup(item) && isQuick(item, name))}
                  aria-disabled={isLocked || undefined}
                  aria-describedby={isLocked ? `${id}-quick` : undefined}
                  onClick={() => toggleQuick(name)}
                >
                  {quickNames[name]}
                </button>
              ))}
              {isLocked && <small id={`${id}-quick`}>{t('search:quick.locked')}</small>}
            </div>
            <FilterBuilder
              id={id}
              draft={draft}
              fields={fields}
              issueOf={issueOf}
              context={{
                projectKey,
                people,
                loadPeople,
                tickets,
                learnTicket: (ticketId, name) =>
                  setTickets((old) => ({ ...old, [ticketId]: name })),
              }}
              onChange={edit}
            />
          </>
        )}
        <SortEditor
          id={id}
          sort={draft.sort}
          issueOf={(row) => remoteText(row.key, sent.draft.sort.includes(row))}
          onChange={(sort) => edit({ ...draft, sort })}
        />
        <p>
          <button type="submit">{t('search:page.submit')}</button>{' '}
          <button
            type="button"
            onClick={() => {
              submit(emptyDraft());
              focusTarget.current = `${id}-text`;
            }}
          >
            {t('search:page.reset')}
          </button>
        </p>
        {(view.isRefused ||
          (sent.filter === null && !view.isUnreadable && draft === sent.draft)) && (
          <p role="alert">{t('search:page.blocked')}</p>
        )}
        {readAddress(location).inHistory && <p>{t('search:page.inHistory')}</p>}
        {sent.filter !== null && draft !== sent.draft && <p>{t('search:page.changed')}</p>}
      </form>
      <ResultList search={search} placeOf={placeOf} onRetry={() => setRetries(retries + 1)} />
    </>
  );
}

const withNames = (names: People['names'], found: Person[]): People['names'] => ({
  ...names,
  ...Object.fromEntries(found.map((person) => [person.id, person.displayName])),
});

const SORTS = ['title', 'number', 'priority', 'statusCategory'] as const;

function SortEditor(props: {
  id: string;
  sort: SortRow[];
  issueOf(row: SortRow): string | null;
  onChange(sort: SortRow[]): void;
}): JSX.Element {
  const { t } = useTranslation(['search', 'project']);
  const { id, sort, onChange } = props;
  const focusTarget = useRef<string | null>(null);
  useLayoutEffect(() => {
    if (focusTarget.current === null) return;
    document.getElementById(focusTarget.current)?.focus();
    focusTarget.current = null;
  }, [sort]);
  const inputId = (row: SortRow): string => `${id}-sort-${row.key}`;
  const change = (next: SortRow): void =>
    onChange(sort.map((row) => (row.key === next.key ? next : row)));

  return (
    <fieldset>
      <legend>{t('search:sort.title')}</legend>
      {sort.length === 0 && <p>{t('search:sort.default')}</p>}
      {sort.map((row, i) => {
        const name = t('search:sort.row', { number: i + 1 });
        const issue = props.issueOf(row);
        const isKnown = row.field === 'relevance' || SORTS.some((field) => field === row.field);
        return (
          <fieldset key={row.key}>
            <legend>{name}</legend>
            <label>
              {t('search:sort.field')}{' '}
              <select
                id={inputId(row)}
                aria-invalid={issue !== null || undefined}
                aria-describedby={issue === null ? undefined : `${inputId(row)}-issue`}
                value={row.field}
                onChange={(e) => {
                  const field = e.target.value;
                  change({ ...row, field, direction: field === 'relevance' ? 'desc' : 'asc' });
                }}
              >
                {!isKnown && <option value={row.field}>{t('search:sort.unknown')}</option>}
                {SORTS.map((field) => (
                  <option key={field} value={field}>
                    {t(`search:fields.${field}`)}
                  </option>
                ))}
                <option value="relevance">{t('search:sort.relevance')}</option>
              </select>
            </label>{' '}
            {row.field === 'relevance' && row.direction === 'desc' ? (
              <small>{t('search:sort.relevanceHint')}</small>
            ) : (
              <label>
                {t('search:sort.direction')}{' '}
                <select
                  value={row.direction}
                  onChange={(e) => change({ ...row, direction: e.target.value as 'asc' | 'desc' })}
                >
                  <option value="asc">{t('search:sort.asc')}</option>
                  <option value="desc">{t('search:sort.desc')}</option>
                </select>
              </label>
            )}{' '}
            <button
              type="button"
              aria-label={t('project:common.forName', { action: t('search:builder.remove'), name })}
              onClick={() => {
                const neighbour = sort[i + 1] ?? sort[i - 1];
                focusTarget.current =
                  neighbour === undefined ? `${id}-sort-add` : inputId(neighbour);
                onChange(sort.filter((other) => other !== row));
              }}
            >
              {t('search:builder.remove')}
            </button>
            {issue !== null && (
              <p id={`${inputId(row)}-issue`} className="search-issue">
                {issue}
              </p>
            )}
          </fieldset>
        );
      })}
      {sort.length < MAX_SORTS && (
        <button
          id={`${id}-sort-add`}
          type="button"
          onClick={() => {
            const used = sort.map((row) => row.field);
            const field = SORTS.find((free) => !used.includes(free)) ?? 'title';
            const row = { ...newSort(), field };
            focusTarget.current = inputId(row);
            onChange([...sort, row]);
          }}
        >
          {t('search:sort.add')}
        </button>
      )}
    </fieldset>
  );
}

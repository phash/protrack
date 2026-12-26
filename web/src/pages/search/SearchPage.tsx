import {
  useCallback,
  useEffect,
  useEffectEvent,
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
  changeRow,
  check,
  emptyDraft,
  isGroup,
  keyAt,
  isTooLarge,
  ME,
  newRow,
  newSort,
  readDraft,
  rowsOf,
  TEXT_KEY,
  withAutoSort,
  writeDraft,
  type Draft,
  type Paths,
  type People,
  type ProblemCode,
  type Row,
  type SortRow,
} from './filterModel';
import {
  findTicket,
  MAX_PEOPLE,
  queryApi,
  type Person,
  type QueryApi,
  type QueryField,
  type SearchRow,
} from './queryApi';
import { filterText, MAX_SORTS, readAddress, writeAddress, type Filter } from './queryUrl';
import { ResultList } from './ResultList';
import { SearchBoundary } from './SearchBoundary';
import { pathOf, useQueryErrorText } from './searchText';
import { useSearch } from './useSearch';

/** Suche über alle sichtbaren Projekte oder in einem. */
export function SearchPage(): JSX.Element {
  const { t } = useTranslation(['search', 'project']);
  const { key } = useParams();
  const heading = useRef<HTMLHeadingElement>(null);
  return (
    <section className="search">
      <h2 ref={heading} tabIndex={-1}>
        {key === undefined ? t('search:page.title') : t('search:page.titleFor', { key })}
      </h2>
      <p>
        {key === undefined ? (
          <Link to="/konto">{t('project:common.back')}</Link>
        ) : (
          <>
            <Link to="/projekte">{t('project:settings.backToProjects')}</Link>{' '}
            <Link to="/suche">{t('search:page.allProjects')}</Link>
          </>
        )}
      </p>
      {/* `key` setzt beim Wechsel des Projekts den gesamten Zustand zurück. */}
      <SearchBoundary key={key ?? ''} onDiscard={() => heading.current?.focus()}>
        <Search projectKey={key ?? null} />
      </SearchBoundary>
    </section>
  );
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
    <>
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
    </>
  );
}

const UNKNOWN_PEOPLE: People = { names: new Map(), complete: null };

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
  /** Woran „Suchen“ gescheitert ist, bis sich etwas ändert: an einer Bedingung oder an ihrer Zahl. */
  refusal: 'row' | 'size' | null;
  /** „Suchen“ wartet, bis die eingetippten Ticketnummern nachgeschlagen sind. */
  isWaiting: boolean;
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
      refusal: null,
      isWaiting: false,
    };
  }
  const { draft, paths } = readDraft(filter, fields);
  // Gesucht wird mit dem Filter, wie er in der Adresse steht, nicht mit dem, was der Baukasten daraus machte.
  const sent = { text, filter: isBlocked(draft, fields) ? null : filter, paths, draft };
  return { entry, draft, sent, isUnreadable: false, refusal: null, isWaiting: false };
}

/** Schnellfilter als Bedingungen, wie sie auch im Baukasten entstehen. */
const QUICK = {
  mine: { field: 'owner', op: 'in', input: { kind: 'people', ids: [ME] } },
  unfinished: {
    field: 'statusCategory',
    op: 'in',
    input: { kind: 'ids', ids: ['open', 'in_progress'] },
  },
  agents: {
    field: 'changed',
    op: 'matches',
    input: { kind: 'change', by: 'agent', principal: null, from: '', to: '' },
  },
} as const satisfies Record<string, Pick<Row, 'field' | 'op'> & { input: object }>;

type QuickName = keyof typeof QUICK;

function isQuick(row: Row, name: QuickName): boolean {
  const { field, op, input } = QUICK[name];
  if (row.field !== field || row.op !== op) return false;
  // Beim Ankreuzen entsteht jede Reihenfolge.
  const sorted = (given: object): object =>
    'ids' in given && Array.isArray(given.ids) ? { ...given, ids: given.ids.toSorted() } : given;
  return toJson(sorted(row.input)) === toJson(sorted(input));
}

function quickRow(name: QuickName): Row {
  const quick = QUICK[name];
  const input: Row['input'] =
    'ids' in quick.input ? { ...quick.input, ids: [...quick.input.ids] } : quick.input;
  return { ...newRow(), field: quick.field, op: quick.op, input };
}

const failureOf = ({ input }: Row): string | null =>
  input.kind === 'ticket' ? input.failure : null;

/** Eine Ticketnummer ist eingetippt, aber nicht übernommen. */
const isTyped = ({ input }: Row): boolean => input.kind === 'ticket' && input.typed.trim() !== '';

const checkedRow = (row: Row): Row => (row.checked ? row : { ...row, checked: true });

function SearchForm(props: {
  api: QueryApi;
  fields: QueryField[];
  projectKey: string | null;
}): JSX.Element {
  const { t } = useTranslation(['search']);
  const errorText = useErrorText();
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
        ? {
            entry,
            sent: pending,
            draft: view.draft,
            isUnreadable: false,
            refusal: null,
            isWaiting: false,
          }
        : openEntry(location, fields),
    );
    setPending(null);
  }

  const { draft, sent } = view;
  const [retries, setRetries] = useState(0);
  const [people, setPeople] = useState(UNKNOWN_PEOPLE);
  const [tickets, setTickets] = useState<ReadonlyMap<string, string>>(new Map());

  const learnRows = useCallback((rows: SearchRow[]) => {
    const owners = rows.flatMap(({ owner }) => (owner === null ? [] : [owner]));
    setPeople((old) => ({ ...old, names: withNames(old.names, owners) }));
    setTickets((old) => {
      const known = new Map(old);
      for (const { projectKey: key, id: own, number, title, parent } of rows) {
        known.set(own, `${key}-${number} ${title}`);
        if (parent !== null && !known.has(parent.id)) {
          known.set(parent.id, `${key}-${parent.number}`);
        }
      }
      return known;
    });
  }, []);
  const request = useMemo(() => sent.filter && withAutoSort(sent.filter), [sent.filter]);
  const search = useSearch(api, request, `${view.entry} ${retries}`, learnRows);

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

  /** Ändert den jetzigen Entwurf. Eine wartende Suche entfällt: Sie nähme eine halbe Eingabe mit. */
  function edit(change: (draft: Draft) => Draft): void {
    setView((now) => ({ ...now, draft: change(now.draft), refusal: null, isWaiting: false }));
  }

  /** Laufende Nachfragen zu Ticketnummern; „Suchen“ nach „Übernehmen“ fragt nicht noch einmal. */
  const lookups = useRef(new Set<string>());

  /** Übernimmt das Ticket in die Zeile, wie sie bei der Antwort dasteht, sofern dort noch dieselbe Nummer steht. */
  function applyTicket(key: number, typed: string): void {
    const settle = (change: Partial<Row['input'] & { kind: 'ticket' }>): void =>
      setView((now) => ({
        ...now,
        draft: changeRow(now.draft, key, (row) =>
          row.input.kind === 'ticket' && row.input.typed === typed
            ? { ...row, input: { ...row.input, ...change } }
            : row,
        ),
      }));
    const match = /^(?:([A-Z][A-Z0-9]{1,9})-)?0*(\d{1,18})$/.exec(typed.trim().toUpperCase());
    const project = match?.[1] ?? projectKey?.toUpperCase() ?? null;
    const number = match?.[2];
    if (number === undefined || project === null) {
      settle({ failure: t('search:value.ticketInvalid') });
      return;
    }
    // Eltern stehen immer im selben Projekt; ein fremdes fände hier nie etwas.
    if (projectKey !== null && project !== projectKey.toUpperCase()) {
      settle({ failure: t('search:value.ticketOtherProject', { key: projectKey }) });
      return;
    }
    settle({ failure: null });
    const lookup = `${key} ${typed}`;
    if (lookups.current.has(lookup)) return;
    lookups.current.add(lookup);
    findTicket(project, number)
      .then((ticket) => {
        const name = `${project}-${ticket.number} ${ticket.title}`;
        setTickets((old) => new Map(old).set(ticket.id, name));
        settle({ id: ticket.id, typed: '', failure: null });
      })
      .catch((error: unknown) => settle({ failure: errorText(error) }))
      .finally(() => lookups.current.delete(lookup));
  }

  /** Sucht mit [from]; noch nicht übernommene Ticketnummern werden vorher nachgeschlagen. */
  function submit(from: Draft): void {
    const next: Draft = {
      ...from,
      items: from.items.map((item) =>
        isGroup(item) ? { ...item, rows: item.rows.map(checkedRow) } : checkedRow(item),
      ),
    };
    const typed = rowsOf(next).filter(isTyped);
    const isOtherwiseReady = !rowsOf(next).some(
      (row) => !isTyped(row) && check(row, fields, people)?.blocks === true,
    );
    if (typed.length === 0 || !isOtherwiseReady || isTooLarge(next)) {
      start(next);
      return;
    }
    setView((now) => ({ ...now, draft: next, refusal: null, isWaiting: true }));
    for (const { key, input } of typed) {
      if (input.kind === 'ticket') applyTicket(key, input.typed);
    }
  }

  function start(next: Draft): void {
    const blocking = rowsOf(next).filter((row) => check(row, fields, people)?.blocks === true);
    const isLarge = isTooLarge(next);
    // Eine nur eingetippte Ticketnummer ist nicht falsch; sie zählt erst, wenn sonst nichts im Weg steht.
    const wrong =
      blocking.find((row) => !isTyped(row) || failureOf(row) !== null) ??
      (isLarge ? undefined : blocking[0]);
    const refusal = wrong !== undefined ? 'row' : isLarge ? 'size' : null;
    setView((now) => ({ ...now, draft: next, refusal, isWaiting: false }));
    if (wrong !== undefined) focusTarget.current = fieldInputId(id, wrong.key);
    if (refusal !== null) return;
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

  const isLookedUp = !rowsOf(draft).some((row) => isTyped(row) && failureOf(row) === null);
  const resume = useEffectEvent(() => start(draft));
  useEffect(() => {
    if (view.isWaiting && isLookedUp) resume();
  }, [view.isWaiting, isLookedUp]);

  const searchError = search.results?.error;
  const errorPath = pathOf(searchError);
  const errorKey = errorPath === null ? null : keyAt(sent.paths, errorPath);
  /** Der Fehler des Servers gilt, bis sich seine Zeile ändert. */
  const remoteText = (key: number, isUnchanged: boolean): string | null =>
    errorKey === key && isUnchanged ? queryErrorText(searchError) : null;

  function issueOf(row: Row): Issue | null {
    const failure = failureOf(row);
    if (failure !== null) return { text: failure, blocks: true, isLate: true };
    const found = check(row, fields, people);
    // Nachgeschlagen wird mit „Übernehmen“ oder „Suchen“; bis dahin ist nichts falsch.
    if (found?.code === 'ticketTyped') return null;
    const isPending =
      found !== null && ['chooseField', 'missing', 'ticketMissing'].includes(found.code);
    const local = found !== null && (!isPending || row.checked) ? found : null;
    if (local?.blocks !== true) {
      const text = remoteText(row.key, rowsOf(sent.draft).includes(row));
      if (text !== null) return { text, blocks: true };
    }
    return local === null
      ? null
      : {
          text: t(`search:issues.${local.code as Exclude<ProblemCode, 'ticketTyped'>}`),
          blocks: local.blocks,
        };
  }

  function placeOf(error: unknown): string | null {
    const path = pathOf(error);
    if (path === null) return null;
    if (errorKey === null) return path === '' ? null : path;
    if (errorKey === TEXT_KEY) return t('search:text.label');
    // Gelöscht oder verschoben zählt die Nummer von jetzt.
    const sort = draft.sort.findIndex((row) => row.key === errorKey);
    if (sort !== -1) return t('search:sort.row', { number: sort + 1 });
    const number = rowNumber(draft, errorKey);
    return number === null ? null : t('search:builder.row', { number });
  }

  /** Eine nachgeschlagene Ticketnummer nimmt ihre Markierung mit, dann stimmt auch die Meldung nicht mehr. */
  const hasMarked = rowsOf(draft).some((row) => issueOf(row)?.blocks === true);
  const textIssue = remoteText(TEXT_KEY, draft.text === sent.draft.text);
  const isLocked = draft.combine === 'or' && draft.items.length > 0;
  const quickNames: Record<QuickName, string> = {
    mine: t('search:quick.mine'),
    unfinished: t('search:quick.unfinished'),
    agents: t('search:quick.agents'),
  };

  function toggleQuick(name: QuickName): void {
    if (isLocked) return;
    const kept = draft.items.filter((item) => isGroup(item) || !isQuick(item, name));
    const items = kept.length < draft.items.length ? kept : [...draft.items, quickRow(name)];
    submit({ ...draft, items });
  }

  const order =
    request === null || sent.filter?.sort !== undefined
      ? null
      : request.sort === undefined
        ? t('search:sort.byNumber')
        : t('search:sort.byRelevance');

  return (
    <>
      <form
        role="search"
        onSubmit={(event) => {
          event.preventDefault();
          submit(draft);
        }}
      >
        {view.isUnreadable && (
          <>
            <p role="alert">{t('search:page.unreadable')}</p>
            <section
              className="search-choices"
              aria-label={t('search:page.addressText')}
              tabIndex={0}
            >
              <pre>{sent.text}</pre>
            </section>
          </>
        )}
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
                  onChange={(e) => {
                    const text = e.target.value;
                    edit((now) => ({ ...now, text }));
                  }}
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
                applyTicket,
              }}
              onChange={edit}
            />
          </>
        )}
        <SortEditor
          id={id}
          sort={draft.sort}
          issueOf={(row) => remoteText(row.key, sent.draft.sort.includes(row))}
          onChange={(sort) => edit((now) => ({ ...now, sort }))}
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
        {view.isWaiting && <p role="status">{t('search:page.waiting')}</p>}
        {view.refusal !== null && isTooLarge(draft) && (
          <p role="alert">{t('search:page.tooLarge')}</p>
        )}
        {((view.refusal === 'row' && hasMarked) ||
          (sent.filter === null && !view.isUnreadable && draft === sent.draft)) && (
          <p role="alert">{t('search:page.blocked')}</p>
        )}
        {readAddress(location).inHistory && <p>{t('search:page.inHistory')}</p>}
        {sent.filter !== null && draft !== sent.draft && <p>{t('search:page.changed')}</p>}
      </form>
      <ResultList
        order={order}
        search={search}
        placeOf={placeOf}
        onRetry={() => setRetries(retries + 1)}
      />
    </>
  );
}

const withNames = (names: People['names'], found: Person[]): People['names'] =>
  new Map([...names, ...found.map(({ id, displayName }) => [id, displayName] as const)]);

const SORTS = ['title', 'number', 'priority', 'statusCategory'] as const;
const AUTO = 'auto';

/** Sortierung; ohne Zeile gilt „Automatisch“, das wie eine erste Zeile dasteht. */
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
  // Nach Platz, nicht nach Zeile: So behält die Auswahl den Fokus, wenn aus „Automatisch“ eine Zeile wird.
  const inputId = (place: number): string => `${id}-sort-${place}`;

  function choose(place: number, field: string): void {
    if (field === AUTO) {
      onChange([]);
      return;
    }
    const row = sort[place] ?? newSort();
    const direction = field === 'relevance' ? 'desc' : 'asc';
    onChange(sort.toSpliced(place, 1, { ...row, field, direction }));
  }

  const places: (SortRow | null)[] = sort.length === 0 ? [null] : sort;
  return (
    <fieldset>
      <legend>{t('search:sort.title')}</legend>
      {places.map((row, i) => {
        const name = t('search:sort.row', { number: i + 1 });
        const issue = row === null ? null : props.issueOf(row);
        const isKnown =
          row === null || row.field === 'relevance' || SORTS.some((field) => field === row.field);
        const hintId = `${inputId(i)}-hint`;
        return (
          <fieldset key={i}>
            <legend>{name}</legend>
            <label>
              {t('search:sort.field')}{' '}
              <select
                id={inputId(i)}
                aria-invalid={issue !== null || undefined}
                aria-describedby={issue !== null || row === null ? hintId : undefined}
                value={row?.field ?? AUTO}
                onChange={(e) => choose(i, e.target.value)}
              >
                {sort.length < 2 && <option value={AUTO}>{t('search:sort.auto')}</option>}
                {!isKnown && <option value={row.field}>{t('search:sort.unknown')}</option>}
                {SORTS.map((field) => (
                  <option key={field} value={field}>
                    {t(`search:fields.${field}`)}
                  </option>
                ))}
                <option value="relevance">{t('search:sort.relevance')}</option>
              </select>
            </label>{' '}
            {row === null ? (
              <small id={hintId}>{t('search:sort.autoHint')}</small>
            ) : row.field === 'relevance' && row.direction === 'desc' ? (
              <small>{t('search:sort.relevanceHint')}</small>
            ) : (
              <label>
                {t('search:sort.direction')}{' '}
                <select
                  value={row.direction}
                  onChange={(e) => {
                    const direction = e.target.value as 'asc' | 'desc';
                    onChange(sort.with(i, { ...row, direction }));
                  }}
                >
                  <option value="asc">{t('search:sort.asc')}</option>
                  <option value="desc">{t('search:sort.desc')}</option>
                </select>
              </label>
            )}{' '}
            {row !== null && (
              <button
                type="button"
                aria-label={t('project:common.forName', {
                  action: t('search:builder.remove'),
                  name,
                })}
                onClick={() => {
                  focusTarget.current = inputId(Math.min(i, Math.max(0, sort.length - 2)));
                  onChange(sort.toSpliced(i, 1));
                }}
              >
                {t('search:builder.remove')}
              </button>
            )}
            {issue !== null && (
              <p id={hintId} className="search-issue">
                {issue}
              </p>
            )}
          </fieldset>
        );
      })}
      {sort.length > 0 && sort.length < MAX_SORTS && (
        <button
          type="button"
          onClick={() => {
            const used = sort.map((row) => row.field);
            const field = SORTS.find((free) => !used.includes(free)) ?? 'title';
            focusTarget.current = inputId(sort.length);
            onChange([...sort, { ...newSort(), field }]);
          }}
        >
          {t('search:sort.add')}
        </button>
      )}
    </fieldset>
  );
}

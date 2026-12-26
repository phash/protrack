import {
  useEffect,
  useId,
  useLayoutEffect,
  useRef,
  useState,
  type JSX,
  type KeyboardEvent,
  type ReactNode,
} from 'react';
import { useTranslation } from 'react-i18next';
import { toJson } from '../../api/decimal';
import { useErrorText } from '../../api/errorText';
import {
  ACTORS,
  choicesOf,
  ME,
  type Choice,
  type Day,
  type Input,
  type People,
} from './filterModel';
import { findTicket, MAX_PEOPLE, type Person, type QueryField } from './queryApi';

/** Was die Eingaben außer ihrem Feld brauchen; für alle Zeilen dasselbe. */
export interface InputContext {
  /** null: Suche über alle Projekte. */
  projectKey: string | null;
  people: People;
  /** Konten zu einem Teil des Namens; ein leerer Text wird nur einmal geladen. */
  loadPeople(text: string, signal: AbortSignal): Promise<Person[]>;
  /** Bekannte Tickets: ID und Bezeichnung. */
  tickets: Readonly<Record<string, string>>;
  learnTicket(id: string, name: string): void;
}

/** Verknüpft eine Eingabe mit den Meldungen ihrer Zeile. */
export interface IssueProps {
  'aria-describedby': string | undefined;
  'aria-invalid': true | undefined;
}

/** Ob Enter gedrückt ist; es sendet dann die Suche nicht ab. */
function takesEnter(event: KeyboardEvent): boolean {
  if (event.key !== 'Enter') return false;
  event.preventDefault();
  return true;
}

/**
 * Kästchen oder, mit [radio], Optionsfelder. Ein abgewählter Wert, den die Liste nicht (mehr) führt, verschwindet; der Fokus
 * geht dann auf den Rahmen statt verloren.
 */
function Choices(props: {
  legend: string;
  issues: IssueProps;
  radio?: boolean;
  options: { key: string; name: string; checked: boolean; onToggle(): void }[];
  children?: ReactNode;
}): JSX.Element {
  const name = useId();
  const frame = useRef<HTMLFieldSetElement>(null);
  const isTouched = useRef(false);
  useLayoutEffect(() => {
    if (isTouched.current && document.activeElement === document.body) frame.current?.focus();
    isTouched.current = false;
  });
  return (
    <fieldset ref={frame} tabIndex={-1} aria-describedby={props.issues['aria-describedby']}>
      <legend>{props.legend}</legend>
      {props.children}
      <div className="search-choices">
        {props.options.map((option) => (
          <label key={option.key}>
            <input
              type={props.radio === true ? 'radio' : 'checkbox'}
              name={props.radio === true ? name : undefined}
              checked={option.checked}
              onChange={() => {
                isTouched.current = true;
                option.onToggle();
              }}
            />
            {option.name}
          </label>
        ))}
      </div>
    </fieldset>
  );
}

const toggled = (ids: string[], changed: string[], isOn: boolean): string[] => {
  const rest = ids.filter((id) => !changed.includes(id));
  return isOn ? rest : [...rest, ...changed];
};

function OptionInput(props: {
  info: QueryField;
  op: string;
  ids: string[];
  issues: IssueProps;
  onChange(ids: string[]): void;
}): JSX.Element {
  const { t } = useTranslation(['search', 'workflow', 'workitem']);
  const { info, op, ids } = props;

  function nameOf(choice: Choice): string {
    const { name, detail } = choice;
    if (name === null) {
      if (info.field === 'status') return t('search:value.unknownStatus');
      if (info.field === 'type') return t('search:value.unknownType');
      if (info.field === 'project') return t('search:value.unknownProject');
      return t('search:value.unknownOption');
    }
    if (info.dataType === 'status_category') {
      if (name === 'open') return t('workflow:categories.open');
      return name === 'done' ? t('workflow:categories.done') : t('workflow:categories.inProgress');
    }
    if (detail !== null) {
      return t('search:value.only', {
        name,
        detail: detail === '' ? t('search:value.onlyGlobal') : detail,
      });
    }
    return choice.archived ? t('workitem:fields.optionArchived', { name }) : name;
  }

  const choices = choicesOf(info, ids);
  const isOn = (choice: Choice): boolean => choice.ids.every((id) => ids.includes(id));
  const chosen = choices.filter(isOn).length;
  return (
    <Choices
      legend={t('search:value.values')}
      issues={props.issues}
      options={choices.map((choice) => ({
        key: `${choice.detail === null ? '' : 'only-'}${choice.ids[0]}`,
        name: nameOf(choice),
        checked: isOn(choice),
        onToggle: () => props.onChange(toggled(ids, choice.ids, isOn(choice))),
      }))}
    >
      {choices.length === 0 && <p>{t('search:value.noOptions')}</p>}
      {chosen > 1 && (op === 'in' || op === 'notIn') && (
        <small>{op === 'in' ? t('search:value.one') : t('search:value.noneOf')}</small>
      )}
    </Choices>
  );
}

const DEBOUNCE_MS = 300;

/** Konten mit Suche nach dem Namen; Gewähltes bleibt sichtbar, auch wenn die Suche es nicht findet. */
function PeopleInput(props: {
  legend: string;
  ids: string[];
  /** Höchstens ein Konto, mit „beliebig“ als Wahl. */
  single?: boolean;
  issues: IssueProps;
  context: InputContext;
  onChange(ids: string[]): void;
}): JSX.Element {
  const { t } = useTranslation(['search']);
  const errorText = useErrorText();
  const { ids, single, context, onChange } = props;
  const { loadPeople, people } = context;
  const [text, setText] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [loaded, setLoaded] = useState<{ request: string; people: Person[]; error?: unknown }>();
  const input = useRef<HTMLInputElement>(null);
  const wanted = text.trim();
  const request = `${attempt} ${wanted}`;

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    const timer = setTimeout(
      () => {
        loadPeople(wanted, signal)
          .then((found) => {
            if (!signal.aborted) setLoaded({ request, people: found });
          })
          .catch((error: unknown) => {
            if (!signal.aborted) setLoaded({ request, people: [], error });
          });
      },
      wanted === '' ? 0 : DEBOUNCE_MS,
    );
    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [loadPeople, wanted, request]);

  const found = loaded?.people ?? [];
  const isCurrent = loaded?.request === request;
  const error = isCurrent ? loaded.error : undefined;
  const status = (): string => {
    if (!isCurrent) return t('search:people.loading');
    if (error !== undefined) return '';
    if (found.length === 0) return t('search:people.none');
    return found.length < MAX_PEOPLE
      ? t('search:people.found', { number: found.length })
      : t('search:people.capped', { number: MAX_PEOPLE });
  };

  const others = ids.filter((id) => id !== ME && !found.some((person) => person.id === id));
  const accounts = [ME, ...others, ...found.map((person) => person.id)];
  const nameOf = (id: string): string =>
    id === ME ? t('search:people.me') : (people.names[id] ?? t('search:people.unknown'));
  const options = accounts.map((id) => {
    const checked = ids.includes(id);
    return {
      key: id,
      name: nameOf(id),
      checked,
      onToggle: () => onChange(single === true ? [id] : toggled(ids, [id], checked)),
    };
  });
  if (single === true) {
    options.unshift({
      key: '',
      name: t('search:value.anyone'),
      checked: ids.length === 0,
      onToggle: () => onChange([]),
    });
  }

  return (
    <Choices legend={props.legend} issues={props.issues} radio={single === true} options={options}>
      <label>
        {t('search:people.search')}{' '}
        <input
          ref={input}
          autoComplete="off"
          value={text}
          onChange={(e) => setText(e.target.value)}
          onKeyDown={takesEnter}
        />
      </label>{' '}
      <small role="status">{status()}</small>
      {error !== undefined && (
        <p>
          <span role="alert">{errorText(error)}</span>{' '}
          <button
            type="button"
            onClick={() => {
              setAttempt(attempt + 1);
              input.current?.focus();
            }}
          >
            {t('search:page.retry')}
          </button>
        </p>
      )}
    </Choices>
  );
}

/** Ein Ticket über seine Nummer; der Server vergleicht mit der ID. */
function TicketInput(props: {
  id: string | null;
  issues: IssueProps;
  context: InputContext;
  onChange(id: string): void;
}): JSX.Element {
  const { t } = useTranslation(['search']);
  const errorText = useErrorText();
  const hintId = useId();
  const { projectKey, tickets, learnTicket } = props.context;
  const [text, setText] = useState('');
  const [error, setError] = useState<string | null>(null);
  /** Zählt die Anfragen; nur die Antwort auf die letzte zählt. */
  const latest = useRef(0);
  useEffect(
    () => () => {
      latest.current += 1;
    },
    [],
  );

  async function apply(): Promise<void> {
    const match = /^(?:([A-Z][A-Z0-9]{1,9})-)?0*(\d{1,18})$/.exec(text.trim().toUpperCase());
    const key = match?.[1] ?? projectKey;
    const number = match?.[2];
    if (number === undefined || key === null) {
      setError(t('search:value.ticketInvalid'));
      return;
    }
    setError(null);
    const request = (latest.current += 1);
    try {
      const ticket = await findTicket(key, number);
      if (latest.current !== request) return;
      learnTicket(ticket.id, `${key}-${ticket.number} ${ticket.title}`);
      props.onChange(ticket.id);
      setText('');
    } catch (e) {
      if (latest.current === request) setError(errorText(e));
    }
  }

  const { id } = props;
  return (
    <>
      <label>
        {t('search:value.ticket')}{' '}
        <input
          autoComplete="off"
          {...props.issues}
          aria-describedby={[props.issues['aria-describedby'], hintId].filter(Boolean).join(' ')}
          value={text}
          onChange={(e) => {
            latest.current += 1;
            setText(e.target.value);
          }}
          onKeyDown={(e) => {
            if (takesEnter(e)) void apply();
          }}
        />
      </label>{' '}
      <button type="button" onClick={() => void apply()}>
        {t('search:value.ticketApply')}
      </button>{' '}
      <small id={hintId}>
        {projectKey === null
          ? t('search:value.ticketHint')
          : t('search:value.ticketHintProject', { key: projectKey })}
      </small>
      <p role="status">
        {id !== null &&
          t('search:value.ticketChosen', { name: tickets[id] ?? t('search:value.ticketUnknown') })}
      </p>
      {error !== null && <p role="alert">{error}</p>}
    </>
  );
}

function DaysInput(props: {
  days: Day[];
  /** Mehrere Daten sind möglich. */
  many: boolean;
  issues: IssueProps;
  onChange(days: Day[]): void;
}): JSX.Element {
  const { t } = useTranslation(['search']);
  const id = useId();
  const { days, many, issues, onChange } = props;
  const focusTarget = useRef<string | null>(null);
  useLayoutEffect(() => {
    if (focusTarget.current === null) return;
    document.getElementById(focusTarget.current)?.focus();
    focusTarget.current = null;
  }, [days]);

  function words(text: string): string | null {
    if (!/^\s*-?\d{1,9}\s*$/.test(text)) return null;
    const number = Number(text);
    if (number === 0) return t('search:value.today');
    if (number === -1) return t('search:value.yesterday');
    if (number === 1) return t('search:value.tomorrow');
    return number < 0
      ? t('search:value.daysAgo', { days: -number })
      : t('search:value.daysAhead', { days: number });
  }

  const set = (index: number, day: Day): void => onChange(days.with(index, day));
  const one = (day: Day, index: number): JSX.Element => (
    <>
      <label>
        {t('search:value.dayMode')}{' '}
        <select
          id={`${id}-${index}`}
          value={day.mode}
          onChange={(e) =>
            set(
              index,
              e.target.value === 'date' ? { mode: 'date', date: '' } : { mode: 'today', days: '' },
            )
          }
        >
          <option value="date">{t('search:value.fixedDay')}</option>
          <option value="today">{t('search:value.relativeDay')}</option>
        </select>
      </label>{' '}
      {day.mode === 'date' ? (
        <label>
          {t('search:value.date')}{' '}
          <input
            type="date"
            {...issues}
            value={day.date}
            onChange={(e) => set(index, { mode: 'date', date: e.target.value })}
          />
        </label>
      ) : (
        <>
          <label>
            {t('search:value.relativeDay')}{' '}
            <input
              autoComplete="off"
              size={6}
              {...issues}
              value={day.days}
              onChange={(e) => set(index, { mode: 'today', days: e.target.value })}
            />
          </label>{' '}
          <output>{words(day.days)}</output> <small>{t('search:value.relativeHint')}</small>
        </>
      )}
    </>
  );
  const [first] = days;
  if (!many) return <>{first !== undefined && one(first, 0)}</>;
  return (
    <>
      {days.map((day, index) => (
        <fieldset key={index}>
          <legend>{t('search:value.day', { number: index + 1 })}</legend>
          {one(day, index)}{' '}
          {days.length > 1 && (
            <button
              type="button"
              onClick={() => {
                focusTarget.current = `${id}-${Math.max(0, index - 1)}`;
                onChange(days.toSpliced(index, 1));
              }}
            >
              {t('search:value.removeDay', { number: index + 1 })}
            </button>
          )}
        </fieldset>
      ))}
      <button
        type="button"
        onClick={() => {
          focusTarget.current = `${id}-${days.length}`;
          onChange([...days, { mode: 'date', date: '' }]);
        }}
      >
        {t('search:value.addDay')}
      </button>
    </>
  );
}

const pad = (value: number, length = 2): string => String(value).padStart(length, '0');

/** Zeitpunkt in der Form von `datetime-local`, in der Zeitzone des Browsers. */
function toLocal(instant: string): string {
  if (instant === '') return '';
  const d = new Date(instant);
  const time = `${pad(d.getHours())}:${pad(d.getMinutes())}`;
  const seconds = d.getSeconds() === 0 ? '' : `:${pad(d.getSeconds())}`;
  return `${pad(d.getFullYear(), 4)}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${time}${seconds}`;
}

function toInstant(local: string): string {
  const date = new Date(local);
  return Number.isNaN(date.getTime()) ? '' : date.toISOString();
}

function ChangeInput(props: {
  input: Input & { kind: 'change' };
  issues: IssueProps;
  context: InputContext;
  onChange(input: Input): void;
}): JSX.Element {
  const { t } = useTranslation(['search']);
  const { input, issues, onChange } = props;
  const actorName = (actor: string): string =>
    actor === 'human'
      ? t('search:value.human')
      : actor === 'agent'
        ? t('search:value.agent')
        : t('search:value.system');
  const instant = (label: string, name: 'from' | 'to'): JSX.Element => (
    <label>
      {label}{' '}
      <input
        type="datetime-local"
        step={1}
        {...issues}
        value={toLocal(input[name])}
        onChange={(e) => onChange({ ...input, [name]: toInstant(e.target.value) })}
      />
    </label>
  );
  return (
    <>
      <label>
        {t('search:value.changedBy')}{' '}
        <select
          {...issues}
          value={input.by}
          onChange={(e) => onChange({ ...input, by: e.target.value })}
        >
          <option value="">{t('search:value.anyone')}</option>
          {ACTORS.map((actor) => (
            <option key={actor} value={actor}>
              {actorName(actor)}
            </option>
          ))}
        </select>
      </label>{' '}
      {instant(t('search:value.from'), 'from')} {instant(t('search:value.to'), 'to')}
      <PeopleInput
        legend={t('search:value.principal')}
        single
        ids={input.principal === null ? [] : [input.principal]}
        issues={issues}
        context={props.context}
        onChange={(ids) => onChange({ ...input, principal: ids[0] ?? null })}
      />
      <small>{t('search:value.changedHint')}</small>
    </>
  );
}

/** Eingabe des Werts einer Bedingung, je nach Datentyp des Felds. */
export function ValueInput(props: {
  info: QueryField;
  op: string;
  input: Input;
  issues: IssueProps;
  context: InputContext;
  onChange(input: Input): void;
}): JSX.Element | null {
  const { t } = useTranslation(['search', 'workflow', 'workitem']);
  const hintId = useId();
  const { info, op, input, issues, context, onChange } = props;
  switch (input.kind) {
    case 'none':
      return null;
    case 'ids':
      return (
        <OptionInput
          info={info}
          op={op}
          ids={input.ids}
          issues={issues}
          onChange={(ids) => onChange({ kind: 'ids', ids })}
        />
      );
    case 'people':
      return (
        <PeopleInput
          legend={t('search:value.values')}
          ids={input.ids}
          issues={issues}
          context={context}
          onChange={(ids) => onChange({ kind: 'people', ids })}
        />
      );
    case 'text':
      return (
        <label>
          {t('search:value.value')}{' '}
          <input
            autoComplete="off"
            {...issues}
            value={input.text}
            onChange={(e) => onChange({ kind: 'text', text: e.target.value })}
          />
        </label>
      );
    case 'numbers':
      return (
        <>
          <label>
            {t('search:value.value')}{' '}
            <input
              inputMode={op === 'in' ? undefined : 'decimal'}
              autoComplete="off"
              {...issues}
              aria-describedby={
                [issues['aria-describedby'], op === 'in' && hintId].filter(Boolean).join(' ') ||
                undefined
              }
              value={input.text}
              onChange={(e) => onChange({ kind: 'numbers', text: e.target.value })}
            />
          </label>{' '}
          {op === 'in' && <small id={hintId}>{t('search:value.numbersHint')}</small>}
        </>
      );
    case 'days':
      return (
        <DaysInput
          days={input.days}
          many={op === 'in'}
          issues={issues}
          onChange={(days) => onChange({ kind: 'days', days })}
        />
      );
    case 'flag':
      return (
        <label>
          {t('search:value.value')}{' '}
          <select
            {...issues}
            value={input.flag === null ? '' : String(input.flag)}
            onChange={(e) => onChange({ kind: 'flag', flag: e.target.value === 'true' })}
          >
            {input.flag === null && <option value="">{t('search:builder.choose')}</option>}
            <option value="true">{t('workitem:types.yes')}</option>
            <option value="false">{t('workitem:types.no')}</option>
          </select>
        </label>
      );
    case 'ticket':
      return (
        <TicketInput
          id={input.id}
          issues={issues}
          context={context}
          onChange={(id) => onChange({ kind: 'ticket', id })}
        />
      );
    case 'change':
      return <ChangeInput input={input} issues={issues} context={context} onChange={onChange} />;
    case 'raw':
      return input.value === undefined ? null : <code>{toJson(input.value)}</code>;
  }
}

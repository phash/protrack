import { useEffect, useId, useLayoutEffect, useRef, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { ApiError } from '../../api/client';
import { FormDialog } from '../../components/FormDialog';
import {
  DATA_TYPES,
  type DataType,
  type Field,
  type FieldApi,
  type MigrationReport,
  type MigrationRequest,
} from './fieldApi';
import { useValueText } from './fieldText';

/**
 * Ausgang einer Anfrage des Dialogs: `open` lässt ihn offen, `done` heißt gewechselt, `lost`, dass die Antwort des Laufs fehlt
 * und er am Server noch arbeiten kann.
 */
export type MigrationOutcome = 'open' | 'done' | 'lost';

/** Nur eine Antwort der Anwendung sagt sicher, dass der Lauf beendet ist; ein Proxy antwortet mit 408 oder 5xx. */
const isLost = (error: unknown): boolean =>
  !(error instanceof ApiError) || error.status === 0 || error.status === 408 || error.status >= 500;

/** So viele Namen nennt der Bericht höchstens. */
const MAX_NAMES = 200;

/** Vorgesehene Wechsel (Spec S1-2b 7.4). */
const TARGETS: Record<DataType, readonly DataType[]> = {
  text: ['number', 'date', 'boolean', 'select'],
  number: ['text'],
  date: ['text'],
  boolean: ['text'],
  select: ['text', 'multi_select'],
  multi_select: ['text', 'select'],
  user: ['text'],
};

function ReportView(props: {
  field: Field;
  request: MigrationRequest;
  report: MigrationReport;
  outdated: boolean;
}): JSX.Element {
  const { t } = useTranslation(['workitem']);
  const { field, request, report } = props;
  const id = useId();
  const valueText = useValueText([]);

  // Der Fokus geht zum Ergebnis: Es wird vorgelesen, und ein zweites Enter startet nicht ungelesen den echten Lauf.
  const region = useRef<HTMLElement>(null);
  useLayoutEffect(() => region.current?.focus(), [report]);

  function namesText(): string {
    const names = report.missingOptions.join(', ');
    const number = report.otherMissingOptions;
    // Mit „anlegen“ stehen die unsichtbaren Namen im eigenen Satz: Aus ihnen entsteht kein Auswahlwert.
    if (number === 0 || request.createMissingOptions) return names;
    return names === ''
      ? t('workitem:migration.onlyMore', { number })
      : t('workitem:migration.andMore', { names, number });
  }

  const unnamed = report.impossible - report.examples.length;
  const hasMissing =
    report.missingOptions.length > 0 ||
    (report.otherMissingOptions > 0 && !request.createMissingOptions);
  return (
    <section ref={region} tabIndex={-1} aria-labelledby={`${id}-title`}>
      <h4 id={`${id}-title`}>{t('workitem:migration.result')}</h4>
      {props.outdated && <p role="alert">{t('workitem:migration.outdated')}</p>}
      <p>
        {t('workitem:migration.total', { number: report.total })}
        <br />
        {t('workitem:migration.convertible', { number: report.convertible })}
        <br />
        {t('workitem:migration.impossible', { number: report.impossible })}
      </p>
      {report.examples.length > 0 && (
        <>
          <p>{t('workitem:migration.examples')}</p>
          <ul>
            {report.examples.map(({ projectKey, number, value }) => (
              <li key={`${projectKey}-${number}`}>
                {t('workitem:migration.example', {
                  ticket: `${projectKey}-${number}`,
                  value: valueText(field, value),
                })}
              </li>
            ))}
          </ul>
        </>
      )}
      {unnamed > 0 && (
        <p>
          {report.examples.length === 0
            ? t('workitem:migration.noExamples')
            : t('workitem:migration.moreExamples', { number: unnamed })}
        </p>
      )}
      {hasMissing && (
        <p>
          {request.createMissingOptions
            ? t('workitem:migration.newOptions', { names: namesText() })
            : t('workitem:migration.missingOptions', { names: namesText() })}{' '}
          {!request.createMissingOptions &&
            report.missingOptions.length >= MAX_NAMES &&
            t('workitem:migration.namesCapped')}
        </p>
      )}
      {request.createMissingOptions && report.missingOptions.length > 0 && (
        <p>{t('workitem:migration.newOptionsVisible')}</p>
      )}
      {request.createMissingOptions && report.otherMissingOptions > 0 && (
        <p>{t('workitem:migration.hiddenOptions', { number: report.otherMissingOptions })}</p>
      )}
      {report.clearedDefaults > 0 && (
        <p>{t('workitem:migration.clearedDefaults', { number: report.clearedDefaults })}</p>
      )}
      {Object.keys(field.validation).length > 0 && <p>{t('workitem:migration.validationReset')}</p>}
      {field.options.length > 0 && request.target === 'text' && (
        <p>{t('workitem:migration.optionsRemoved')}</p>
      )}
      <p>{t('workitem:migration.irreversible')}</p>
    </section>
  );
}

/** Dialog „Datentyp ändern“: erst der Probelauf, dann mit dessen Ergebnis der echte Lauf. */
export function MigrationDialog(props: {
  api: FieldApi;
  /** Stand beim Öffnen; auf ihm beruht der Wechsel. */
  field: Field;
  inProject: boolean;
  busy: boolean;
  error: string | null;
  /** Der Server hat das Recht verweigert; die Seite kennt „Migration starten“ vorher nicht. */
  forbidden: boolean;
  onReload?: (() => void) | undefined;
  /** Führt Anfragen mit Fehleranzeige und Sperre aus; der Dialog schließt, außer bei `open`. */
  onAction(action: () => Promise<MigrationOutcome>): void;
  /** Meldet den Beginn des echten Laufs; er endet mit der Aktion von [onAction]. */
  onRun(): void;
  onDone(target: DataType, report: MigrationReport): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['workitem']);
  const { api, field, busy } = props;
  const id = useId();
  const targets = TARGETS[field.dataType];
  const [target, setTarget] = useState<DataType | ''>(
    targets.length === 1 ? (targets[0] ?? '') : '',
  );
  const [createMissing, setCreateMissing] = useState(false);
  /** Ergebnis mit den Angaben, zu denen es gehört; ändern sie sich, gilt es nicht mehr. */
  const [result, setResult] = useState<{
    request: MigrationRequest;
    report: MigrationReport;
    outdated: boolean;
  } | null>(null);
  const [choice, setChoice] = useState<'abort' | 'clear' | null>(null);
  const typeName = (type: DataType): string => t(`workitem:dataTypes.${DATA_TYPES[type]}`);
  const lossy = result !== null && result.report.impossible > 0;

  // Ein Lauf überlebt den Dialog; danach gehört sein Fehler auf die Seite.
  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);

  async function dryRun(request: MigrationRequest, outdated: boolean): Promise<void> {
    const report = await api.dryRunMigration(field.id, request);
    setResult({ request, report, outdated });
    setChoice(null);
  }

  async function run(
    request: MigrationRequest,
    { impossible, clearedDefaults }: MigrationReport,
  ): Promise<MigrationOutcome> {
    props.onRun();
    try {
      const report = await api.runMigration(field, {
        ...request,
        // Ohne Verluste im Probelauf darf auch der Lauf keine machen.
        onImpossible: impossible > 0 ? 'clear' : 'abort',
        expectedImpossible: impossible,
        expectedClearedDefaults: clearedDefaults,
      });
      props.onDone(request.target, report);
      return 'done';
    } catch (e) {
      if (isLost(e)) return 'lost';
      const outdated = e instanceof ApiError && e.key === 'fieldMigration.reportOutdated';
      if (!outdated || !mounted.current) throw e;
      await dryRun(request, true);
      if (!mounted.current) throw e;
      return 'open';
    }
  }

  function submit(): void {
    if (result !== null) {
      const { request, report } = result;
      if (lossy && choice === null) return;
      if (lossy && choice === 'abort') props.onClose();
      else props.onAction(() => run(request, report));
    } else if (target !== '') {
      const request = {
        target,
        createMissingOptions: target === 'select' && field.dataType === 'text' && createMissing,
      };
      props.onAction(async () => {
        await dryRun(request, false);
        return 'open';
      });
    }
  }

  function changeRequest(change: () => void): void {
    if (busy) return;
    change();
    setResult(null);
    setChoice(null);
  }

  const submitText = (): string => {
    if (result === null) return t('workitem:migration.dryRun');
    return lossy && choice === 'abort'
      ? t('workitem:migration.close')
      : t('workitem:migration.run');
  };
  const choiceInput = (value: 'abort' | 'clear', text: string): JSX.Element => (
    <p>
      <label>
        <input
          type="radio"
          name={`${id}-choice`}
          required
          aria-disabled={busy}
          aria-describedby={value === 'clear' ? `${id}-loss` : undefined}
          checked={choice === value}
          onChange={() => {
            if (!busy) setChoice(value);
          }}
        />
        {text}
      </label>
    </p>
  );

  return (
    <FormDialog
      title={t('workitem:migration.title', { name: field.name })}
      submit={submitText()}
      busy={busy}
      error={props.forbidden && props.inProject ? t('workitem:migration.forbidden') : props.error}
      onReload={props.onReload}
      onSubmit={submit}
      onClose={props.onClose}
    >
      <p>
        {t('workitem:migration.intro', { type: typeName(field.dataType) })}{' '}
        {props.inProject && t('workitem:migration.permissionHint')}
      </p>
      <p>
        <label>
          {t('workitem:migration.target')}
          <select
            required
            aria-disabled={busy}
            value={target}
            onChange={(e) => changeRequest(() => setTarget(e.target.value as DataType | ''))}
          >
            {targets.length > 1 && <option value="">{t('workitem:bindings.choose')}</option>}
            {targets.map((type) => (
              <option key={type} value={type}>
                {typeName(type)}
              </option>
            ))}
          </select>
        </label>
      </p>
      {field.dataType === 'text' && target === 'select' && (
        <p>
          <label>
            <input
              type="checkbox"
              aria-disabled={busy}
              checked={createMissing}
              onChange={() => changeRequest(() => setCreateMissing(!createMissing))}
            />
            {t('workitem:migration.createMissing')}
          </label>
        </p>
      )}
      {result !== null && <ReportView field={field} {...result} />}
      {result !== null && lossy && (
        <fieldset>
          <legend>{t('workitem:migration.choice')}</legend>
          <p id={`${id}-loss`}>
            {t('workitem:migration.lossValues', { number: result.report.impossible })}
            {result.report.clearedDefaults > 0 && (
              <>
                {' '}
                <br />
                {t('workitem:migration.lossDefaults', { number: result.report.clearedDefaults })}
              </>
            )}
          </p>
          {choiceInput('abort', t('workitem:migration.abort', { type: typeName(field.dataType) }))}
          {choiceInput(
            'clear',
            result.report.impossible === 1
              ? t('workitem:migration.clearOne')
              : t('workitem:migration.clear', { number: result.report.impossible }),
          )}
        </fieldset>
      )}
      <p role="status">{busy && t('workitem:migration.working')}</p>
    </FormDialog>
  );
}

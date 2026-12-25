import { useId, useLayoutEffect, useRef, useState, type JSX } from 'react';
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
    if (number === 0) return names;
    return names === ''
      ? t('workitem:migration.onlyMore', { number })
      : t('workitem:migration.andMore', { names, number });
  }

  const unnamed = report.impossible - report.examples.length;
  const hasMissing = report.missingOptions.length > 0 || report.otherMissingOptions > 0;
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
      {unnamed > 0 && <p>{t('workitem:migration.moreExamples', { number: unnamed })}</p>}
      {hasMissing && (
        <p>
          {request.createMissingOptions
            ? t('workitem:migration.newOptions', { names: namesText() })
            : t('workitem:migration.missingOptions', { names: namesText() })}
        </p>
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
  onReload?: (() => void) | undefined;
  /** Führt Anfragen mit Fehleranzeige und Sperre aus; der Dialog schließt, wenn `action` true liefert. */
  onAction(action: () => Promise<boolean>): void;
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

  async function dryRun(request: MigrationRequest, outdated: boolean): Promise<void> {
    const report = await api.dryRunMigration(field.id, request);
    setResult({ request, report, outdated });
    setChoice(null);
  }

  async function run(request: MigrationRequest, impossible: number): Promise<boolean> {
    try {
      const report = await api.runMigration(field, {
        ...request,
        // Ohne Verluste im Probelauf darf auch der Lauf keine machen.
        onImpossible: impossible > 0 ? 'clear' : 'abort',
        expectedImpossible: impossible,
      });
      props.onDone(request.target, report);
      return true;
    } catch (e) {
      if (!(e instanceof ApiError && e.key === 'fieldMigration.reportOutdated')) throw e;
      await dryRun(request, true);
      return false;
    }
  }

  function submit(): void {
    if (result !== null) {
      const { request, report } = result;
      if (lossy && choice === null) return;
      if (lossy && choice === 'abort') props.onClose();
      else props.onAction(() => run(request, report.impossible));
    } else if (target !== '') {
      const request = {
        target,
        createMissingOptions: target === 'select' && field.dataType === 'text' && createMissing,
      };
      props.onAction(async () => {
        await dryRun(request, false);
        return false;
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
      error={props.error}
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

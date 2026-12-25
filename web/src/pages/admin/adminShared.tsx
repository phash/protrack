import { useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { ApiError } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import { Dialog } from '../../components/Dialog';

/** Fehleranzeige und Sperre gegen Doppelklick für Aktionen der Verwaltungsseiten (Muster der Gruppenseite). */
export function useAdminAction(): {
  error: string | null;
  /** Schlüssel des Fehlers, wenn er vom Server kommt; für Dialoge, die auf einen bestimmten Fehler reagieren. */
  errorKey: string | null;
  /** Gesetzt, bis alle laufenden Aktionen beendet sind. */
  busy: boolean;
  run(action: () => Promise<void>): Promise<boolean>;
  /** Verwirft die Fehleranzeige, zum Beispiel beim Öffnen eines Dialogs. */
  clear(): void;
} {
  const errorText = useErrorText();
  const [error, setError] = useState<{ text: string; key: string | null } | null>(null);
  const [running, setRunning] = useState(0);
  async function run(action: () => Promise<void>): Promise<boolean> {
    setError(null);
    setRunning((n) => n + 1);
    try {
      await action();
      return true;
    } catch (e) {
      setError({ text: errorText(e), key: e instanceof ApiError ? e.key : null });
      return false;
    } finally {
      setRunning((n) => n - 1);
    }
  }
  return {
    error: error?.text ?? null,
    errorKey: error?.key ?? null,
    busy: running > 0,
    run,
    clear: () => setError(null),
  };
}

export function NameDialog(props: {
  title: string;
  initial: string;
  onSave(name: string): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  const [name, setName] = useState(props.initial);
  return (
    <Dialog title={props.title} onClose={props.onClose}>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          props.onSave(name);
        }}
      >
        <p>
          <label>
            {t('project:common.name')}
            <input required value={name} onChange={(e) => setName(e.target.value)} />
          </label>
        </p>
        <button type="submit">{t('project:common.save')}</button>{' '}
        <button type="button" onClick={props.onClose}>
          {t('project:common.cancel')}
        </button>
      </form>
    </Dialog>
  );
}

export function ConfirmDialog(props: {
  title: string;
  text: string;
  /** Beschriftung des Knopfs, sonst „Endgültig löschen“. */
  confirm?: string;
  onConfirm(): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  return (
    <Dialog title={props.title} onClose={props.onClose}>
      <p>{props.text}</p>
      <button type="button" onClick={props.onClose}>
        {t('project:common.cancel')}
      </button>{' '}
      <button type="button" onClick={props.onConfirm}>
        {props.confirm ?? t('project:common.deleteConfirm')}
      </button>
    </Dialog>
  );
}

/** Formular mit Schlüssel und Name, optional mit den Feldern der ersten Stufe (Sichtbarkeitsschema). */
export function KeyNameForm(props: {
  title: string;
  busy: boolean;
  extra?: boolean;
  onCreate(values: {
    key: string;
    name: string;
    extraKey: string;
    extraName: string;
  }): Promise<boolean>;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  const [key, setKey] = useState('');
  const [name, setName] = useState('');
  const [extraKey, setExtraKey] = useState('');
  const [extraName, setExtraName] = useState('');
  const field = (label: string, value: string, set: (v: string) => void): JSX.Element => (
    <p>
      <label>
        {label}
        <input required autoComplete="off" value={value} onChange={(e) => set(e.target.value)} />
      </label>
    </p>
  );
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void props.onCreate({ key, name, extraKey, extraName }).then((ok) => {
          if (!ok) return;
          setKey('');
          setName('');
          setExtraKey('');
          setExtraName('');
        });
      }}
    >
      <h3>{props.title}</h3>
      {field(t('project:common.key'), key, setKey)}
      {field(t('project:common.name'), name, setName)}
      {props.extra === true && (
        <>
          {field(t('project:securitySchemes.firstLevelKey'), extraKey, setExtraKey)}
          {field(t('project:securitySchemes.firstLevelName'), extraName, setExtraName)}
        </>
      )}
      <button type="submit" disabled={props.busy}>
        {t('project:common.create')}
      </button>
    </form>
  );
}

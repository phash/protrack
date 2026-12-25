import { useId, useLayoutEffect, useRef, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Dialog } from '../../components/Dialog';
import { TYPE_ICONS, TypeIcon } from './icons';

/** Fähigkeiten in der Reihenfolge des Servers; der Schlüssel ist auch der im Katalog `workitem:capabilities`. */
export const CAPABILITIES = [
  'schedulable',
  'milestone',
  'container',
  'estimable',
  'sprintable',
  'subitem',
] as const;

export type Capability = (typeof CAPABILITIES)[number];

export interface WorkItemType {
  id: string;
  key: string;
  name: string;
  icon: string;
  projectId: string | null;
  isFixed: boolean;
  mayBeRoot: boolean;
  capabilities: Capability[];
  parentTypeIds: string[];
  /** null: unbekannt, der Server gibt die Nutzung nur an, wenn der Benutzer den Typ hier verwalten darf. */
  inUse: boolean | null;
}

/** Vollständiger Stand eines Typs ohne Schlüssel: Körper von `PATCH`, mit `key` der von `POST`. */
export type TypeValues = Pick<
  WorkItemType,
  'name' | 'icon' | 'capabilities' | 'parentTypeIds' | 'mayBeRoot'
>;

const EMPTY: TypeValues = {
  name: '',
  icon: 'task',
  capabilities: [],
  parentTypeIds: [],
  mayBeRoot: false,
};

/** Fähigkeiten, die sich gegenseitig ausschließen. */
const EXCLUDES: Partial<Record<Capability, Capability>> = {
  milestone: 'container',
  container: 'milestone',
};

function toggled<T>(list: readonly T[], item: T): T[] {
  return list.includes(item) ? list.filter((x) => x !== item) : [...list, item];
}

/** Dialog zum Anlegen (`type` null) und Bearbeiten eines Typs. Gesperrte Felder nennen ihren Grund als Text. */
export function TypeFormDialog(props: {
  type: WorkItemType | null;
  /** Typen, die als Eltern wählbar sind. */
  candidates: WorkItemType[];
  busy: boolean;
  error: string | null;
  onSave(key: string, values: TypeValues): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  const { type, candidates, error } = props;
  const id = useId();
  const initial = type ?? EMPTY;
  const [key, setKey] = useState(type?.key ?? '');
  const [name, setName] = useState(initial.name);
  const [icon, setIcon] = useState(initial.icon);
  const [chosen, setChosen] = useState<Capability[]>(initial.capabilities);
  const [parents, setParents] = useState(initial.parentTypeIds);
  const [root, setRoot] = useState(initial.mayBeRoot);

  const fixed = type?.isFixed === true;
  const capabilitiesLocked = fixed || type?.inUse === true;
  // Die Sperre kann erst beim Speichern bekannt werden (`type.inUse`); dann gilt wieder der Stand des Servers.
  const capabilities = capabilitiesLocked && type !== null ? type.capabilities : chosen;
  const subitem = capabilities.includes('subitem');
  const mayBeRoot = root && !subitem;

  const fixedReason = fixed ? t('workitem:form.fixedReason') : null;
  const capabilitiesReason =
    fixedReason ?? (capabilitiesLocked ? t('workitem:form.inUseReason') : null);
  const rootReason = fixedReason ?? (subitem ? t('workitem:form.subitemReason') : null);
  const excluded = CAPABILITIES.find((capability) => {
    const other = EXCLUDES[capability];
    return other !== undefined && capabilities.includes(other);
  });

  // Ein inzwischen gelöschter Typ steht nicht mehr zur Wahl und wird nicht mitgesendet.
  const parentTypeIds = candidates.map((c) => c.id).filter((c) => parents.includes(c));
  // Erlaubt, aber folgenlos: Der Hinweis sperrt das Speichern nicht.
  const unusableId = !mayBeRoot && parentTypeIds.length === 0 ? `${id}-unusable` : undefined;

  // Nach einem Fehler kann das Feld mit dem Fokus gesperrt oder verschwunden sein; ohne Fokus im Dialog
  // wirken weder Escape noch Tab.
  const submitButton = useRef<HTMLButtonElement>(null);
  useLayoutEffect(() => {
    const active = document.activeElement;
    if (error !== null && (active === document.body || active?.matches(':disabled') === true)) {
      submitButton.current?.focus();
    }
  }, [error, type, candidates]);

  function save(): void {
    props.onSave(key, {
      name,
      icon,
      capabilities: CAPABILITIES.filter((capability) => capabilities.includes(capability)),
      parentTypeIds,
      mayBeRoot,
    });
  }

  return (
    <Dialog
      title={type === null ? t('workitem:types.create') : t('workitem:types.editTitle')}
      onClose={props.onClose}
    >
      <form
        onSubmit={(event) => {
          event.preventDefault();
          if (!props.busy) save();
        }}
      >
        <p>
          <label>
            {t('project:common.key')}
            <input
              required
              autoComplete="off"
              disabled={type !== null}
              aria-describedby={type === null ? undefined : `${id}-key`}
              value={key}
              onChange={(e) => setKey(e.target.value)}
            />
          </label>{' '}
          {type !== null && <small id={`${id}-key`}>{t('workitem:form.keyReason')}</small>}
        </p>
        <p>
          <label>
            {t('project:common.name')}
            <input
              required
              autoComplete="off"
              value={name}
              onChange={(e) => setName(e.target.value)}
            />
          </label>
        </p>
        <fieldset>
          <legend>{t('workitem:types.icon')}</legend>
          {TYPE_ICONS.map((option) => (
            <span key={option.key}>
              <label style={{ whiteSpace: 'nowrap' }}>
                <input
                  type="radio"
                  name={`${id}-icon`}
                  checked={icon === option.key}
                  onChange={() => setIcon(option.key)}
                />
                <TypeIcon icon={option.key} decorative /> {t(`workitem:icons.${option.label}`)}
              </label>{' '}
            </span>
          ))}
        </fieldset>
        <fieldset>
          <legend>{t('workitem:types.capabilities')}</legend>
          {capabilitiesReason !== null && <p id={`${id}-capabilities`}>{capabilitiesReason}</p>}
          {CAPABILITIES.map((capability) => {
            const isExcluded = !capabilitiesLocked && capability === excluded;
            const describedBy = capabilitiesLocked
              ? `${id}-capabilities`
              : isExcluded
                ? `${id}-excluded`
                : undefined;
            return (
              <p key={capability}>
                <label>
                  <input
                    type="checkbox"
                    disabled={capabilitiesLocked || isExcluded}
                    aria-describedby={describedBy}
                    checked={capabilities.includes(capability)}
                    onChange={() => setChosen(toggled(chosen, capability))}
                  />
                  {t(`workitem:capabilities.${capability}`)}
                </label>{' '}
                {isExcluded && (
                  <small id={`${id}-excluded`}>{t('workitem:form.excludedReason')}</small>
                )}
              </p>
            );
          })}
        </fieldset>
        <fieldset aria-describedby={unusableId}>
          <legend>{t('workitem:types.parents')}</legend>
          {fixedReason !== null && <p id={`${id}-parents`}>{fixedReason}</p>}
          {candidates.length === 0 && <p>{t('workitem:form.noCandidates')}</p>}
          {candidates.map((candidate) => (
            <p key={candidate.id}>
              <label>
                <input
                  type="checkbox"
                  disabled={fixed}
                  aria-describedby={fixed ? `${id}-parents` : undefined}
                  checked={parents.includes(candidate.id)}
                  onChange={() => setParents(toggled(parents, candidate.id))}
                />
                {t('workitem:form.candidate', { name: candidate.name, key: candidate.key })}
              </label>
            </p>
          ))}
        </fieldset>
        <p>
          <label>
            <input
              type="checkbox"
              disabled={rootReason !== null}
              aria-describedby={rootReason === null ? unusableId : `${id}-root`}
              checked={mayBeRoot}
              onChange={() => setRoot(!root)}
            />
            {t('workitem:form.mayBeRoot')}
          </label>{' '}
          {rootReason !== null && <small id={`${id}-root`}>{rootReason}</small>}
        </p>
        {unusableId !== undefined && <p id={unusableId}>{t('workitem:form.unusableHint')}</p>}
        {error !== null && <p role="alert">{error}</p>}
        {/* `disabled` nähme dem Knopf in Chromium den Fokus. */}
        <button ref={submitButton} type="submit" aria-disabled={props.busy}>
          {type === null ? t('project:common.create') : t('project:common.save')}
        </button>{' '}
        <button type="button" onClick={props.onClose}>
          {t('project:common.cancel')}
        </button>
      </form>
    </Dialog>
  );
}

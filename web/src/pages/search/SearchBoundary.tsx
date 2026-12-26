import { Component, type JSX, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useLocation, useNavigate } from 'react-router';

interface Props {
  /** Eintrag im Verlauf; mit einem neuen beginnt die Anzeige von vorn. */
  entry: string;
  fallback: ReactNode;
  children: ReactNode;
}

interface State {
  entry: string;
  hasFailed: boolean;
}

class Boundary extends Component<Props, State> {
  override state: State = { entry: this.props.entry, hasFailed: false };

  static getDerivedStateFromError(): Partial<State> {
    return { hasFailed: true };
  }

  static getDerivedStateFromProps({ entry }: Props, state: State): State | null {
    return entry === state.entry ? null : { entry, hasFailed: false };
  }

  override render(): ReactNode {
    return this.state.hasFailed ? this.props.fallback : this.props.children;
  }
}

/** Fängt Fehler der Anzeige ab: Der Filter kommt von außen und darf nie die ganze Anwendung leeren. */
export function SearchBoundary(props: {
  /** Setzt den Fokus; der Knopf „Filter verwerfen“ verschwindet mit dem Klick. */
  onDiscard(): void;
  children: ReactNode;
}): JSX.Element {
  const { t } = useTranslation(['search']);
  const { key, hash, pathname } = useLocation();
  const navigate = useNavigate();
  const fallback = (
    <>
      <p role="alert">{t('search:page.crashed')}</p>
      <p>
        <button
          type="button"
          onClick={() => {
            props.onDiscard();
            void navigate({ pathname, hash: '' });
          }}
        >
          {t('search:page.discard')}
        </button>
      </p>
    </>
  );
  return (
    <Boundary entry={`${key} ${hash}`} fallback={fallback}>
      {props.children}
    </Boundary>
  );
}

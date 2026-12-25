import { useCallback } from 'react';
import { useTranslation } from 'react-i18next';
import type { Issue } from './issues';

/** Liefert eine Funktion, die einen Verstoß als Satz zeigt. */
export function useIssueText(): (issue: Issue) => string {
  const { t } = useTranslation(['workflow', 'errors']);
  return useCallback(
    (issue) => {
      switch (issue.kind) {
        case 'rule':
          return t(`workflow:rules.${issue.code}`);
        case 'problem':
          return t(`workflow:problems.${issue.code}`);
        case 'input':
          return t(`workflow:input.${issue.code}`);
        case 'name':
          return t('errors:workflow.nameInvalid');
        case 'unknown':
          return t('workflow:editor.unknownIssue', { code: issue.code });
      }
    },
    [t],
  );
}

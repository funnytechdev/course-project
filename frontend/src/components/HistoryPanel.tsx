import { Button, Group, Header, Panel, PanelHeader, Placeholder, SimpleCell, Spinner, Text } from '@vkontakte/vkui';
import { observer } from 'mobx-react-lite';
import { useState } from 'react';
import { formatDate, resultCopy as copy } from '../resultCopy';
import type { CandidateStore } from '../state/candidateStore';
import { ErrorMessage, Pending } from './ErrorMessage';

const PAGE_SIZE = 10;

export function firstLine(text: string, max = 80): string {
  const line = text.trim().split(/\r?\n/, 1)[0] ?? '';
  return line.length > max ? `${line.slice(0, max - 1)}…` : line;
}

interface HistoryPanelProps {
  id: string;
  store: CandidateStore;
}

export const HistoryPanel = observer(function HistoryPanel({ id, store }: HistoryPanelProps) {
  const loading = store.historyState === 'loading' || store.historyState === 'idle';
  const hasItems = store.items.length > 0;
  const loggingOut = store.logoutState === 'loading';
  const [visible, setVisible] = useState(PAGE_SIZE);

  return (
    <Panel id={id}>
      <PanelHeader>
        <span className="cv-panel-title">{copy.history}</span>
      </PanelHeader>
      <Group>
        <div className="cv-toolbar">
          <Text className="cv-hint">Вы вошли как {store.user?.email}</Text>
          <div className="cv-actions">
            <Button size="m" data-testid="new-analysis" onClick={store.openCreate}>
              {copy.newAnalysis}
            </Button>
            <Button size="m" mode="secondary" disabled={loading} onClick={() => void store.loadHistory()}>
              Обновить
            </Button>
            <Button
              size="m"
              mode="tertiary"
              data-testid="logout"
              disabled={loggingOut}
              before={loggingOut ? <Spinner size="small" noColor aria-hidden /> : undefined}
              onClick={() => void store.logout()}
            >
              {loggingOut ? 'Выходим…' : 'Выйти'}
            </Button>
          </div>
        </div>
        <ErrorMessage message={store.authError} onRetry={() => void store.logout()} retryLabel="Выйти ещё раз" />
      </Group>

      <Group header={<Header>{copy.newestFirst}</Header>}>
        {loading && <Pending text={hasItems ? copy.refreshHistory : copy.loadHistory} />}
        <ErrorMessage
          message={
            store.historyError === null
              ? null
              : hasItems
                ? `${store.historyError} ${copy.cachedHistory}`
                : store.historyError
          }
          onRetry={() => void store.loadHistory()}
        />
        {store.historyState === 'success' && !hasItems && (
          <Placeholder
            header={copy.emptyTitle}
            action={
              <Button size="m" onClick={store.openCreate}>
                {copy.upload}
              </Button>
            }
          >
            {copy.emptyBody}
          </Placeholder>
        )}
        {hasItems && (
          <div aria-busy={loading}>
            {store.items.slice(0, visible).map((item) => (
              <SimpleCell
                key={item.analysis_id}
                data-testid={`analysis-${item.analysis_id}`}
                onClick={() => void store.selectAnalysis(item.analysis_id)}
                subtitle={`${copy.source(item.score_source)} · ${formatDate(item.created_at)}`}
                after={<Text className="cv-score-badge">{copy.score(item.result.score)}</Text>}
                expandable="always"
              >
                {firstLine(item.vacancy_text) || copy.unnamed}
              </SimpleCell>
            ))}
            {visible < store.items.length && (
              <Button mode="secondary" onClick={() => setVisible((count) => count + PAGE_SIZE)}>
                {copy.more} ({Math.min(PAGE_SIZE, store.items.length - visible)})
              </Button>
            )}
          </div>
        )}
      </Group>
    </Panel>
  );
});

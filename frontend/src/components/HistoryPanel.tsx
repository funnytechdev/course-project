import { Button, Group, Header, Panel, PanelHeader, Placeholder, SimpleCell, Spinner, Text } from '@vkontakte/vkui';
import { observer } from 'mobx-react-lite';
import type { CandidateStore } from '../state/candidateStore';
import { ErrorMessage, Pending } from './ErrorMessage';

const dateFormat = new Intl.DateTimeFormat('ru-RU', { dateStyle: 'medium', timeStyle: 'short' });

export function formatDate(iso: string): string {
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? iso : dateFormat.format(date);
}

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

  return (
    <Panel id={id}>
      <PanelHeader>
        <span className="cv-panel-title">История анализов</span>
      </PanelHeader>
      <Group>
        <div className="cv-toolbar">
          <Text className="cv-hint">Вы вошли как {store.user?.email}</Text>
          <div className="cv-actions">
            <Button size="m" data-testid="new-analysis" onClick={store.openCreate}>
              Новый анализ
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

      <Group header={<Header>Ваши анализы — сначала новые</Header>}>
        {loading && <Pending text={hasItems ? 'Обновляем историю…' : 'Загружаем историю анализов…'} />}
        <ErrorMessage
          message={
            store.historyError === null
              ? null
              : hasItems
                ? `${store.historyError} Ниже — список, загруженный раньше.`
                : store.historyError
          }
          onRetry={() => void store.loadHistory()}
        />
        {store.historyState === 'success' && !hasItems && (
          <Placeholder
            header="Анализов пока нет"
            action={
              <Button size="m" onClick={store.openCreate}>
                Загрузить резюме
              </Button>
            }
          >
            Загрузите резюме и вставьте текст вакансии — оценка совпадения появится здесь.
          </Placeholder>
        )}
        {hasItems && (
          <div aria-busy={loading}>
            {store.items.map((item) => (
              <SimpleCell
                key={item.analysis_id}
                data-testid={`analysis-${item.analysis_id}`}
                onClick={() => void store.selectAnalysis(item.analysis_id)}
                subtitle={formatDate(item.created_at)}
                after={<Text className="cv-score-badge">{item.result.score} из 100</Text>}
                expandable="always"
              >
                {firstLine(item.vacancy_text) || 'Вакансия без заголовка'}
              </SimpleCell>
            ))}
          </div>
        )}
      </Group>
    </Panel>
  );
});

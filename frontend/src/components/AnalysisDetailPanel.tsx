import { Button, Group, Header, Panel, PanelHeader, PanelHeaderBack, Text, Title } from '@vkontakte/vkui';
import { observer } from 'mobx-react-lite';
import type { CandidateStore } from '../state/candidateStore';
import { ErrorMessage, Pending } from './ErrorMessage';
import { formatDate } from './HistoryPanel';

interface AnalysisDetailPanelProps {
  id: string;
  store: CandidateStore;
}

export const AnalysisDetailPanel = observer(function AnalysisDetailPanel({ id, store }: AnalysisDetailPanelProps) {
  const analysis = store.detail;
  const selectedId = store.selectedId;
  // Повтор не поможет, если запись чужая или её нет: тогда только «К истории».
  const retryable = store.detailFailureKind !== 'forbidden' && store.detailFailureKind !== 'not-found';

  return (
    <Panel id={id}>
      <PanelHeader before={<PanelHeaderBack label="История" onClick={store.openList} />}>Результат</PanelHeader>
      <Group>
        {store.detailState === 'loading' && <Pending text="Загружаем результат…" />}
        <ErrorMessage
          message={store.detailError}
          onRetry={retryable && selectedId !== null ? () => void store.selectAnalysis(selectedId) : undefined}
          extra={
            <Button mode="tertiary" size="m" onClick={store.openList}>
              К истории
            </Button>
          }
        />
        {analysis !== null && store.detailState === 'success' && (
          <div className="cv-result" data-testid="analysis-result">
            <Text className="cv-hint">Совпадение резюме с вакансией</Text>
            <Title level="1" data-testid="score">
              {analysis.result.score} из 100
            </Title>
            <Text className="cv-hint">Анализ от {formatDate(analysis.created_at)}</Text>
            {analysis.score_source === 'random-v1' && (
              <Text className="cv-hint">
                Учебная оценка: пока она выбирается случайно, а не по содержанию резюме. Сравнение по смыслу появится,
                когда подключим модель.
              </Text>
            )}
            <div className="cv-actions">
              <Button size="m" onClick={store.openCreate}>
                Новый анализ
              </Button>
              <Button size="m" mode="secondary" onClick={store.openList}>
                К истории
              </Button>
            </div>
          </div>
        )}
      </Group>
      {analysis !== null && store.detailState === 'success' && (
        <Group header={<Header>Текст вакансии</Header>}>
          <Text className="cv-vacancy" data-testid="analysis-vacancy">
            {analysis.vacancy_text}
          </Text>
        </Group>
      )}
    </Panel>
  );
});

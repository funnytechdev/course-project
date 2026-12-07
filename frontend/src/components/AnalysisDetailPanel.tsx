import { Button, Group, Header, Panel, PanelHeader, PanelHeaderBack, Text, Title } from '@vkontakte/vkui';
import { observer } from 'mobx-react-lite';
import type { CandidateStore } from '../state/candidateStore';
import { ErrorMessage, Pending } from './ErrorMessage';
import { formatDate, resultCopy as copy } from '../resultCopy';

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
      <PanelHeader before={<PanelHeaderBack label={copy.back} onClick={store.openList} />}>{copy.title}</PanelHeader>
      <Group>
        {store.detailState === 'loading' && <Pending text={copy.loading} />}
        <ErrorMessage
          message={store.detailError}
          onRetry={retryable && selectedId !== null ? () => void store.selectAnalysis(selectedId) : undefined}
          extra={
            <Button mode="tertiary" size="m" onClick={store.openList}>
              {copy.back}
            </Button>
          }
        />
        {analysis !== null && store.detailState === 'success' && (
          <div className="cv-result" data-testid="analysis-result">
            <Text className="cv-hint">{copy.label}</Text>
            <Title level="1" data-testid="score">
              {copy.score(analysis.result.score)}
            </Title>
            <Text>{copy.explanation(analysis.score_source)}</Text>
            <div className="cv-actions">
              <Button size="m" onClick={store.compareAgain}>
                {copy.compare}
              </Button>
              <Button size="m" mode="secondary" onClick={store.openList}>
                {copy.back}
              </Button>
            </div>
            <Text className="cv-hint">{copy.source(analysis.score_source)} · {formatDate(analysis.created_at)}</Text>
          </div>
        )}
      </Group>
      {analysis !== null && store.detailState === 'success' && (
        <Group header={<Header>{copy.vacancy}</Header>}>
          <Text className="cv-vacancy" data-testid="analysis-vacancy">
            {analysis.vacancy_text}
          </Text>
        </Group>
      )}
    </Panel>
  );
});

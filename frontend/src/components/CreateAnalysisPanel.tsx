import {
  Button,
  File as FileButton,
  FormItem,
  Group,
  Header,
  Panel,
  PanelHeader,
  PanelHeaderBack,
  Progress,
  Spinner,
  Text,
  Textarea,
} from '@vkontakte/vkui';
import { observer } from 'mobx-react-lite';
import type { FormEvent } from 'react';
import type { CandidateStore } from '../state/candidateStore';
import { describeLimits, formatBytes } from '../state/formRules';
import { ErrorMessage, Notice, Pending } from './ErrorMessage';
import { useNow } from './useNow';

interface CreateAnalysisPanelProps {
  id: string;
  store: CandidateStore;
}

// Контракт синхронный: стадий анализа сервер не сообщает. Поэтому текст ожидания
// меняется по времени и объясняет, чего ждём, а не изображает несуществующие стадии.
export function analysisWaitText(elapsedMs: number): string {
  if (elapsedMs < 5000) return 'Файл получен. Сравниваем резюме с вакансией…';
  if (elapsedMs < 15000) return 'Анализ идёт дольше обычного: сервер ещё считает оценку. Не закрывайте страницу.';
  return 'Всё ещё считаем. Если ответа не будет, мы покажем причину и сохраним введённое, чтобы повторить.';
}

export const CreateAnalysisPanel = observer(function CreateAnalysisPanel({ id, store }: CreateAnalysisPanelProps) {
  const limits = store.limits;
  const loading = store.createState === 'loading';
  const now = useNow(store.createPhase === 'analyzing', 500);
  const file = store.resumeFile;
  const resumeMessage = store.resumeMessage;
  const vacancyMessage = store.vacancyMessage;
  const accept = [...limits.resumeFormats, 'text/plain'].join(',');

  let pendingText: string | null = null;
  if (loading && store.createPhase === 'analyzing' && store.analyzingSince !== null) {
    pendingText = analysisWaitText(now - store.analyzingSince);
  } else if (loading) {
    pendingText = `Отправляем файл… ${Math.round(store.uploadProgress * 100)} %`;
  }

  function submit(event: FormEvent) {
    event.preventDefault();
    void store.submitAnalysis();
  }

  return (
    <Panel id={id}>
      <PanelHeader before={<PanelHeaderBack label="История" onClick={store.openList} />}>Новый анализ</PanelHeader>
      <Group header={<Header>Сравнить резюме с вакансией</Header>}>
        <form onSubmit={submit} noValidate>
          <FormItem
            top="Файл резюме"
            status={resumeMessage !== null ? 'error' : file !== null && store.resumeCheck === 'success' ? 'valid' : 'default'}
            bottom={resumeMessage ?? (file !== null && store.resumeCheck === 'success' ? 'Файл подходит.' : null)}
            bottomId="resume-file-message"
          >
            {/* Ограничения видны до выбора файла. */}
            <Text className="cv-hint" id="resume-file-limits">
              {describeLimits(limits)}
            </Text>
            {store.needsFileAgain && (
              <Notice message="Текст вакансии сохранён. Файл резюме браузер не запоминает — выберите его снова." />
            )}
            <div className="cv-file">
              <FileButton
                data-testid="resume-file"
                accept={accept}
                mode="secondary"
                size="m"
                disabled={loading}
                aria-describedby={resumeMessage !== null ? 'resume-file-limits resume-file-message' : 'resume-file-limits'}
                onChange={(event) => {
                  const chosen = event.target.files?.[0] ?? null;
                  // Сбрасываем значение, чтобы повторный выбор того же файла снова проверялся.
                  event.target.value = '';
                  if (chosen !== null) void store.chooseFile(chosen);
                }}
              >
                {file === null ? 'Выбрать файл' : 'Выбрать другой файл'}
              </FileButton>
              {file !== null && (
                <Text className="cv-file__name" data-testid="resume-file-name">
                  {file.name} · {formatBytes(file.size)}
                </Text>
              )}
            </div>
            {store.resumeCheck === 'loading' && <Pending text="Проверяем файл…" />}
          </FormItem>

          <FormItem
            topNode={
              <FormItem.Top>
                <FormItem.TopLabel htmlFor="vacancy-text">Текст вакансии</FormItem.TopLabel>
                <FormItem.TopAside id="vacancy-counter">
                  {store.vacancyLength.toLocaleString('ru-RU')} / {limits.vacancyMaxChars.toLocaleString('ru-RU')}
                </FormItem.TopAside>
              </FormItem.Top>
            }
            status={vacancyMessage !== null ? 'error' : 'default'}
            bottom={vacancyMessage}
            bottomId="vacancy-message"
          >
            <Textarea
              id="vacancy-text"
              data-testid="vacancy"
              rows={8}
              placeholder="Вставьте сюда текст вакансии целиком"
              value={store.vacancyText}
              disabled={loading}
              aria-invalid={vacancyMessage !== null}
              aria-describedby={vacancyMessage !== null ? 'vacancy-counter vacancy-message' : 'vacancy-counter'}
              onChange={(event) => store.setVacancy(event.target.value)}
              onBlur={store.touchVacancy}
            />
          </FormItem>

          <ErrorMessage
            message={store.createError}
            onRetry={store.canSubmit ? () => void store.submitAnalysis() : undefined}
            extra={<Button type="button" mode="tertiary" size="m" onClick={store.openList}>К истории</Button>}
          />

          <FormItem>
            <Button
              type="submit"
              size="l"
              stretched
              data-testid="create"
              disabled={!store.canSubmit}
              before={loading ? <Spinner size="small" noColor aria-hidden /> : undefined}
            >
              {loading ? (store.createPhase === 'analyzing' ? 'Анализируем…' : 'Отправляем…') : 'Сравнить'}
            </Button>
            {store.submitHint !== null && <Text className="cv-hint">{store.submitHint}</Text>}
          </FormItem>

          {pendingText !== null && (
            <Pending text={pendingText}>
              {store.createPhase === 'sending' && <Progress value={Math.round(store.uploadProgress * 100)} aria-hidden />}
            </Pending>
          )}
        </form>
      </Group>
    </Panel>
  );
});

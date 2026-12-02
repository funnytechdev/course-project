import { Group, Panel, PanelHeader, SplitCol, SplitLayout, View } from '@vkontakte/vkui';
import { observer } from 'mobx-react-lite';
import { useEffect } from 'react';
import { AnalysisDetailPanel } from '../components/AnalysisDetailPanel';
import { CreateAnalysisPanel } from '../components/CreateAnalysisPanel';
import { ErrorMessage, Pending } from '../components/ErrorMessage';
import { HistoryPanel } from '../components/HistoryPanel';
import { LoginPanel } from '../components/LoginPanel';
import type { CandidateStore } from '../state/candidateStore';

interface AppProps {
  store: CandidateStore;
  loginHint?: string;
}

// Экран выбирается только по store.screen. Пока идёт стартовый GET /me, виден лишь
// индикатор проверки входа — ни формы входа, ни защищённых данных.
export const App = observer(function App({ store, loginHint }: AppProps) {
  useEffect(() => {
    void store.start();
  }, [store]);

  return (
    <SplitLayout center>
      <SplitCol autoSpaced maxWidth={720} width="100%">
        <View activePanel={store.screen}>
          <Panel id="starting">
            <PanelHeader>
              <span className="cv-panel-title">CV Match</span>
            </PanelHeader>
            <Group>
              {store.startState !== 'error' && <Pending text="Проверяем, выполнен ли вход…" />}
              <ErrorMessage message={store.startError} onRetry={() => void store.start()} />
            </Group>
          </Panel>
          <LoginPanel id="login" store={store} hint={loginHint} />
          <HistoryPanel id="list" store={store} />
          <CreateAnalysisPanel id="create" store={store} />
          <AnalysisDetailPanel id="detail" store={store} />
        </View>
      </SplitCol>
    </SplitLayout>
  );
});

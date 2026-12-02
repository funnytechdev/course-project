import { AdaptivityProvider, AppRoot, ConfigProvider } from '@vkontakte/vkui';
import '@vkontakte/vkui/dist/vkui.css';
import { createRoot } from 'react-dom/client';
import { createHttpApi } from './api/httpApi';
import { createMockApi, MOCK_PASSWORD } from './api/mockApi';
import { App } from './app/App';
import './app/app.css';
import { loadConfig, VACANCY_MAX_CHARS } from './config';
import { CandidateStore } from './state/candidateStore';

function bootstrap() {
  try {
    const config = loadConfig();
    const limits = {
      resumeMaxBytes: config.resumeMaxBytes,
      resumeFormats: config.resumeFormats,
      vacancyMaxChars: VACANCY_MAX_CHARS,
    };
    const api =
      config.apiMode === 'http'
        ? createHttpApi({ baseUrl: config.apiBaseUrl })
        : createMockApi({ delayMs: 400, analysisDelayMs: config.mockAnalysisMs, resumeMaxBytes: config.resumeMaxBytes });
    const store = new CandidateStore(api, { limits });
    const loginHint =
      config.apiMode === 'mock'
        ? `Учебный режим без сервера: подойдёт любой e-mail со знаком @ и пароль ${MOCK_PASSWORD}. Данные живут до перезагрузки страницы.`
        : undefined;
    return <App store={store} loginHint={loginHint} />;
  } catch (error) {
    // Ошибка настроек сборки — для разработчика, поэтому техническим текстом.
    const detail = error instanceof Error ? error.message : String(error);
    return (
      <p role="alert" style={{ padding: 16 }}>
        Приложение не запустилось из-за неверных настроек сборки: {detail}. Исправьте .env и перезапустите frontend.
      </p>
    );
  }
}

createRoot(document.getElementById('root')!).render(
  // Без анимации переходов между экранами: в фоновой вкладке она может не завершиться,
  // и на экране остались бы оба состояния сразу; к тому же меньше движения.
  <ConfigProvider transitionMotionEnabled={false}>
    <AdaptivityProvider>
      <AppRoot>{bootstrap()}</AppRoot>
    </AdaptivityProvider>
  </ConfigProvider>,
);

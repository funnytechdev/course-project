import { createRoot } from 'react-dom/client';
import { ConfigProvider, AdaptivityProvider, AppRoot } from '@vkontakte/vkui';
import '@vkontakte/vkui/dist/vkui.css';

// Supplied bootstrap, not the finished screens/store/API module.
createRoot(document.getElementById('root')!).render(
  <ConfigProvider><AdaptivityProvider><AppRoot>
    <p>EDU: конфигурация загружена. Экраны, store и API-функции пишет студент.</p>
  </AppRoot></AdaptivityProvider></ConfigProvider>,
);

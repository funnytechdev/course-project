import { defineConfig } from 'vite';

// Прокси dev-сервера: страница и API на одном адресе (127.0.0.1:5173), поэтому
// HttpOnly-cookie сеанса уходит с каждым запросом без CORS. Цель — переменной
// API_PROXY_TARGET (без префикса VITE_, в браузер не попадает); в compose это backend:8080.
const proxyTarget = process.env.API_PROXY_TARGET?.trim() || 'http://backend:8080';

export default defineConfig({
  server: {
    // Локальный адрес не делает каркас публичным сервисом: compose публикует порт только на 127.0.0.1.
    host: '0.0.0.0',
    port: 5173,
    strictPort: true,
    // Acceptance runs inside the Compose network under this service name.
    allowedHosts: ['frontend'],
    proxy: {
      '/api': { target: proxyTarget },
      '/health': { target: proxyTarget },
    },
  },
});

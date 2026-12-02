import { defineConfig } from 'vite';

// Стартовый Vite-каркас служит пустой точкой входа для занятия 03.
export default defineConfig({
  server: {
    // Локальный адрес не делает каркас публичным сервисом.
    host: '0.0.0.0',
    port: 5173,
    strictPort: true,
    // Acceptance runs inside the Compose network under this service name.
    allowedHosts: ['frontend'],
  },
});

import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

export default defineConfig({
  plugins: [react()],
  test: {
    environment: 'jsdom',
    setupFiles: ['src/test/setup.ts'],
    include: ['src/**/*.test.{ts,tsx}', 'perf/**/*.test.ts'],
    globals: false,
  },
  server: {
    // Der Icon-Test liest die Liste des Servers. Ohne ausdrückliche Freigabe hinge das daran, ob oberhalb von `web/` zufällig
    // eine Datei wie `pnpm-workspace.yaml` liegt.
    fs: { allow: ['.', '../app/src/main/kotlin/org/protrack/workitem/WorkItemTypes.kt'] },
    proxy: { '/api': 'http://localhost:8080' },
  },
  preview: {
    host: '127.0.0.1',
    port: 4173,
    strictPort: true,
  },
});

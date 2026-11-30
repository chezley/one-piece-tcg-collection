import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vitest/config';

// The website ships the same version as the iOS and Android apps: all three
// read the repo-root VERSION file (see tools/version.py).
const appVersion = readFileSync(fileURLToPath(new URL('../VERSION', import.meta.url)), 'utf8').trim();

export default defineConfig({
  // Relative asset paths so the build works from any host or sub-path
  // (GitHub Pages, a CDN folder, …). Routing uses the URL hash for the same reason.
  base: './',
  plugins: [react()],
  define: {
    __APP_VERSION__: JSON.stringify(appVersion),
  },
  test: {
    environment: 'node',
  },
});

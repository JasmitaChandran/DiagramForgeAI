import { defineConfig } from '@playwright/test'

const target = process.env.E2E_BASE_URL

export default defineConfig({
  testDir: 'e2e',
  use: {
    channel: process.env.PW_CHANNEL,
    baseURL: target || 'http://127.0.0.1:4173',
    screenshot: 'only-on-failure',
    viewport: { width: 1440, height: 900 },
  },
  webServer: target ? undefined : {
    command: 'npm run preview -- --host 127.0.0.1 --strictPort',
    url: 'http://127.0.0.1:4173',
  },
})

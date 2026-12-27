import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: '.',
  testMatch: 'portfolio.spec.ts',
  outputDir: '../portfolio-results',
  use: { channel: process.env.PW_CHANNEL, baseURL: 'http://127.0.0.1:4182/showcase/', screenshot: 'only-on-failure' },
  webServer: {
    command: 'cd .. && npm run preview -- --outDir portfolio-dist --base /showcase/ --host 127.0.0.1 --port 4182 --strictPort',
    url: 'http://127.0.0.1:4182/showcase/',
  },
})

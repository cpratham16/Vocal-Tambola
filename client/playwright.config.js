import { defineConfig } from '@playwright/test'

const release = process.env.E2E_RELEASE === '1'
const pin = process.env.E2E_SPKI
if (release && !/^[a-zA-Z0-9+/]{43}=$/.test(pin || '')) throw Error('Missing release certificate pin')

export default defineConfig({
  testDir: './e2e',
  timeout: 390000,
  expect: { timeout: 12000 },
  workers: 1,
  use: {
    baseURL: release ? 'https://localhost:18443' : 'http://127.0.0.1:5173',
    launchOptions: release ? { args: ['--ignore-certificate-errors-spki-list=' + pin] } : {},
    channel: process.env.BROWSER_CHANNEL || undefined,
    reducedMotion: 'reduce',
  },
  webServer: release ? undefined : {
    command: 'npm run dev -- --host 127.0.0.1 --strictPort',
    url: 'http://127.0.0.1:5173',
    reuseExistingServer: false,
  },
})

import { defineConfig, devices } from '@playwright/test'

const port = Number(process.env.MATRIMONY_E2E_UI_PORT)
if (process.env.MATRIMONY_E2E_ENABLED !== 'true' || !Number.isInteger(port) || port < 1024) {
  throw new Error('Run npm run test:e2e to start the isolated Matrimony test services.')
}

const baseURL = 'http://127.0.0.1:' + port
const preview = process.env.MATRIMONY_E2E_PREVIEW === '1'
const serve = preview ? 'npm run build && npm run preview' : 'npm run dev'
export default defineConfig({
  testDir: './e2e',
  workers: 1,
  timeout: 90_000,
  reporter: 'list',
  use: {
    ...devices['Desktop Chrome'],
    baseURL,
    channel: process.env.MATRIMONY_E2E_BROWSER_CHANNEL,
    headless: process.env.MATRIMONY_E2E_HEADED !== '1',
  },
  webServer: {
    command: serve + ' -- --host 127.0.0.1 --strictPort --port ' + port,
    url: baseURL + '/api/auth/csrf',
    reuseExistingServer: false,
  },
})

import { env } from 'node:process'
import { defineConfig, devices } from '@playwright/test'

const port = Number(env.MATRIMONY_E2E_UI_PORT)
if (env.MATRIMONY_E2E_ENABLED !== 'true' || !Number.isInteger(port) || port < 1024) {
  throw new Error('Run npm run test:e2e to start the isolated Matrimony test services.')
}

const baseURL = 'http://127.0.0.1:' + port
const preview = env.MATRIMONY_E2E_PREVIEW === '1'
const serve = preview ? 'npm run build && npm run preview' : 'npm run dev'
export default defineConfig({
  testDir: './e2e',
  workers: 1,
  timeout: 90_000,
  reporter: 'list',
  use: {
    ...devices['Desktop Chrome'],
    baseURL,
    channel: env.MATRIMONY_E2E_BROWSER_CHANNEL,
    headless: env.MATRIMONY_E2E_HEADED !== '1',
    launchOptions: { args: ['--use-fake-device-for-media-stream', '--use-fake-ui-for-media-stream'] },
  },
  webServer: {
    command: serve + ' -- --host 127.0.0.1 --strictPort --port ' + port,
    url: baseURL + '/api/auth/csrf',
    reuseExistingServer: false,
  },
})

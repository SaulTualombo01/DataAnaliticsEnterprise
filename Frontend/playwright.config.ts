import { defineConfig, devices } from '@playwright/test'

// Puertos reservados por el equipo para pruebas: 4173 en modo demostración y 4174 en modo real.
const DEMO_URL = 'http://127.0.0.1:4173'
const REAL_URL = 'http://127.0.0.1:4174'

export default defineConfig({
  // e2e: pruebas del shell compartido. qa-e2e: pruebas de la vista de analítica (M4).
  testDir: '.',
  testMatch: ['e2e/**/*.spec.ts', 'qa-e2e/**/*.spec.ts'],
  fullyParallel: true,
  outputDir: 'test-results/shell-demo',
  forbidOnly: Boolean(process.env.CI),
  retries: 0,
  workers: process.env.CI ? 2 : undefined,
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: DEMO_URL,
    headless: true,
    trace: 'retain-on-failure',
    launchOptions: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH ? { executablePath: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH } : {},
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: [
    { command: 'npm run dev:demo -- --port 4173', url: DEMO_URL, reuseExistingServer: false },
    { command: 'npm run dev -- --port 4174', url: REAL_URL, reuseExistingServer: false },
  ],
})

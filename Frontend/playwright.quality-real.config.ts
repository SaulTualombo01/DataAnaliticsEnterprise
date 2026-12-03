import {defineConfig, devices} from '@playwright/test';

export default defineConfig({
    testDir: '.',
    testMatch: 'quality-real.spec.ts',
    timeout: 60000,
    workers: 1,
    retries: 0,
    reporter: 'list',
    outputDir: 'test-results/quality-real',
    use: {...devices['Desktop Chrome'],baseURL:'http://127.0.0.1:4175',headless:true,trace:'retain-on-failure',reducedMotion:'reduce'},
    webServer: {command:'npm run dev -- --port 4175',url:'http://127.0.0.1:4175',reuseExistingServer:false},
});

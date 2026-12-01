// Playwright official runner configuration and page-route fixture pattern.
import { defineConfig } from '@playwright/test'

export default defineConfig({
    testDir: './e2e',
    workers: 1,
    retries: 0,
    use: {
        baseURL: 'http://127.0.0.1:15173',
        channel: process.env.PW_CHANNEL || undefined,
        trace: 'retain-on-failure'
    },
    webServer: {
        command: 'npm run dev -- --host 127.0.0.1 --port 15173 --strictPort',
        url: 'http://127.0.0.1:15173',
        reuseExistingServer: false
    }
})

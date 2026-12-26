import { defineConfig } from '@playwright/test';
import { resolve } from 'node:path';

export default defineConfig({
    testDir: '.',
    forbidOnly: true,
    retries: 0,
    reporter: 'list',
    outputDir: resolve(__dirname, '../../build/test-results/documentation'),
    use: {
        baseURL: 'http://127.0.0.1:6107/',
        trace: 'retain-on-failure',
    },
    // Serves the output of `pnpm run docs:build`.
    webServer: {
        command: 'pnpm --dir .. exec docusaurus serve --dir build --host 127.0.0.1 --port 6107 --no-open',
        cwd: __dirname,
        url: 'http://127.0.0.1:6107/developer/intro',
        reuseExistingServer: false,
    },
});

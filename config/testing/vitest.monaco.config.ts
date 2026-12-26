/**
 * Vitest configuration for the Monaco editor *integration* specs.
 *
 * These specs exercise Monaco's real text-editing engine (insert/replace/cursor/selection) via the
 * editor action adapters, so — unlike the rest of the client suite — they must run against the REAL
 * `monaco-editor` package rather than the lightweight mock used everywhere else.
 *
 * Run as a separate Vitest project so the global `monaco-editor` -> mock alias in vitest.config.ts is
 * not applied here.
 */
import { defineConfig } from 'vitest/config';
import angular from '@analogjs/vite-plugin-angular';
import path from 'node:path';

const repoRoot = path.resolve(__dirname, '../..');

export default defineConfig({
    root: repoRoot,
    logLevel: 'error',
    resolve: {
        alias: {
            // Real Monaco (no mock) for these integration specs.
            'monaco-editor': path.resolve(repoRoot, 'node_modules/monaco-editor/esm/vs/editor/editor.api.js'),
            app: path.resolve(repoRoot, 'src/main/webapp/app'),
            test: path.resolve(repoRoot, 'src/test/javascript/spec'),
            src: path.resolve(repoRoot, 'src'),
            // Angular's test compiler emits root-relative shared stylesheet imports.
            '/src': path.resolve(repoRoot, 'src'),
        },
    },
    plugins: [angular({ jit: true, fastCompile: true, tsconfig: path.resolve(repoRoot, 'tsconfig.json') })],
    test: {
        name: 'monaco-integration',
        globals: true,
        pool: 'forks',
        environment: 'jsdom',
        setupFiles: ['src/test/javascript/spec/vitest-test-setup.ts', 'src/test/javascript/spec/vitest-monaco-setup.ts'],
        include: ['src/test/javascript/spec/integration/monaco-editor/**/*.spec.ts'],
        exclude: ['**/node_modules/**', '**/build/**'],
        testTimeout: 15000,
        reporters: ['default'],
        server: {
            deps: {
                // @tumaet/ui-angular imports `dayjs/esm`, a directory, which only a bundler resolves: Node rejects directory imports of ES
                // modules, so Vite has to transform the package instead of leaving it to Node.
                inline: [/@tumaet\/apollon/, /@tumaet\/ui-angular/, /html-diff-ts/, /monaco-editor/],
            },
        },
    },
});

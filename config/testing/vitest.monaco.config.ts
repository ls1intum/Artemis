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
import { clientProject, clientTestOptions } from './vitest.shared';

export default defineConfig({
    // Real Monaco (no mock) for these integration specs.
    ...clientProject({ monacoEditor: 'node_modules/monaco-editor/esm/vs/editor/editor.api.js', tsconfig: 'tsconfig.json' }),
    test: {
        ...clientTestOptions,
        name: 'monaco-integration',
        setupFiles: ['src/test/javascript/spec/vitest-test-setup.ts', 'src/test/javascript/spec/vitest-monaco-setup.ts'],
        include: ['src/test/javascript/spec/integration/monaco-editor/**/*.spec.ts'],
        exclude: ['**/node_modules/**', '**/build/**'],
        testTimeout: 15000,
        reporters: ['default'],
    },
});

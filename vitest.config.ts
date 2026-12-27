/**
 * Vitest Configuration for Artemis Angular Tests
 *
 * Uses @analogjs/vite-plugin-angular for Angular compilation with Vitest.
 *
 * The entire Angular client runs on Vitest, so the spec/coverage globs are broad (all of
 * src/main/webapp/app) rather than an explicit per-module allowlist. The only exceptions:
 *   - the Monaco editor *integration* specs run against the real Monaco package and therefore live
 *     in a separate project (see config/testing/vitest.monaco.config.ts); they are excluded here.
 *   - generated code (openapi) and non-testable config/model/route files are excluded from coverage.
 */
import { defineConfig } from 'vitest/config';
import { clientProject, clientTestOptions } from './config/testing/vitest.shared';

const isCI = process.env.CI === 'true';

export default defineConfig({
    ...clientProject({ monacoEditor: 'src/test/javascript/spec/helpers/mocks/mock-monaco-editor.ts', tsconfig: 'config/client/tsconfig.spec.json' }),
    test: {
        ...clientTestOptions,
        setupFiles: ['src/test/javascript/spec/vitest-test-setup.ts'],
        include: [
            'src/main/webapp/app/**/*.spec.ts', // entire Angular client runs on Vitest
            'src/test/javascript/spec/integration/code-editor/**/*.spec.ts', // code-editor integration specs (mock Monaco)
        ],
        // The Monaco editor integration specs need the real Monaco package; they run in config/testing/vitest.monaco.config.ts.
        exclude: ['**/node_modules/**', '**/build/**', '**/integration/monaco-editor/**'],
        testTimeout: 10000,
        reporters: ['default', 'junit'],
        outputFile: './build/test-results/vitest/junit.xml',
        coverage: {
            provider: 'istanbul',
            reporter: isCI ? ['text', 'lcov', 'json-summary'] : ['text', 'lcov', 'html', 'json-summary'],
            reportsDirectory: 'build/test-results/vitest/coverage',
            include: ['src/main/webapp/app/**/*.ts'],
            exclude: [
                '**/node_modules/**', // exclude node_modules with third-party code
                '**/*.spec.ts', // exclude test specification files
                '**/*.route.ts', // exclude route definition files (not really testable)
                '**/*.routes.ts', // exclude route definition files (not really testable)
                '**/*.model.ts', // exclude data model files (not really testable)
                'src/main/webapp/app/openapi/**', // generated OpenAPI client (not hand-written, not tested)
                'src/main/webapp/app/core/config/dayjs.ts', // exclude dayjs configuration file (not really testable)
                'src/main/webapp/app/core/config/monaco.config.ts', // exclude monaco configuration file (not really testable)
                'src/main/webapp/app/core/config/prod.config.ts', // exclude prod configuration file (not really testable)
            ],
            thresholds: {
                // Floors set just below current actuals; ratchet up as coverage improves.
                lines: 88.8,
                statements: 88.7,
                branches: 73.6,
                functions: 86.0,
            },
        },
    },
});

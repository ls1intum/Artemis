/** Settings shared by the Vitest projects of the client: vitest.config.ts and config/testing/vitest.monaco.config.ts. */
import angular from '@analogjs/vite-plugin-angular';
import path from 'node:path';
import type { ViteUserConfig } from 'vitest/config';

const repoRoot = path.resolve(__dirname, '../..');

/** Everything outside the `test` section. The projects differ in the module that `monaco-editor` stands for. */
export function clientProject(options: { monacoEditor: string; tsconfig: string }): ViteUserConfig {
    return {
        root: repoRoot,
        // Only show errors, suppress sourcemap warnings from node_modules packages
        logLevel: 'error',
        resolve: {
            alias: {
                'monaco-editor': path.resolve(repoRoot, options.monacoEditor),
                app: path.resolve(repoRoot, 'src/main/webapp/app'),
                test: path.resolve(repoRoot, 'src/test/javascript/spec'),
                src: path.resolve(repoRoot, 'src'),
                // The Angular test compiler emits root-relative imports for shared component stylesheets.
                '/src': path.resolve(repoRoot, 'src'),
            },
        },
        css: {
            // .postcssrc.json (Tailwind) is a production-build concern. Vitest would otherwise auto-load it and run
            // PostCSS over the styles of every component. Tests don't need Tailwind generation, so run no PostCSS
            // plugins here.
            postcss: { plugins: [] },
        },
        // JIT mode required for ng-mocks compatibility; fastCompile is required under Angular 22 so the
        // plugin inlines external templateUrl/styleUrl (the two-pass JIT path's compiler markers are gone).
        plugins: [angular({ jit: true, fastCompile: true, tsconfig: path.resolve(repoRoot, options.tsconfig) })],
    };
}

export const clientTestOptions = {
    globals: true,
    // Every spec file runs in a new vm context with its own modules, globals and DOM, like in a new process, but the workers
    // keep running and reuse the compiled code of jsdom and Angular. With `forks` a third of the CPU time went into starting
    // a process, jsdom and Angular for every single file.
    pool: 'vmForks',
    // Node cannot free all of a finished context, so a worker grows with every file. It is replaced at this heap size.
    vmMemoryLimit: '2GB',
    environment: 'jsdom',
    server: {
        deps: {
            // @tumaet/ui-angular imports `dayjs/esm`, a directory, which only a bundler resolves: Node rejects directory imports of ES
            // modules, so Vite has to transform the package instead of leaving it to Node.
            inline: [/@tumaet\/apollon/, /@tumaet\/ui-angular/, /html-diff-ts/, /monaco-editor/],
        },
    },
} satisfies ViteUserConfig['test'];

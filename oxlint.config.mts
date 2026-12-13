// Lint configuration for the TypeScript and JavaScript of the client (src/main/webapp, src/test/javascript and packages/tum-aet-ui).
// Angular templates are linted by ESLint (eslint.config.mjs), because Oxlint cannot parse them. The two type-aware Angular signal rules
// run during the type check (supporting_scripts/client/type-check/type-check-client.mjs), which already builds the TypeScript program.
//
// Overrides apply in order and a later one wins, as the blocks of an ESLint flat config do. Rules with an `@angular-eslint`, `storybook`
// or `localRules` prefix run as JavaScript plugins in Oxlint's ESLint-compatible plugin API; every other rule is implemented in Oxlint.
// Documentation: documentation/docs/developer/guidelines/client-development.mdx ("Formatting, linting and type checks").
import { defineConfig } from 'oxlint';
import {
    blockLayerImportPatterns,
    clientPackageImportPatterns,
    legacyUiLibraryImportPattern,
    migratedFolders,
    noApollonModelValueImports,
    noDirectCloneDeepImports,
    noNgZoneImport,
    tumAetUiConsumerImportPatterns,
} from './config/eslint/client-lint-settings.mjs';

// Every client block of `no-restricted-imports` overrides the rule rather than extending it, so it repeats these paths.
const baseRestrictedImportPaths = [
    { name: 'dayjs', message: "Please import from 'dayjs/esm' instead." },
    { name: 'lodash', message: "Please import from 'lodash-es' instead." },
    noNgZoneImport,
];
const applicationRestrictedImportPaths = [...baseRestrictedImportPaths, noApollonModelValueImports, ...noDirectCloneDeepImports];

const unusedVariables = { vars: 'all', varsIgnorePattern: '^_', args: 'none', ignoreRestSiblings: true, caughtErrors: 'none' };

const productionTypeScript = {
    files: ['src/main/webapp/**/*.ts', 'packages/tum-aet-ui/**/*.ts'],
    excludeFiles: ['**/*.spec.ts'],
};

export default defineConfig({
    plugins: ['eslint', 'typescript'],
    jsPlugins: ['@angular-eslint/eslint-plugin', 'eslint-plugin-storybook', { name: 'localRules', specifier: './config/eslint/rules/index.mjs' }],
    // Only the rules listed here run: Oxlint would otherwise enable its whole `correctness` category.
    categories: { correctness: 'off' },
    options: { typeAware: true, reportUnusedDisableDirectives: 'error' },
    env: { builtin: true, es2026: true },
    ignorePatterns: [
        'src/main/webapp/app/openapi/**',
        'src/test/javascript/spec/stub.js',
        'packages/tum-aet-ui/coverage/**',
        'packages/tum-aet-ui/dist/**',
        'packages/tum-aet-ui/dist-pack/**',
    ],
    // ESLint's recommended rules (eslint.configs.recommended) that Oxlint implements, with the defaults of ESLint 10 where Oxlint's differ. `no-dupe-args` and `no-octal` are left out: both are
    // syntax errors in modules and in TypeScript.
    rules: {
        'constructor-super': 'error',
        'for-direction': 'error',
        'getter-return': 'error',
        'no-async-promise-executor': 'error',
        'no-case-declarations': 'error',
        'no-class-assign': 'error',
        'no-compare-neg-zero': 'error',
        'no-cond-assign': 'error',
        'no-const-assign': 'error',
        'no-constant-binary-expression': 'error',
        'no-constant-condition': ['error', { checkLoops: 'allExceptWhileTrue' }],
        'no-control-regex': 'error',
        'no-debugger': 'error',
        'no-delete-var': 'error',
        'no-dupe-class-members': 'error',
        'no-dupe-else-if': 'error',
        'no-dupe-keys': 'error',
        'no-duplicate-case': 'error',
        'no-empty': 'error',
        'no-empty-character-class': 'error',
        'no-empty-pattern': 'error',
        'no-empty-static-block': 'error',
        'no-ex-assign': 'error',
        'no-extra-boolean-cast': 'error',
        'no-fallthrough': 'error',
        'no-func-assign': 'error',
        'no-global-assign': 'error',
        'no-import-assign': 'error',
        'no-invalid-regexp': 'error',
        'no-irregular-whitespace': 'error',
        'no-loss-of-precision': 'error',
        'no-misleading-character-class': 'error',
        'no-new-native-nonconstructor': 'error',
        'no-nonoctal-decimal-escape': 'error',
        'no-obj-calls': 'error',
        'no-prototype-builtins': 'error',
        'no-redeclare': ['error', { builtinGlobals: true }],
        'no-regex-spaces': 'error',
        'no-self-assign': 'error',
        'no-setter-return': 'error',
        'no-shadow-restricted-names': ['error', { reportGlobalThis: true }],
        'no-sparse-arrays': 'error',
        'no-this-before-super': 'error',
        'no-unassigned-vars': 'error',
        'no-undef': 'error',
        'no-unexpected-multiline': 'error',
        'no-unreachable': 'error',
        'no-unsafe-finally': 'error',
        'no-unsafe-negation': 'error',
        'no-unsafe-optional-chaining': 'error',
        'no-unused-labels': 'error',
        'no-unused-private-class-members': 'error',
        'no-unused-vars': 'error',
        'no-useless-assignment': 'error',
        'no-useless-backreference': 'error',
        'no-useless-catch': 'error',
        'no-useless-escape': 'error',
        'no-with': 'error',
        'preserve-caught-error': 'error',
        'require-yield': 'error',
        'use-isnan': 'error',
        'valid-typeof': 'error',
    },
    overrides: [
        {
            files: ['packages/tum-aet-ui/**/*.mjs'],
            globals: { clearTimeout: 'readonly', console: 'readonly', process: 'readonly', setTimeout: 'readonly' },
        },
        // The rules of eslint-plugin-storybook's recommended configuration.
        {
            files: ['**/*.stories.ts', '**/*.story.ts'],
            rules: {
                'storybook/await-interactions': 'error',
                'storybook/context-in-play-function': 'error',
                'storybook/default-exports': 'error',
                'storybook/hierarchy-separator': 'warn',
                'storybook/no-redundant-story-name': 'warn',
                'storybook/no-renderer-packages': 'error',
                'storybook/prefer-pascal-case': 'warn',
                'storybook/static-csf-properties': 'error',
                'storybook/story-exports': 'error',
                'storybook/use-storybook-expect': 'error',
                'storybook/use-storybook-testing-library': 'error',
            },
        },
        {
            files: ['src/main/webapp/**/*.ts', 'packages/tum-aet-ui/**/*.ts'],
            rules: {
                // TypeScript reports undefined names itself (TS2304), with the DOM and library types that `no-undef` does not know.
                'no-undef': 'off',
                // typescript-eslint's recommended rules.
                'no-array-constructor': 'error',
                'no-unused-expressions': 'error',
                'no-unused-vars': ['error', unusedVariables],
                'no-var': 'error',
                'prefer-const': 'warn',
                'prefer-spread': 'warn',
                'typescript/ban-ts-comment': 'error',
                'typescript/no-duplicate-enum-values': 'error',
                'typescript/no-empty-object-type': 'error',
                'typescript/no-extra-non-null-assertion': 'error',
                'typescript/no-misused-new': 'error',
                'typescript/no-namespace': 'error',
                'typescript/no-require-imports': 'error',
                'typescript/no-this-alias': 'error',
                'typescript/no-unnecessary-type-constraint': 'error',
                'typescript/no-unsafe-declaration-merging': 'error',
                'typescript/no-unsafe-function-type': 'error',
                'typescript/no-wrapper-object-types': 'error',
                'typescript/prefer-as-const': 'error',
                'typescript/prefer-namespace-keyword': 'error',
                'typescript/triple-slash-reference': 'error',
                'typescript/no-deprecated': 'warn',
                'typescript/no-non-null-asserted-optional-chain': 'warn',
                // angular-eslint's recommended rules for TypeScript.
                '@angular-eslint/contextual-lifecycle': 'error',
                '@angular-eslint/no-empty-lifecycle-method': 'error',
                '@angular-eslint/no-input-rename': 'error',
                '@angular-eslint/no-inputs-metadata-property': 'error',
                '@angular-eslint/no-output-native': 'error',
                '@angular-eslint/no-output-rename': 'error',
                '@angular-eslint/no-outputs-metadata-property': 'error',
                '@angular-eslint/prefer-inject': 'error',
                '@angular-eslint/prefer-on-push-component-change-detection': 'error',
                '@angular-eslint/prefer-standalone': 'error',
                '@angular-eslint/use-lifecycle-interface': 'warn',
                '@angular-eslint/use-pipe-transform-interface': 'error',
                // Class fields initialize in declaration order, so a getter or method that reads an injected service from
                // an earlier field initializer sees `undefined` if the inject() field comes later. TypeScript only catches
                // the direct reference, not the one behind a getter or method, so keep every inject() field first.
                '@angular-eslint/inject-at-top': 'error',
                // Angular 22's @Service() is the shorthand for @Injectable({ providedIn: 'root' }) and what `ng generate
                // service` emits. It also rejects constructor injection at compile time, which matches prefer-inject.
                // Services with any other provider metadata keep @Injectable. Autofixable, with one trap: a @Pipe that is
                // also injected as a service is still reported, but @Service() cannot share a class with another Angular
                // decorator, so the autofix breaks the build with NG1006. Only the AOT compiler (`ng build`) catches that;
                // Vitest compiles JIT and tsc ignores decorators. Keep @Injectable there with a line-level disable and do
                // not run the autofix on it.
                '@angular-eslint/prefer-service-decorator': 'error',
                // A computed() whose function returns nothing is always undefined.
                '@angular-eslint/computed-must-return': 'error',
                // takeUntilDestroyed() without a DestroyRef throws NG0203 outside an injection context (ngOnInit, methods).
                '@angular-eslint/no-implicit-take-until-destroyed': 'error',
                '@angular-eslint/no-async-lifecycle-method': 'error',
                '@angular-eslint/no-duplicates-in-metadata-arrays': 'error',
                'no-case-declarations': 'off',
                'no-prototype-builtins': 'off',
                'sort-imports': ['error', { ignoreDeclarationSort: true }],
                'no-restricted-imports': ['error', { paths: applicationRestrictedImportPaths, patterns: clientPackageImportPatterns }],
                // Monaco's editor.addCommand registers a command in the process-global CommandsRegistry whose handler
                // retains the editor; it is not released on editor.dispose(), which leaks the editor and its entire
                // DOM subtree (see PR #12976). Use editor.addAction, which returns a disposable that must be stored
                // and disposed on destroy.
                'localRules/no-monaco-add-command': 'error',
                'localRules/enforce-signal-apis': 'error',
                'localRules/enforce-cleanup-on-destroy': 'warn',
                'localRules/no-navigation-in-effect': 'error',
                'localRules/no-as-unknown-cast': 'error',
                'localRules/no-as-any-cast': 'error',
                'localRules/require-chart-accessible-name': 'error',
            },
        },
        // The specs of TUM AET UI import icons from the package root, as its sources do: the kit is a published package, so it cannot depend on the modules that
        // the prebuild of this repository generates. The block repeats the other restrictions of the one above, which it overrides.
        {
            files: ['packages/tum-aet-ui/**/*.spec.ts'],
            rules: {
                'no-restricted-imports': ['error', { paths: [...baseRestrictedImportPaths, ...noDirectCloneDeepImports], patterns: tumAetUiConsumerImportPatterns }],
            },
        },
        {
            ...productionTypeScript,
            rules: {
                // Force JSON.parse results to carry an explicit type. `JSON.parse` is declared to return `any`, which
                // silently disables type checking on everything derived from it: a typo like `obj.colour` compiles and
                // yields `undefined` at runtime. Route parsing through `parseJson<T>()` (app/foundation/util/json.util),
                // whose generic defaults to `unknown`, so a caller cannot touch the result's properties without stating
                // the expected shape. The wrapper itself holds the single sanctioned `JSON.parse` (line-level disabled).
                'no-restricted-properties': [
                    'error',
                    {
                        object: 'JSON',
                        property: 'parse',
                        message:
                            'Avoid untyped JSON.parse(): its result is `any`, so property access is unchecked. Use parseJson<T>() from app/foundation/util/json.util and pass the expected type.',
                    },
                ],
                // Template literals must not stringify `any`, objects, nullish, etc. (which produce "[object Object]" /
                // "undefined"). Numbers are allowed (allowNumber default); everything else must be converted explicitly.
                'typescript/restrict-template-expressions': 'error',
                // `any` opts a value out of type checking entirely, so it is banned in production code. Specs may use it for mocks and fixtures.
                'typescript/no-explicit-any': 'error',
                // Curb unsafe `as` casts without banning `as` outright (downcasts the type system cannot infer, such as
                // `event.target as HTMLInputElement`, stay allowed):
                //   - `no-unnecessary-type-assertion` removes casts that do not change the type. Auto-fixable.
                //   - `consistent-type-assertions` with `objectLiteralTypeAssertions: 'never'` forbids `{ … } as T` on object
                //     literals, which bypasses excess-property checking. Use `satisfies T` or a type annotation instead.
                // The stronger `as any` / `as unknown` bans are the localRules above.
                'typescript/no-unnecessary-type-assertion': 'error',
                'typescript/consistent-type-assertions': ['error', { assertionStyle: 'as', objectLiteralTypeAssertions: 'never' }],
                // Bare `console.*` is invisible in production; route real diagnostics to the error reporter
                // (`captureException` from `app/core/error-reporting/capture-exception`). `globalThis` is a regression guard:
                // use `window` for browser globals.
                'no-console': 'error',
                'no-restricted-globals': [
                    'error',
                    {
                        name: 'globalThis',
                        message:
                            'Do not use globalThis in production. Use `window` for browser globals, and captureException from the error reporter for diagnostics instead of globalThis.console.',
                    },
                ],
                // A floating Promise silently swallows rejections. `await` it, attach `.then(...)/.catch(...)`, or mark it
                // deliberately fire-and-forget with `void`. `ignoreIIFE` allows `(async () => { … })()`.
                'typescript/no-floating-promises': ['error', { ignoreVoid: true, ignoreIIFE: true }],
                // `restrict-plus-operands` rejects `+` on mismatched operand types (silent string/number coercion);
                // `no-base-to-string` rejects stringifying a value whose `toString()` yields `"[object Object]"`.
                'typescript/restrict-plus-operands': 'error',
                'typescript/no-base-to-string': 'error',
            },
        },
        // Ban `ngOnChanges` across application, package, and test code. Angular 21 still calls the hook for signal
        // inputs, so this is a consistency rule. A genuinely unavoidable previous-value or lifecycle-ordering case
        // requires a justified line-level disable; see the client-development guide.
        {
            files: ['src/main/webapp/app/**/*.ts', 'packages/tum-aet-ui/src/lib/**/*.ts', 'src/test/javascript/**/*.ts'],
            rules: { 'localRules/prefer-signal-reactivity-over-ngonchanges': 'error' },
        },
        // Zoneless correctness: a mutable component/directive field that the template reads must be a signal,
        // otherwise reassigning it outside a synchronous render / event handler schedules no change detection and the
        // view silently goes stale. Full rationale: documentation/docs/developer/guidelines/client-development.mdx
        // ("Zoneless change detection & signal-based state").
        {
            files: ['src/main/webapp/app/**/*.ts', 'packages/tum-aet-ui/src/lib/**/*.ts'],
            excludeFiles: ['**/*.spec.ts'],
            rules: { 'localRules/prefer-signal-template-state': 'error' },
        },
        {
            files: ['src/main/webapp/**/*.ts', 'packages/tum-aet-ui/src/**/*.ts'],
            excludeFiles: ['**/*.spec.ts'],
            rules: { 'localRules/sharing-module-boundary': 'error' },
        },
        // Copy objects with deepClone, never with object spread, Object.assign or structuredClone. Full rationale:
        // documentation/docs/developer/guidelines/client-development.mdx ("Cloning objects").
        {
            files: ['src/main/webapp/app/**/*.ts'],
            excludeFiles: ['**/*.spec.ts'],
            rules: { 'localRules/prefer-deep-clone': 'error' },
        },
        // Route guards and resolvers use router-native redirects, never Router.navigate() or navigateByUrl(). Full rationale:
        // documentation/docs/developer/guidelines/client-development.mdx ("Redirecting from guards and resolvers").
        {
            files: ['src/main/webapp/**/*.ts'],
            rules: { 'localRules/no-navigation-in-guard-or-resolver': 'error' },
        },
        // `ComponentRef.setInput(name: string, value: unknown)` is not type checked. Rationale:
        // documentation/docs/developer/guidelines/client-development.mdx ("Setting inputs of a component created in code").
        {
            ...productionTypeScript,
            rules: { 'localRules/no-component-ref-set-input': 'error' },
        },
        // Module-boundary rules: enforce the foundation ← shared-ui ← editor layering.
        //   - foundation may not import from shared-ui or editor
        //   - shared-ui may not import from editor
        //   - editor may import from foundation and shared-ui
        {
            files: ['src/main/webapp/app/foundation/**/*.ts'],
            excludeFiles: ['**/*.spec.ts'],
            rules: {
                'no-restricted-imports': [
                    'error',
                    {
                        paths: applicationRestrictedImportPaths,
                        patterns: [
                            ...clientPackageImportPatterns,
                            {
                                group: blockLayerImportPatterns('shared-ui'),
                                message:
                                    'app/foundation/ must not depend on app/shared-ui/. foundation/ is the base infrastructure layer (no DOM/UI). If a UI primitive is needed here, the file probably belongs in app/shared-ui/ instead.',
                            },
                            {
                                group: blockLayerImportPatterns('editor'),
                                message:
                                    'app/foundation/ must not depend on app/editor/. foundation/ is the base infrastructure layer. Extract the editor-side dependency to a neutral constant or move the consuming file into app/editor/.',
                            },
                            legacyUiLibraryImportPattern,
                        ],
                    },
                ],
            },
        },
        {
            files: ['src/main/webapp/app/shared-ui/**/*.ts'],
            excludeFiles: ['**/*.spec.ts'],
            rules: {
                'no-restricted-imports': [
                    'error',
                    {
                        paths: applicationRestrictedImportPaths,
                        patterns: [
                            ...clientPackageImportPatterns,
                            {
                                group: blockLayerImportPatterns('editor'),
                                message:
                                    'app/shared-ui/ must not depend on app/editor/. shared-ui/ holds generic UI primitives; the editor stack is specialised and sits above shared-ui/.',
                            },
                            legacyUiLibraryImportPattern,
                        ],
                    },
                ],
            },
        },
        // Test code: legacy Angular decorators are banned here too, so test helpers, stubs and mocks use signal-based APIs.
        {
            files: ['src/test/javascript/**', 'src/main/webapp/app/**/*.spec.ts', 'packages/tum-aet-ui/src/**/*.spec.ts'],
            rules: {
                'localRules/enforce-signal-apis': 'error',
                'typescript/no-deprecated': 'warn',
                'typescript/ban-ts-comment': 'off',
                'typescript/no-require-imports': 'off',
                'no-unused-vars': ['warn', unusedVariables],
                'no-unused-private-class-members': 'error',
                'no-undef': 'off',
            },
        },
        // The client test infrastructure under src/test/javascript (helpers, stubs, mocks): rules stay relaxed as befits test doubles.
        {
            files: ['src/test/javascript/**/*.ts'],
            rules: { 'no-unused-vars': 'off', 'no-undef': 'off' },
        },
        {
            files: ['packages/tum-aet-ui/src/lib/**/*.ts'],
            excludeFiles: ['**/*.spec.ts'],
            rules: {
                'no-restricted-imports': [
                    'error',
                    {
                        paths: [
                            ...baseRestrictedImportPaths,
                            { name: '@tumaet/ui-angular', message: 'Inside TUM AET UI, import from a relative path, not the package entry point.' },
                        ],
                        patterns: [
                            {
                                group: ['app', 'app/**', 'test', 'test/**', '!storybook/test', 'primeng', 'primeng/**', '@ng-bootstrap/**', 'bootstrap', 'bootstrap/**'],
                                message: 'TUM AET UI must not depend on Artemis or its application UI frameworks. Move host-specific code to app/shared-ui/tum-aet-ui-integration.',
                            },
                            {
                                group: ['@tumaet/ui-angular/**'],
                                message: 'Inside TUM AET UI, import from a relative path, not the entry point of a component.',
                            },
                        ],
                    },
                ],
                '@angular-eslint/directive-selector': ['error', { type: 'attribute', prefix: 'tumAetUi', style: 'camelCase' }],
                '@angular-eslint/component-selector': ['error', { type: 'element', prefix: 'tumaet-ui', style: 'kebab-case' }],
            },
        },
        {
            // Attribute-selector components preserve native element semantics while owning a template
            // or component-scoped styles, so the element-selector convention does not apply.
            files: [
                'packages/tum-aet-ui/src/lib/button/tumaet-ui-button.directive.ts',
                'packages/tum-aet-ui/src/lib/chart/tumaet-ui-chart-axes.component.ts',
                'packages/tum-aet-ui/src/lib/table-directive/tumaet-ui-table-sortable-column.component.ts',
            ],
            rules: { '@angular-eslint/component-selector': 'off' },
        },
        {
            // Bootstrap class names that code builds, keeps in a map or looks up in the DOM: the template rules cannot see them.
            files: migratedFolders('ts'),
            excludeFiles: ['**/*.spec.ts'],
            rules: { 'localRules/no-bootstrap-classes-in-code': 'error' },
        },
        // The client uses TUM AET UI and Tailwind: the removed PrimeNG, ng-bootstrap and Bootstrap may not be imported anywhere in these modules, including specs.
        // Like the other `no-restricted-imports` blocks, this one overrides the rule, so the shared restrictions are repeated. The production
        // files of foundation/ and shared-ui/ are left to their layer blocks above, which add the same pattern; this block would replace them.
        {
            files: [
                ...migratedFolders('ts').filter((folder) => !folder.includes('/foundation/') && !folder.includes('/shared-ui/')),
                'src/main/webapp/app/foundation/**/*.spec.ts',
                'src/main/webapp/app/shared-ui/**/*.spec.ts',
                'src/main/webapp/app/atlas/shared/competency-selection/**/*.ts',
            ],
            rules: {
                'no-restricted-imports': ['error', { paths: applicationRestrictedImportPaths, patterns: [...clientPackageImportPatterns, legacyUiLibraryImportPattern] }],
            },
        },
    ],
});

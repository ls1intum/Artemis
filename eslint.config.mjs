// ESLint lints the Angular templates of the client: the .html files and the inline `template:` strings of components. Oxlint lints the
// TypeScript and JavaScript (oxlint.config.mts), because it cannot parse Angular templates.
import { defineConfig } from 'eslint/config';
import angularPlugin from '@angular-eslint/eslint-plugin';
import angularTemplateParser from '@angular-eslint/template-parser';
import angular from 'angular-eslint';
import localRulesPlugin from './config/eslint/rules/index.mjs';
import buttonInlineTemplates from './config/eslint/rules/button-inline-templates.mjs';
import { migratedFolders } from './config/eslint/client-lint-settings.mjs';

export default defineConfig(
    {
        ignores: ['packages/tum-aet-ui/coverage/', 'packages/tum-aet-ui/dist/', 'packages/tum-aet-ui/dist-pack/', 'src/main/webapp/app/openapi/**'],
    },
    {
        files: ['src/main/webapp/**/*.html', 'packages/tum-aet-ui/**/*.html'],
        languageOptions: {
            parser: angularTemplateParser,
        },
        extends: [...angular.configs.templateRecommended, ...angular.configs.templateAccessibility],
        plugins: {
            '@angular-eslint': angularPlugin,
        },
        rules: {
            '@angular-eslint/template/click-events-have-key-events': 'error',
            '@angular-eslint/template/interactive-supports-focus': 'error',
            '@angular-eslint/template/button-has-type': 'error',
            '@angular-eslint/template/label-has-associated-control': 'off',
            '@angular-eslint/template/alt-text': 'error',
            '@angular-eslint/template/no-positive-tabindex': 'error',
            '@angular-eslint/template/elements-content': 'off',
            '@angular-eslint/template/prefer-control-flow': 'error',
            '@angular-eslint/template/prefer-self-closing-tags': 'error',
            // A @switch without @default silently renders nothing for an unmatched value. Write `@default never;`
            // when the cases cover the whole union or enum (the template type check then fails when a member is
            // added), otherwise `@default {}` to state that nothing is rendered on purpose.
            '@angular-eslint/template/require-switch-default': 'error',
            // Setting outerHTML replaces the node Angular is bound to, so the next update fails. Use [innerHTML].
            '@angular-eslint/template/no-outerhtml': 'error',
            // Prefer [style], [style.prop] and [style.prop.unit] bindings (or a static style attribute) over NgStyle,
            // as the Angular style guide recommends. A bound object is compared by reference, so replace it rather
            // than mutating it, and write a unit suffix such as `top.px` as its own [style.top.px] binding.
            '@angular-eslint/template/prefer-style-binding': 'error',
            '@angular-eslint/template/no-any': 'error',
        },
    },
    {
        files: ['packages/tum-aet-ui/src/lib/**/*.html'],
        rules: {
            '@angular-eslint/template/click-events-have-key-events': 'error',
            '@angular-eslint/template/interactive-supports-focus': 'error',
            '@angular-eslint/template/label-has-associated-control': 'error',
            '@angular-eslint/template/alt-text': 'error',
            '@angular-eslint/template/elements-content': 'error',
        },
    },
    {
        files: ['src/main/webapp/app/exercise/team/**/*.html'],
        rules: {
            '@angular-eslint/template/label-has-associated-control': 'error',
        },
    },
    {
        // These composite widgets manage option focus through aria-activedescendant.
        files: ['packages/tum-aet-ui/src/lib/autocomplete/tumaet-ui-autocomplete.component.html', 'packages/tum-aet-ui/src/lib/select/tumaet-ui-select.component.html'],
        rules: {
            '@angular-eslint/template/click-events-have-key-events': 'off',
            '@angular-eslint/template/interactive-supports-focus': 'off',
        },
    },
    {
        // Product action semantics apply to external and extracted inline application templates.
        files: ['src/main/webapp/app/**/*.html', 'src/main/webapp/app/**/*.button-intent'],
        languageOptions: { parser: angularTemplateParser },
        plugins: { localRules: localRulesPlugin },
        rules: { 'localRules/enforce-button-intent': 'error' },
    },
    {
        files: ['src/main/webapp/app/**/*.ts'],
        ignores: ['**/*.spec.ts'],
        processor: buttonInlineTemplates,
    },
    {
        // Forbid raw Tailwind color palette classes (e.g. text-green-500) and root classes of the removed PrimeNG
        // library (e.g. class="p-button") in ALL client templates: use semantic tokens and TUM AET UI components
        // instead. The stylelint
        // hex/--bs- guard (config/stylelint/stylelint.config.json) is scoped per migrated module. See client-development.mdx (### Styling).
        files: ['src/main/webapp/app/**/*.html', 'packages/tum-aet-ui/src/lib/**/*.html'],
        languageOptions: {
            parser: angularTemplateParser,
        },
        plugins: {
            localRules: localRulesPlugin,
        },
        rules: {
            'localRules/no-raw-tailwind-color-palette': 'error',
            'localRules/no-primeng-component-classes': 'error',
            'localRules/require-chart-accessible-name': 'error',
            // A property binding is re-evaluated on every change-detection pass, so `.bind()` there hands the
            // consumer a new function identity every pass. Applies to all templates for the same reason as the two
            // rules above: change detection works the same way everywhere.
            'localRules/no-bind-in-template-binding': 'error',
        },
    },
    {
        // Regression lock: Bootstrap is removed from the client, so its CSS classes are forbidden in the templates of
        // these modules. A new module joins through `migratedModules`. See client-development.mdx
        // (### Styling).
        files: [
            'src/main/webapp/app/shared-ui/form/title-channel-name/**/*.html',
            'src/main/webapp/app/shared-ui/user-import/**/*.html',
            'src/main/webapp/app/shared-ui/confirm-entity-name/**/*.html',
            'src/main/webapp/app/shared-ui/delete-dialog/**/*.html',
            'src/main/webapp/app/shared-ui/profile-picture/**/*.html',
            'src/main/webapp/app/shared-ui/components/buttons/copy-to-clipboard-button/**/*.html',
            'src/main/webapp/app/quiz/manage/apollon-diagrams/**/*.html',
            'src/main/webapp/app/quiz/manage/question-reevaluation-actions/**/*.html',
            'src/main/webapp/app/quiz/manage/statistics/question-statistics-chart/**/*.html',
            'packages/tum-aet-ui/src/lib/**/*.html',
            'src/main/webapp/app/quiz/manage/detail/**/*.html',
            'src/main/webapp/app/quiz/manage/manage-buttons/**/*.html',
            'src/main/webapp/app/quiz/manage/lifecyle-buttons/**/*.html',
            'src/main/webapp/app/shared-ui/table-view/**/*.html',
            'src/main/webapp/app/shared-ui/components/buttons/button/**/*.html',
            'src/main/webapp/app/shared-ui/components/resizable-panels/**/*.html',
            'src/main/webapp/app/shared-ui/components/buttons/confirm-autofocus-button/**/*.html',
            'src/main/webapp/app/shared-ui/loading-indicator-overlay/**/*.html',
            'src/main/webapp/app/shared-ui/loading-indicator-container/**/*.html',
            'src/main/webapp/app/shared-ui/components/checklist-check/**/*.html',
            'src/main/webapp/app/shared-ui/information-box/**/*.html',
            'src/main/webapp/app/shared-ui/detail-overview-list/detail-overview-list.component.html',
            // The application shell itself; its providers in app.config.ts and app.main.ts follow with the last module.
            'src/main/webapp/app/app.component.html',
            ...migratedFolders('html'),
        ],
        languageOptions: {
            parser: angularTemplateParser,
        },
        plugins: {
            localRules: localRulesPlugin,
        },
        rules: {
            'localRules/no-bootstrap-classes': 'error',
        },
    },
    {
        // The same locks for `template:` strings: button-inline-templates.mjs hands every inline template to ESLint a second
        // time as `.lock-template`. Only the migrated modules are listed, so no other module is affected.
        files: migratedFolders('lock-template'),
        languageOptions: {
            parser: angularTemplateParser,
        },
        plugins: {
            localRules: localRulesPlugin,
        },
        rules: {
            'localRules/no-bootstrap-classes': 'error',
            'localRules/no-primeng-component-classes': 'error',
            'localRules/no-raw-tailwind-color-palette': 'error',
        },
    },
);

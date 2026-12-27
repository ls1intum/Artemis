import eslint from '@eslint/js';
import typescriptParser from '@typescript-eslint/parser';
import tsPlugin from '@typescript-eslint/eslint-plugin';

/** Patterns that make a test slow, flaky or blind for a failure, see the E2E guide in documentation/docs/developer/e2e-testing-playwright.mdx. */
const playwrightBestPractices = [
    {
        selector: "CallExpression[callee.property.name='waitForTimeout']",
        message: 'Do not wait for a fixed time. Use a web-first assertion, readUntil() for a state that only the API shows, or expectToStay() for something that must not happen.',
    },
    {
        selector: "CallExpression[callee.property.name='waitForLoadState'], Literal[value='networkidle']",
        message: 'goto(), reload() and waitForURL() wait for the page themselves, and a click inside the app loads no document. Assert on what the page shows.',
    },
    {
        selector: 'CallExpression[callee.property.name=/^(waitForSelector|\\$|\\$\\$|\\$eval|\\$\\$eval)$/]',
        message: 'Use a locator. It waits by itself and is not bound to an element that the page may replace.',
    },
    {
        selector:
            "CallExpression[callee.name='expect'] > AwaitExpression.arguments > CallExpression[callee.property.name=/^(isVisible|isHidden|isEnabled|isDisabled|isChecked|isEditable|textContent|innerText|inputValue|getAttribute|count|allTextContents|allInnerTexts)$/]",
        message: 'This reads the page once. Use the assertion that waits, e.g. toBeVisible(), toHaveText(), toHaveValue(), toHaveAttribute() or toHaveCount().',
    },
    {
        selector:
            "CallExpression[callee.property.name=/^(click|dblclick|check|uncheck|setChecked|hover|tap|fill|clear|selectOption|dragTo)$/] > ObjectExpression > Property[key.name='force'][value.value=true]",
        message: 'A forced action also works where a user can not click. Wait for what covers or disables the element instead.',
    },
    {
        selector: "CallExpression[callee.property.name='locator'] > Literal[value=/^\\[data-testid=.[^\\]]*\\]$/]",
        message: 'Use getByTestId().',
    },
    {
        selector:
            "ExpressionStatement > AwaitExpression > CallExpression[callee.property.name=/^(get|post|put|patch|delete|fetch)$/]:matches([callee.object.name='request'], [callee.object.property.name='request']):not(:has(Property[key.name='failOnStatusCode']))",
        message: 'Nobody notices when this request fails. Pass failOnStatusCode: true or check the status.',
    },
];

export default [
    {
        ignores: ['node_modules/**', 'monocart-report/**'],
    },
    eslint.configs.recommended,
    {
        files: ['**/*.ts'],
        languageOptions: {
            parser: typescriptParser,
            parserOptions: {
                project: ['./tsconfig.json'],
            },
        },
        plugins: {
            '@typescript-eslint': tsPlugin,
        },
        rules: {
            ...tsPlugin.configs.recommended.rules,
            '@typescript-eslint/no-explicit-any': 'off',
            '@typescript-eslint/no-non-null-assertion': 'off',
            '@typescript-eslint/no-unused-vars': [
                'warn',
                {
                    vars: 'all',
                    varsIgnorePattern: '^_',
                    args: 'none',
                    ignoreRestSiblings: true,
                    caughtErrors: 'none',
                },
            ],
            'no-undef': 'off',
            '@typescript-eslint/no-floating-promises': 'error',
            // Passing an async callback to page.on() or page.route() is fine. An unawaited isVisible() in a condition is not.
            '@typescript-eslint/no-misused-promises': ['error', { checksVoidReturn: false }],
            '@typescript-eslint/await-thenable': 'error',
        },
    },
    {
        files: ['e2e/**/*.ts', 'support/**/*.ts', 'init/**/*.ts'],
        rules: {
            'no-restricted-syntax': ['error', ...playwrightBestPractices],
        },
    },
];

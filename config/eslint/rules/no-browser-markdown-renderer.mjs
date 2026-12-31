import { ESLintUtils } from '@typescript-eslint/utils';

const createRule = ESLintUtils.RuleCreator(() => '');

const RENDERERS = ['app/foundation/util/markdown-render.util', 'app/foundation/service/markdown.service'];
/** This file also has functions that do not render. */
const CONVERSION = 'app/foundation/util/markdown.conversion.util';

/**
 * Forbids rendering Markdown in the browser.
 *
 * The server renders all Markdown, so that every client shows the same. The browser renders a text itself only if the server cannot, for example without a connection.
 * Iris always renders in the browser, because its answers change several times per second while they are written.
 * The few files that do so are listed in oxlint.config.mts.
 */
export default createRule({
    name: 'no-browser-markdown-renderer',
    meta: {
        type: 'problem',
        docs: { description: 'Forbid the Markdown renderer of the browser outside Iris and the files that use it when the server cannot render a text.' },
        messages: {
            useServer: 'The server renders Markdown. Use `[jhiMarkdown]` or `MarkdownRenderService`, and `[jhiProblemStatement]` for problem statements.',
        },
        schema: [],
    },
    defaultOptions: [],
    create(context) {
        const report = (node) => context.report({ node, messageId: 'useServer' });
        return {
            ImportDeclaration(node) {
                const renders = node.specifiers.some((specifier) => specifier.type !== 'ImportSpecifier' || specifier.imported.name === 'htmlForMarkdown');
                if (RENDERERS.includes(node.source.value) || (node.source.value === CONVERSION && renders)) {
                    report(node);
                }
            },
            ImportExpression(node) {
                if ([...RENDERERS, CONVERSION].includes(node.source.value)) {
                    report(node);
                }
            },
        };
    },
});

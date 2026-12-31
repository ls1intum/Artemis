import { describe, expect, it } from 'vitest';
import { lintWithOxlint } from './lint-with-oxlint.mjs';

const component = 'src/main/webapp/app/lecture/overview/probe.component.ts';
const forbidden = [
    'import { htmlForMarkdown } from "app/foundation/util/markdown.conversion.util"; htmlForMarkdown("a");',
    'import { renderMarkdownToHtml } from "app/foundation/util/markdown-render.util"; void renderMarkdownToHtml("a");',
    'import { ArtemisMarkdownService } from "app/foundation/service/markdown.service"; new ArtemisMarkdownService();',
    'void import("app/foundation/util/markdown.conversion.util");',
];
const allowed = [
    { filePath: component, source: 'import { MarkdownDirective } from "app/foundation/directives/markdown.directive"; new MarkdownDirective();' },
    { filePath: component, source: 'import { markdownForHtml } from "app/foundation/util/markdown.conversion.util"; markdownForHtml("a");' },
    { filePath: 'src/main/webapp/app/foundation/service/markdown-render.service.ts', source: forbidden[1] },
    { filePath: 'src/main/webapp/app/iris/overview/citation-text/iris-citation-text.component.ts', source: forbidden[0] },
    { filePath: 'src/main/webapp/app/lecture/overview/probe.component.spec.ts', source: forbidden[0] },
];

describe('no-browser-markdown-renderer', () => {
    it('allows the renderer of the browser only in Iris and in the files that use it when the server cannot render a text', () => {
        const results = lintWithOxlint([...forbidden.map((source) => ({ filePath: component, source })), ...allowed]);
        const found = results.map((diagnostics) => diagnostics.filter(({ ruleId }) => ruleId === 'localRules/no-browser-markdown-renderer').length);
        expect(found).toEqual([1, 1, 1, 1, 0, 0, 0, 0, 0]);
    }, 60_000);
});

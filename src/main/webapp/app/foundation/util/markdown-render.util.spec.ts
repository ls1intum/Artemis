import { describe, expect, it } from 'vitest';
import { renderMarkdownToHtml } from 'app/foundation/util/markdown-render.util';

describe('markdown-render.util', () => {
    describe('renderMarkdownToHtml', () => {
        it('returns an empty string for empty or undefined input', async () => {
            expect(await renderMarkdownToHtml('')).toBe('');
            expect(await renderMarkdownToHtml(undefined)).toBe('');
        });

        it('renders markdown to sanitized HTML', async () => {
            const html = await renderMarkdownToHtml('# Title\n\n**bold**');
            expect(html).toContain('<h1');
            expect(html).toContain('<strong>bold</strong>');
        });

        it('honors the lineBreaks flag', async () => {
            const html = await renderMarkdownToHtml('a\nb', [], undefined, undefined, true);
            expect(html).toContain('<br');
        });
    });
});

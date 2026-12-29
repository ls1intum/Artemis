import { WritableSignal, inputBinding, outputBinding, signal } from '@angular/core';
import { DirectiveFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { MarkdownRenderService } from 'app/foundation/service/markdown-render.service';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';

describe('MarkdownDirective', () => {
    let fixture: DirectiveFixture<MarkdownDirective>;
    let text: WritableSignal<string | undefined>;
    let renderCount: number;

    const element = (): Element => fixture.nativeElement;

    beforeEach(() => {
        text = signal<string | undefined>(undefined);
        renderCount = 0;
        fixture = TestBed.createDirective(MarkdownDirective, {
            tagName: 'div',
            bindings: [inputBinding('jhiMarkdown', text), outputBinding('markdownRendered', () => renderCount++)],
        });
    });

    it('renders markdown into the host innerHTML (lazily)', async () => {
        text.set('# Heading\n\nsome **bold** text');
        fixture.detectChanges();
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(element().innerHTML).toContain('<h1');
        });
        expect(element().innerHTML).toContain('<strong>bold</strong>');
        expect(renderCount).toBe(1);
    });

    it('renders nothing for empty content', async () => {
        text.set('');
        fixture.detectChanges();
        await Promise.resolve();
        fixture.detectChanges();
        expect(element().innerHTML).toBe('');
    });

    it('highlights fenced code blocks of a registered language', async () => {
        text.set('```java\npublic class A {}\n```');
        fixture.detectChanges();
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(element().innerHTML).toContain('hljs');
        });
    });

    it('shows the HTML that came with the text', async () => {
        const html = signal<string | undefined>('<p>From the server</p>');
        fixture = TestBed.createDirective(MarkdownDirective, { tagName: 'div', bindings: [inputBinding('jhiMarkdown', text), inputBinding('markdownHtml', html)] });
        text.set('Source');
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(element().innerHTML).toBe('<p>From the server</p>');
        }, 5000);
    });

    it('keeps the previous text while the browser renders a new one', async () => {
        const render = vi.spyOn(TestBed.inject(MarkdownRenderService), 'render');
        fixture = TestBed.createDirective(MarkdownDirective, { tagName: 'div', bindings: [inputBinding('jhiMarkdown', text), inputBinding('markdownInBrowser', () => true)] });
        text.set('**First**');
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(element().innerHTML).toContain('<strong>First</strong>');
        }, 5000);
        expect(render).toHaveBeenCalledWith('**First**', expect.objectContaining({ inBrowser: true }));

        render.mockImplementation(() => new Promise(() => undefined));
        text.set('**First** and second');
        fixture.detectChanges();
        expect(element().innerHTML).toContain('<strong>First</strong>');
    });

    it('does not keep the previous text while the server renders a new one, but keeps it for a new theme', async () => {
        const renderer = TestBed.inject(MarkdownRenderService);
        const theme = signal('light');
        vi.spyOn(renderer, 'enabled').mockReturnValue(true);
        const render = vi.spyOn(renderer, 'render').mockImplementation(async (markdown) => {
            theme();
            return `<b>${markdown}</b>`;
        });
        text.set('First');
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(element().innerHTML).toBe('<b>First</b>');
        }, 5000);

        render.mockImplementation(() => new Promise(() => undefined));
        theme.set('dark');
        fixture.detectChanges();
        expect(element().innerHTML).toBe('<b>First</b>');

        text.set('Second');
        fixture.detectChanges();
        expect(element().innerHTML).toBe('<span class="statement-source">Second</span>');
    });

    it('keeps the text readable when nothing can render it', async () => {
        vi.spyOn(TestBed.inject(MarkdownRenderService), 'render').mockRejectedValue(new Error('offline'));
        text.set('Compute **a** < b');
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(element().textContent).toBe('Compute **a** < b');
        }, 5000);
    });
});

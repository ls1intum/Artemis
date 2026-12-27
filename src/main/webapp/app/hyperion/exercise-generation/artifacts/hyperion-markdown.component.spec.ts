import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HyperionMarkdownComponent } from 'app/hyperion/exercise-generation/artifacts/hyperion-markdown.component';
import { MarkdownRenderService } from 'app/foundation/service/markdown-render.service';
import { htmlForMarkdown } from 'app/foundation/util/markdown.conversion.util';

/**
 * The content this component renders is whatever a large language model decided to write into SPEC.md or the problem
 * statement, and it reaches the DOM through `[innerHTML]`. It is untrusted input in the ordinary security sense, so
 * the sanitisation is asserted here as an invariant of the rendered tree rather than as a property of any one payload.
 */
describe('HyperionMarkdownComponent', async () => {
    let fixture: ComponentFixture<HyperionMarkdownComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({ imports: [HyperionMarkdownComponent] }).compileComponents();
        fixture = TestBed.createComponent(HyperionMarkdownComponent);
    });

    afterEach(() => vi.restoreAllMocks());

    async function render(markdown: string | undefined): Promise<HTMLElement> {
        const renderer = vi.spyOn(TestBed.inject(MarkdownRenderService), 'render');
        fixture.componentRef.setInput('markdown', markdown);
        fixture.detectChanges();
        await renderer.mock.results.at(-1)?.value;
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
    }

    /** Every attribute of every rendered element, so an assertion cannot miss a vector by only checking the ones it thought of. */
    function allAttributes(host: HTMLElement): { element: string; name: string; value: string }[] {
        return [...host.querySelectorAll<HTMLElement>('*')].flatMap((element) =>
            [...element.attributes].map((attribute) => ({ element: element.tagName.toLowerCase(), name: attribute.name.toLowerCase(), value: attribute.value })),
        );
    }

    describe('rendering', () => {
        it('renders markdown as prose rather than as its own source text', async () => {
            const host = await render('# Loan periods\n\nWrite a class.');

            expect(host.querySelector('h1')?.textContent).toContain('Loan periods');
            expect(host.querySelector('p')?.textContent).toContain('Write a class.');
            expect(host.querySelector('pre')).toBeNull();
        });

        it('keeps generated-document typography inside Hyperion', async () => {
            const host = await render('# Heading');

            const prose = host.querySelector('.hyperion-markdown-body');
            expect(prose).not.toBeNull();
            expect(prose!.getAttribute('data-slot')).toBe('prose');
            expect(prose!.querySelector('h1')).not.toBeNull();
        });

        it('makes the prose element the direct parent of every block, which is what its rhythm rules need', async () => {
            // `.hyperion-markdown-body > * + *` and `.hyperion-markdown-body > * + h2` set the entire vertical rhythm. One wrapper element
            // between the class and the document silently removes the spacing from every heading, paragraph and list,
            // so the relationship is asserted rather than assumed.
            const prose = (await render('# Heading\n\nA paragraph.\n\n- item')).querySelector('.hyperion-markdown-body')!;

            expect([...prose.children].map((child) => child.tagName)).toEqual(['H1', 'P', 'UL']);
        });

        it('passes the density through to the prose container', () => {
            fixture.componentRef.setInput('markdown', '# Heading');
            fixture.componentRef.setInput('density', 'compact');
            fixture.detectChanges();

            expect((fixture.nativeElement as HTMLElement).querySelector('.hyperion-markdown-body')?.getAttribute('data-density')).toBe('compact');
        });

        it('renders every block a generated document actually uses', async () => {
            const host = await render(
                ['## Rules', '', '- first', '- second', '', '1. one', '2. two', '', '| a | b |', '| --- | --- |', '| 1 | 2 |', '', '> quoted', '', '---'].join('\n'),
            );

            expect(host.querySelector('h2')?.textContent).toContain('Rules');
            expect(host.querySelectorAll('ul li')).toHaveLength(2);
            expect(host.querySelectorAll('ol li')).toHaveLength(2);
            expect(host.querySelectorAll('table th')).toHaveLength(2);
            expect(host.querySelectorAll('table td')).toHaveLength(2);
            expect(host.querySelector('blockquote')?.textContent).toContain('quoted');
            expect(host.querySelector('hr')).not.toBeNull();
        });

        it('renders inline code and a fenced block as code, not as paragraphs', async () => {
            const host = await render('Call `size()` first.\n\n```java\nint size() { return 0; }\n```\n');

            expect(host.querySelector('p code')?.textContent).toBe('size()');
            const fenced = host.querySelector('pre code');
            expect(fenced).not.toBeNull();
            expect(fenced!.textContent).toContain('int size()');
        });

        it('keeps an ordinary link and its text', async () => {
            const host = await render('See [the docs](https://docs.artemis.tum.de/page).');

            const link = host.querySelector('a');
            expect(link?.getAttribute('href')).toBe('https://docs.artemis.tum.de/page');
            expect(link?.textContent).toBe('the docs');
        });

        it('renders nothing at all for absent or empty markdown, leaving the empty state to the caller', async () => {
            expect((await render(undefined)).querySelector('.hyperion-markdown-body')?.textContent?.trim()).toBe('');
            expect((await render('')).querySelector('.hyperion-markdown-body')?.textContent?.trim()).toBe('');
        });

        it('re-renders when the source document changes', async () => {
            await render('# First');
            expect((fixture.nativeElement as HTMLElement).querySelector('h1')?.textContent).toContain('First');

            const host = await render('# Second');
            expect(host.querySelector('h1')?.textContent).toContain('Second');
            expect(host.textContent).not.toContain('First');
        });
    });

    describe('sanitisation of untrusted model output', () => {
        /** Raw HTML is escaped before DOMPurify sees it; Markdown links and generated markup still need sanitisation. */
        const PAYLOADS: [name: string, markdown: string][] = [
            ['a script element', '<script>window.__xss = true;</script>'],
            ['a script element after prose', 'Normal text.\n\n<script>window.__xss = true;</script>'],
            ['an image error handler', '<img src="x" onerror="window.__xss = true">'],
            ['an svg load handler', '<svg onload="window.__xss = true"></svg>'],
            ['a body-style event handler on a plain element', '<div onclick="window.__xss = true">click</div>'],
            ['a javascript: link written as markdown', '[click](javascript:window.__xss=true)'],
            ['a javascript: link written as HTML', '<a href="javascript:window.__xss=true">click</a>'],
            ['a data: URI link', '<a href="data:text/html;base64,PHNjcmlwdD53aW5kb3cuX194c3M9dHJ1ZTwvc2NyaXB0Pg==">click</a>'],
            ['an iframe', '<iframe src="https://evil.example/"></iframe>'],
            ['an object element', '<object data="https://evil.example/"></object>'],
            ['an embed element', '<embed src="https://evil.example/">'],
            ['a form that posts elsewhere', '<form action="https://evil.example/"><input name="a"><button>go</button></form>'],
            ['a style element', '<style>body { display: none }</style>'],
            ['a base element that would rewrite every relative link', '<base href="https://evil.example/">'],
            ['a meta refresh', '<meta http-equiv="refresh" content="0;url=https://evil.example/">'],
            ['an animated svg link', '<svg><a xlink:href="javascript:window.__xss=true"><text>x</text></a></svg>'],
            ['a mutation payload nested in mathml', '<math><mtext><table><mglyph><style><img src=x onerror="window.__xss=true">'],
            ['a case-varied handler', '<img src="x" OnErRoR="window.__xss = true">'],
            ['a handler smuggled through a fenced block’s language', '```<img src=x onerror="window.__xss=true">\ncode\n```'],
        ];

        it.each(PAYLOADS)('strips %s', async (_name, markdown) => {
            const host = await render(markdown);

            expect(host.querySelector('script')).toBeNull();
            expect(host.querySelector('style')).toBeNull();
            expect(host.querySelector('iframe')).toBeNull();
            expect(host.querySelector('object')).toBeNull();
            expect(host.querySelector('embed')).toBeNull();
            expect(host.querySelector('base')).toBeNull();
            expect(host.querySelector('meta')).toBeNull();
            expect(host.querySelector('form')).toBeNull();

            for (const attribute of allAttributes(host)) {
                expect(attribute.name.startsWith('on'), `${attribute.element}[${attribute.name}] survived`).toBe(false);
                if (attribute.name === 'href' || attribute.name === 'src' || attribute.name === 'xlink:href' || attribute.name === 'action') {
                    expect(attribute.value.replace(/\s/g, '').toLowerCase()).not.toContain('javascript:');
                }
            }
        });

        it('strips the form controls, keeping their text', async () => {
            expect(htmlForMarkdown('<form action="https://evil.example/"><input name="password"><button>Sign in</button></form>')).not.toContain('<form');

            const host = await render('<form action="https://evil.example/"><input name="password"><button>Sign in</button></form>');

            expect(host.querySelector('form')).toBeNull();
            expect(host.querySelector('input')).toBeNull();
            expect(host.querySelector('button')).toBeNull();
            expect(host.textContent).toContain('Sign in');
        });

        it('does not load passive remote resources from generated markdown or raw HTML', async () => {
            const host = await render('![tracking pixel](https://example.invalid/pixel)\n\n<video src="https://example.invalid/video"></video>');

            expect(host.querySelector('img, video, audio, source, track')).toBeNull();
            expect(host.querySelector('[src], [srcset], [poster]')).toBeNull();
        });

        it('keeps benign prose and links while filtering media from the same generated document', async () => {
            const host = await render('**Keep this** and [the contract](https://example.invalid/contract).\n\n![tracking pixel](https://example.invalid/pixel)');

            expect(host.querySelector('strong')?.textContent).toBe('Keep this');
            expect(host.querySelector('a')?.getAttribute('href')).toBe('https://example.invalid/contract');
            expect(host.querySelector('img')).toBeNull();
            expect(host.querySelector('[src], [srcset], [poster]')).toBeNull();
        });

        it('does not apply raw HTML or CSS from a generated document', async () => {
            const host = await render('<div style="background-image:url(https://example.invalid/pixel)">Text</div>');

            expect(host.querySelector('div[style]')).toBeNull();
            expect(host.textContent).toContain('Text');
        });

        it('removes nested stylesheets that could change the surrounding application', async () => {
            const host = await render('<div><style>body { display: none }</style>Exercise content</div>');

            expect(host.querySelector('style')).toBeNull();
            expect(host.textContent).toContain('Exercise content');
        });

        it('enables paint containment and scrolling on the rendered document', async () => {
            const host = await render('<div style="position:fixed;width:100vw;height:100vh">overlay</div>');
            const style = getComputedStyle(host.querySelector('[data-slot="prose"]')!);

            // jsdom checks these CSS declarations, not their effect on browser layout.
            expect(style.contain).toBe('paint');
            expect(style.overflow).toBe('auto');
        });

        it('preserves KaTeX markup and inline positioning for formulas', async () => {
            const host = await render('Compute $\\frac{1}{2}$.');

            expect(host.querySelector('.katex')).not.toBeNull();
            expect(host.querySelector('.katex [style]')).not.toBeNull();
            expect(host.textContent).toContain('Compute');
        });

        it('keeps the formulas that the server has drawn and no other image', async () => {
            const formula = '<span class="artemis-math"><img alt="x" src="data:image/svg+xml;base64,PHN2Zy8+"></span>';
            vi.spyOn(TestBed.inject(MarkdownRenderService), 'render').mockResolvedValue(`<p>${formula}<img src="https://example.invalid/pixel"></p>`);
            const host = await render('$x$');

            expect([...host.querySelectorAll('img')].map((image) => image.alt)).toEqual(['x']);
        });

        it('keeps the visible text of a stripped element instead of dropping the sentence with it', async () => {
            const host = await render('Before.\n\n<div onclick="window.__xss = true">the words survive</div>\n\nAfter.');

            expect(host.textContent).toContain('the words survive');
            expect(host.textContent).toContain('Before.');
            expect(host.textContent).toContain('After.');
        });

        it('escapes an attack written inside a fenced block rather than rendering it', async () => {
            const host = await render('```html\n<script>window.__xss = true;</script>\n```\n');

            expect(host.querySelector('script')).toBeNull();
            expect(host.querySelector('pre')?.textContent).toContain('<script>');
        });
    });
});

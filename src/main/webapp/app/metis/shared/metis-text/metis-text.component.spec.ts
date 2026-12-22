import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { MetisTextComponent } from 'app/metis/shared/metis-text/metis-text.component';

describe('MetisTextComponent', () => {
    let fixture: ComponentFixture<MetisTextComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({ imports: [MetisTextComponent] }).compileComponents();
        fixture = TestBed.createComponent(MetisTextComponent);
    });

    /** Shows the text with the real renderer, which loads lazily, and returns the element it is rendered into once the component says that it is on the page. */
    async function show(text: string): Promise<HTMLElement> {
        fixture.componentRef.setInput('text', text);
        const rendered = new Promise<void>((resolve) => {
            const subscription = fixture.componentInstance.rendered.subscribe(() => {
                subscription.unsubscribe();
                resolve();
            });
        });
        fixture.detectChanges();
        await rendered;
        fixture.detectChanges();
        return fixture.debugElement.query(By.directive(MarkdownDirective)).nativeElement;
    }

    /** The tags of everything that was made out of the text. */
    function tagsIn(element: HTMLElement): string[] {
        return Array.from(element.querySelectorAll('*')).map((child) => child.tagName.toLowerCase());
    }

    it('should show code in backticks as code', async () => {
        const element = await show('Why does `swap(a, i, j)` need a temporary variable?');

        expect(element.querySelector('code')?.textContent).toBe('swap(a, i, j)');
        expect(element.textContent).toBe('Why does swap(a, i, j) need a temporary variable?');
    });

    it('should show and highlight a fenced code block', async () => {
        const element = await show('The loop:\n```java\nfor (int i = 0; i < n; i++) {}\n```');

        expect(element.querySelector('pre code')?.textContent?.trim()).toBe('for (int i = 0; i < n; i++) {}');
        expect(element.querySelector('pre code .hljs-keyword')?.textContent).toBe('for');
    });

    it.each([
        ['a comparison', 'The loop runs while i<n and j>0.'],
        ['generic types', 'A Map<String, List<Integer>> needs no cast, a List<Date> neither.'],
        ['a product', 'n*n*2 grows faster than n*2, and **n is a pointer to a pointer.'],
        ['underscores', '__init__ calls _reset_ first.'],
        ['an array access before parentheses', 'handlers[i](event) calls the handler.'],
        ['backslashes', 'The pattern \\d+\\. matches "12.", \\* a star, and \\\\begin a backslash before a word.'],
        ['variables of variables', 'In PHP, $$a + $$b adds what $a and $b name.'],
        ['formulas', 'It takes $n^2$ steps, and $$\\sqrt{n}$$ with the sieve.'],
        ['entities', 'It writes &lt; instead of <, and &copy; too.'],
        ['a heading, a quote and lists', '# one\n> two\n- three\n1. four'],
        ['a table', 'a | b\n--- | ---\n1 | 2'],
        ['line breaks and indentation', 'if (a)\n    return b;\n\nelse\n    return c;'],
    ])('should show %s as it was typed', async (_description, text) => {
        const element = await show(text);

        // A blank line starts a new paragraph
        const paragraphs = Array.from(element.querySelectorAll('p')).map((paragraph) => paragraph.textContent);
        expect(paragraphs.join('\n\n')).toBe(text);
        expect(tagsIn(element)).toEqual(paragraphs.map(() => 'p'));
    });

    it.each([
        ['an image', '![loop](https://host.example/pixel.png?student=1)'],
        ['a link', '[the loop](https://host.example) and <https://host.example>'],
        ['a bare address', 'See https://host.example/pixel and www.host.example.'],
        ['HTML', '<img src="https://host.example/pixel.png"><b>bold</b><a href="https://host.example">link</a>'],
        ['HTML in the title of an alert', '> [!NOTE] <img src="https://host.example/pixel.png">\n> text'],
    ])('should show %s as it was typed, so that the browser of the reader loads nothing', async (_description, text) => {
        const element = await show(text);

        expect(element.textContent).toBe(text);
        expect(tagsIn(element)).toEqual(['p']);
    });

    it('should have the sanitizer remove every tag but those of paragraphs and code, should the renderer ever produce another one', async () => {
        await show('Why does `swap` need a temporary variable?');

        const directive = fixture.debugElement.query(By.directive(MarkdownDirective)).injector.get(MarkdownDirective);
        expect(directive.markdownAllowedTags()).toEqual(['p', 'pre', 'code', 'span']);
    });

    it('should show HTML in code as code', async () => {
        const element = await show('Why `<b>` and not `<strong>`?\n```html\n<img src="https://host.example/pixel.png">\n```');

        expect(Array.from(element.querySelectorAll('p code')).map((code) => code.textContent)).toEqual(['<b>', '<strong>']);
        expect(element.querySelector('pre code')?.textContent?.trim()).toBe('<img src="https://host.example/pixel.png">');
        expect(element.querySelector('img, b, strong')).toBeNull();
    });

    it('should show the next text it is given', async () => {
        await show('Why does `swap` need a temporary variable?');
        const element = await show('What does `sort` return?');

        expect(element.textContent).toBe('What does sort return?');
    });
});

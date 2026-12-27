import { describe, expect, it } from 'vitest';
import { addCodeColorsAndAlertIcons } from './server-html-format.util';

describe('addCodeColorsAndAlertIcons', () => {
    const parse = (html: string) => new DOMParser().parseFromString(addCodeColorsAndAlertIcons(html), 'text/html').body;

    it('colors code blocks and keeps their text, also for an unknown language', () => {
        const body = parse(
            '<pre><code class="language-java">public class A&lt;T&gt; {}</code></pre><pre><code class="language-nope">&lt;b&gt;x&lt;/b&gt;</code></pre><p><code>public</code></p>',
        );
        const [java, unknown] = body.querySelectorAll('pre > code');
        expect(java.classList).toContain('hljs');
        expect(java.querySelector('.hljs-keyword')?.textContent).toBe('public');
        expect(java.textContent).toBe('public class A<T> {}');
        expect(unknown.textContent).toBe('<b>x</b>');
        expect(unknown.querySelector('b')).toBeNull();
        expect(body.querySelector('p > code')?.innerHTML).toBe('public');
    });

    it('adds the icon in front of the title of an alert', () => {
        const title = parse('<div class="markdown-alert markdown-alert-note"><p class="markdown-alert-title">Note</p><p>Body</p></div>').querySelector('.markdown-alert-title')!;
        expect(title.firstElementChild?.classList).toContain('octicon-info');
        expect(title.textContent).toBe('Note');
    });
});

import { afterEach, describe, expect, it } from 'vitest';
import { setAllowedImageHosts } from 'app/foundation/util/image-host-policy.util';
import { formatServerHtml, needsFormat, sanitizeServerHtml } from 'app/foundation/util/server-html.util';

const FORMULA =
    '<span class="artemis-math" style="font-size:1.21em;display:inline-block;max-width:100%;overflow-x:auto;line-height:0;vertical-align:-0.2em"><img alt="x" src="data:image/svg+xml;base64,PHN2Zy8+" style="width:1.0em;height:auto;max-width:none;vertical-align:bottom"></span>';

describe('server HTML', () => {
    afterEach(() => setAllowedImageHosts(undefined));

    it('should remove scripts and styles but keep formulas', () => {
        const html = sanitizeServerHtml(`<p style="position:fixed" onclick="bad()">a</p><script>bad()</script>${FORMULA}`)!;

        expect(html).not.toContain('bad()');
        expect(html).not.toContain('position');
        expect(html).toContain('vertical-align:-0.2em');
        expect(html).toContain('width:1.0em');
    });

    it('should keep what makes the sources of an answer clickable', () => {
        const source = '<sup class="iris-cite" data-n="2" role="link" tabindex="0">2</sup>';
        expect(sanitizeServerHtml(source)).toBe(source);
    });

    it('should keep a link to a section on the page', () => {
        expect(sanitizeServerHtml('<a href="#top">a</a>')).toContain(`href="${location.pathname}${location.search}#top"`);
    });

    it('should keep only allowed tags and attributes, and formulas', () => {
        const html = sanitizeServerHtml(`<p title="t"><strong>a</strong> <img src="https://example.org/a.png"><table><tr><td>b</td></tr></table>${FORMULA}</p>`, undefined, {
            allowedTags: ['p', 'strong'],
            allowedAttributes: ['class'],
        })!;

        expect(html).toContain('<strong>a</strong>');
        expect(html).toContain('b');
        expect(html).not.toContain('title="t"');
        expect(html).not.toContain('<table');
        expect(html).not.toContain('example.org');
        expect(html).toContain('data:image/svg+xml');
    });

    it('should not accept other content because it has the class of a formula', () => {
        const html = sanitizeServerHtml('<span class="artemis-math"><img src="https://example.org/a.png"><b>b</b></span>', undefined, {
            allowedTags: ['span'],
            allowedAttributes: [],
        });

        expect(html).toBe('<span>b</span>');
    });

    it('should not load images from hosts that are not allowed', () => {
        setAllowedImageHosts('images.example.net');
        const html = sanitizeServerHtml(
            '<img src="https://other.example.org/a.png"><video poster="https://other.example.org/p.png" src="https://example.org/v.mp4"></video><picture><source srcset="https://other.example.org/b.png 2x"></picture>',
        );

        expect(html).not.toContain('other.example.org');
    });

    it('should return only the selected element', () => {
        expect(sanitizeServerHtml('a<div class="x"><b>b</b></div>', '.x')).toBe('<b>b</b>');
        expect(sanitizeServerHtml('a', '.x')).toBeUndefined();
    });

    it('should color code', async () => {
        const html = '<pre><code class="language-java">int a;</code></pre>';
        expect(needsFormat(html)).toBe(true);
        expect(needsFormat('<p>a</p>')).toBe(false);
        await expect(formatServerHtml(html)).resolves.toContain('hljs');
    });
});

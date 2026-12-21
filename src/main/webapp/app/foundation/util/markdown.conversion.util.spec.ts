import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { MarkdownitTagClass, htmlForMarkdown, markdownForHtml, restrictRenderedAttributes } from './markdown.conversion.util';
import type { MarkdownItPlugin } from 'app/foundation/util/markdown-it.types';
import { setAllowedImageHosts } from 'app/foundation/util/image-host-policy.util';
import MarkdownIt, { type MarkdownIt as MarkdownItInstance } from 'markdown-it';

describe('markdown.conversion.util', () => {
    describe('allowed image hosts', () => {
        const markdown = '![a](https://images.example.net/a.png) ![b](https://other.example.org/b.png) ![c](/api/core/files/markdown/c.png) ![d](https://eu.cdn.example.net/d.png)';

        afterEach(() => setAllowedImageHosts(undefined));

        it('keeps the images of every host by default', () => {
            const html = htmlForMarkdown(markdown);

            expect(html).toContain('https://images.example.net/a.png');
            expect(html).toContain('https://other.example.org/b.png');
        });

        it('drops the address of an image of a host that is not allowed', () => {
            setAllowedImageHosts('images.example.net, *.cdn.example.net');

            const container = document.createElement('div');
            container.innerHTML = htmlForMarkdown(markdown);
            const sources = Array.from(container.querySelectorAll('img')).map((image) => image.getAttribute('src'));

            expect(sources).toEqual(['https://images.example.net/a.png', null, '/api/core/files/markdown/c.png', 'https://eu.cdn.example.net/d.png']);
        });

        it('refuses spellings that the browser resolves to another host', () => {
            setAllowedImageHosts('images.example.net');

            const html = htmlForMarkdown(
                '<img src="https://images.example.net.unlisted.example/a.png"> <img src="https:\\\\unlisted.example/b.png"> <img src="//unlisted.example/c.png">',
            );

            expect(html).not.toContain('unlisted.example');
        });
    });

    describe('attributes that load an image while image hosts are restricted', () => {
        const restricted = (markup: string, selector: string): Element => {
            const container = document.createElement('div');
            container.innerHTML = markup;
            container.querySelectorAll('*').forEach((element) => restrictRenderedAttributes(element));
            return container.querySelector(selector)!;
        };

        beforeEach(() => setAllowedImageHosts('images.example.net'));
        afterEach(() => setAllowedImageHosts(undefined));

        it('removes an img srcset that has a candidate of another host', () => {
            const image = restricted('<img srcset="https://images.example.net/a.png 1x, https://unlisted.example/b.png 2x">', 'img');

            expect(image.hasAttribute('srcset')).toBe(false);
        });

        it('keeps an img srcset whose candidates are all allowed', () => {
            const image = restricted('<img srcset="https://images.example.net/a.png 1x, /local.png 2x">', 'img');

            expect(image.getAttribute('srcset')).toContain('images.example.net');
        });

        it('removes the srcset of an img with an allowed src', () => {
            const image = restricted('<img src="/ok.png" srcset="https://unlisted.example/b.png 2x">', 'img');

            expect(image.getAttribute('src')).toBe('/ok.png');
            expect(image.hasAttribute('srcset')).toBe(false);
        });

        it('keeps an allowed srcset when only the src is not allowed', () => {
            const image = restricted('<img src="https://unlisted.example/a.png" srcset="https://images.example.net/a.png 1x">', 'img');

            expect(image.hasAttribute('src')).toBe(false);
            expect(image.getAttribute('srcset')).toContain('images.example.net');
        });

        it('removes both the src and the srcset when neither is allowed', () => {
            const image = restricted('<img src="https://unlisted.example/a.png" srcset="https://unlisted.example/b.png 2x">', 'img');

            expect(image.hasAttribute('src')).toBe(false);
            expect(image.hasAttribute('srcset')).toBe(false);
        });

        it('finds a candidate that follows a data address with a comma', () => {
            const image = restricted('<img srcset="data:image/png;base64,AAAA 1x, https://unlisted.example/b.png 2x">', 'img');

            expect(image.hasAttribute('srcset')).toBe(false);
        });

        it('reads a candidate with a long run of commas inside its address without taking long', () => {
            const started = performance.now();
            const image = restricted(`<img srcset="https://unlisted.example/a${','.repeat(200000)}x,">`, 'img');

            expect(image.hasAttribute('srcset')).toBe(false);
            expect(performance.now() - started).toBeLessThan(1000);
        });

        it('removes the srcset of a source in a picture', () => {
            const source = restricted('<picture><source srcset="https://unlisted.example/b.png"><img src="/ok.png"></picture>', 'source');

            expect(source.hasAttribute('srcset')).toBe(false);
        });

        it('removes the poster of a video', () => {
            const video = restricted('<video poster="https://unlisted.example/p.png"></video>', 'video');

            expect(video.hasAttribute('poster')).toBe(false);
        });

        it('removes the address of an image inside an svg', () => {
            const image = restricted('<svg><image href="https://unlisted.example/i.png" xlink:href="https://unlisted.example/j.png"></image></svg>', 'image');

            expect(image.hasAttribute('href')).toBe(false);
            expect(image.hasAttribute('xlink:href')).toBe(false);
        });

        it('removes a mask, fill or filter of an svg element that names an image that is not allowed', () => {
            const rect = restricted(
                '<svg><rect width="1" height="1" mask="url(https://unlisted.example/m.png)" fill="url(\'https://unlisted.example/f.png\')" filter="url(https://unlisted.example/x.svg#f)"></rect></svg>',
                'rect',
            );

            expect(rect.hasAttribute('mask')).toBe(false);
            expect(rect.hasAttribute('fill')).toBe(false);
            expect(rect.hasAttribute('filter')).toBe(false);
        });

        it('removes a mask whose url function is not closed', () => {
            const rect = restricted('<svg><rect width="1" height="1" mask="url(https://unlisted.example/m.png"></rect></svg>', 'rect');

            expect(rect.hasAttribute('mask')).toBe(false);
        });

        it('removes a mask whose url function is not closed without taking long on a long run of white space', () => {
            const started = performance.now();
            const rect = restricted(`<svg><rect width="1" height="1" mask="url(${' '.repeat(4000)}"></rect></svg>`, 'rect');

            expect(rect.hasAttribute('mask')).toBe(false);
            expect(performance.now() - started).toBeLessThan(1000);
        });

        it('removes a mask with a url function inside the address of another one', () => {
            const rect = restricted('<svg><rect width="1" height="1" mask="url(#m url(https://unlisted.example/m.png)"></rect></svg>', 'rect');

            expect(rect.hasAttribute('mask')).toBe(false);
        });

        it('keeps a reference to an element of the same document and an allowed address', () => {
            const rect = restricted('<svg><rect width="1" height="1" mask="url(#m)" fill="url(https://images.example.net/f.png)" stroke="red"></rect></svg>', 'rect');

            expect(rect.getAttribute('mask')).toBe('url(#m)');
            expect(rect.getAttribute('fill')).toBe('url(https://images.example.net/f.png)');
            expect(rect.getAttribute('stroke')).toBe('red');
        });

        it('does not treat U+FEFF as the end of an address', () => {
            const image = restricted('<img srcset="https://images.example.net\uFEFF.unlisted.example/a.png 1x">', 'img');

            expect(image.hasAttribute('srcset')).toBe(false);
        });

        it('finds the candidate that follows a malformed descriptor with nested parentheses', () => {
            const image = restricted('<img srcset="https://images.example.net/a.png ((x), https://unlisted.example/b.png 1x">', 'img');

            expect(image.hasAttribute('srcset')).toBe(false);
        });

        it('still reads a descriptor with parentheses and a comma inside', () => {
            const image = restricted('<img srcset="https://images.example.net/a.png (1x, 2x), https://images.example.net/b.png 2x">', 'img');

            expect(image.hasAttribute('srcset')).toBe(true);
        });

        it.each([
            ['a url function', 'background-image: url(https://unlisted.example/p.png)'],
            ['an image-set function', 'background: image-set("https://unlisted.example/p.png" 1x)'],
            ['an escaped function name', 'background: u\\72 l(https://unlisted.example/p.png)'],
            ['a comment inside the value', 'background: url/**/(https://unlisted.example/p.png)'],
            ['an import', '@import url(https://unlisted.example/s.css)'],
        ])('removes %s from a style that is kept', (_description, style) => {
            const container = document.createElement('div');
            container.innerHTML = '<p>text</p>';
            // set as an attribute: a quote in the style would end an attribute that is written in markup
            container.querySelector('p')!.setAttribute('style', `color: red; ${style}`);
            container.querySelectorAll('*').forEach((element) => restrictRenderedAttributes(element, true));

            const paragraph = container.querySelector('p')!;
            expect(paragraph.getAttribute('style') ?? '').toBe('color: red');
        });

        it('keeps a style without images when image hosts are restricted', () => {
            const container = document.createElement('div');
            container.innerHTML = '<p style="color: red; margin: 0">text</p>';
            container.querySelectorAll('*').forEach((element) => restrictRenderedAttributes(element, true));

            expect(container.querySelector('p')!.getAttribute('style')).toBe('color: red;margin: 0');
        });

        it('removes the background attribute of a table cell', () => {
            const cell = restricted('<table><tr><td background="https://unlisted.example/bg.png">x</td></tr></table>', 'td');

            expect(cell.hasAttribute('background')).toBe(false);
        });

        it('keeps the attributes when every host is allowed', () => {
            setAllowedImageHosts(undefined);
            const container = document.createElement('div');
            container.innerHTML = '<video poster="https://unlisted.example/p.png"></video><img srcset="https://unlisted.example/b.png 2x">';
            container.querySelectorAll('*').forEach((element) => restrictRenderedAttributes(element));

            expect(container.querySelector('video')!.getAttribute('poster')).toContain('unlisted.example');
            expect(container.querySelector('img')!.getAttribute('srcset')).toContain('unlisted.example');
        });

        it('leaves none of them in rendered markdown', () => {
            const html = htmlForMarkdown(
                '<img srcset="https://unlisted.example/a.png 2x"><picture><source srcset="https://unlisted.example/b.png"></picture><video poster="https://unlisted.example/c.png"></video><table><tr><td background="https://unlisted.example/d.png">x</td></tr></table>',
            );

            expect(html).not.toContain('unlisted.example');
        });
    });

    describe('htmlForMarkdown', () => {
        describe('empty and undefined input', () => {
            it('should return empty string for undefined input', () => {
                expect(htmlForMarkdown(undefined)).toBe('');
            });

            it('should return empty string for empty string input', () => {
                expect(htmlForMarkdown('')).toBe('');
            });

            it('should return empty string for null input', () => {
                expect(htmlForMarkdown(null as unknown as string)).toBe('');
            });
        });

        it('isolates strict and legacy raw HTML settings in the renderer cache', () => {
            const markdown = '<strong>course content</strong>';
            for (const allowHtml of [true, false, true, false]) {
                const html = htmlForMarkdown(markdown, [], undefined, undefined, false, allowHtml);
                if (allowHtml) {
                    expect(html).toContain('<strong>course content</strong>');
                } else {
                    expect(html).toContain('&lt;strong&gt;course content&lt;/strong&gt;');
                }
            }
        });

        describe('basic markdown conversion', () => {
            it('should convert bold text', () => {
                const result = htmlForMarkdown('**bold**');
                expect(result).toContain('<strong>bold</strong>');
            });

            it('should convert italic text', () => {
                const result = htmlForMarkdown('*italic*');
                expect(result).toContain('<em>italic</em>');
            });

            it('should convert headers', () => {
                const result = htmlForMarkdown('# Header 1');
                expect(result).toContain('<h1>Header 1</h1>');
            });

            it('should convert multiple header levels', () => {
                const h1 = htmlForMarkdown('# H1');
                const h2 = htmlForMarkdown('## H2');
                const h3 = htmlForMarkdown('### H3');
                expect(h1).toContain('<h1>H1</h1>');
                expect(h2).toContain('<h2>H2</h2>');
                expect(h3).toContain('<h3>H3</h3>');
            });

            it('should convert links', () => {
                const result = htmlForMarkdown('[link](https://example.com)');
                expect(result).toContain('<a href="https://example.com">link</a>');
            });

            it('should convert unordered lists', () => {
                const result = htmlForMarkdown('- item 1\n- item 2');
                expect(result).toContain('<ul>');
                expect(result).toContain('<li>item 1</li>');
                expect(result).toContain('<li>item 2</li>');
                expect(result).toContain('</ul>');
            });

            it('should convert ordered lists', () => {
                const result = htmlForMarkdown('1. first\n2. second');
                expect(result).toContain('<ol>');
                expect(result).toContain('<li>first</li>');
                expect(result).toContain('<li>second</li>');
                expect(result).toContain('</ol>');
            });

            it('should convert blockquotes', () => {
                const result = htmlForMarkdown('> quote');
                expect(result).toContain('<blockquote>');
                expect(result).toContain('quote');
                expect(result).toContain('</blockquote>');
            });

            it('should convert inline code', () => {
                const result = htmlForMarkdown('`code`');
                expect(result).toContain('<code>code</code>');
            });

            it('should convert horizontal rules', () => {
                const result = htmlForMarkdown('---');
                expect(result).toContain('<hr');
            });

            it('should strip trailing newline for legacy compatibility', () => {
                const result = htmlForMarkdown('text');
                expect(result.endsWith('\n')).toBe(false);
            });
        });

        describe('code block conversion', () => {
            it('should convert fenced code blocks', () => {
                const result = htmlForMarkdown('```\ncode\n```');
                expect(result).toContain('<pre>');
                expect(result).toContain('<code');
                expect(result).toContain('code');
            });

            it('should convert code blocks with language specification', () => {
                const result = htmlForMarkdown('```javascript\nconst x = 1;\n```');
                expect(result).toContain('<pre>');
                expect(result).toContain('<code');
                expect(result).toContain('const');
            });

            it('should apply syntax highlighting to Java code', () => {
                const result = htmlForMarkdown('```java\npublic class Test {}\n```');
                expect(result).toContain('hljs');
            });

            it('should apply syntax highlighting to Python code', () => {
                const result = htmlForMarkdown('```python\ndef hello():\n    pass\n```');
                expect(result).toContain('hljs');
            });
        });

        describe('LaTeX formula conversion', () => {
            it('should convert display LaTeX formulas with $$ delimiters', () => {
                const result = htmlForMarkdown('$$x^2$$');
                // KaTeX renders math content
                expect(result).toContain('katex');
            });

            it('should convert inline LaTeX formulas with $ delimiters', () => {
                const result = htmlForMarkdown('$x^2$');
                expect(result).toContain('katex');
            });

            it('should handle formula compatibility plugin for inline formulas with surrounding text', () => {
                // Test the formula compatibility: inline $$ should be converted to $ when surrounded by text
                const result = htmlForMarkdown('This is $$x^2$$ a formula');
                // The formula should be rendered
                expect(result).toContain('katex');
            });

            it('should handle escaped begin/end in formulas', () => {
                const result = htmlForMarkdown('$$\\\\begin{matrix}a\\\\end{matrix}$$');
                // Should render without errors (the plugin fixes double escapes)
                expect(result).toBeDefined();
            });

            it('should handle formula at end of line with surrounding text', () => {
                const result = htmlForMarkdown('Calculate $$x^2$$');
                expect(result).toContain('katex');
            });

            it('should handle formula at start of line with text after', () => {
                const result = htmlForMarkdown('$$x^2$$ is squared');
                expect(result).toContain('katex');
            });

            it('should preserve block formulas on their own line', () => {
                const result = htmlForMarkdown('$$x^2$$');
                expect(result).toContain('katex');
            });

            it('should handle multiple formulas on same line', () => {
                const result = htmlForMarkdown('$$a$$ and $$b$$');
                expect(result).toContain('katex');
            });

            it('should handle complex LaTeX expressions', () => {
                const result = htmlForMarkdown('$\\frac{a}{b}$');
                expect(result).toContain('katex');
            });

            it('should handle multiline formulas', () => {
                const result = htmlForMarkdown('$$\na + b\n$$');
                expect(result).toBeDefined();
            });
        });

        describe('Artemis custom syntax', () => {
            it('should preserve testid tags for test case markers', () => {
                const result = htmlForMarkdown('<testid>testCheckDateInFuture</testid>');
                expect(result).toContain('<testid>testCheckDateInFuture</testid>');
            });

            it('should preserve testid tags within other content', () => {
                const result = htmlForMarkdown('Run the test <testid>myTest</testid> to verify');
                expect(result).toContain('<testid>myTest</testid>');
            });

            it('should preserve multiple testid tags', () => {
                const result = htmlForMarkdown('<testid>test1</testid> and <testid>test2</testid>');
                expect(result).toContain('<testid>test1</testid>');
                expect(result).toContain('<testid>test2</testid>');
            });
        });

        describe('lineBreaks option', () => {
            it('should not convert single newlines to <br> when lineBreaks is false', () => {
                const result = htmlForMarkdown('line1\nline2', [], undefined, undefined, false);
                expect(result).not.toContain('<br');
            });

            it('should convert single newlines to <br> when lineBreaks is true', () => {
                const result = htmlForMarkdown('line1\nline2', [], undefined, undefined, true);
                expect(result).toContain('<br');
            });
        });

        describe('allowed HTML tags', () => {
            it('should sanitize script tags by default', () => {
                const result = htmlForMarkdown('<script>alert("xss")</script>');
                expect(result).not.toContain('<script>');
                expect(result).not.toContain('alert');
            });

            it('should allow testid tags by default', () => {
                const result = htmlForMarkdown('<testid>123</testid>');
                expect(result).toContain('<testid>123</testid>');
            });

            it('should respect allowedHtmlTags parameter', () => {
                const result = htmlForMarkdown('<div>content</div><span>text</span>', [], ['div'], undefined);
                expect(result).toContain('<div>content</div>');
                expect(result).not.toContain('<span>');
            });

            it('should respect allowedHtmlAttributes parameter', () => {
                const result = htmlForMarkdown('<div class="test" id="myid">content</div>', [], undefined, ['class']);
                expect(result).toContain('class="test"');
                expect(result).not.toContain('id="myid"');
            });
        });

        it('keeps the exercise stylesheet scope marker reserved for application templates', () => {
            const html = htmlForMarkdown('<p artemis-exercise-statement class="hint">Hint</p>', [], undefined, ['artemis-exercise-statement', 'class']);

            expect(html).toBe('<p class="hint">Hint</p>');
        });

        describe('SVG drawing styles', () => {
            it('preserves exported path strokes as presentation attributes', () => {
                const container = document.createElement('div');
                container.innerHTML = htmlForMarkdown(
                    '<svg><path d="M0 0L1 1" fill="red" style="fill:none;stroke-width:0.3985;stroke-linecap:butt;stroke-linejoin:miter;stroke:rgb(0%,0%,0%);stroke-opacity:1;stroke-miterlimit:10"></path></svg>',
                );

                const path = container.querySelector('path')!;
                expect(path.hasAttribute('style')).toBe(false);
                expect(path.getAttribute('d')).toBe('M0 0L1 1');
                expect(path.getAttribute('fill')).toBe('none');
                expect(path.getAttribute('stroke-width')).toBe('0.3985');
                expect(path.getAttribute('stroke-linecap')).toBe('butt');
                expect(path.getAttribute('stroke-linejoin')).toBe('miter');
                expect(path.getAttribute('stroke')).toBe('rgb(0, 0, 0)');
                expect(path.getAttribute('stroke-opacity')).toBe('1');
                expect(path.getAttribute('stroke-miterlimit')).toBe('10');
            });

            it('keeps a group color and drops unsupported declarations and indirect paint values', () => {
                const container = document.createElement('div');
                container.innerHTML = htmlForMarkdown(
                    '<svg><g style="fill:blue;position:fixed"><rect style="fill:url(#gradient);stroke:var(--pen);stroke-width:2px;stroke-miterlimit:0.2"></rect></g></svg>',
                );

                expect(container.querySelector('g')!.getAttributeNames()).toEqual(['fill']);
                expect(container.querySelector('g')!.getAttribute('fill')).toBe('blue');
                const rect = container.querySelector('rect')!;
                expect(rect.getAttributeNames()).toEqual(['stroke-width']);
                expect(rect.getAttribute('stroke-width')).toBe('2px');
            });

            it('only converts drawing styles on SVG graphics', () => {
                const html = htmlForMarkdown('<span style="fill:red">text</span><svg><desc style="stroke:blue">caption</desc></svg>');

                expect(html).toContain('<span>text</span>');
                expect(html).toContain('<desc>caption</desc>');
            });

            it.each(['0.7pt', '2mm', '3cm', '1in', '2pc', '4q', '5%'])('keeps the drawing width %s and numeric or percentage opacities', (width) => {
                const container = document.createElement('div');
                container.innerHTML = htmlForMarkdown(`<svg><circle style="stroke-width:${width};opacity:.25;fill-opacity:75%;stroke-opacity:1.5"></circle></svg>`);
                const circle = container.querySelector('circle')!;

                expect(circle.getAttribute('stroke-width')).toBe(width);
                expect(circle.getAttribute('opacity')).toBe('0.25');
                // CSSOM may serialize the percentage as a unit interval number.
                expect(['75%', '0.75']).toContain(circle.getAttribute('fill-opacity'));
                expect(circle.hasAttribute('stroke-opacity')).toBe(false);
            });

            it('checks converted presentation attributes against the caller’s attribute allowlist', () => {
                const html = htmlForMarkdown('<svg><path style="fill:red;stroke:blue"></path></svg>', [], undefined, ['stroke']);

                expect(html).toContain('<path stroke="blue"></path>');
            });
        });

        describe('table conversion', () => {
            it('should convert markdown tables with table class', () => {
                const markdown = '| Header 1 | Header 2 |\n|----------|----------|\n| Cell 1   | Cell 2   |';
                const result = htmlForMarkdown(markdown);
                expect(result).toContain('<table');
                expect(result).toContain('class="table"');
                expect(result).toContain('<th>');
                expect(result).toContain('<td>');
            });
        });

        describe('GitHub alerts', () => {
            it('should convert GitHub-style alerts', () => {
                const result = htmlForMarkdown('> [!NOTE]\n> This is a note');
                expect(result).toContain('markdown-alert');
            });

            it('should convert warning alerts', () => {
                const result = htmlForMarkdown('> [!WARNING]\n> This is a warning');
                expect(result).toContain('markdown-alert');
            });

            it('should emit the alert wrapper, default title and octicon for each alert type', () => {
                const cases: { marker: string; type: string; title: string }[] = [
                    { marker: 'NOTE', type: 'note', title: 'Note' },
                    { marker: 'TIP', type: 'tip', title: 'Tip' },
                    { marker: 'IMPORTANT', type: 'important', title: 'Important' },
                    { marker: 'WARNING', type: 'warning', title: 'Warning' },
                    { marker: 'CAUTION', type: 'caution', title: 'Caution' },
                ];
                for (const { marker, type, title } of cases) {
                    const result = htmlForMarkdown(`> [!${marker}]\n> Body text`);
                    expect(result).toContain(`<div class="markdown-alert markdown-alert-${type}">`);
                    expect(result).toContain(`<p class="markdown-alert-title">`);
                    expect(result).toContain('class="octicon');
                    expect(result).toContain(title);
                    // the marker line itself is stripped, the body is kept
                    expect(result).toContain('Body text');
                    expect(result).not.toContain(`[!${marker}]`);
                }
            });

            it('should use a custom alert title when provided', () => {
                const result = htmlForMarkdown('> [!NOTE] Custom heading\n> Body');
                expect(result).toContain('<div class="markdown-alert markdown-alert-note">');
                expect(result).toContain('Custom heading');
            });

            it('should be case-insensitive for the alert marker', () => {
                const result = htmlForMarkdown('> [!note]\n> Body');
                expect(result).toContain('<div class="markdown-alert markdown-alert-note">');
            });

            it('should leave a normal blockquote untouched', () => {
                const result = htmlForMarkdown('> Just a quote');
                expect(result).toContain('<blockquote>');
                expect(result).not.toContain('markdown-alert');
            });
        });

        describe('custom extensions', () => {
            it('should apply custom extensions', () => {
                let extensionCalled = false;
                const customExtension: MarkdownItPlugin = (md) => {
                    extensionCalled = true;
                    md.core.ruler.push('test-extension', () => {});
                };

                htmlForMarkdown('test', [customExtension]);
                expect(extensionCalled).toBe(true);
            });

            it('should apply multiple custom extensions', () => {
                const callOrder: number[] = [];
                const extension1: MarkdownItPlugin = (md) => {
                    callOrder.push(1);
                    md.core.ruler.push('ext1', () => {});
                };
                const extension2: MarkdownItPlugin = (md) => {
                    callOrder.push(2);
                    md.core.ruler.push('ext2', () => {});
                };

                htmlForMarkdown('test', [extension1, extension2]);
                expect(callOrder).toEqual([1, 2]);
            });
        });

        describe('caching behavior', () => {
            it('should return consistent results with caching', () => {
                const result1 = htmlForMarkdown('**bold**');
                const result2 = htmlForMarkdown('**bold**');
                expect(result1).toBe(result2);
            });

            it('should return consistent results with same lineBreaks setting', () => {
                const result1 = htmlForMarkdown('line1\nline2', [], undefined, undefined, true);
                const result2 = htmlForMarkdown('line1\nline2', [], undefined, undefined, true);
                expect(result1).toBe(result2);
            });

            it('should produce different results for different lineBreaks settings', () => {
                const withBreaks = htmlForMarkdown('line1\nline2', [], undefined, undefined, true);
                const withoutBreaks = htmlForMarkdown('line1\nline2', [], undefined, undefined, false);
                expect(withBreaks).not.toBe(withoutBreaks);
            });
        });

        describe('XSS prevention', () => {
            it('should sanitize onclick attributes', () => {
                const result = htmlForMarkdown('<div onclick="alert(1)">click</div>');
                expect(result).not.toContain('onclick');
            });

            it('should sanitize script tags', () => {
                const result = htmlForMarkdown('<script>alert(1)</script>');
                expect(result).not.toContain('<script>');
            });

            it('should sanitize onerror attributes', () => {
                const result = htmlForMarkdown('<img src="x" onerror="alert(1)">');
                expect(result).not.toContain('onerror');
            });

            it('should keep only the placement of a formula and no other style, also on elements that claim a formula class', () => {
                const formula = htmlForMarkdown('$x^2$');
                expect(formula).toContain('style="');

                const forged = htmlForMarkdown('<span class="katex" style="position: fixed; top: 0; left: 0; width: 100vw; height: 100vh; background: red">x</span>');
                expect(forged).not.toContain('position');
                expect(forged).not.toContain('background');
                expect(forged).not.toContain('100vw');
                expect(forged).not.toContain('100vh');
            });

            it('should keep what a formula needs to draw rules, boxes and colors', () => {
                const rule = htmlForMarkdown('$\\rule[1em]{2em}{0.4em}$');
                expect(rule).toContain('border-right-width:2em');
                expect(rule).toContain('bottom:1em');

                const colored = htmlForMarkdown('$\\textcolor{red}{x} \\colorbox{yellow}{y} \\fbox{z}$');
                expect(colored).toContain('color:red');
                expect(colored).toContain('background-color:yellow');
                expect(colored).toContain('border-style:solid');
            });

            it('should refuse values of a formula style that are not plain colors or lengths', () => {
                const forged = htmlForMarkdown('<span class="katex" style="color: url(https://example.com/a); position: fixed; width: calc(100vw)">x</span>');
                expect(forged).not.toContain('url(');
                expect(forged).not.toContain('fixed');
                expect(forged).not.toContain('calc');
            });

            it('should sanitize style tags', () => {
                const result = htmlForMarkdown('<style>body { display: none; }</style>');
                expect(result).not.toContain('<style>');
            });

            it('should sanitize iframe tags', () => {
                const result = htmlForMarkdown('<iframe src="https://malicious.com"></iframe>');
                expect(result).not.toContain('<iframe>');
            });
        });

        describe('linkify feature', () => {
            it('should automatically linkify URLs', () => {
                const result = htmlForMarkdown('Visit https://example.com for more info');
                expect(result).toContain('<a href="https://example.com"');
            });

            it('should linkify email addresses', () => {
                const result = htmlForMarkdown('Contact test@example.com');
                expect(result).toContain('href="mailto:test@example.com"');
            });
        });

        describe('complex markdown documents', () => {
            it('should handle a complex document with multiple elements', () => {
                const markdown = `# Title

This is a **paragraph** with *emphasis*.

## Code Example

\`\`\`java
public class Test {
    public static void main(String[] args) {
        System.out.println("Hello");
    }
}
\`\`\`

> A quote

- List item 1
- List item 2

| Column 1 | Column 2 |
|----------|----------|
| A        | B        |
`;
                const result = htmlForMarkdown(markdown);
                expect(result).toContain('<h1>Title</h1>');
                expect(result).toContain('<strong>paragraph</strong>');
                expect(result).toContain('<em>emphasis</em>');
                expect(result).toContain('<h2>Code Example</h2>');
                expect(result).toContain('<pre>');
                expect(result).toContain('<blockquote>');
                expect(result).toContain('<ul>');
                expect(result).toContain('<table');
            });
        });
    });

    describe('markdownForHtml', () => {
        it('should convert bold HTML to markdown', () => {
            const result = markdownForHtml('<strong>bold</strong>');
            expect(result).toBe('**bold**');
        });

        it('should convert italic HTML to markdown', () => {
            const result = markdownForHtml('<em>italic</em>');
            expect(result).toBe('_italic_');
        });

        it('should convert headers to markdown', () => {
            const h1 = markdownForHtml('<h1>Header</h1>');
            const h2 = markdownForHtml('<h2>Header</h2>');
            expect(h1).toContain('Header');
            expect(h2).toContain('Header');
        });

        it('should convert links to markdown', () => {
            const result = markdownForHtml('<a href="https://example.com">link</a>');
            expect(result).toBe('[link](https://example.com)');
        });

        it('should convert unordered lists to markdown', () => {
            const result = markdownForHtml('<ul><li>item 1</li><li>item 2</li></ul>');
            expect(result).toContain('*   item 1');
            expect(result).toContain('*   item 2');
        });

        it('should convert ordered lists to markdown', () => {
            const result = markdownForHtml('<ol><li>first</li><li>second</li></ol>');
            expect(result).toContain('1.  first');
            expect(result).toContain('2.  second');
        });

        it('should convert paragraphs', () => {
            const result = markdownForHtml('<p>A paragraph</p>');
            expect(result).toBe('A paragraph');
        });

        it('should convert code blocks', () => {
            const result = markdownForHtml('<pre><code>code here</code></pre>');
            expect(result).toContain('code here');
        });

        it('should convert inline code', () => {
            const result = markdownForHtml('<code>inline</code>');
            expect(result).toBe('`inline`');
        });

        it('should convert blockquotes', () => {
            const result = markdownForHtml('<blockquote>quoted text</blockquote>');
            expect(result).toContain('> quoted text');
        });

        it('should handle nested HTML elements', () => {
            const result = markdownForHtml('<p><strong>bold <em>and italic</em></strong></p>');
            expect(result).toContain('**');
            expect(result).toContain('_');
        });

        it('should convert images', () => {
            const result = markdownForHtml('<img src="image.png" alt="description">');
            expect(result).toBe('![description](image.png)');
        });

        it('should convert horizontal rules', () => {
            const result = markdownForHtml('<hr>');
            // Turndown uses '* * *' for horizontal rules
            expect(result).toContain('* * *');
        });

        it('should handle empty input', () => {
            const result = markdownForHtml('');
            expect(result).toBe('');
        });

        it('should handle plain text', () => {
            const result = markdownForHtml('plain text');
            expect(result).toBe('plain text');
        });

        it('should convert line breaks', () => {
            const result = markdownForHtml('line1<br>line2');
            expect(result).toContain('line1');
            expect(result).toContain('line2');
        });
    });

    describe('MarkdownitTagClass', () => {
        let md: MarkdownItInstance;

        beforeEach(() => {
            md = new MarkdownIt();
        });

        it('should add class to table tags', () => {
            md.use(MarkdownitTagClass, { table: 'table' });
            const result = md.render('| A | B |\n|---|---|\n| 1 | 2 |');
            expect(result).toContain('class="table"');
        });

        it('should add multiple classes to a tag', () => {
            md.use(MarkdownitTagClass, { table: ['table', 'custom-class'] });
            const result = md.render('| A | B |\n|---|---|\n| 1 | 2 |');
            expect(result).toContain('class="table custom-class"');
        });

        it('should add classes to multiple different tags', () => {
            md.use(MarkdownitTagClass, { p: 'paragraph', strong: 'bold-text' });
            const result = md.render('This is **bold** text.');
            expect(result).toContain('class="paragraph"');
            expect(result).toContain('class="bold-text"');
        });

        it('should preserve existing classes on tokens', () => {
            md.use(MarkdownitTagClass, { p: 'added-class' });
            // Markdown-it doesn't add classes by default, but our plugin should handle cases where they exist
            const result = md.render('paragraph');
            expect(result).toContain('class="added-class"');
        });

        it('should not add classes to closing tags', () => {
            md.use(MarkdownitTagClass, { p: 'test' });
            const result = md.render('text');
            // Only opening tag should have the class
            const matches = result.match(/class="test"/g);
            expect(matches).toHaveLength(1);
        });

        it('should handle nested elements', () => {
            md.use(MarkdownitTagClass, { li: 'list-item' });
            const result = md.render('- item 1\n- item 2');
            const matches = result.match(/class="list-item"/g);
            expect(matches).toHaveLength(2);
        });

        it('should handle empty mapping', () => {
            md.use(MarkdownitTagClass, {});
            const result = md.render('| A |\n|---|\n| 1 |');
            expect(result).not.toContain('class=');
        });

        it('should work with default empty mapping', () => {
            md.use(MarkdownitTagClass);
            const result = md.render('text');
            // Should not throw and should produce valid output
            expect(result).toContain('text');
        });

        it('should add class to link tags', () => {
            md.use(MarkdownitTagClass, { a: 'link' });
            const result = md.render('[text](https://example.com)');
            expect(result).toContain('class="link"');
        });

        it('should add class to heading tags', () => {
            md.use(MarkdownitTagClass, { h1: 'heading' });
            const result = md.render('# Title');
            expect(result).toContain('class="heading"');
        });

        it('should add class to blockquote tags', () => {
            md.use(MarkdownitTagClass, { blockquote: 'quote' });
            const result = md.render('> quoted');
            expect(result).toContain('class="quote"');
        });

        it('should add class to code tags in code blocks', () => {
            md.use(MarkdownitTagClass, { code: 'code-block' });
            const result = md.render('```\ncode\n```');
            expect(result).toContain('class="code-block"');
        });
    });
});

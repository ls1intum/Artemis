import { describe, expect, it } from 'vitest';
import { RevealedHtml } from 'app/foundation/util/revealed-html.util';

const visible = (html: string) => new DOMParser().parseFromString(html, 'text/html').body.textContent;

describe('RevealedHtml', () => {
    const reveal = (html: string, sourceLength: number, tailClass?: string) => {
        const revealed = new RevealedHtml(tailClass);
        revealed.update(html, sourceLength);
        return revealed;
    };

    it('shows the beginning of the text and closes all elements', () => {
        const html = reveal('<p>one <strong>two</strong></p><ul><li>three</li></ul>', 12).upTo(6);

        expect(html).toBe('<p>one <strong>tw</strong></p>');
    });

    it('marks the characters that are new', () => {
        const revealed = reveal('<p>abcdefghij</p>', 10, 'tail');
        revealed.upTo(4);

        expect(revealed.upTo(6)).toBe('<p>abcd<span class="tail">ef</span></p>');
    });

    it('returns the unchanged HTML at the end', () => {
        const html = '<p>a <img src="data:,"></p><p>b</p>';

        expect(reveal(html, 20).upTo(20)).toBe(html);
    });

    it('never hides again what the reader has already seen', () => {
        const revealed = reveal('<p>abcdefghij</p>', 10);
        revealed.upTo(8);
        // The new version has a long link address, so the same position in the Markdown is an earlier one in the text.
        revealed.update('<p>abcdefghijklmnop</p>', 100);

        expect(visible(revealed.upTo(12))).toBe('abcdefgh');
    });

    it('shows an old version completely while the newer one is not rendered yet', () => {
        expect(reveal('<p>abc</p>', 3).upTo(7)).toBe('<p>abc</p>');
    });

    it('starts again for a new answer', () => {
        const revealed = reveal('<p>abcdefghij</p>', 10);
        revealed.upTo(8);

        expect(revealed.upTo(0)).toBe('');
        expect(visible(revealed.upTo(2))).toBe('ab');
    });

    it('does not split an emoji', () => {
        expect(visible(reveal('<p>a😀b</p>', 4).upTo(2))).toBe('a😀');
    });
});

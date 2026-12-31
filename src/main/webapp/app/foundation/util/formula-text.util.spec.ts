import { describe, expect, it } from 'vitest';
import { replaceFormulasByText } from 'app/foundation/util/formula-text.util';

describe('replaceFormulasByText', () => {
    it.each([
        ['the server', '<span class="artemis-math"><img alt="x^2" src="data:image/svg+xml;base64,PHN2Zy8+"></span>'],
        ['the browser', '<span class="katex"><span class="katex-mathml"><math><semantics></semantics>x^2</math></span><span class="katex-html">x2</span></span>'],
    ])('should show the source of a formula from %s', (_, formula) => {
        const rendered = new DOMParser().parseFromString(`<p>Compute ${formula} now</p>`, 'text/html');
        replaceFormulasByText(rendered);
        expect(rendered.body.textContent).toBe('Compute x^2 now');
    });
});

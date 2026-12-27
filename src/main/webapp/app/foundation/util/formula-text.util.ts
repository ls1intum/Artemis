/** Replaces each formula of rendered Markdown by its TeX source, which is the readable form in a text without formatting. */
export function replaceFormulasByText(rendered: Document): void {
    rendered.querySelectorAll('.artemis-math').forEach((formula) => formula.replaceWith(formula.querySelector('img')?.alt ?? ''));
    // KaTeX renders each formula twice, visually and for screen readers. The sanitizer drops the annotation element of the latter but keeps
    // its TeX source as a bare text node of the math element.
    rendered.querySelectorAll('.katex').forEach((formula) => {
        const source = Array.from(formula.querySelector('math')?.childNodes ?? [])
            .filter((node) => node.nodeType === Node.TEXT_NODE)
            .map((node) => node.textContent)
            .join('');
        formula.replaceWith(source);
    });
}

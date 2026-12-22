const SVG_DRAWING_ELEMENTS = new Set(['svg', 'g', 'path', 'rect', 'circle', 'ellipse', 'line', 'polygon', 'polyline', 'text', 'tspan', 'use']);
// CSSOM has already parsed the paint value. Accept colors and "none", excluding CSS-wide keywords, paint servers and custom properties.
function isSvgPaint(value: string): boolean {
    return /^(?!(?:inherit|initial|unset|revert)$)(?:[a-z]+|#[\da-f]{3,8}|rgba?\([\d.,%\s]+\))$/i.test(value);
}

function isSvgOpacity(value: string): boolean {
    const opacity = value.endsWith('%') ? Number(value.slice(0, -1)) / 100 : Number(value);
    return opacity >= 0 && opacity <= 1;
}

const SVG_DRAWING_PROPERTIES = new Map<string, (value: string) => boolean>([
    ['fill', isSvgPaint],
    ['stroke', isSvgPaint],
    ['stroke-width', (value) => /^\d+(?:\.\d+)?(?:e[+-]?\d+)?(?:px|pt|pc|in|cm|mm|q|%)?$/.test(value)],
    ['stroke-dasharray', (value) => value.length <= 128 && value.split(/[\s,]+/).every((part) => /^\d{1,4}(?:\.\d{1,4})?(?:px)?$/.test(part))],
    ['stroke-linecap', (value) => /^(?:butt|round|square)$/.test(value)],
    ['stroke-linejoin', (value) => /^(?:miter|round|bevel)$/.test(value)],
    ['opacity', isSvgOpacity],
    ['fill-opacity', isSvgOpacity],
    ['stroke-opacity', isSvgOpacity],
    ['stroke-miterlimit', (value) => Number.isFinite(Number(value)) && Number(value) >= 1],
]);

/** Convert inline drawing styles before DOMPurify checks the attributes, including any narrower caller allowlist. */
export function convertSvgDrawingStyles(node: Element): void {
    if (!(node instanceof SVGElement) || !node.hasAttribute('style') || !SVG_DRAWING_ELEMENTS.has(node.localName) || node.closest('[class*="katex"]')) {
        return;
    }
    for (const [property, isAllowed] of SVG_DRAWING_PROPERTIES) {
        const value = node.style.getPropertyValue(property);
        if (value && isAllowed(value)) {
            node.setAttribute(property, value);
        }
    }
}

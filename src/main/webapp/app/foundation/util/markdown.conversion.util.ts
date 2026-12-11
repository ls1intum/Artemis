import { ArtemisTextReplacementPlugin } from 'app/foundation/util/ArtemisTextReplacementPlugin';
import DOMPurify, { Config } from 'dompurify';
import type { MarkdownItPlugin } from 'app/foundation/util/markdown-it.types';
import MarkdownItKatex from '@vscode/markdown-it-katex';
import hljs from 'app/foundation/util/highlight-languages.util';
import TurndownService from 'turndown';
import MarkdownIt, { type MarkdownIt as MarkdownItInstance, type RendererRule, type Token } from 'markdown-it';
import { markdownItGitHubAlerts } from 'app/foundation/util/markdown-github-alerts.plugin';
import { hasImageHostRestriction, isImageSourceAllowed, isImageSourceSetAllowed, styleWithoutImages } from 'app/foundation/util/image-host-policy.util';

// An inline math formula has some other characters before or after the formula and uses $$ as delimiters
const inlineFormulaRegex = /.+\$\$[^$]+\$\$|\$\$[^$]+\$\$.+/g;

class FormulaCompatibilityPlugin extends ArtemisTextReplacementPlugin {
    replaceText(text: string): string {
        return text
            .split('\n')
            .map((line) => {
                if (line.match(inlineFormulaRegex)) {
                    line = line.replace(/\$\$/g, '$');
                }
                if (line.includes('\\\\begin') || line.includes('\\\\end')) {
                    line = line.replaceAll('\\\\begin', '\\begin').replaceAll('\\\\end', '\\end');
                }
                return line;
            })
            .join('\n');
    }
}
const formulaCompatibilityPlugin = new FormulaCompatibilityPlugin();

const turndownService = new TurndownService();

/**
 * Highlights a code block with highlight.js: auto-detect the language when none is given, highlight
 * with the explicit language otherwise, and fall back to escaped HTML when the language is unknown.
 */
function highlightWithHljs(md: MarkdownItInstance, code: string, language: string): string {
    if (language) {
        if (!hljs.getLanguage(language)) {
            return md.utils.escapeHtml(code);
        }
        return hljs.highlight(code, { language, ignoreIllegals: true }).value;
    }
    return hljs.highlightAuto(code).value;
}

/**
 * Wraps a code renderer so the rendered `<code>` element gains the `hljs` CSS class. The highlight.js
 * themes (vs.css / monokai.css) target this class, so it is required for highlighted code to be
 * styled in both the light and dark theme.
 */
function addHljsClass(renderer: RendererRule): RendererRule {
    return (...args: Parameters<RendererRule>) =>
        renderer(...args)
            .replace(/<code class="/g, '<code class="hljs ')
            .replace(/<code>/g, '<code class="hljs">');
}

/**
 * markdown-it plugin that highlights fenced and indented code blocks with highlight.js (auto language
 * detection, ignoring illegal sequences) and tags each rendered `<code>` element with the `hljs` class.
 */
const markdownItHighlightjs: MarkdownItPlugin = (md) => {
    md.options.highlight = (code, language) => highlightWithHljs(md, code, language);
    if (md.renderer.rules.fence) {
        md.renderer.rules.fence = addHljsClass(md.renderer.rules.fence);
    }
    if (md.renderer.rules.code_block) {
        md.renderer.rules.code_block = addHljsClass(md.renderer.rules.code_block);
    }
};

/**
 * Cache for MarkdownIt instances to avoid expensive re-initialization on every render.
 * Only caches the default instance (no custom extensions) since custom extensions
 * may have different identities across test runs or component instances.
 */
let defaultMarkdownItCache: { lineBreaks: boolean; allowHtml: boolean; instance: MarkdownItInstance } | undefined;

/**
 * Gets or creates a cached MarkdownIt instance with the specified configuration.
 * This significantly improves performance by reusing instances instead of creating
 * new ones on every markdown render.
 *
 * Note: Only caches when no custom extensions are provided, since custom extensions
 * may hold state or have different identities in test environments.
 */
function getOrCreateMarkdownIt(extensions: MarkdownItPlugin[], lineBreaks: boolean, allowHtml: boolean): MarkdownItInstance {
    // Only use caching when no custom extensions are provided
    // Custom extensions may have different instance identities (e.g., in tests)
    if (extensions.length === 0) {
        if (defaultMarkdownItCache && defaultMarkdownItCache.lineBreaks === lineBreaks && defaultMarkdownItCache.allowHtml === allowHtml) {
            return defaultMarkdownItCache.instance;
        }

        const markdownIt = MarkdownIt({
            html: allowHtml,
            linkify: true,
            breaks: lineBreaks,
        });

        // Add default extensions (Code Highlight, Latex, Alerts)
        markdownIt
            .use(markdownItHighlightjs)
            .use(formulaCompatibilityPlugin.getExtension())
            .use(MarkdownItKatex, {
                enableMathInlineInHtml: true,
            })
            .use(markdownItGitHubAlerts)
            .use(MarkdownitTagClass, {
                table: 'table',
            });

        defaultMarkdownItCache = { lineBreaks, allowHtml, instance: markdownIt };
        return markdownIt;
    }

    // For custom extensions, create a fresh instance each time
    // This ensures the correct extension instances are used (important for tests)
    const markdownIt = MarkdownIt({
        html: allowHtml,
        linkify: true,
        breaks: lineBreaks,
    });

    // Register custom extensions
    for (const extension of extensions) {
        markdownIt.use(extension);
    }

    // Add default extensions (Code Highlight, Latex, Alerts)
    markdownIt
        // Code Highlight
        .use(markdownItHighlightjs)
        .use(formulaCompatibilityPlugin.getExtension())
        // Latex formulas
        .use(MarkdownItKatex, {
            enableMathInlineInHtml: true,
        })
        // Github like alerts inside Markdown
        .use(markdownItGitHubAlerts)
        // Add custom html classes to be allowed it markdown
        .use(MarkdownitTagClass, {
            table: 'table',
        });

    return markdownIt;
}

/**
 * Elements that rendered markdown never needs: embedded style sheets, form controls and document level elements.
 * Authors keep all formatting, tables, code, formulas and images.
 */
const MARKDOWN_FORBIDDEN_TAGS = ['style', 'form', 'input', 'button', 'select', 'option', 'optgroup', 'textarea', 'fieldset', 'legend', 'link', 'meta', 'base', 'object', 'embed'];

/** Reserve the stylesheet scope for application templates and drop attributes that submit or retarget forms. */
const MARKDOWN_FORBIDDEN_ATTRIBUTES = ['form', 'formaction', 'action', 'formmethod', 'formtarget', 'artemis-exercise-statement'];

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
    ['stroke-linecap', (value) => /^(?:butt|round|square)$/.test(value)],
    ['stroke-linejoin', (value) => /^(?:miter|round|bevel)$/.test(value)],
    ['opacity', isSvgOpacity],
    ['fill-opacity', isSvgOpacity],
    ['stroke-opacity', isSvgOpacity],
    ['stroke-miterlimit', (value) => Number.isFinite(Number(value)) && Number(value) >= 1],
]);

/** Convert inline drawing styles before DOMPurify checks the attributes, including any narrower caller allowlist. */
function convertSvgDrawingStyles(node: Element): void {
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

/** The style properties KaTeX uses to place and decorate its glyphs, each with the values it writes. */
const FORMULA_STYLE_LENGTH = /^-?\d*\.?\d+(em|ex|px|%)?$/;
const FORMULA_STYLE_COLOR = /^(#[0-9a-f]{3,8}|[a-z]+|rgba?\([\d\s.,%]+\))$/i;
const FORMULA_STYLE_VALUES = new Map<string, RegExp>([
    ...[
        'height',
        'width',
        'min-width',
        'top',
        'bottom',
        'left',
        'vertical-align',
        'margin-left',
        'margin-right',
        'padding-left',
        'border-width',
        'border-bottom-width',
        'border-top-width',
        'border-right-width',
    ].map((property): [string, RegExp] => [property, FORMULA_STYLE_LENGTH]),
    ['color', FORMULA_STYLE_COLOR],
    ['background-color', FORMULA_STYLE_COLOR],
    ['border-style', /^solid$/],
    ['position', /^relative$/],
]);

/** The declarations of a style attribute that a formula needs, so that the class of an element is not trusted to carry arbitrary styles. */
function formulaStyle(style: string): string {
    return style
        .split(';')
        .map((declaration) => declaration.split(':').map((part) => part.trim()))
        .filter(([property, value]) => FORMULA_STYLE_VALUES.get(property.toLowerCase())?.test(value ?? '') === true)
        .map(([property, value]) => `${property}:${value}`)
        .join(';');
}

/**
 * Restricts attributes of the sanitized tree. Inline `style` is kept only inside formulas, because KaTeX positions its glyphs with it, and even there only the
 * placement properties with plain lengths. It is also kept where the caller lists `style` as an allowed attribute. Images are requested without a referrer, so
 * the address of the page does not reach the image host. An image of a host that the server does not allow loses its address, see `setAllowedImageHosts` in image-host-policy.util.
 */
export function restrictRenderedAttributes(node: Element, keepStyle = false): void {
    if (!keepStyle && node.hasAttribute?.('style')) {
        const allowedStyle = node.closest?.('[class*="katex"]') ? formulaStyle(node.getAttribute('style') ?? '') : '';
        if (allowedStyle) {
            node.setAttribute('style', allowedStyle);
        } else {
            node.removeAttribute('style');
        }
    }
    if (node.tagName === 'IMG') {
        node.setAttribute('referrerpolicy', 'no-referrer');
        if (!isImageSourceAllowed(node.getAttribute('src'))) {
            // the srcset is checked on its own by restrictImageAttributes, so that an image of an allowed host stays
            node.removeAttribute('src');
        }
    }
    if (hasImageHostRestriction() && node.hasAttribute?.('style')) {
        // also a style that the caller keeps must not load an image from a host that is not allowed
        const safeStyle = styleWithoutImages(node.getAttribute('style') ?? '');
        if (safeStyle) {
            node.setAttribute('style', safeStyle);
        } else {
            node.removeAttribute('style');
        }
    }
    restrictImageAttributes(node);
}

const SVG_URL_ATTRIBUTES = ['mask', 'filter', 'fill', 'stroke', 'clip-path', 'cursor', 'marker-start', 'marker-mid', 'marker-end'];

const URL_FUNCTION_START = /url\s*\(\s*/gi;
const QUOTED_ADDRESS = /(?:"([^"]*)"|'([^']*)')\s*\)/y;
const UNQUOTED_ADDRESS = /([^)\s][^)]*)?\)/y;

/** Matches the pattern at the position and nowhere else. */
function matchAt(pattern: RegExp, text: string, position: number): RegExpExecArray | null {
    pattern.lastIndex = position;
    return pattern.exec(text);
}

/**
 * The addresses of all `url(...)` functions in a value, each one without the white space around it. A quoted address ends at its closing quote, an unquoted one at the first
 * closing parenthesis.
 * @param value the value of an attribute
 * @returns the addresses, or undefined if a `url(` has no closing parenthesis or is inside the address of an earlier one, so that its address cannot be told
 */
function addressesOfUrlFunctions(value: string): string[] | undefined {
    const starts = [...value.matchAll(URL_FUNCTION_START)];
    // A `url(` that is not closed is read to the end of the value. Deciding this first keeps the reading of the others from being repeated for every start.
    const last = starts.at(-1);
    if (last && value.lastIndexOf(')') < last.index) {
        return undefined;
    }
    const addresses: string[] = [];
    let readUntil = 0;
    for (const start of starts) {
        if (start.index < readUntil) {
            return undefined;
        }
        const from = start.index + start[0].length;
        const match = matchAt(QUOTED_ADDRESS, value, from) ?? matchAt(UNQUOTED_ADDRESS, value, from);
        if (!match) {
            return undefined;
        }
        addresses.push((match[1] ?? match[2] ?? match[3] ?? '').trim());
        readUntil = from + match[0].length;
    }
    return addresses;
}

/**
 * Whether every `url(...)` in the value of an attribute is a reference to the same document or an address that may be shown.
 * A value with another function that loads an image (`image-set`, `src` ...) or an escape is not allowed.
 * @param value the value of an attribute
 */
function areFunctionAddressesAllowed(value: string | null): boolean {
    if (!value) {
        return true;
    }
    if (/\\|\/\*|(?:image-set|image|element|cross-fade|paint|src)\s*\(/i.test(value)) {
        return false;
    }
    const addresses = addressesOfUrlFunctions(value);
    return addresses !== undefined && addresses.every((address) => address.startsWith('#') || isImageSourceAllowed(address));
}

/**
 * While the server lists the allowed image hosts, every attribute that loads an image is checked, not only the `src` of an `img`: all candidates of a `srcset`
 * (of an `img` or a `source` in a `picture`), the `poster` of a `video`, the legacy `background` attribute and the `href` of an image inside an SVG. An attribute with an address that is not allowed is removed.
 */
function restrictImageAttributes(node: Element): void {
    if (!hasImageHostRestriction()) {
        return;
    }
    if (node.tagName === 'IMG' || node.tagName === 'SOURCE') {
        removeUnlessAllowed(node, ['srcset'], isImageSourceSetAllowed);
    }
    if (node.tagName === 'VIDEO') {
        removeUnlessAllowed(node, ['poster'], isImageSourceAllowed);
    }
    removeUnlessAllowed(node, ['background'], isImageSourceAllowed);
    // SVG presentation attributes can name an image in `url(...)` as well, a reference to an element of the same document (`#id`) stays
    removeUnlessAllowed(node, SVG_URL_ATTRIBUTES, areFunctionAddressesAllowed);
    // An image inside an SVG names its address in `href`, an `feImage` filter primitive in the same way
    if (['image', 'feimage'].includes(node.tagName?.toLowerCase())) {
        removeUnlessAllowed(node, ['href', 'xlink:href'], isImageSourceAllowed);
    }
}

/** Removes each of the attributes of the node whose value `isAllowed` does not accept. */
function removeUnlessAllowed(node: Element, attributes: readonly string[], isAllowed: (value: string | null) => boolean): void {
    for (const attribute of attributes) {
        if (node.hasAttribute?.(attribute) && !isAllowed(node.getAttribute(attribute))) {
            node.removeAttribute(attribute);
        }
    }
}

/**
 * Converts markdown into html (string) and sanitizes it. Does NOT declare it as safe to bypass further security
 * Note: If possible, please use safeHtmlForMarkdown
 *
 * @param {string} markdownText the original Markdown text
 * @param extensions to use for markdown parsing
 * @param {string[]} allowedHtmlTags to allow during sanitization
 * @param {string[]} allowedHtmlAttributes to allow during sanitization
 * @param {boolean} lineBreaks to indicate if line breaks should be added
 * @param {boolean} allowHtml whether raw HTML in the markdown source is rendered
 * @returns {string} sanitised HTML; callers must use a safe binding when inserting it into the template
 */
export function htmlForMarkdown(
    markdownText?: string,
    extensions: MarkdownItPlugin[] = [],
    allowedHtmlTags: string[] | undefined = undefined,
    allowedHtmlAttributes: string[] | undefined = undefined,
    lineBreaks: boolean = false,
    allowHtml: boolean = true,
): string {
    if (!markdownText || markdownText === '') {
        return '';
    }

    // Use cached MarkdownIt instance for better performance
    const markdownIt = getOrCreateMarkdownIt(extensions, lineBreaks, allowHtml);

    let markdownRender = markdownIt.render(markdownText);
    if (markdownRender.endsWith('\n')) {
        // Keep legacy behavior from showdown where the output does not end with \n.
        // This is needed because e.g. for quiz questions, we render the markdown in multiple small parts and then concatenate them.
        markdownRender = markdownRender.slice(0, -1);
    }

    const purifyParameters: Config = {};
    // Prevents sanitizer from deleting <testid>id</testid>
    purifyParameters['ADD_TAGS'] = ['testid'];
    purifyParameters['FORBID_TAGS'] = MARKDOWN_FORBIDDEN_TAGS;
    purifyParameters['FORBID_ATTR'] = MARKDOWN_FORBIDDEN_ATTRIBUTES;
    if (allowedHtmlTags) {
        purifyParameters['ALLOWED_TAGS'] = allowedHtmlTags;
    }
    if (allowedHtmlAttributes) {
        purifyParameters['ALLOWED_ATTR'] = allowedHtmlAttributes;
    }
    const keepStyle = !!allowedHtmlAttributes?.includes('style');
    const hook = (node: Element) => restrictRenderedAttributes(node, keepStyle);
    if (!keepStyle) {
        DOMPurify.addHook('beforeSanitizeAttributes', convertSvgDrawingStyles);
    }
    DOMPurify.addHook('afterSanitizeAttributes', hook);
    try {
        return DOMPurify.sanitize(markdownRender, purifyParameters);
    } finally {
        DOMPurify.removeHook('afterSanitizeAttributes', hook);
        if (!keepStyle) {
            DOMPurify.removeHook('beforeSanitizeAttributes', convertSvgDrawingStyles);
        }
    }
}

export function markdownForHtml(htmlText: string): string {
    return turndownService.turndown(htmlText);
}

type TagClassMapping = { [key: string]: string | string[] };

/**
 * Takes the markdown-it tokens and assigns classes to each token
 *
 * @param tokens Tokens injected by the markdown-it plugin
 * @param mapping Tag to class mapping
 */
function setTokenClasses(tokens: Token[], mapping: TagClassMapping = {}): void {
    tokens.forEach((token) => {
        /**
         * `token.nesting` is a number referring to the nature of the tag.
         *
         * - `1` means the tag is opening
         * - `0` means the tag is self-closing
         * - `-1` means the tag is closing
         *
         * @see https://github.com/markdown-it/markdown-it/blob/2e31d3430187d2eee1ba120c954783eebb93b4e8/lib/token.js#L44-L53
         **/
        const isOpeningTag = token.nesting !== -1;

        if (isOpeningTag && mapping[token.tag]) {
            // `attrGet` returns `string | number | null` since markdown-it 15, so coerce before splitting.
            const existingClassAttr = String(token.attrGet('class') || '');
            const existingClasses = existingClassAttr.split(' ').filter(Boolean);
            const givenClasses = mapping[token.tag];

            const newClasses = [...existingClasses, ...(Array.isArray(givenClasses) ? givenClasses : [givenClasses])];

            token.attrSet('class', newClasses.join(' ').trim());
        }

        // If the tag has any nested children, assign classes to those also
        if (token.children) {
            setTokenClasses(token.children, mapping);
        }
    });
}

/**
 * Markdown-it plugin to assign CSS classes to specific tags.
 *
 * @param markdown Instance of markdown-it
 * @param mapping Mapping of tags to CSS classes
 */
export function MarkdownitTagClass(markdown: MarkdownItInstance, mapping: TagClassMapping = {}): void {
    markdown.core.ruler.push('markdownit-tag-class', (state) => {
        setTokenClasses(state.tokens, mapping);
    });
}

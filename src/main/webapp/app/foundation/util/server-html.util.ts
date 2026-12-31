import { isImageSourceAllowed, isImageSourceSetAllowed } from 'app/foundation/util/image-host-policy.util';
import DOMPurify from 'dompurify';

const ALLOWED_TAGS = [
    'div',
    'span',
    'p',
    'pre',
    'code',
    'img',
    'a',
    'hr',
    'br',
    'strong',
    'em',
    'del',
    's',
    'strike',
    'u',
    'ins',
    'mark',
    'kbd',
    'small',
    'cite',
    'q',
    'center',
    'font',
    'details',
    'summary',
    'video',
    'audio',
    'abbr',
    'samp',
    'var',
    'dfn',
    'time',
    'bdi',
    'bdo',
    'wbr',
    'figure',
    'figcaption',
    'picture',
    'section',
    'article',
    'aside',
    'header',
    'footer',
    'main',
    'nav',
    'address',
    'tt',
    'big',
    'menu',
    'source',
    'b',
    'i',
    'sub',
    'sup',
    'blockquote',
    'ul',
    'ol',
    'li',
    'dl',
    'dt',
    'dd',
    'h1',
    'h2',
    'h3',
    'h4',
    'h5',
    'h6',
    'table',
    'caption',
    'colgroup',
    'col',
    'thead',
    'tbody',
    'tfoot',
    'tr',
    'th',
    'td',
];

/** Both diagrams and formulas arrive as images. Keep SVG elements outside the application DOM. */
const ALLOWED_ATTRIBUTES = [
    'class',
    'style',
    'title',
    'alt',
    'href',
    'src',
    'width',
    'height',
    'align',
    'color',
    'colspan',
    'rowspan',
    'scope',
    'start',
    'reversed',
    'type',
    'dir',
    'lang',
    'open',
    'controls',
    'poster',
    'srcset',
    'media',
    'id',
    'name',
    'size',
    'face',
    'value',
    'role',
    'tabindex',
    'aria-label',
    'hidden',
    'valign',
    'bgcolor',
    'border',
    'cellpadding',
    'cellspacing',
    'loop',
    'muted',
    'autoplay',
    'download',
];

/** The styles that the server writes for a formula and its image. No other element may set layout properties. */
const FORMULA_STYLE =
    /^font-size:1\.21em;(display:block;text-align:center;overflow-x:auto|display:inline-block;max-width:100%;overflow-x:auto;line-height:0;vertical-align:-?[\d.]+em)$/;
const FORMULA_IMAGE_STYLE = /^width:[\d.]+em;height:auto;max-width:none;vertical-align:bottom$/;

/** Whether the style of an element is one that the server writes for a formula. */
export function isFormulaStyle(element: Element): boolean {
    const style = element.getAttribute('style') ?? '';
    return (element.matches('span.artemis-math') && FORMULA_STYLE.test(style)) || (element.matches('.artemis-math > img') && FORMULA_IMAGE_STYLE.test(style));
}

/** Limits what an author can use in a text, for example in a message. Formulas always stay, because the server writes their markup. */
export interface HtmlRestrictions {
    allowedTags?: string[];
    allowedAttributes?: string[];
}

function restrict(root: ParentNode, { allowedTags, allowedAttributes }: HtmlRestrictions): void {
    for (const element of root.querySelectorAll('*')) {
        // The server removes every style of an author, so only its own formulas have this one. The class alone would let an author bring any element.
        if (isFormulaStyle(element)) {
            continue;
        }
        if (allowedTags && !allowedTags.includes(element.localName)) {
            element.replaceWith(...element.childNodes);
        } else if (allowedAttributes) {
            element
                .getAttributeNames()
                .filter((name) => !allowedAttributes.includes(name))
                .forEach((name) => element.removeAttribute(name));
        }
    }
}

/**
 * Cleans HTML that the server rendered from Markdown before it enters the application.
 *
 * @param html the HTML of the server
 * @param selector the element whose content is used, the whole HTML if missing
 * @param restrictions limits for texts that support only a part of Markdown
 * @returns the cleaned HTML, undefined if the element does not exist
 */
export function sanitizeServerHtml(html: string, selector?: string, restrictions: HtmlRestrictions = {}): string | undefined {
    const fragment = DOMPurify.sanitize(html, { RETURN_DOM_FRAGMENT: true, ALLOWED_TAGS, ALLOWED_ATTR: ALLOWED_ATTRIBUTES });
    const container = document.createElement('div');
    if (fragment) {
        container.append(fragment);
    }
    const body = selector ? container.querySelector<HTMLElement>(selector) : container;
    if (!body) {
        return undefined;
    }
    for (const element of body.querySelectorAll('*')) {
        if (!isFormulaStyle(element)) {
            element.removeAttribute('style');
        }
        if (element.tagName !== 'A') {
            element.removeAttribute('href');
        } else if (element.getAttribute('href')?.startsWith('#')) {
            // The base address of the application would turn a link to a section into a link to the start page.
            element.setAttribute('href', location.pathname + location.search + element.getAttribute('href'));
        }
        if (element.tagName === 'TABLE') {
            element.classList.add('table');
        }
        if (element.tagName === 'IMG') {
            element.setAttribute('referrerpolicy', 'no-referrer');
            if (!isImageSourceAllowed(element.getAttribute('src'))) {
                element.removeAttribute('src');
            }
        }
        if (!isImageSourceAllowed(element.getAttribute('poster'))) {
            element.removeAttribute('poster');
        }
        if (element.hasAttribute('srcset') && !isImageSourceSetAllowed(element.getAttribute('srcset'))) {
            element.removeAttribute('srcset');
        }
    }
    restrict(body, restrictions);
    return body.innerHTML;
}

/** Whether {@link formatServerHtml} adds something to the HTML. It loads a lot of code, so call it only then. */
export function needsFormat(html: string | undefined): html is string {
    return !!html && /<pre|markdown-alert/.test(html);
}

/** Adds the colors of code and the icons of alerts. Without the highlighter, for example after a connection loss, the text stays complete. */
export async function formatServerHtml(html: string): Promise<string> {
    try {
        const { addCodeColorsAndAlertIcons } = await import('app/foundation/util/server-html-format.util');
        return addCodeColorsAndAlertIcons(html);
    } catch {
        return html;
    }
}

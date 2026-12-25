/**
 * The application has three text sizes (`text-lg`, `text-sm`, `text-xs`) and one size of buttons. This rule reports
 *   1. any other font size: a class (`text-base`, `text-3xl`, `text-[0.9rem]`, `[font-size:13px]`), a `style` attribute, a binding
 *      (`[style.font-size.px]`, `[style]="{ fontSize: … }"`) and a declaration in the `styles` of a component. Tailwind does not
 *      generate the named classes (`--text-*` in tailwind.css), so such a class would silently do nothing;
 *   2. a TUM AET UI button that sets its own height, vertical padding, text size or line height, with a class of Tailwind, a style
 *      or a class from the stylesheet of its component. `size-8` with `p-0` stays allowed, for a square button with only an icon:
 *      it is as high as every other button. In a stylesheet, `min-height: 0` says that a button is lower on purpose.
 *
 * A control that is not a button in the usual sense, such as a drop zone for files, explains itself with a static
 * `data-button-size-reason`. The stylesheets of components are checked by stylelint (config/stylelint/stylelint.config.json).
 * A declaration in `styles` is allowed with the same comment as there.
 * See documentation/docs/developer/guidelines/client-theming.mdx (## Text and button sizes).
 */
import fs from 'node:fs';
import postcss from 'postcss';
import { classTokensInBindingExpression, classTokensInInterpolatedList, isClassListAttribute } from './class-list.mjs';

const VARIANT = /^((?:\[(?:[^[\]]|\[[^\]]*\])*\]|\([^)]*\)|[^:[\]()])+):/;
const PSEUDO_ELEMENT_OR_CHILDREN = /^(?:before|after|first-letter|first-line|marker|selection|file|placeholder|backdrop|details-content|\*\*?)$/;
/** The last element that an arbitrary variant such as `[&_svg]` or `[&>button]` selects below or beside the element itself. */
const RELATED_ELEMENT = /&.*(?:[_>+~]|::)([^_>+~]*)\]$/;

const OTHER_FONT_SIZE =
    /^(?:text-(?:base|\d*xl|\((?:length|percentage):.*\)|\[(?:length|percentage):.*\]|\[[\d.]+[a-z%]+\]|\[(?:calc|clamp|min|max)\(.*\])(?:\/\S+)?|\[font(?:-size)?:.*\])$/;
const BUTTON_SIZE =
    /^(?:(?:(?:min-|max-)?(?:h|block)|size|p|py|pt|pb|pbs|pbe|leading)-\S+|text-(?:xs|sm|lg)(?:\/\S+)?|\[(?:(?:min-|max-)?(?:height|block-size)|padding(?:-(?:top|bottom|block\S*))?|line-height):.*\])$/;
const ALLOWED_ON_BUTTON = new Set(['size-8', 'h-8', 'p-0', 'max-h-full', 'h-full']);
const BUTTON_COMPONENTS = new Set(['tumaet-ui-button', 'jhi-button']);

const FONT_PROPERTY = /^font(?:-size|Size)?$/;
const BUTTON_SIZE_PROPERTY = /^(?:(?:min-|max-)?(?:height|block-size)|(?:min|max)Height|padding(?:-(?:top|bottom|block.*)|Top|Bottom|Block.*)?|line-height|lineHeight)$/;
/** Values in a stylesheet that keep the height of a button. */
const KEEPS_BUTTON_HEIGHT = /^(?:0(?: \S+)?|var\(--control-height\)|100%|auto)$/;
const ALLOWED_FONT_VALUE = /^(?:var\(--text-(?:xs|sm|lg)\)|inherit|1em|100%|0)(?:\s*!important)?$/;

/** A string that is only compared is no class, for example the one in `size() === 'text-lg'`. */
const COMPARED_STRING = /[=!]==?\s*(?:'[^']*'|"[^"]*")|(?:'[^']*'|"[^"]*")(?=\s*[=!]==?)/g;
/** A property in a bound style: a key of an object, or a declaration in a string (`'font-size: 13px'`, `font-size: {{ size }}px`). */
const STYLE_PROPERTY = /(?:^|[{,;'"`])\s*['"]?([A-Za-z-]+)(?:\.[a-z%]+)?['"]?\s*:/g;

const CSS_FONT_DECLARATION = /(\/\*\s*stylelint-disable-next-line declaration-property-value-allowed-list -- [^*]+\*\/\s*)?(?<![\w-])(font(?:-size)?)\s*:\s*([^;}]+)/g;

/** The class name without its variants (`sm:`, `@md:`, `[&>a]:`) and without the important modifier, and those variants. */
function parse(token) {
    const variants = [];
    let utility = token;
    for (let match = VARIANT.exec(utility); match; match = VARIANT.exec(utility)) {
        variants.push(match[1]);
        utility = utility.slice(match[0].length);
    }
    return { variants, utility: utility.replace(/^!|!$/g, '') };
}

/** Whether a variant styles something in or beside the element. The native button in a button component counts as the button. */
function selectsAnotherElement(variant) {
    const related = RELATED_ELEMENT.exec(variant);
    return PSEUDO_ELEMENT_OR_CHILDREN.test(variant) || (!!related && !/^(?:button|\.tumaet-ui-btn)(?![\w-])/.test(related[1]));
}

function isButton(element) {
    return BUTTON_COMPONENTS.has(element.name) || [...(element.attributes ?? []), ...(element.inputs ?? [])].some((item) => item.name === 'tumAetUiButton');
}

function classesOf(element) {
    const fixed = (element.attributes ?? [])
        .filter((item) => isClassListAttribute(item.name))
        .flatMap((item) => classTokensInInterpolatedList(item.value).map(({ token }) => ({ token, node: item })));
    const bound = (element.inputs ?? []).flatMap((item) => {
        if (item.keySpan?.details?.startsWith('class.')) {
            return [{ token: item.name, node: item }];
        }
        return isClassListAttribute(item.name) || item.name === 'ngClass'
            ? classTokensInBindingExpression(item.value?.source?.replace(COMPARED_STRING, '')).map(({ token }) => ({ token, node: item }))
            : [];
    });
    return [...fixed, ...bound];
}

/** The style properties of an element. `value` is missing when it is bound, because the rule does not know it then. */
function stylesOf(element) {
    const fixed = (element.attributes ?? [])
        .filter((item) => item.name === 'style')
        .flatMap((item) =>
            item.value.split(';').map((declaration) => {
                const [property, ...value] = declaration.split(':');
                return { property: property.trim(), value: value.join(':').trim(), node: item };
            }),
        );
    const bound = (element.inputs ?? []).flatMap((item) => {
        if (item.keySpan?.details?.startsWith('style.')) {
            return [{ property: item.name, node: item }];
        }
        return item.name === 'style' || item.name === 'ngStyle' ? Array.from((item.value?.source ?? '').matchAll(STYLE_PROPERTY), ([, property]) => ({ property, node: item })) : [];
    });
    return [...fixed, ...bound];
}

/** Whether a declaration in a stylesheet changes the size of a button. stylelint reports the font sizes that are not listed here. */
function changesButtonSize({ prop, value }) {
    return FONT_PROPERTY.test(prop) ? /^var\(--text-(?:xs|lg)\)$/.test(value) : BUTTON_SIZE_PROPERTY.test(prop) && !KEEPS_BUTTON_HEIGHT.test(value);
}

/** The classes of the element that a selector styles, which is the last one in it. */
function classesOfStyledElement(selector) {
    const element = selector
        .replace(/:(?:not|has)\([^)]*\)/g, '')
        .split(/[\s>+~]+/)
        .at(-1);
    return element.includes('::') ? [] : Array.from(element.matchAll(/\.([\w-]+)/g), ([, name]) => name);
}

/** The classes in the stylesheet beside a template that change the size of a button, each with the declaration that does it. */
function buttonSizesInStylesheet(template) {
    const sizes = new Map();
    const stylesheet = [/\.html$/, /\.component\.html$/].map((ending) => template.replace(ending, '.css')).find((file) => file !== template && fs.existsSync(file));
    if (stylesheet) {
        postcss.parse(fs.readFileSync(stylesheet, 'utf8')).walkRules((rule) => {
            const size = rule.nodes.find(changesButtonSize);
            if (size && !rule.nodes.some(({ prop, value }) => prop === 'min-height' && value === '0')) {
                rule.selectors.flatMap(classesOfStyledElement).forEach((name) => sizes.set(name, `.${name} { ${size.prop}: ${size.value} }`));
            }
        });
    }
    return sizes;
}

/** The strings in the `styles` of a component: one string, a template literal or a list of them. */
function inlineStylesOf(decorator) {
    const metadata = decorator.expression.type === 'CallExpression' && decorator.expression.callee.name === 'Component' ? decorator.expression.arguments[0] : undefined;
    const styles = metadata?.properties?.find((property) => property.key?.name === 'styles')?.value;
    return (styles?.type === 'ArrayExpression' ? styles.elements : [styles]).flatMap((node) => {
        if (node?.type === 'TemplateLiteral') {
            return node.quasis.map((quasi) => ({ css: quasi.value.raw, node: quasi }));
        }
        return typeof node?.value === 'string' ? [{ css: node.value, node }] : [];
    });
}

export default {
    meta: {
        type: 'problem',
        docs: {
            description: 'Allow only the three text sizes of the application, and one size of buttons.',
        },
        messages: {
            fontSize:
                "'{{cls}}' is not one of the three text sizes. Use text-lg for a heading, text-sm for text or text-xs for secondary details, and the size input of fa-icon for an icon. See client-theming.mdx (## Text and button sizes).",
            buttonSize:
                "'{{cls}}' changes the size of a button. All buttons have the same size, which content/css/controls.css sets. If this control is not a usual button, explain it with data-button-size-reason. See client-theming.mdx (## Text and button sizes).",
        },
        schema: [],
    },
    create(context) {
        let sizesInStylesheet;
        return {
            // Angular templates, linted by ESLint
            Element(element) {
                const checkButton = isButton(element) && !(element.attributes ?? []).some((item) => item.name === 'data-button-size-reason' && item.value.trim());
                for (const { token, node } of classesOf(element)) {
                    const { variants, utility } = parse(token);
                    if (OTHER_FONT_SIZE.test(utility)) {
                        context.report({ node, messageId: 'fontSize', data: { cls: token } });
                    } else if (checkButton && BUTTON_SIZE.test(utility) && !ALLOWED_ON_BUTTON.has(utility) && !variants.some(selectsAnotherElement)) {
                        context.report({ node, messageId: 'buttonSize', data: { cls: token } });
                    } else if (checkButton) {
                        sizesInStylesheet ??= buttonSizesInStylesheet(context.filename);
                        if (sizesInStylesheet.has(token)) {
                            context.report({ node, messageId: 'buttonSize', data: { cls: sizesInStylesheet.get(token) } });
                        }
                    }
                }
                for (const { property, value, node } of stylesOf(element)) {
                    const cls = value === undefined ? property : `${property}: ${value}`;
                    if (FONT_PROPERTY.test(property) && !ALLOWED_FONT_VALUE.test(value ?? '')) {
                        context.report({ node, messageId: 'fontSize', data: { cls } });
                    } else if (checkButton && BUTTON_SIZE_PROPERTY.test(property)) {
                        context.report({ node, messageId: 'buttonSize', data: { cls } });
                    }
                }
            },
            // TypeScript, linted by Oxlint
            Decorator(decorator) {
                for (const { css, node } of inlineStylesOf(decorator)) {
                    for (const [, exception, property, value] of css.matchAll(CSS_FONT_DECLARATION)) {
                        if (!exception && !ALLOWED_FONT_VALUE.test(value.trim())) {
                            context.report({ node, messageId: 'fontSize', data: { cls: `${property}: ${value.trim()}` } });
                        }
                    }
                }
            },
        };
    },
};

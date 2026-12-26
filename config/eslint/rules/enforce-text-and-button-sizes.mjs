/**
 * The application has three text sizes (`text-lg`, `text-sm`, `text-xs`) and one size of buttons. This rule reports
 *   1. any other font size: a class (`text-base`, `text-3xl`, `text-[0.9rem]`, `[font-size:13px]`), a style of an element
 *      (`style="font-size: …"`, `[style.font-size.px]`, `[style]="{ fontSize: … }"`), and in TypeScript a class or a CSS declaration
 *      in a string, `{ fontSize: … }`, `style.fontSize = …` and `setStyle(element, 'font-size', …)`. Tailwind does not generate the
 *      named classes (`--text-*` in tailwind.css), so such a class would silently do nothing;
 *   2. a TUM AET UI button that sets its own height, vertical padding, text size or line height, with a class of Tailwind, a style
 *      or a class from the stylesheets of its component. `size-8` with `p-0` stays allowed, for a square button with only an icon:
 *      it is as high as every other button;
 *   3. a `<button>` without TUM AET UI that has a border or a background, because it has a size and a look of its own, and a link or
 *      a label that is filled like a button.
 *
 * A control that is not a button in the usual sense, such as a drop zone for files or an icon in the row of a tree, explains itself
 * with a static `data-button-size-reason`. A problem is reported at the start of the element, so that a comment in the line above
 * can explain any other exception. Stylesheets are checked by stylelint (config/stylelint/stylelint.config.json). It does not read the
 * `styles` in TypeScript, so this rule looks for the same selectors of buttons there. A font size in a string of TypeScript is allowed
 * with the same comment as in a stylesheet.
 * See documentation/docs/developer/guidelines/client-colors-and-sizes.mdx.
 */
import fs from 'node:fs';
import path from 'node:path';
import postcss from 'postcss';
import stylelintConfig from '../../stylelint/stylelint.config.json' with { type: 'json' };
import { classTokensInBindingExpression, classTokensInInterpolatedList, isClassListAttribute } from './class-list.mjs';

const VARIANT = /^((?:\[(?:[^[\]]|\[[^\]]*\])*\]|\([^)]*\)|[^:[\]()])+):/;
const PSEUDO_ELEMENT_OR_CHILDREN = /^(?:before|after|first-letter|first-line|marker|selection|file|placeholder|backdrop|details-content|\*\*?)$/;
/** The last element that an arbitrary variant such as `[&_svg]` or `[&>button]` selects below or beside the element itself. */
const RELATED_ELEMENT = /&.*(?:[_>+~]|::)([^_>+~]*)\]$/;

const OTHER_FONT_SIZE =
    /^(?:text-(?:base|md|\d*xl|\((?:length|percentage):.*\)|\[(?:length|percentage):.*\]|\[[\d.]+[a-z%]+\]|\[(?:calc|clamp|min|max|round)\(.*\]|\[(?:(?:xx?-)?(?:small|large)|medium|smaller|larger)\])(?:\/\S+)?|\[(?:font|[\w-]*font-size[\w-]*):(?!(?:inherit|1em|100%)\]).*\])$/;
const BUTTON_SIZE =
    /^(?:(?:(?:min-|max-)?(?:h|block)|size|p|py|pt|pb|pbs|pbe|leading|aspect|scale)-\S+|text-(?:xs|sm|lg)(?:\/\S+)?|\[(?:(?:min-|max-)?(?:height|block-size)|padding(?:-(?:top|bottom|block\S*))?|line-height|font(?:-size)?):.*\])$/;
/** They keep the height of a button. A square button for an icon has `size-8 p-0`. */
const ALLOWED_ON_BUTTON = new Set(['size-8', 'h-8', 'min-h-8', 'h-(--control-height)', 'h-auto', 'h-full', 'max-h-full', 'p-0', 'py-0', 'text-sm']);
/** The components that render a button of TUM AET UI, and the attributes that turn an element into one. */
const BUTTONS = new Set([
    'tumaet-ui-button',
    'jhi-button',
    'tumAetUiButton',
    'jhi-exercise-action-button',
    'jhiDeleteButton',
    'jhiDataExportRequestButton',
    'jhiProgrammingExerciseResetButton',
]);
/** The other elements of TUM AET UI that can be a `<button>`. The kit gives them their size. */
const OTHER_KIT_ELEMENTS = new Set(['tumAetUiMenuItem', 'tumAetUiListItemAction']);
/** Classes that several `<button>`s share and that do not look like a button. A single one uses `data-button-size-reason` instead. */
const OTHER_SHAPES = new Set([
    'apollon-chrome-iconbtn', // the toolbar of the modeling editor
    'enabled-toggle-btn', // one half of a toggle that is as high as a button
    'exercise-card', // a card to choose from
    'md-dropdown-item', // an entry of a menu
    'md-toolbar-btn', // a button in the toolbar of the text editor
    'option-card', // a card to choose from
    'question-collapse', // the arrow in front of a question
    'quiz-nav-step', // the number of a question in a quiz
    'reaction-button', // an emoji below a message
    'toggle-btn', // one half of a toggle that is as high as a button
]);

/** A link or a label with one of these colours as its background looks like a button. A lighter tint such as `bg-primary/10` does not. */
const BUTTON_FILL = /^bg-(?:primary|state-\w+|\(--(?:primary|success|warning|danger)\))$/;
const BUTTON_FILL_VALUE = /^var\(--(?:primary|success|warning|danger)\)$/;

const FONT_PROPERTY = /^(?:font(?:-size|Size)?|--[\w-]*font-size[\w-]*)$/;
const BUTTON_SIZE_PROPERTY = /^(?:(?:min-|max-)?(?:height|block-size)|(?:min|max)Height|padding(?:-(?:top|bottom|block.*)|Top|Bottom|Block.*)?|line-height|lineHeight)$/;
/** The selectors of buttons and the properties of their size, with the patterns of stylelint. */
const [[buttonSelector, buttonProperties]] = Object.entries(stylelintConfig.overrides[0].rules['rule-selector-property-disallowed-list'][0]);
const BUTTON_SELECTOR = new RegExp(buttonSelector.slice(1, -1));
const BUTTON_SELECTOR_PROPERTY = new RegExp(buttonProperties.map((pattern) => pattern.slice(1, -1)).join('|'));
const ALLOWED_FONT_VALUE = /^(?:var\(--text-(?:xs|sm|lg)\)|inherit|1em|100%|0)(?:\s*!important)?$/;

/** A string that is only compared is no class, for example the one in `size() === 'text-lg'`. */
const COMPARED_STRING = /[=!]==?\s*(?:'[^']*'|"[^"]*")|(?:'[^']*'|"[^"]*")(?=\s*[=!]==?)/g;
/** A property in a bound style: a key of an object, or a declaration in a string (`'font-size: 13px'`, `font-size: {{ size }}px`). */
const STYLE_PROPERTY = /(?:^|[{,;'"`])\s*['"]?([\w-]+)(?:\.[a-z%]+)?['"]?\s*:/g;

/** A declaration of CSS or an attribute of SVG in a string. The value is empty when the code puts it together. */
const CSS_FONT_DECLARATION =
    /(\/\*\s*stylelint-disable-next-line declaration-property-value-allowed-list -- [^*]+\*\/\s*)?(?<![\w-])(font(?:-size)?|--[\w-]*font-size[\w-]*)\s*[:=]\s*["']?([^;}"'<]*)/g;
/** A name for the style of an element: `[style.font-size.px]` in `host`, `style.fontSize` in `@HostBinding`. */
const FONT_STYLE_NAME = /^\[?style\.font(?:-size|Size)?(?:\.[a-z%]+)?\]?$/;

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

/** What the variants of a class style: the `element` itself, a `button` in or beside it, or something `else` there. */
function styledBy(variants) {
    const related = variants.map((variant) => RELATED_ELEMENT.exec(variant)?.[1]).filter((name) => name !== undefined);
    if (related.some((name) => /^(?:button|\.tumaet-ui-btn)(?![\w-])/.test(name))) {
        return 'button';
    }
    return related.length || variants.some((variant) => PSEUDO_ELEMENT_OR_CHILDREN.test(variant)) ? 'else' : 'element';
}

/** Whether the element has one of the names, or an attribute or an input with one of them. */
function isOneOf(names, element) {
    return names.has(element.name) || [...(element.attributes ?? []), ...(element.inputs ?? [])].some((item) => names.has(item.name));
}

function classesOf(element) {
    const fixed = (element.attributes ?? [])
        .filter((item) => isClassListAttribute(item.name))
        .flatMap((item) => classTokensInInterpolatedList(item.value).map(({ token }) => ({ token, isBound: false })));
    const bound = (element.inputs ?? []).flatMap((item) => {
        if (item.keySpan?.details?.startsWith('class.')) {
            return [{ token: item.name, isBound: true }];
        }
        if (!isClassListAttribute(item.name)) {
            return [];
        }
        const source = item.value?.source?.replace(COMPARED_STRING, '');
        // `class="h-10 {{ other() }}"` is a binding, too, with fixed classes around the expression.
        const around = item.value?.ast?.type === 'Interpolation' ? classTokensInInterpolatedList(source) : [];
        return [...around.map(({ token }) => ({ token, isBound: false })), ...classTokensInBindingExpression(source).map(({ token }) => ({ token, isBound: true }))];
    });
    return [...fixed, ...bound];
}

/** The style properties of an element. `value` is missing when it is bound, because the rule does not know it then. */
function stylesOf(element) {
    const fixed = (element.attributes ?? []).flatMap((item) => {
        if (item.name === 'font-size') {
            return [{ property: item.name, value: item.value }];
        }
        return item.name === 'style'
            ? item.value.split(';').map((declaration) => {
                  const [property, ...value] = declaration.split(':');
                  return { property: property.trim(), value: value.join(':').trim() };
              })
            : [];
    });
    const bound = (element.inputs ?? []).flatMap((item) => {
        if (item.keySpan?.details?.startsWith('style.') || item.name === 'font-size') {
            return [{ property: item.name }];
        }
        return item.name === 'style' || item.name === 'ngStyle' ? Array.from((item.value?.source ?? '').matchAll(STYLE_PROPERTY), ([, property]) => ({ property })) : [];
    });
    return [...fixed, ...bound];
}

/**
 * Whether a declaration in a stylesheet changes the size of a button. stylelint reports the font sizes that are not listed here.
 * No vertical padding or a smaller `height` alone changes nothing, because `min-height: 0` is needed to make a button lower.
 */
function changesButtonSize({ prop, value }) {
    if (FONT_PROPERTY.test(prop)) {
        return /^var\(--text-(?:xs|lg)\)$/.test(value);
    }
    if (prop.startsWith('padding')) {
        const [top, , bottom = top] = postcss.list.space(value);
        return BUTTON_SIZE_PROPERTY.test(prop) && (top !== '0' || bottom !== '0');
    }
    return BUTTON_SIZE_PROPERTY.test(prop) && !/^(?:var\(--control-height\)|100%|auto)$/.test(value);
}

/** The classes that an element needs for a selector to style it. `:is(.a, .b)` stands for two such elements. */
function classesOfStyledElements(selector) {
    const element = selector
        .replace(/:(?:not|has)\([^)]*\)/g, '')
        .replace(/,\s+/g, ',')
        .split(/[\s>+~]+/)
        .at(-1);
    const classesIn = (text) => Array.from(text.matchAll(/\.([\w-]+)/g), ([, name]) => name);
    const [, alternatives = ''] = /\(([^)]*)\)/.exec(element) ?? [];
    const elements = alternatives.split(',').map((alternative) => [...classesIn(element.replace(/\(.*\)/, '')), ...classesIn(alternative)]);
    return element.includes('::') ? [] : elements.filter((names) => names.length);
}

/** The stylesheets in the `styles` of a component. An expression such as `${WIDTH}` is no CSS and left out. */
export function inlineStylesOf(source) {
    const code = source.replace(/^\s*\/\/.*$/gm, '');
    const [styles] = /\bstyles:\s*\[?(?:\s*(?:`(?:\\.|[^`\\])*`|'(?:\\.|[^'\\])*'|"(?:\\.|[^"\\])*")\s*,?)+/.exec(code) ?? [''];
    return Array.from(styles.matchAll(/(["'`])((?:\\.|(?!\1)[^\\])*)\1/g), ([, , text]) =>
        text.replace(/\$\{.*?\}/g, '').replace(/\\(.)/g, (_, character) => (character === 'n' ? '\n' : character)),
    );
}

/** The CSS of the component that a template belongs to, with the file it is from: its stylesheets, and the `styles` in its TypeScript file. */
function stylesOfComponent(file) {
    const folder = path.dirname(file);
    const name = path.basename(file);
    const component = file.endsWith('.ts')
        ? fs.readFileSync(file, 'utf8')
        : fs
              .readdirSync(folder)
              .filter((other) => other.endsWith('.ts') && !other.endsWith('.spec.ts'))
              .map((other) => fs.readFileSync(path.join(folder, other), 'utf8'))
              .find((source) => source.includes(`templateUrl: './${name}'`) || source.includes(`templateUrl: '${name}'`));
    const [urls] = component?.match(/styleUrls?:\s*(?:\[[^\]]*\]|'[^']*')/) ?? [''];
    return [
        ...Array.from(urls.matchAll(/'([^']+)'/g), ([, url]) => path.join(folder, url))
            .filter((stylesheet) => fs.existsSync(stylesheet))
            .map((stylesheet) => ({ css: fs.readFileSync(stylesheet, 'utf8'), from: stylesheet })),
        ...inlineStylesOf(component ?? '').map((css) => ({ css, from: file })),
    ];
}

/** The rules in the CSS of a component, each with the classes that an element needs for it. */
function rulesOfComponent(file) {
    const rules = [];
    for (const { css, from } of fs.existsSync(file) ? stylesOfComponent(file) : []) {
        postcss.parse(css, { from }).walkRules((rule) => {
            const declarations = [];
            rule.walkDecls((declaration) => declarations.push(declaration));
            rules.push(...rule.selectors.flatMap(classesOfStyledElements).map((names) => ({ names, declarations })));
        });
    }
    return rules;
}

const attributeOf = (element, name) => element.attributes?.find((item) => item.name === name)?.value;

/** The classes without a variant such as `hover:`. */
const utilitiesOf = (classes) => classes.map(({ token }) => parse(token)).flatMap(({ variants, utility }) => (variants.length ? [] : [utility]));

/** Whether one of the classes is such a class of Tailwind, or a rule in the CSS of the component for these classes has such a declaration. */
const hasStyle = (utilities, rulesFor, tailwind, property, value) =>
    utilities.some((name) => tailwind.test(name)) ||
    rulesFor(utilities).some(({ declarations }) => declarations.some((declaration) => property.test(declaration.prop) && value.test(declaration.value)));

/**
 * Whether a `<button>` without TUM AET UI does not look like a button: it is not visible at all, or it has neither border nor
 * background, like a link in a text or a row in a list. A binding may give it a background, for example the one of a selected row.
 */
function isPlain(element, classes, rulesFor) {
    const utilities = utilitiesOf(classes);
    return (
        utilities.some((name) => OTHER_SHAPES.has(name)) ||
        attributeOf(element, 'hidden') !== undefined ||
        // `class="hidden sm:block"` is visible on most screens.
        (classes.length === 1 && /^(?:hidden|sr-only)$/.test(utilities[0])) ||
        (hasStyle(utilities, rulesFor, /^border-(?:0|none)$/, /^(?:border|all)$/, /^(?:0|none|unset)$/) &&
            hasStyle(utilities, rulesFor, /^bg-transparent$/, /^(?:background(?:-color)?|all)$/, /^(?:none|transparent|unset)$/) &&
            !utilities.some((name) => BUTTON_FILL.test(name)) &&
            !utilitiesOf(classes.filter(({ isBound }) => !isBound)).some((name) => /^bg-(?!transparent$)/.test(name)))
    );
}

/** Whether an element is a button that TUM AET UI does not provide, or looks like one. */
function isOtherButton(element, classes, rulesFor) {
    if (element.name === 'button') {
        return !isPlain(element, classes, rulesFor);
    }
    if (element.name === 'input') {
        return /^(?:button|submit|reset)$/.test(attributeOf(element, 'type'));
    }
    const isClickable = element.name === 'a' || element.name === 'label' || attributeOf(element, 'role') === 'button';
    const fixed = classes.filter(({ isBound }) => !isBound);
    return isClickable && hasStyle(utilitiesOf(fixed), rulesFor, BUTTON_FILL, /^background(?:-color)?$/, BUTTON_FILL_VALUE);
}

/** Whether a value for `font` or `font-size` is another size. A `font` has a size when it contains a number: `bold 20px Arial`. */
const isOtherFontSize = (property, value) => !ALLOWED_FONT_VALUE.test(value) && (property !== 'font' || /\d/.test(value));

/** The font sizes in a string of TypeScript: classes of Tailwind, declarations of CSS and names of bound styles. */
function fontSizesInString(text) {
    const classes = text
        .replace(/\[class\.(\S+)\]/g, '$1')
        .split(/[\s"'`=<>]+/)
        .filter((token) => OTHER_FONT_SIZE.test(parse(token).utility));
    const declarations = Array.from(text.matchAll(CSS_FONT_DECLARATION), ([, exception, property, value]) => ({ exception, property, value: value.trim() }))
        .filter(({ exception, property, value }) => !exception && isOtherFontSize(property, value))
        .map(({ property, value }) => `${property}: ${value}`.trim());
    return [...classes, ...declarations, ...(FONT_STYLE_NAME.test(text) ? [text] : [])];
}

/** Whether a value in TypeScript is another font size. A condition may choose between the three sizes, and '' removes a size. */
function isOtherFontSizeInCode(property, value) {
    if (value.type === 'ConditionalExpression') {
        return isOtherFontSizeInCode(property, value.consequent) || isOtherFontSizeInCode(property, value.alternate);
    }
    if (property === 'font') {
        return ['TemplateLiteral', 'BinaryExpression'].includes(value.type) || (typeof value.value === 'string' && isOtherFontSize(property, value.value));
    }
    return value.value !== '' && isOtherFontSize(property, value.value);
}

/** ESLint checks an inline template like a template in a file of its own. */
function isInlineTemplate(node) {
    const { parent } = node.type === 'TemplateElement' ? node.parent : node;
    return parent.type === 'Property' && parent.key.name === 'template';
}

export default {
    meta: {
        type: 'problem',
        docs: {
            description: 'Allow only the three text sizes of the application, and one size of buttons.',
        },
        messages: {
            fontSize:
                "'{{cls}}' is not one of the three text sizes. Use text-lg for a heading, text-sm for text or text-xs for secondary details, and the size input of fa-icon for an icon. See client-colors-and-sizes.mdx (## Text sizes).",
            buttonSize:
                "'{{cls}}' changes the size of a button. All buttons have the same size, which content/css/controls.css sets. If this control is not a usual button, explain it with data-button-size-reason. See client-colors-and-sizes.mdx (## Buttons).",
            otherButton:
                'This button has its own size and look. Use tumAetUiButton, also for a link. A <button> that does not look like one, such as a link in a text or a row in a list, needs the classes border-0 and bg-transparent and no other background. Any other shape explains itself with data-button-size-reason. See client-colors-and-sizes.mdx (## Buttons).',
        },
        schema: [],
    },
    create(context) {
        let rules;
        const rulesFor = (utilities) => (rules ??= rulesOfComponent(context.physicalFilename)).filter(({ names }) => names.every((name) => utilities.includes(name)));
        const locationOf = (span) => context.sourceCode.parserServices.convertNodeSourceSpanToLoc(span);

        function checkString(node, text) {
            if (typeof text === 'string' && !isInlineTemplate(node)) {
                fontSizesInString(text).forEach((cls) => context.report({ node, messageId: 'fontSize', data: { cls } }));
            }
        }

        function checkFontSize(node, property, value) {
            if (FONT_PROPERTY.test(property) && isOtherFontSizeInCode(property, value)) {
                context.report({ node, messageId: 'fontSize', data: { cls: property } });
            }
        }

        return {
            // Angular templates, linted by ESLint
            Element(element) {
                const report = (messageId, cls) => context.report({ loc: locationOf(element.startSourceSpan), messageId, data: { cls } });
                const classes = classesOf(element);
                const isExplained = !!attributeOf(element, 'data-button-size-reason')?.trim();
                const isButton = isOneOf(BUTTONS, element);
                if (!isButton && !isExplained && !isOneOf(OTHER_KIT_ELEMENTS, element) && isOtherButton(element, classes, rulesFor)) {
                    report('otherButton');
                }
                for (const { token } of classes) {
                    const { variants, utility } = parse(token);
                    const styled = styledBy(variants);
                    if (OTHER_FONT_SIZE.test(utility)) {
                        report('fontSize', token);
                    } else if (!isExplained && (styled === 'button' || (isButton && styled === 'element')) && BUTTON_SIZE.test(utility) && !ALLOWED_ON_BUTTON.has(utility)) {
                        report('buttonSize', token);
                    }
                }
                for (const { names, declarations } of isButton && !isExplained ? rulesFor(utilitiesOf(classes)) : []) {
                    const size = declarations.find(changesButtonSize);
                    if (size) {
                        report('buttonSize', `.${names.join('.')} { ${size.prop}: ${size.value} }`);
                    }
                }
                for (const { property, value } of stylesOf(element)) {
                    const cls = value === undefined ? property : `${property}: ${value}`;
                    if (FONT_PROPERTY.test(property) && !ALLOWED_FONT_VALUE.test(value ?? '')) {
                        report('fontSize', cls);
                    } else if (isButton && !isExplained && (FONT_PROPERTY.test(property) || BUTTON_SIZE_PROPERTY.test(property))) {
                        report('buttonSize', cls);
                    }
                }
            },
            LetDeclaration({ value, sourceSpan }) {
                for (const { token } of classTokensInBindingExpression(value.source)) {
                    if (OTHER_FONT_SIZE.test(parse(token).utility)) {
                        context.report({ loc: locationOf(sourceSpan), messageId: 'fontSize', data: { cls: token } });
                    }
                }
            },
            // TypeScript, linted by Oxlint
            Literal(node) {
                checkString(node, node.value);
            },
            TemplateElement(node) {
                checkString(node, node.value.cooked);
            },
            'ObjectExpression > Property'({ key, value }) {
                checkFontSize(key, key.name ?? key.value, value);
            },
            'Decorator > CallExpression > ObjectExpression > Property[key.name="styles"]'(node) {
                for (const css of inlineStylesOf(context.sourceCode.getText(node))) {
                    const stylesheet = postcss.parse(css, { from: context.physicalFilename });
                    stylesheet.walkRules(BUTTON_SELECTOR, (rule) => {
                        rule.walkDecls(BUTTON_SELECTOR_PROPERTY, ({ prop, value }) => {
                            context.report({ node, messageId: 'buttonSize', data: { cls: `${rule.selector} { ${prop}: ${value} }` } });
                        });
                    });
                }
            },
            AssignmentExpression({ left, right }) {
                checkFontSize(left, left.property?.name, right);
            },
            // `setProperty('font-size', …)`, `setStyle(element, 'font-size', …)`
            CallExpression({ arguments: values }) {
                values.slice(0, -1).forEach((name, index) => checkFontSize(name, name.value, values[index + 1]));
            },
        };
    },
};

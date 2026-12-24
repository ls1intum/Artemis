/**
 * The application has three text sizes (`text-lg`, `text-sm`, `text-xs`) and one size of buttons. This rule reports
 *   1. any other font size in a template: `text-base`, `text-xl`, `text-3xl`, `text-[0.9rem]`. Tailwind does not generate the
 *      named ones (`--text-*` in tailwind.css), so such a class would silently do nothing;
 *   2. a TUM AET UI button that sets its own height, vertical padding, text size or line height. `size-8` with `p-0` stays
 *      allowed, for a square button with only an icon: it is as high as every other button.
 *
 * A control that is not a button in the usual sense, such as a drop zone for files, explains itself with a static
 * `data-button-size-reason`. The font sizes of stylesheets are checked by stylelint (config/stylelint/stylelint.config.json).
 * See documentation/docs/developer/guidelines/client-theming.mdx (## Text and button sizes).
 */
import { classTokensInBindingExpression, classTokensInInterpolatedList, isClassListAttribute } from './class-list.mjs';

/** The class name without its variants (`sm:`, `@md:`, `[&>a]:`) and without the important modifier. */
const utilityOf = (token) => token.replace(/^(?:(?:\[[^\]]*\]|[^:[\]()])+:)*/, '').replace(/^!|!$/g, '');

const OTHER_FONT_SIZE = /^text-(?:base|\d*xl|\[(?:length:)?[\d.]+(?:rem|px|em|%|vw|cqw)\]|\[(?:calc|clamp|min|max)\(.*\])(?:\/\S+)?$/;
const BUTTON_SIZE = /^(?:(?:h|min-h|max-h|size|p|py|pt|pb|leading)-\S+|text-(?:xs|sm|lg))$/;
const ALLOWED_ON_BUTTON = new Set(['size-8', 'h-8', 'p-0', 'max-h-full', 'h-full']);
const BUTTON_COMPONENTS = new Set(['tumaet-ui-button', 'jhi-button']);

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
        return isClassListAttribute(item.name) || item.name === 'ngClass' ? classTokensInBindingExpression(item.value?.source).map(({ token }) => ({ token, node: item })) : [];
    });
    return [...fixed, ...bound];
}

export default {
    meta: {
        type: 'problem',
        docs: {
            description: 'Allow only the three text sizes of the application in templates, and one size of buttons.',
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
        return {
            Element(element) {
                const checkButton = isButton(element) && !(element.attributes ?? []).some((item) => item.name === 'data-button-size-reason' && item.value.trim());
                for (const { token, node } of classesOf(element)) {
                    const utility = utilityOf(token);
                    if (OTHER_FONT_SIZE.test(utility)) {
                        context.report({ node, messageId: 'fontSize', data: { cls: token } });
                    } else if (checkButton && BUTTON_SIZE.test(utility) && !ALLOWED_ON_BUTTON.has(utility)) {
                        context.report({ node, messageId: 'buttonSize', data: { cls: token } });
                    }
                }
            },
        };
    },
};

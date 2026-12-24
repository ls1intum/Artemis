/**
 * Artemis has one set of colours, defined in content/css/themes/light.css and dark.css. This spec keeps it that way:
 *   1. the theme files define only the colours listed here, so a new colour is a decision that a reviewer sees;
 *   2. no page defines a colour of its own, neither in a stylesheet nor in a template or in TypeScript;
 *   3. every variable that a page uses exists, because an unknown one silently shows no colour at all;
 *   4. texts stay readable on the areas and fills they are used with, in both themes.
 * See documentation/docs/developer/guidelines/client-theming.mdx (## Colors).
 */
import { globSync, readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import postcss from 'postcss';
import { describe, expect, it } from 'vitest';

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');
const webapp = resolve(repoRoot, 'src/main/webapp');
const read = (file) => readFileSync(resolve(webapp, file), 'utf8');

const CENTRAL_COLORS = [
    'body-color',
    'text-body-secondary',
    'text-on-dark',
    'body-bg',
    'module-bg',
    'raised-bg',
    'border-color',
    'primary',
    'primary-bg',
    'navbar-bg',
    'success',
    'success-bg',
    'warning',
    'warning-bg',
    'warning-text',
    'danger',
    'danger-bg',
];
const CATEGORY_COLORS = ['indigo', 'sky', 'green', 'amber', 'violet', 'pink', 'teal', 'slate'].map((name) => `category-${name}`);

/** Colours that exist for one reason that no central colour can fulfil. The comments in light.css explain each group. */
const SPECIAL_COLORS =
    /^(?:shadow-color|media-bg|paper-bg|markdown-preview-(?:red|green|white|black|yellow|blue|lila|orange)|league-badge-(?:bronze|silver|gold|diamond|master|star)-color|rating-scale-(?:lowest|low|neutral|high|highest)(?:-contrast)?)$/;

/** Third-party editors that read their own variables. They must be derived from the colours above. */
const EDITOR_VARIABLES = /^(?:monaco|apollon)-/;

/** Files that contain colour values for a reason. Everything else uses the variables. */
const FILES_WITH_OWN_COLORS = new Map([
    ['app/app.constants.ts', 'default colour of a course, stored in the database'],
    ['app/shared-ui/color-selector/color-selector.component.ts', 'colours that an instructor can choose and that are stored in the database'],
    ['app/exercise/category-selector/category-selector.component.ts', 'default colours of categories, stored in the database'],
    ['app/editor/markdown-editor/monaco/markdown-editor-monaco.component.ts', 'text colours that an author can choose, the values of --markdown-preview-*'],
    ['app/editor/monaco-editor/model/themes/monaco-light.theme.ts', 'Monaco does not read CSS variables'],
    ['app/editor/monaco-editor/model/themes/monaco-dark.theme.ts', 'Monaco does not read CSS variables'],
    ['app/foundation/util/color.utils.ts', 'computes the colour of a profile picture from the user id'],
    ['app/programming/manage/grading/charts/programming-grading-charts.utils.ts', 'computes any number of colours for test cases'],
    ['app/exercise/synchronization/services/yjs-utils.ts', 'computes the colour of a cursor from the client id'],
    ['app/logos/ai-mode-selector.component.html', 'logos of other companies'],
    ['app/core/theme/theme-switch.component.html', 'white and black of an SVG mask, which mean visible and hidden'],
    ['app/quiz/manage/drag-and-drop-question/drag-and-drop-question-edit.component.ts', 'a canvas does not read CSS variables'],
    ['app/atlas/overview/fireworks/fireworks.component.css', 'an animation with a hue of its own for every particle'],
    ['content/css/print.css', 'paper is white, independent of the theme'],
]);

/** Every colour name of CSS except `transparent` and `currentcolor`, which follow their surroundings. */
const NAMED_COLORS = [
    'aliceblue|antiquewhite|aqua|aquamarine|azure|beige|bisque|black|blanchedalmond|blue|blueviolet|brown|burlywood|cadetblue|chartreuse|chocolate|coral',
    'cornflowerblue|cornsilk|crimson|cyan|dark(?:blue|cyan|goldenrod|gray|grey|green|khaki|magenta|olivegreen|orange|orchid|red|salmon|seagreen)',
    'dark(?:slateblue|slategray|slategrey|turquoise|violet)|deeppink|deepskyblue|dimgray|dimgrey|dodgerblue|firebrick|floralwhite|forestgreen|fuchsia',
    'gainsboro|ghostwhite|gold|goldenrod|gray|grey|green|greenyellow|honeydew|hotpink|indianred|indigo|ivory|khaki|lavender|lavenderblush|lawngreen',
    'lemonchiffon|light(?:blue|coral|cyan|goldenrodyellow|gray|grey|green|pink|salmon|seagreen|skyblue|slategray|slategrey|steelblue|yellow)|lime|limegreen',
    'linen|magenta|maroon|medium(?:aquamarine|blue|orchid|purple|seagreen|slateblue|springgreen|turquoise|violetred)|midnightblue|mintcream|mistyrose',
    'moccasin|navajowhite|navy|oldlace|olive|olivedrab|orange|orangered|orchid|pale(?:goldenrod|green|turquoise|violetred)|papayawhip|peachpuff|peru|pink',
    'plum|powderblue|purple|rebeccapurple|red|rosybrown|royalblue|saddlebrown|salmon|sandybrown|seagreen|seashell|sienna|silver|skyblue|slateblue|slategray',
    'slategrey|snow|springgreen|steelblue|tan|teal|thistle|tomato|turquoise|violet|wheat|white|whitesmoke|yellow|yellowgreen',
].join('|');
const COLOR_VALUE = /#(?:[0-9a-f]{8}|[0-9a-f]{6}|[0-9a-f]{3,4})\b|\b(?:(?:rgb|hsl)a?|hwb|(?:ok)?lab|(?:ok)?lch|color)\(/i;
const COLOR_PROPERTY =
    /^(?:color|fill|stroke|background|background-color|background-image|border|border-.*|outline|outline-color|box-shadow|text-shadow|caret-color|accent-color|filter|text-decoration|text-decoration-color|scrollbar-color|column-rule|column-rule-color|stop-color|flood-color|--.+)$/;
const NAMED_COLOR = new RegExp(`(?<![\\w-])(?:${NAMED_COLORS})(?![\\w-])`, 'i');
// `background: white`, and `[style.color]="active ? 'white' : 'black'"`
const NAMED_COLOR_ASSIGNMENT = new RegExp(`(?:color|background|fill|stroke)[\\w-]*['"\\]]*\\s*[:=]\\s*["'\`]*(?:[^;]*['\`])?(?:${NAMED_COLORS})['"\`;]`, 'i');
const NAMED_INLINE_STYLE_COLOR = new RegExp(`\\bstyle="[^"]*(?<![\\w-])(?:${NAMED_COLORS})(?![\\w-])`, 'i');
// `bg-white`, `text-black/50` and `bg-[red]`. `text-white` is allowed, because it is the colour of texts on the primary colour.
const NAMED_TAILWIND_COLOR = new RegExp(
    `(?<![\\w-])(?:(?:bg|border(?:-[trblxyse])?|ring|outline|fill|stroke|from|via|to|shadow|divide|decoration|caret|accent)-(?:white|black)|text-black)(?![\\w-])|-\\[(?:[\\w.()/-]+_)*(?:${NAMED_COLORS})\\]|\\[[a-z-]*color:(?:${NAMED_COLORS})\\]`,
    'i',
);

const files = (pattern) =>
    globSync(pattern, { cwd: webapp }).filter((file) => !file.endsWith('.spec.ts') && !file.startsWith('app/openapi/') && !file.startsWith('content/css/themes/'));
const stylesheets = [...files('app/**/*.css'), ...files('content/css/**/*.css'), 'tailwind.css'];
const templatesAndCode = [...files('app/**/*.html'), ...files('app/**/*.ts')];

function themeDeclarations(file) {
    const declared = new Map();
    postcss.parse(read(`content/css/themes/${file}`)).walkDecls(/^--/, ({ prop, value }) => declared.set(prop.slice(2), value));
    return declared;
}

/** The roles of TUM AET UI that Artemis maps to its colours. */
const kitRoles = new Map();
postcss.parse(read('tailwind.css')).walkRules(':root', (rule) => rule.walkDecls(/^--tumaet-ui-/, ({ prop, value }) => kitRoles.set(prop, value)));

const light = themeDeclarations('light.css');
const dark = new Map([...light, ...themeDeclarations('dark.css')]);
const isColor = (value) => COLOR_VALUE.test(value) || NAMED_COLOR.test(value);

/** Colours written directly into one stylesheet, as `file: declaration`. */
function ownColorsOfStylesheet(file, css) {
    const found = [];
    postcss.parse(css).walkDecls(({ prop, value }) => {
        const text = value.replace(/url\([^)]*\)|var\(--[\w-]+/g, '');
        if (COLOR_VALUE.test(text) || (COLOR_PROPERTY.test(prop) && NAMED_COLOR.test(text))) {
            found.push(`${file}: ${prop}: ${value}`);
        }
    });
    return found;
}

/** Colours written directly into one template or TypeScript file, as `file:line: text`. */
function ownColorsOfCode(file, source) {
    // The name of a template reference can look like a hex value: `<div #add>`
    const code = file.endsWith('.html') ? source.replace(/(<[\w-]+|")(\s+)#\w+(?=[\s>=])/g, '$1$2') : source;
    const withoutComments = code.replace(/\/\*[\s\S]*?\*\/|<!--[\s\S]*?-->/g, (comment) => comment.replace(/[^\n]/g, ' ')).replace(/(^|\s)\/\/.*$/gm, '$1');
    return withoutComments.split('\n').flatMap((line, index) => {
        const direct =
            /(?:['"`:\s(,_[])#(?:[0-9a-f]{8}|[0-9a-f]{6}|[0-9a-f]{3,4})(?=['"`;\s,)\]])/i.test(line) || /\b(?:(?:rgb|hsl)a?|hwb|(?:ok)?lab|(?:ok)?lch)\(\s*[\d$]/i.test(line);
        const named = NAMED_COLOR_ASSIGNMENT.test(line) || NAMED_INLINE_STYLE_COLOR.test(line) || NAMED_TAILWIND_COLOR.test(line);
        return direct || named ? [`${file}:${index + 1}: ${line.trim()}`] : [];
    });
}

describe('central colours', () => {
    it.each([
        ['light.css', light],
        ['dark.css', themeDeclarations('dark.css')],
    ])('%s defines only the agreed colours', (_file, declared) => {
        const agreed = new Set([...CENTRAL_COLORS, ...CATEGORY_COLORS]);
        const others = [...declared].filter(([name, value]) => isColor(value) && !agreed.has(name) && !SPECIAL_COLORS.test(name));
        expect(others.map(([name, value]) => `--${name}: ${value}`)).toEqual([]);
    });

    it('defines every central colour, and derives the variables of the editors from them', () => {
        expect([...CENTRAL_COLORS, ...CATEGORY_COLORS].filter((name) => !light.has(name))).toEqual([]);
        expect([...light].filter(([name, value]) => EDITOR_VARIABLES.test(name) && isColor(value))).toEqual([]);
    });

    it('is the only place that defines colours', () => {
        const own = [
            ...stylesheets.filter((file) => !FILES_WITH_OWN_COLORS.has(file)).flatMap((file) => ownColorsOfStylesheet(file, read(file))),
            ...templatesAndCode.filter((file) => !FILES_WITH_OWN_COLORS.has(file)).flatMap((file) => ownColorsOfCode(file, read(file))),
        ];
        expect(own, 'Use a colour of content/css/themes/light.css. See client-theming.mdx (## Colors)').toEqual([]);
    });

    it('lists only files that still contain a colour as exceptions', () => {
        const unnecessary = [...FILES_WITH_OWN_COLORS.keys()].filter((file) => (file.endsWith('.css') ? ownColorsOfStylesheet : ownColorsOfCode)(file, read(file)).length === 0);
        expect(unnecessary).toEqual([]);
    });

    it('recognizes colours in stylesheets, templates and code', () => {
        expect(ownColorsOfStylesheet('a.css', '.a { color: #fff; } .b { border: 1px solid grey; } .c { white-space: nowrap; color: var(--markdown-preview-white); }')).toHaveLength(
            2,
        );
        expect(ownColorsOfCode('a.ts', "color = '#5bc0de';")).toHaveLength(1);
        expect(
            ownColorsOfStylesheet(
                'a.css',
                '.a { color: oklch(70% 0.1 200); } .b { filter: drop-shadow(0 0 2px black); } .c { color: color-mix(in srgb, var(--primary) 20%, transparent); }',
            ),
        ).toHaveLength(2);
        expect(
            ownColorsOfCode('a.html', `<div style="background: white"></div>\n<div style="border: 1px solid red"></div>\n<div class="shadow-[0_0_2px_#000]"></div>`),
        ).toHaveLength(3);
        expect(ownColorsOfCode('a.html', `<div [style.color]="active ? 'white' : 'black'"></div>`)).toHaveLength(1);
        expect(ownColorsOfCode('a.ts', "border = '#5bc0de80';")).toHaveLength(1);
        expect(
            ownColorsOfCode('a.html', '<p class="bg-white"></p>\n<p class="hover:text-black/50"></p>\n<p class="bg-[red] text-white"></p>\n<p class="[color:red]"></p>'),
        ).toHaveLength(4);
        expect(ownColorsOfCode('a.html', '<p class="bg-primary text-white"></p>\n<ng-template #bad let-x></ng-template>\n<p class="mt-1" #add></p>')).toEqual([]);
        expect(ownColorsOfCode('a.ts', "color = 'var(--primary)'; // was #5bc0de, see #123456")).toEqual([]);
    });
});

describe('variables of the pages', () => {
    /** Set by Angular or third-party code at runtime, or only with a fallback in the third-party stylesheet that is loaded later. */
    const DEFINED_ELSEWHERE =
        /^(?:apollon-|vscode-|modeling-explanation-surface-label-min-width$|spacing$|radius-|font-weight-|default-transition-|text-(?:xs|sm|lg)(?:--line-height)?$)/;

    /** `--name: value`, `[style.--name]="value"` and `setProperty('--name', value)` */
    const definitions = (text) => [...text.matchAll(/--([a-z][\w-]*)['"\]]*\s*[:=;]|setProperty\(\s*['"`]--([a-z][\w-]*)/gi)].map(([, first, second]) => first ?? second);

    /** `var(--name)` without a fallback, and the short forms of Tailwind: `text-(--name)`, `text-(color:--name)` and `bg-[--name]` */
    const uses = (text) => [...text.matchAll(/(?:\bvar\(\s*|-[([](?:[a-z]+:)?)--([a-z][\w-]*)\s*[)\]]/gi)].map(([, name]) => name);

    it('exist', () => {
        const sources = [...stylesheets, ...templatesAndCode].map((file) => [file, read(file).replace(/\/\*[\s\S]*?\*\//g, '')]);
        const kit = readFileSync(resolve(repoRoot, 'node_modules/@tumaet/ui-angular/styles.css'), 'utf8');
        const defined = new Set([...light.keys(), ...dark.keys(), ...definitions(kit), ...sources.flatMap(([, text]) => definitions(text))]);
        const unknown = sources.flatMap(([file, text]) =>
            uses(text)
                .filter((name) => !defined.has(name) && !DEFINED_ELSEWHERE.test(name))
                .map((name) => `${file}: --${name}`),
        );
        expect([...new Set(unknown)]).toEqual([]);
    });

    it('are recognized in every notation', () => {
        expect(definitions(`.a { --one: red; } <a [style.--two]="x"></a> style.setProperty('--three', y)`)).toEqual(['one', 'two', 'three']);
        expect(uses('color: var(--one); width: var(--optional, 1rem); <a class="text-(--two) text-(color:--three) bg-[--four]"></a>')).toEqual(['one', 'two', 'three', 'four']);
    });
});

describe.each([
    ['light', light],
    ['dark', dark],
])('contrast in the %s theme', (_theme, tokens) => {
    const mix = (first, share, second) => first.map((channel, index) => channel * share + second[index] * (1 - share));
    /** Red, green and blue of a hex value, a variable or a mix of two variables. */
    const rgb = (value) => {
        const [, first, share, second] = /^color-mix\(in srgb, (var\(--[\w-]+\)) (\d+)%, (var\(--[\w-]+\))\)$/.exec(value) ?? [];
        if (first) {
            return mix(rgb(first), Number(share) / 100, rgb(second));
        }
        const variable = /^var\(--([\w-]+)\)$/.exec(value)?.[1];
        if (variable) {
            return rgb(tokens.get(variable));
        }
        const hex = value.slice(1);
        return (hex.length === 3 ? [...hex].map((digit) => digit + digit) : hex.match(/../g)).map((digits) => parseInt(digits, 16));
    };
    const luminance = (color) => {
        const [red, green, blue] = color.map((channel) => (channel / 255 <= 0.04045 ? channel / 255 / 12.92 : ((channel / 255 + 0.055) / 1.055) ** 2.4));
        return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
    };
    const contrast = (first, second) => {
        const [darker, lighter] = [luminance(first), luminance(second)].sort((a, b) => a - b);
        return (lighter + 0.05) / (darker + 0.05);
    };
    const token = (name) => rgb(tokens.get(name));

    it.each([
        ...['body-bg', 'module-bg', 'raised-bg', 'border-color', 'primary-bg', 'success-bg', 'warning-bg', 'danger-bg'].map((area) => ['body-color', area]),
        ...['body-bg', 'module-bg', 'raised-bg'].map((area) => ['text-body-secondary', area]),
        ...['primary', 'success', 'warning-text', 'danger'].map((text) => [text, 'module-bg']),
        ['success', 'success-bg'],
        ['warning-text', 'warning-bg'],
        ['danger', 'danger-bg'],
        ['module-bg', 'success'],
        ['module-bg', 'danger'],
        ['module-bg', 'primary'],
        ['navbar-bg', 'warning'],
        ['text-on-dark', 'navbar-bg'],
    ])('--%s can be read on --%s', (text, area) => {
        expect(contrast(token(text), token(area))).toBeGreaterThanOrEqual(4.5);
    });

    // Bold or large labels, icons and lines need 3:1.
    it.each([
        ['text-on-dark', 'primary'],
        ...['body-bg', 'raised-bg', 'primary-bg'].map((area) => ['primary', area]),
        ...CATEGORY_COLORS.map((name) => ['text-on-dark', name]),
        ...CATEGORY_COLORS.flatMap((name) => ['module-bg', 'raised-bg', 'primary-bg'].map((area) => [name, area])),
    ])('--%s can be recognized on --%s', (text, area) => {
        expect(contrast(token(text), token(area))).toBeGreaterThanOrEqual(3);
    });

    it.each(['danger', 'success', 'warning', 'info'])('the label of a tag or message of TUM AET UI with the severity %s can be read on its tint', (state) => {
        const label = rgb(kitRoles.get(`--tumaet-ui-state-${state}-foreground`));
        const color = rgb(kitRoles.get(`--tumaet-ui-state-${state}`));
        // The kit paints a tag on 20% and a message on 10% of the state colour.
        for (const share of [0.2, 0.1]) {
            expect(contrast(label, mix(color, share, token('module-bg')))).toBeGreaterThanOrEqual(4.5);
        }
    });

    it.each(['body-bg', 'module-bg', 'raised-bg', 'primary-bg'])('the accent colour of TUM AET UI can be read on --%s', (area) => {
        expect(contrast(rgb(kitRoles.get('--tumaet-ui-accent-color')), token(area))).toBeGreaterThanOrEqual(4.5);
    });
});

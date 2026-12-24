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
const COLOR_VALUE = /#(?:[0-9a-f]{8}|[0-9a-f]{6}|[0-9a-f]{3,4})\b|\b(?:rgb|hsl)a?\(/i;
const COLOR_PROPERTY =
    /^(?:color|fill|stroke|background|background-color|background-image|border|border-.*|outline|outline-color|box-shadow|text-shadow|caret-color|accent-color|--.+)$/;
const NAMED_COLOR = new RegExp(`(?<![\\w-])(?:${NAMED_COLORS})(?![\\w-])`, 'i');

const files = (pattern) =>
    globSync(pattern, { cwd: webapp }).filter((file) => !file.endsWith('.spec.ts') && !file.startsWith('app/openapi/') && !file.startsWith('content/css/themes/'));
const stylesheets = [...files('app/**/*.css'), ...files('content/css/**/*.css'), 'tailwind.css'];
const templatesAndCode = [...files('app/**/*.html'), ...files('app/**/*.ts')];

function themeDeclarations(file) {
    const declared = new Map();
    postcss.parse(read(`content/css/themes/${file}`)).walkDecls(/^--/, ({ prop, value }) => declared.set(prop.slice(2), value));
    return declared;
}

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
    const withoutComments = source.replace(/\/\*[\s\S]*?\*\/|<!--[\s\S]*?-->/g, (comment) => comment.replace(/[^\n]/g, ' ')).replace(/(^|\s)\/\/.*$/gm, '$1');
    return withoutComments.split('\n').flatMap((line, index) => {
        const direct = /(?:['"`:\s(,])#(?:[0-9a-f]{6}|[0-9a-f]{3})(?=['"`;\s,)])/i.test(line) || /\b(?:rgb|hsl)a?\(\s*[\d$]/i.test(line);
        const named = new RegExp(`(?:color|background|fill|stroke)[\\w-]*['"\\]]*\\s*[:=]\\s*["'\`]*(?:${NAMED_COLORS})['"\`;]`, 'i').test(line);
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
        expect(ownColorsOfCode('a.html', `<div style="background: white"></div>`)).toHaveLength(1);
        expect(ownColorsOfCode('a.ts', "color = 'var(--primary)'; // was #5bc0de, see #123456")).toEqual([]);
    });
});

describe('variables of the pages', () => {
    /** Set by Angular or third-party code at runtime, or only with a fallback in the third-party stylesheet that is loaded later. */
    const DEFINED_ELSEWHERE = /^(?:apollon-|vscode-|modeling-explanation-surface-label-min-width$|spacing$|radius-|font-weight-|default-transition-|text-|color-)/;

    it('exist', () => {
        const sources = [...stylesheets, ...templatesAndCode].map((file) => [file, read(file).replace(/\/\*[\s\S]*?\*\//g, '')]);
        const defined = new Set([...light.keys(), ...dark.keys()]);
        const kit = readFileSync(resolve(repoRoot, 'node_modules/@tumaet/ui-angular/styles.css'), 'utf8');
        for (const source of [kit, ...sources.map(([, text]) => text)]) {
            for (const [, name] of source.matchAll(/--([a-z][\w-]*)['"\]]*\s*[:=,;]/gi)) {
                defined.add(name);
            }
        }
        const central = new Set([...CENTRAL_COLORS, ...CATEGORY_COLORS]);
        const unknown = sources.flatMap(([file, text]) =>
            [...text.matchAll(/(?:var\(|-\()--([a-z][\w-]*)\s*\)/gi)]
                .map(([, name]) => name)
                .filter((name) => !defined.has(name) && !central.has(name) && !DEFINED_ELSEWHERE.test(name))
                .map((name) => `${file}: --${name}`),
        );
        expect([...new Set(unknown)]).toEqual([]);
    });
});

describe.each([
    ['light', light],
    ['dark', dark],
])('contrast in the %s theme', (_theme, tokens) => {
    const rgb = (name) => {
        const hex = tokens.get(name).slice(1);
        return (hex.length === 3 ? [...hex].map((digit) => digit + digit) : hex.match(/../g)).map((digits) => parseInt(digits, 16));
    };
    const luminance = (name) => {
        const [red, green, blue] = rgb(name).map((channel) => (channel / 255 <= 0.04045 ? channel / 255 / 12.92 : ((channel / 255 + 0.055) / 1.055) ** 2.4));
        return 0.2126 * red + 0.7152 * green + 0.0722 * blue;
    };
    const contrast = (first, second) => {
        const [darker, lighter] = [luminance(first), luminance(second)].sort((a, b) => a - b);
        return (lighter + 0.05) / (darker + 0.05);
    };

    it.each([
        ...['body-bg', 'module-bg', 'raised-bg', 'primary-bg', 'success-bg', 'warning-bg', 'danger-bg'].map((area) => ['body-color', area]),
        ...['body-bg', 'module-bg', 'raised-bg'].map((area) => ['text-body-secondary', area]),
        ...['primary', 'success', 'warning-text', 'danger'].map((text) => [text, 'module-bg']),
        ['success', 'success-bg'],
        ['warning-text', 'warning-bg'],
        ['danger', 'danger-bg'],
        ['module-bg', 'success'],
        ['module-bg', 'danger'],
        ['navbar-bg', 'warning'],
        ['text-on-dark', 'navbar-bg'],
    ])('--%s can be read on --%s', (text, area) => {
        expect(contrast(text, area)).toBeGreaterThanOrEqual(4.5);
    });

    // Bold or large labels, icons and lines need 3:1.
    it.each([['text-on-dark', 'primary'], ['primary', 'primary-bg'], ['primary', 'body-bg'], ...CATEGORY_COLORS.map((name) => ['text-on-dark', name])])(
        '--%s can be recognized on --%s',
        (text, area) => {
            expect(contrast(text, area)).toBeGreaterThanOrEqual(3);
        },
    );
});

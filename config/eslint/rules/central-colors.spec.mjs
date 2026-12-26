/**
 * Artemis has one set of colours, defined in content/css/themes/light.css and dark.css. This spec keeps it that way:
 *   1. the theme files define only the colours listed here, so a new colour is a decision that a reviewer sees;
 *   2. no page defines a colour of its own, neither in a stylesheet nor in a template or in TypeScript;
 *   3. every variable and every class for a colour that a page uses exists, because an unknown one silently shows no colour at all;
 *   4. texts stay readable on the areas and fills they are used with, in both themes;
 *   5. the documentation lists every colour, so that a developer finds the right one.
 * See documentation/docs/developer/guidelines/client-colors-and-sizes.mdx (## Colors).
 */
import { globSync, readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import tailwindcss from '@tailwindcss/postcss';
import postcss from 'postcss';
import { describe, expect, it } from 'vitest';

import { classTokensInBindingExpression, classTokensInInterpolatedList } from './class-list.mjs';
import { inlineStylesOf } from './enforce-text-and-button-sizes.mjs';
import { RAW_PALETTE } from './no-raw-tailwind-color-palette.mjs';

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

/**
 * Files that contain colour values for a reason, with their number: one more colour in such a file is a decision, too.
 * Everything else uses the variables.
 */
const FILES_WITH_OWN_COLORS = new Map([
    ['app/app.constants.ts', [1, 'default colour of a course, stored in the database']],
    ['app/shared-ui/color-selector/color-selector.component.ts', [15, 'colours that an instructor can choose and that are stored in the database']],
    ['app/exercise/category-selector/category-selector.component.ts', [8, 'default colours of categories, stored in the database']],
    ['app/editor/markdown-editor/monaco/markdown-editor-monaco.component.ts', [15, 'text colours that an author can choose, the values of --markdown-preview-*']],
    ['app/editor/monaco-editor/model/actions/color.action.ts', [1, 'the name of a text colour that an author can choose']],
    ['app/editor/monaco-editor/model/languages/monaco-custom-markdown.language.ts', [2, 'the name of a token for spaces, not a colour']],
    ['app/editor/monaco-editor/model/themes/monaco-light.theme.ts', [16, 'Monaco does not read CSS variables']],
    ['app/editor/monaco-editor/model/themes/monaco-dark.theme.ts', [17, 'Monaco does not read CSS variables']],
    ['app/foundation/util/color.utils.ts', [7, 'computes the colour of a profile picture from the user id']],
    ['app/programming/manage/grading/charts/programming-grading-charts.utils.ts', [1, 'computes any number of colours for test cases']],
    ['app/programming/shared/instructions-render/extensions/programming-exercise-plant-uml.extension.ts', [3, 'PlantUML does not read CSS variables']],
    ['app/exercise/dashboards/tutor-participation-graph/tutor-participation-graph.component.ts', [2, 'the name of a class, not a colour']],
    ['app/exercise/synchronization/services/yjs-utils.ts', [1, 'computes the colour of a cursor from the client id']],
    ['app/logos/ai-mode-selector.component.html', [15, 'logos of other companies']],
    ['app/core/theme/theme-switch.component.html', [2, 'white and black of an SVG mask, which mean visible and hidden']],
    ['app/quiz/manage/drag-and-drop-question/drag-and-drop-question-edit.component.ts', [1, 'a canvas does not read CSS variables']],
    ['app/atlas/overview/fireworks/fireworks.component.css', [22, 'an animation with a hue of its own for every particle']],
    ['content/css/print.css', [2, 'paper is white, independent of the theme']],
    ['content/css/themes/light.css', [52, 'defines the colours']],
    ['content/css/themes/dark.css', [29, 'defines the colours']],
    ['content/css/themes/dark-rules.css', [8, 'the colours of highlighted code, from the style Monokai']],
]);

/** Pages that are shown without the stylesheet of the application. They repeat values of the theme, because its variables do not exist there. */
const STATIC_PAGES = ['index.html', 'content/offline.html'];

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
const COLOR_VALUE = /#(?:[0-9a-f]{8}|[0-9a-f]{6}|[0-9a-f]{3,4})\b|\b(?:(?:rgb|hsl)a?|hwb|(?:ok)?lab|(?:ok)?lch|color)\(/gi;
const NAMED_COLOR = new RegExp(`(?<![\\w-])(?:${NAMED_COLORS})(?![\\w-])`, 'gi');

/** The notations of a colour in a template or in TypeScript, except for its name. */
const COLORS_IN_CODE = [
    // `'#5bc0de'`, `shadow-[0_0_2px_#000]`, but not `url(#add)`
    /(?<=['"`:\s(,_[])(?<!url\()#(?:[0-9a-f]{8}|[0-9a-f]{6}|[0-9a-f]{3,4})(?=['"`;\s,)\]}!_])/gi,
    // `rgb(91, 192, 222)`, `rgb(${red}, …)`, `'rgb(' + red`, `hsl(var(--name))`, `shadow-[0_2px_4px_rgba(0,0,0,0.1)]`, `color(display-p3 …)`
    /(?<![a-z\d.])(?:(?:(?:rgb|hsl)a?|hwb|(?:ok)?lab|(?:ok)?lch)\(\s*(?:[\d.$'"`]|var\(|calc\(|from[\s_])|color\(\s*(?:srgb|display-p3|a98-rgb|prophoto-rgb|rec2020|xyz))/gi,
    // `bg-white`, `text-black/50`. `text-white` is allowed, because it is the colour of texts on the primary colour.
    /(?<![\w-])(?:(?:bg|border|(?:inset-)?ring|outline|fill|stroke|from|via|to|(?:(?:inset|drop|text)-)?shadow|divide|decoration|caret|accent|placeholder)(?:-[a-z]+)?-(?:white|black)|text-black)(?![\w-])/gi,
    // `text-red-500`
    RAW_PALETTE,
];
const COLOR_NAME_IN_CODE = new RegExp(`(?<![a-z\\d$.{-])(?:${NAMED_COLORS})(?![a-z\\d(.-])`, 'gi');
const BEFORE_COLOR_NAME = [
    // `border: 1px solid red`, `[style.color]="active ? 'white' : 'black'"`, `boxShadow = '0 0 2px red'`
    /(?:color|fill|stroke|background(?:-?image)?|border(?:-?[a-z-]+)?|outline|shadow|filter|text-?decoration)['"\]]*\s*[:=]\s*(?:"[^"]*|'[^']*|`[^`]*|[^"'`;{}()]*)$/i,
    // `bg-[red]`, `shadow-[0_0_2px_red]`, `bg-(--name,red)`, `[border:1px_solid_red]`
    /(?:-[[(]|\[[\w-]+:)[^\])\s]*$/i,
    // `setStyle(element, 'border', '1px solid red')`, `return 'linear-gradient(white, red)'`
    /['"`][^'"`]*(?:\b\d+(?:px|r?em|%)|\b(?:solid|dashed|dotted|double)|(?:gradient|color-mix|shadow)\()[^'"`]*$/i,
];
/** The CSS in a template or in TypeScript: `style="…"`, `styles: '…'` and `styles: [\`…\`]` */
const CSS_IN_CODE = /\sstyle="([^"]*)"|\bstyles:\s*\[?((?:\s*(?:`(?:\\.|[^`\\])*`|'(?:\\.|[^'\\])*')\s*,?)+)/g;

const files = (pattern) => globSync(pattern, { cwd: webapp }).filter((file) => !file.endsWith('.spec.ts') && !file.startsWith('app/openapi/'));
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
const isColor = (value) => value.search(COLOR_VALUE) >= 0 || value.search(NAMED_COLOR) >= 0;

const blank = (part) => part.replace(/[^\n]/g, ' ');
const withoutComments = (source) => source.replace(/\/\*[\s\S]*?\*\/|<!--[\s\S]*?-->|(?<=^|\s)\/\/.*$/gm, blank);

/** Colours written directly into one stylesheet, as `file: declaration`. */
function ownColorsOfStylesheet(file, css) {
    const found = [];
    postcss.parse(css).walkDecls(({ prop, value }) => {
        if (/^(?:-webkit-)?mask/.test(prop)) {
            return; // Black means visible there.
        }
        // An image inside the stylesheet writes `#` as `%23`.
        const text = value.replace(/url\((?!["']?data:)[^)]*\)|var\(--[\w-]+/g, '').replaceAll('%23', '#');
        found.push(...[...text.matchAll(COLOR_VALUE), ...text.matchAll(NAMED_COLOR)].map(() => `${file}: ${prop}: ${value}`));
    });
    return found;
}

/** Whether the match of a colour name is a colour, and not a word of a text or the name of something else. */
function isColorName({ 0: name, index, input }) {
    const before = input.slice(input.lastIndexOf('\n', index) + 1, index);
    // `return 'red'`. A name in capitals is an enumeration or a label.
    const isWholeString = /['`]$/.test(before) && /['`]/.test(input[index + name.length]) && name === name.toLowerCase();
    return isWholeString || BEFORE_COLOR_NAME.some((notation) => notation.test(before));
}

/** Colours written directly into one template or TypeScript file, as `file:line: text`. */
function ownColorsOfCode(file, source) {
    const lineOf = (index) => source.slice(0, index).split('\n').length;
    const stylesheet = [];
    const text = withoutComments(source)
        .replace(CSS_IN_CODE, (part, declarations, styles, index) => {
            const css = declarations === undefined ? styles.replace(/^\s*[`']|[`']\s*,?\s*[`']|[`']\s*,?\s*$/g, ' ') : `a { ${declarations} }`;
            // `{{ width() }}px` and `${WIDTH}px`
            stylesheet.push(...ownColorsOfStylesheet(`${file}:${lineOf(index)}`, css.replace(/\{\{.*?\}\}|\$\{.*?\}/g, '0')));
            return blank(part);
        })
        // The name of a template reference can look like a hex value: `<div #add>`
        .replace(/\s#[a-z]\w*(?=[\s>=])/gi, file.endsWith('.html') ? blank : '$&');
    const colors = [...COLORS_IN_CODE.flatMap((notation) => [...text.matchAll(notation)]), ...[...text.matchAll(COLOR_NAME_IN_CODE)].filter(isColorName)];
    return [...stylesheet, ...colors.map(({ index }) => `${file}:${lineOf(index)}: ${text.split('\n')[lineOf(index) - 1].trim()}`)];
}

/** Whether every colour in a declaration is one of these values. */
const hasOnly = (values, declaration) => [...declaration.matchAll(COLOR_VALUE), ...declaration.matchAll(NAMED_COLOR)].every(([color]) => values.has(color));

const ownColors = (file) => (file.endsWith('.css') ? ownColorsOfStylesheet : ownColorsOfCode)(file, read(file));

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

    it('are the only colours of the pages', () => {
        const own = [...stylesheets, ...templatesAndCode].filter((file) => !FILES_WITH_OWN_COLORS.has(file)).flatMap(ownColors);
        expect(own, 'Use a colour of content/css/themes/light.css. See client-colors-and-sizes.mdx (## Colors)').toEqual([]);
    });

    it('are used in the files with colours of their own, except for the known ones', () => {
        const numbers = [...FILES_WITH_OWN_COLORS].map(([file, [number]]) => [file, number]);
        expect([...FILES_WITH_OWN_COLORS.keys()].map((file) => [file, ownColors(file).length])).toEqual(numbers);
    });

    it('are checked in every stylesheet, because all of them are CSS', () => {
        expect(globSync('**/*.{scss,sass,less}', { cwd: webapp })).toEqual([]);
    });

    it('are used in the pages without the stylesheet of the application', () => {
        const values = new Set([...light.values(), ...dark.values()]);
        const styles = STATIC_PAGES.flatMap((file) => [...read(file).matchAll(/<style>([\s\S]*?)<\/style>/g)].map(([, css]) => [file, css]));
        expect(styles.flatMap(([file, css]) => ownColorsOfStylesheet(file, css)).filter((declaration) => !hasOnly(values, declaration))).toEqual([]);
        expect(['a: #fff', 'a: #ffff00', 'a: linear-gradient(#fff, #123456)', 'a: red'].filter((declaration) => hasOnly(new Set(['#fff']), declaration))).toEqual(['a: #fff']);
    });

    it('are the only ones that Tailwind offers', () => {
        const offered = [];
        postcss.parse(read('tailwind.css')).walkAtRules('theme', (theme) => theme.walkDecls(/^--(?:[a-z-]+-)?color-/, ({ prop, value }) => offered.push(`${prop}: ${value}`)));
        const names = [...CENTRAL_COLORS, ...CATEGORY_COLORS].join('|');
        expect(offered[0]).toBe('--color-*: initial');
        expect(offered.slice(1).filter((declaration) => !new RegExp(`: var\\(--(?:${names})\\)$`).test(declaration))).toEqual([]);
    });

    it('are explained in the documentation', () => {
        const page = readFileSync(resolve(repoRoot, 'documentation/docs/developer/guidelines/client-colors-and-sizes.mdx'), 'utf8');
        expect([...CENTRAL_COLORS, ...CATEGORY_COLORS].filter((name) => !page.includes(`--${name}`))).toEqual([]);
    });

    it.each([
        ['color: #fff', 1],
        ['border: 1px solid grey', 1],
        ['color: oklch(70% 0.1 200)', 1],
        ['background: linear-gradient(red, #00f)', 2],
        ['filter: drop-shadow(0 0 2px black)', 1],
        ['-webkit-text-fill-color: red', 1],
        ['--card-color: tomato', 1],
        ['white-space: nowrap; color: var(--markdown-preview-white)', 0],
        ['color: color-mix(in srgb, var(--primary) 20%, transparent)', 0],
        ['background: url(#red); color: currentcolor', 0],
        ['-webkit-box-shadow: 0 0 2px black', 1],
        [`background-image: url("data:image/svg+xml,<path stroke='%23343a40'/>")`, 1],
        ['mask-image: linear-gradient(black, transparent)', 0],
    ])('are searched in a stylesheet: %s', (declarations, number) => {
        expect(ownColorsOfStylesheet('a.css', `.a { ${declarations}; }`)).toHaveLength(number);
    });

    it.each([
        ['<div style="background: white"></div>', 1],
        ['<div style="border: 1px solid red"></div>', 1],
        [`<div [style.color]="active ? 'white' : 'black'"></div>`, 2],
        [`<div [style.border]="'1px solid red'"></div>`, 1],
        ['<path fill="red" stroke="#123456" />', 2],
        ['<p class="shadow-[0_0_2px_#000] shadow-[0_0_2px_red]"></p>', 2],
        ['<p class="bg-white hover:text-black/50"></p>', 2],
        ['<p class="bg-[red] [color:red] [border:1px_solid_red]"></p>', 3],
        ['<p class="hover:bg-red-500/20"></p>', 1],
        ['<p class="shadow-[0_2px_4px_rgba(0,0,0,0.1)] ring-offset-white"></p>', 2],
        [`<p [style.color]="'hsl(var(--primary))'"></p>`, 1],
        ['<p style="width: {{ x() }}px; background: linear-gradient(red, blue); --card: tomato"></p>', 3],
        ['<p class="bg-primary text-white">Mark the red box</p>', 0],
        ['<ng-template #bad let-x></ng-template><p class="mt-1" #add></p><p jhiAny #fade (click)="x()"></p>', 0],
        ['<!-- was #123456 --><p title="Red"></p>', 0],
    ])('are searched in a template: %s', (template, number) => {
        expect(ownColorsOfCode('a.html', template)).toHaveLength(number);
    });

    it.each([
        ["color = '#5bc0de80';", 1],
        ['color = `rgb(${red}, 0, 0)`;', 1],
        ["color = 'rgb(' + red + ')';", 1],
        ["color = 'color(display-p3 1 0 0)';", 1],
        ["return 'red';", 1],
        ["colors = ['red', 'blue'];", 2],
        ["element.style.border = '1px solid red';", 1],
        ["host: { class: 'bg-red-500' }", 1],
        ['styles: `.a { border: 1px solid red; }`', 1],
        ["styles: ['.a { width: 1px }', '.b { background: linear-gradient(red, var(--x, blue)) }'],", 2],
        [String.raw`styles: ['.a::before { content: \'x\'; color: red }'],`, 1],
        ["renderer.setStyle(element, 'border', '1px solid red');", 1],
        ["return 'linear-gradient(white, var(--primary))';", 1],
        ["shadow = '0 0 0 3px lightblue'; mix = 'color-mix(in srgb, var(--primary) 12%, white)';", 2],
        ["icon = 'logo-white.webp'; theme = 'hc-black';", 0],
        ["color = 'var(--primary)'; // was #5bc0de, see #123456", 0],
        ["league = 'Gold'; name = `${this.gold}`; color = this.red;", 0],
        ["text = 'the red box';", 0],
    ])('are searched in TypeScript: %s', (code, number) => {
        expect(ownColorsOfCode('a.ts', code)).toHaveLength(number);
    });
});

describe('variables of the pages', () => {
    /** Third-party code sets them at runtime, or uses them only with a fallback. */
    const DEFINED_ELSEWHERE = /^(?:apollon|vscode)-/;

    /** `--name: value`, `@property --name {`, `[style.--name.px]="value"`, `const NAME = '--name';`, `setProperty('--name', value)` and `setStyle(element, '--name', value)` */
    const definitions = (text) =>
        [...text.matchAll(/(?<![\w-]|[?:]\s*['"`])--([a-z][\w-]*)(?:\.[a-z%]+)?['"\]]*\s*[:=;{]|(?:setProperty\(|setStyle\([^,]+,)\s*['"`]--([a-z][\w-]*)/gi)].map(
            ([, first, second]) => first ?? second,
        );

    /** `var(--name)` without a fallback, `getPropertyValue('--name')`, and the short forms of Tailwind: `text-(--name)`, `text-(color:--name)` and `bg-[--name]` */
    const uses = (text) => [...text.matchAll(/(?:\bvar\(\s*|-[([](?:[a-z]+:)?|getPropertyValue\(\s*['"`])--([a-z][\w-]*)['"`]?\s*[)\]]/gi)].map(([, name]) => name);

    it('exist', () => {
        const sources = [...stylesheets, ...templatesAndCode].map((file) => [file, withoutComments(read(file))]);
        const library = (file) => definitions(readFileSync(resolve(repoRoot, 'node_modules', file), 'utf8'));
        // tailwind.css removes the colours and the text sizes of Tailwind.
        const tailwind = library('tailwindcss/theme.css').filter((name) => !/^(?:color|text)-/.test(name));
        const defined = new Set([...tailwind, ...library('@tumaet/ui-angular/styles.css'), ...sources.flatMap(([, text]) => definitions(text))]);
        const unknown = sources.flatMap(([file, text]) =>
            uses(text)
                .filter((name) => !defined.has(name) && !DEFINED_ELSEWHERE.test(name))
                .map((name) => `${file}: --${name}`),
        );
        expect([...new Set(unknown)]).toEqual([]);
    });

    it('leave the colours and sizes of the theme as they are', () => {
        const colors = [...light].filter(([, value]) => isColor(value)).map(([name]) => name);
        const sizes = ['control-height', 'text-xs', 'text-sm', 'text-lg'];
        const changed = [...stylesheets, ...templatesAndCode]
            .filter((file) => file !== 'tailwind.css')
            .flatMap((file) => {
                const central = /themes\/(?:light|dark)\.css$/.test(file) ? sizes : [...colors, ...sizes];
                return definitions(withoutComments(read(file)))
                    .filter((name) => central.includes(name))
                    .map((name) => `${file}: --${name}`);
            });
        expect(changed).toEqual([]);
    });

    it('are recognized in every notation', () => {
        expect(definitions(`.a { --one: red; } <a [style.--two.px]="x" [class.step--four]="z"></a> style.setProperty('--three', y)`)).toEqual(['one', 'two', 'three']);
        expect(definitions("@property --one { inherits: true } renderer.setStyle(element, '--two', x)")).toEqual(['one', 'two']);
        expect(definitions("const name = active ? '--one' : '--two';")).toEqual([]);
        expect(uses('color: var(--one); width: var(--optional, 1rem); <a class="text-(--two) text-(color:--three) bg-[--four]"></a>')).toEqual(['one', 'two', 'three', 'four']);
        expect(uses("getComputedStyle(element).getPropertyValue('--one')")).toEqual(['one']);
    });
});

describe('classes of the pages', () => {
    const COLOR_CLASS = /^(?:text|bg|border|(?:inset-)?ring|outline|fill|stroke|from|via|to|(?:(?:inset|drop)-)?shadow|divide|decoration|caret|accent|placeholder|scrollbar)-/;

    /** The classes in `class="…"`, in the other inputs that hold classes, in `[class]="…"` and in `[class.name]="…"` */
    const classes = (template) => [
        ...[...template.matchAll(/[\s[](?:\w*class(?:name)?|routerLinkActive)(\]?)="([^"]*)"/gi)]
            .flatMap(([, isBound, value]) => (isBound ? classTokensInBindingExpression(value) : classTokensInInterpolatedList(value)))
            .map(({ token }) => token),
        ...[...template.matchAll(/\[class\.((?:[^\][=]|\[[^\]]*\])+)\]=/g)].map(([, name]) => name),
    ];
    const utility = (name) => name.replace(/^(?:[^:[\]()]+:|\[[^\]]*\]:)+/, '').replace(/^!/, '');

    /** The classes that a stylesheet defines. */
    const definedClasses = (css) => {
        const names = [];
        // Tailwind writes a leading digit as a hexadecimal escape with a space behind it: `2xl:text-sm` becomes `.\32 xl\:text-sm`.
        const decode = (name) => name.replace(/\\(?:([\da-f]{1,6})\s?|(.))/gi, (_, code, character) => character ?? String.fromCodePoint(parseInt(code, 16)));
        postcss.parse(css).walkRules(({ selector }) => names.push(...[...selector.matchAll(/\.((?:\\[\da-f]{1,6}\s?|\\.|[\w-])+)/gi)].map(([, name]) => decode(name))));
        return names;
    };

    it('exist if they are for a colour or a text size', async () => {
        const { css } = await postcss([tailwindcss({ optimize: false })]).process(read('tailwind.css'), { from: resolve(webapp, 'tailwind.css') });
        const known = new Set([css, ...stylesheets.map(read), ...templatesAndCode.flatMap((file) => inlineStylesOf(read(file)))].flatMap(definedClasses));
        const unknown = templatesAndCode.flatMap((file) =>
            classes(read(file))
                .filter((name) => COLOR_CLASS.test(utility(name)) && !known.has(name))
                .map((name) => `${file}: ${name}`),
        );
        expect(unknown, 'These classes do nothing. See client-colors-and-sizes.mdx (## What to write instead)').toEqual([]);
    });

    it('are recognized in every notation', () => {
        const template = `<a class="one {{ two }}" [class]="x ? 'three' : 'four'" routerLinkActive="five" [ngClass]="{ six: y }" [class.hover:bg-[#fff]]="z"></a>`;
        expect(classes(template)).toEqual(['one', 'three', 'four', 'five', 'six', 'hover:bg-[#fff]']);
        expect(['hover:bg-one', '[&>a]:!bg-one', 'sm:hover:bg-one'].map(utility)).toEqual(['bg-one', 'bg-one', 'bg-one']);
        expect(definedClasses('.one, a.hover\\:bg-two:hover { color: red } @media print { .three > .four { color: red } }')).toEqual(['one', 'hover:bg-two', 'three', 'four']);
        expect(definedClasses(String.raw`.\32 xl\:text-sm { color: red } .\32 xl\:bg-primary .five { color: red }`)).toEqual(['2xl:text-sm', '2xl:bg-primary', 'five']);
        expect(inlineStylesOf(String.raw`styles: ['.a::before { content: \'x\'; }', ".b { content: '\\201c' }"]`)).toEqual([
            ".a::before { content: 'x'; }",
            String.raw`.b { content: '\201c' }`,
        ]);
        expect(inlineStylesOf("@Component({ styles: ['.text-note { color: red }', `.w { width: ${WIDTH}px }`] })").flatMap(definedClasses)).toEqual(['text-note', 'w']);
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

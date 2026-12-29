/**
 * Artemis has two radii, both in tailwind.css: `--radius`, 4px, for the frame of a page, and `--radius-lg`, 8px, for the elements inside it.
 * This spec keeps it that way:
 *   1. Tailwind, TUM AET UI and the modeling editor have no radius of their own;
 *   2. no page defines another radius, neither in a stylesheet nor in a template or in TypeScript;
 *   3. title bars, sidebars, footers and content panels have 4px, buttons and inputs 8px;
 *   4. an exception is listed here with its reason, so that a reviewer sees it.
 * A circle, a pill and a square corner, where two elements touch, are other shapes and stay allowed.
 * See documentation/docs/developer/guidelines/client-colors-and-sizes.mdx (## Corners).
 */
import { globSync, readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

import tailwindcss from '@tailwindcss/postcss';
import postcss from 'postcss';
import { describe, expect, it } from 'vitest';

const repoRoot = resolve(dirname(fileURLToPath(import.meta.url)), '../../..');
const webapp = resolve(repoRoot, 'src/main/webapp');
const read = (file) => readFileSync(resolve(webapp, file), 'utf8');

/** Files with corners of their own for a reason, with their number: one more in such a file is a decision, too. */
const FILES_WITH_OWN_CORNERS = new Map(
    [
        ['landing-community.component.ts', 1],
        ['landing-faq.component.ts', 1],
        ['landing-features.component.ts', 2],
        ['landing-footer.component.ts', 1],
        ['landing-hero.component.ts', 2],
        ['landing-navbar.component.ts', 1],
        ['landing-pillars.component.ts', 1],
        ['landing-research.component.ts', 1],
        ['landing-spotlight.component.ts', 2],
        ['landing-trust.component.ts', 1],
    ].map(([file, number]) => [`app/core/landing/${file}`, [number, 'the landing page has its own sizes']]),
);

const PROPERTY = /^(?:-webkit-|-moz-)?border(?:-(?:top|bottom|start|end)-(?:left|right|start|end))?-radius$/;
/** `calc(var(--radius-lg) - 1px)` fits into the border of an element with that radius. */
const ALLOWED_VALUE = /^(?:var\(--radius(?:-lg)?\)|calc\(var\(--radius(?:-lg)?\) - 1px\)|0|50%|9999px|inherit)$/;
/** `rounded-md`, `hover:rounded-t-md`, `rounded-xl!`, `rounded-[7px]`, `rounded-(--card)` and `[class.rounded-sm]`, but not `rounded`, `rounded-lg`, `rounded-t` or `rounded-full` */
const CLASS = /(?<![\w$/-])(?<!(?<!\[class)\.)rounded(?:-(?:[trblse]|[tb][lr]|[se][se]))?-(?:xs|sm|md|\d*xl|\[[^\]\s]*\]|\([^)\s]*\))(?![\w-])/g;
/** `[border-radius:7px]` */
const ARBITRARY_PROPERTY = /\[border-(?:[a-z]+-)*radius:([^\]]*)\]/g;
/** `style="border-radius: 7px"`, `setStyle(element, 'border-radius', '7px')`, `{ borderRadius: '7px' }`, `[style.border-radius.px]="7"` */
const DECLARATION = /(?<![\w[-])border-?(?:(?:top|bottom|start|end)-?(?:left|right|start|end)-?)?radius(?:\.[a-z%]+)?['"\]]*\s*[:=,]\s*['"`]*([^;'"`,}\n]*)/gi;

/** The classes and the rules of the areas that divide a page. */
const FRAME_CLASS =
    /(?<![\w-])(?:shell-title-bar|page-top-bar|page-bottom-bar|page-content-card|sidebar|scrollable(?:-communication)?-content|panel-surface|admin-body|exam-bar|exam-content)(?![\w-])/;
const FRAME_RULE =
    /\.(?:shell-title-bar|page-top-bar|page-bottom-bar|page-scroll-layout__content|form-page-panel|form-section|form-section-navigation|standalone-page__title-bar|page-content-card|sidebar|scrollable(?:-communication)?-content|panel-surface|admin-body|exam-bar|exam-content)$/;
const LARGE_CLASS = /(?<![\w-])rounded(?:-[trblse]{1,2})?-lg(?![\w-])/;
const SMALL_CLASS = /(?<![\w-])rounded(?:-[trblse]{1,2})?(?![\w-])/;
const TAG = /<[a-z][\w-]*(?:[^>"]|"[^"]*")*>/g;
/** Buttons and inputs, also a link that looks like a button. A checkbox and a radio button are too small for 8px. */
const CONTROL = /^<(?:button|select|textarea)\b|^<input\b(?![^>]*\stype="(?:checkbox|radio)")|\stumAetUiButton(?![\w-])/;

const files = (pattern) => globSync(pattern, { cwd: webapp }).filter((file) => !file.endsWith('.spec.ts') && !file.startsWith('app/openapi/'));
const stylesheets = [...files('app/**/*.css'), ...files('content/css/**/*.css'), 'tailwind.css'];
const templatesAndCode = [...files('app/**/*.html'), ...files('app/**/*.ts'), 'index.html', 'content/offline.html'];

const blank = (part) => part.replace(/[^\n]/g, ' ');
const withoutComments = (source) => source.replace(/\/\*[\s\S]*?\*\/|<!--[\s\S]*?-->|(?<=^|\s)\/\/.*$/gm, blank);
const isAllowed = (value) => postcss.list.space(value.replace(/\s*!important$/, '').replaceAll('/', ' ')).every((part) => ALLOWED_VALUE.test(part));

/** The other corners of one stylesheet, as `file: declaration`. A variable for a radius would hide its value, so it is one, too. */
function ownCornersOfStylesheet(file, css) {
    const found = [];
    postcss.parse(css).walkDecls(/radius/, ({ prop, value }) => {
        const isToken = file === 'tailwind.css' && /^--radius(?:-\*|-lg)?$/.test(prop);
        const isForLibrary = /^--(?:tumaet-ui|apollon)-/.test(prop) && /^var\(--radius(?:-lg)?\)$/.test(value);
        if (prop.startsWith('--') ? !isToken && !isForLibrary : PROPERTY.test(prop) && !isAllowed(value)) {
            found.push(`${file}: ${prop}: ${value}`);
        }
    });
    return found;
}

/** The other corners of one template or TypeScript file, as `file:line: text`. */
function ownCornersOfCode(file, source) {
    const text = withoutComments(source);
    const matches = [
        ...text.matchAll(CLASS),
        ...[...text.matchAll(ARBITRARY_PROPERTY)].filter(([, value]) => !isAllowed(value.replaceAll('_', ' '))),
        ...[...text.matchAll(DECLARATION)].filter(([, value]) => !isAllowed(value.trim())),
    ];
    return matches.map(({ 0: match, index }) => `${file}:${text.slice(0, index).split('\n').length}: ${match.trim()}`);
}

/** The rules of the frame with 8px, as `file: selector`. */
function frameWithLargeCornersInStylesheet(file, css) {
    const found = [];
    postcss.parse(css).walkDecls(PROPERTY, ({ parent, value }) => {
        if (value.includes('--radius-lg') && parent.selectors?.some((selector) => FRAME_RULE.test(selector))) {
            found.push(`${file}: ${parent.selector}`);
        }
    });
    return found;
}

/** The parts of the frame with 8px, and the buttons and inputs with 4px, in one template or TypeScript file, as `file:line: classes`. */
function swappedCornersOfCode(file, source) {
    const text = withoutComments(source);
    const isLargeFrame = (classes) => FRAME_CLASS.test(classes) && LARGE_CLASS.test(classes);
    // The classes of an element can be in `class`, `[class]`, `[ngClass]` and `[class.rounded]`, so they are read together.
    const tags = [...text.matchAll(TAG)].filter(([tag]) => {
        const classes = [...tag.matchAll(/"([^"]*)"|\[class\.([\w-]+)\]/g)].map(([, value, name]) => value ?? name).join(' ');
        return isLargeFrame(classes) || (CONTROL.test(tag) && SMALL_CLASS.test(classes));
    });
    // The class of a host element is a string outside of any tag.
    const strings = [...text.replace(TAG, blank).matchAll(/"[^"]*"|'[^'\n]*'/g)].filter(([classes]) => isLargeFrame(classes));
    return [...tags, ...strings].map(({ 0: match, index }) => `${file}:${text.slice(0, index).split('\n').length}: ${match.replace(/\s+/g, ' ')}`);
}

const ownCorners = (file) => (file.endsWith('.css') ? ownCornersOfStylesheet : ownCornersOfCode)(file, read(file));

describe('corners', () => {
    it('have one of the two radii on every page', () => {
        const own = [...stylesheets, ...templatesAndCode].filter((file) => !FILES_WITH_OWN_CORNERS.has(file)).flatMap(ownCorners);
        expect(own, 'Use rounded or rounded-lg, in a stylesheet var(--radius) or var(--radius-lg). See client-colors-and-sizes.mdx (## Corners)').toEqual([]);
    });

    it('are small for the frame of a page and large for buttons and inputs', () => {
        const swapped = [
            ...stylesheets.flatMap((file) => frameWithLargeCornersInStylesheet(file, read(file))),
            ...templatesAndCode.flatMap((file) => swappedCornersOfCode(file, read(file))),
        ];
        expect(swapped, 'Use rounded for title bars, sidebars, footers and content panels, rounded-lg for buttons and inputs').toEqual([]);
    });

    it('have another radius only in the known files', () => {
        const numbers = [...FILES_WITH_OWN_CORNERS].map(([file, [number]]) => [file, number]);
        expect([...FILES_WITH_OWN_CORNERS.keys()].map((file) => [file, ownCorners(file).length])).toEqual(numbers);
    });

    it('have two radii in Tailwind', async () => {
        const defined = [];
        postcss.parse(read('tailwind.css')).walkDecls(/^--radius/, ({ prop, value }) => defined.push(`${prop}: ${value}`));
        expect(defined).toEqual(['--radius-*: initial', '--radius: 0.25rem', '--radius-lg: 0.5rem']);

        const source = `@import 'tailwindcss/utilities.css' source(none); @source inline('rounded rounded-t rounded-lg rounded-md rounded-full'); @theme static { ${defined.join('; ')}; }`;
        const { root } = await postcss([tailwindcss({ optimize: false })]).process(source, { from: resolve(webapp, 'corner-radius.css') });
        const classes = new Map();
        root.walkRules(/^\.rounded/, (rule) => classes.set(rule.selector, rule.nodes[0].value));
        expect([...classes].sort()).toEqual([
            ['.rounded', 'var(--radius)'],
            ['.rounded-full', 'calc(infinity * 1px)'],
            ['.rounded-lg', 'var(--radius-lg)'],
            ['.rounded-t', 'var(--radius)'],
        ]);
    });

    it('have the same radii in TUM AET UI and in the modeling editor', () => {
        const mapped = new Set();
        for (const file of ['tailwind.css', 'content/css/themes/light.css']) {
            postcss.parse(read(file)).walkDecls(/^--(?:tumaet-ui|apollon)-.*radius/, ({ prop, value }) => /^var\(--radius(?:-lg)?\)$/.test(value) && mapped.add(prop));
        }
        const library = (file) => readFileSync(resolve(repoRoot, 'node_modules/@tumaet', file), 'utf8');
        const kit = library('ui-angular/styles.css');
        // The styles of a component are strings in its bundle.
        const bundles = globSync('ui-angular/fesm2022/*.mjs', { cwd: resolve(repoRoot, 'node_modules/@tumaet') }).map(library);
        const unmapped = [...kit.matchAll(/(--tumaet-ui-radius[\w-]*):/g)].map(([, name]) => name).filter((name) => !mapped.has(name));
        const corners = [kit, ...bundles].flatMap((text) => [...text.matchAll(/border-(?:[a-z]+-)*radius:([^;}"'`]+)/g)].map(([, value]) => value));
        // 30px is the pill of the toggle switch.
        const usual = /^(?:var\(--_?tumaet-ui-[\w-]*radius[\w-]*(?:,.*)?\)|calc\(var\(--tumaet-ui-radius-\w+\) - 1px\)|0|0?\.25rem|50%|30px|9999px|2147483647px|inherit)$/;
        const other = corners.filter((value) => !postcss.list.space(value).every((part) => usual.test(part)));
        expect(corners.length).toBeGreaterThan(30);
        const editor = globSync('apollon/**/*.css', { cwd: resolve(repoRoot, 'node_modules/@tumaet') }).flatMap(
            (file) => library(file).match(/--apollon-(?:chrome-)?radius[\w-]*(?=:)/g) ?? [],
        );
        expect(editor.length).toBeGreaterThan(0);
        unmapped.push(...editor.filter((name) => !mapped.has(name)));
        expect([...new Set(unmapped)], 'Map these variables to var(--radius) or var(--radius-lg)').toEqual([]);
        expect([...new Set(other)], 'TUM AET UI has a corner that does not follow --radius').toEqual([]);
    });

    it.each([
        ['border-radius: 8px', 1],
        ['border-radius: 4px', 1],
        ['border-radius: 0 0 0.5rem 0.5rem', 1],
        ['border-top-left-radius: 7px', 1],
        ['border-start-end-radius: 50px', 1],
        ['border-radius: var(--card-radius, 8px)', 1],
        ['border-radius: var(--tumaet-ui-radius-xl)', 1],
        ['border-radius: calc(var(--radius) + 6px)', 1],
        ['--card-radius: 8px', 1],
        ['border-radius: var(--radius-md)', 1],
        ['border-radius: var(--radius) var(--radius) 0 0', 0],
        ['border-radius: var(--radius-lg)', 0],
        ['border-radius: var(--radius) !important', 0],
        ['border-top-left-radius: calc(var(--radius) - 1px)', 0],
        ['border-radius: 50%; border-end-end-radius: 9999px', 0],
    ])('are searched in a stylesheet: %s', (declarations, number) => {
        expect(ownCornersOfStylesheet('a.css', `.a { ${declarations}; }`)).toHaveLength(number);
    });

    it.each([
        ['<p class="rounded-md hover:rounded-t-md !rounded-xl rounded-2xl!"></p>', 4],
        ['<p class="rounded-[7px] rounded-s-[0.5rem] rounded-(--card) [border-radius:7px]"></p>', 4],
        [`<p [class]="x ? 'rounded-md' : 'rounded'" [class.rounded-sm]="y"></p>`, 2],
        ['<p style="color: inherit; border-radius: 8px"></p>', 1],
        ['<p [style.border-radius.px]="8" [style.borderRadius]="size()"></p>', 2],
        ['<p class="rounded rounded-lg rounded-t! rounded-ss rounded-full rounded-s-none md:rounded" style="border-radius: 50%"></p>', 0],
        ['<!-- rounded-md --><p [rounded]="true">A rounded-off score</p>', 0],
    ])('are searched in a template: %s', (template, number) => {
        expect(ownCornersOfCode('a.html', template)).toHaveLength(number);
    });

    it.each([
        ["host: { class: 'rounded-xl' }", 1],
        ['styles: `.a { border-radius: 8px; }`', 1],
        ["element.style.borderRadius = '8px';", 1],
        ["renderer.setStyle(element, 'border-radius', '8px');", 1],
        ["style = { borderTopLeftRadius: '8px' };", 1],
        ["styles: '.a { border-radius: var(--radius); }' // 8px, rounded-md", 0],
        ['const roundedScore = rounded; this.rounded.set(1);', 0],
    ])('are searched in TypeScript: %s', (code, number) => {
        expect(ownCornersOfCode('a.ts', code)).toHaveLength(number);
    });

    it.each([
        ['<div class="shell-title-bar rounded-lg"></div>', 1],
        [`<div [ngClass]="{ 'scrollable-content rounded-t-lg': !hasSidebar() }"></div>`, 1],
        ['<div class="sidebar rounded"><p class="sidebar-card rounded-lg"></p></div>', 0],
        ['<button (click)="a > b" class="p-2 rounded"></button><input class="rounded-t" />', 2],
        ['<button class="rounded-lg"></button><select class="rounded-full"></select><button [rounded]="true" rounded></button><p class="rounded"></p>', 0],
        ['<a tumAetUiButton class="rounded"></a><button [class.rounded]="x"></button>', 2],
        [`<div class="panel-surface" [class]="x ? 'p-2' : 'rounded-lg'"></div><div class="sidebar" [class.rounded-lg]="x"></div>`, 2],
        ['<input type="checkbox" class="rounded" /><input class="rounded" type="radio" />', 0],
        ["host: { class: 'sidebar rounded-lg' }", 1],
    ])('have the radius of the element: %s', (template, number) => {
        expect(swappedCornersOfCode('a.html', template)).toHaveLength(number);
    });

    it('have the radius of the frame in a stylesheet', () => {
        const css =
            '.form-page .form-section, .b { border-radius: var(--radius-lg); } .form-section-link { border-radius: var(--radius-lg); } .sidebar { border-radius: var(--radius); }';
        expect(frameWithLargeCornersInStylesheet('a.css', css)).toEqual(['a.css: .form-page .form-section, .b']);
    });
});

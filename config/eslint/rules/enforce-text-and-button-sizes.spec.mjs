import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import postcss from 'postcss';
import { describe, expect, it } from 'vitest';
import rule from './enforce-text-and-button-sizes.mjs';
import { createTemplateRuleTester, createTypeScriptRuleTester } from './rule-tester.mjs';

const ruleTester = createTemplateRuleTester();
const fontSize = (cls) => ({ messageId: 'fontSize', data: { cls } });
const buttonSize = (cls) => ({ messageId: 'buttonSize', data: { cls } });
const otherButton = { messageId: 'otherButton' };

describe('enforce-text-and-button-sizes', () => {
    it('allows only the three text sizes', () => {
        ruleTester.run('enforce-text-and-button-sizes', rule, {
            valid: [
                { code: '<h2 class="text-lg font-semibold"></h2>' },
                { code: '<p class="text-sm md:text-xs"></p>' },
                { code: '<p class="text-muted-color text-center text-(--body-color) text-(color:--body-color) text-[#fff]"></p>' },
                { code: '<fa-icon size="2x" />' },
                { code: '<a class="[font-size:inherit]" routerLink="/"></a>' },
                { code: '<p class="text-{{ size }} text-sm"></p>' },
                { code: `<p [class]="size() === 'text-xl' ? 'text-lg' : 'text-sm'"></p>` },
            ],
            invalid: [
                { code: '<p class="text-base"></p>', errors: [fontSize('text-base')] },
                { code: '<h1 class="m-0 text-xl sm:text-3xl!"></h1>', errors: [fontSize('text-xl'), fontSize('sm:text-3xl!')] },
                { code: '<p class="text-[0.9rem] text-[2ch]"></p>', errors: [fontSize('text-[0.9rem]'), fontSize('text-[2ch]')] },
                { code: '<h1 class="[&>span]:text-2xl"></h1>', errors: [fontSize('[&>span]:text-2xl')] },
                { code: '<h1 class="[&[data-large]]:text-xl"></h1>', errors: [fontSize('[&[data-large]]:text-xl')] },
                { code: '<h1 class="text-[calc(1rem+1vw)]"></h1>', errors: [fontSize('text-[calc(1rem+1vw)]')] },
                { code: '<p class="text-(length:--size) text-[length:var(--size)]"></p>', errors: [fontSize('text-(length:--size)'), fontSize('text-[length:var(--size)]')] },
                { code: '<p class="[font-size:13px] [font:13px/1_serif]"></p>', errors: [fontSize('[font-size:13px]'), fontSize('[font:13px/1_serif]')] },
                { code: `<p [class]="big() ? 'text-2xl' : 'text-sm'"></p>`, errors: [fontSize('text-2xl')] },
                { code: '<p [class.text-base]="big()"></p>', errors: [fontSize('text-base')] },
                { code: '<tumaet-ui-message styleClass="text-xl" />', errors: [fontSize('text-xl')] },
                { code: '<p class="text-base {{ other() }}"></p>', errors: [fontSize('text-base')] },
                {
                    code: '<p class="text-md text-[large] [--card-font-size:13px]"></p>',
                    errors: [fontSize('text-md'), fontSize('text-[large]'), fontSize('[--card-font-size:13px]')],
                },
                {
                    code: '<a ngClass="text-xl" routerLinkActive="text-2xl" [buttonClass]="\'text-3xl\'"></a>',
                    errors: [fontSize('text-xl'), fontSize('text-2xl'), fontSize('text-3xl')],
                },
                { code: `@let size = big() ? 'text-xl' : 'text-sm';`, errors: [fontSize('text-xl')] },
            ],
        });
    });

    it('finds font sizes in styles of an element', () => {
        ruleTester.run('enforce-text-and-button-sizes', rule, {
            valid: [
                { code: '<p style="width: 40px; font-weight: 600"></p>' },
                { code: '<svg><text class="text-xs" font-weight="600">A</text></svg>' },
                { code: '<p style="font-size: var(--text-sm)"></p>' },
                { code: '<p style="font-size: inherit !important"></p>' },
                { code: '<p [style.width.px]="width()" [style]="{ width: width(), fontWeight: 600 }"></p>' },
            ],
            invalid: [
                { code: '<p style="width: 40px; font-size: 13px"></p>', errors: [fontSize('font-size: 13px')] },
                { code: '<p style="font: 13px serif"></p>', errors: [fontSize('font: 13px serif')] },
                { code: '<p [style.font-size.px]="size()"></p>', errors: [fontSize('font-size')] },
                { code: '<p [style.fontSize]="size()"></p>', errors: [fontSize('fontSize')] },
                { code: `<p [style]="{ fontSize: '65%' }"></p>`, errors: [fontSize('fontSize')] },
                { code: `<p [ngStyle]="{ color: 'red', 'font-size.px': 13 }"></p>`, errors: [fontSize('font-size')] },
                { code: '<p style="width: 40px; font-size: {{ size() }}px"></p>', errors: [fontSize('font-size')] },
                { code: `<p [style]="big() ? 'width: 40px; font-size: 20px' : ''"></p>`, errors: [fontSize('font-size')] },
                { code: `<p [attr.style]="'font-size: 20px'"></p>`, errors: [fontSize('font-size')] },
                { code: '<svg><text font-size="11">A</text></svg>', errors: [fontSize('font-size: 11')] },
                { code: '<svg><text [attr.font-size]="size()">A</text></svg>', errors: [fontSize('font-size')] },
                { code: '<p style="--tumaet-ui-font-size-base: 13px"></p>', errors: [fontSize('--tumaet-ui-font-size-base: 13px')] },
            ],
        });
    });

    it('reports a problem at the start of the element, so that a comment above it can explain it', () => {
        ruleTester.run('enforce-text-and-button-sizes', rule, {
            valid: [
                {
                    code: '<!-- eslint-disable-next-line rule-to-test/enforce-text-and-button-sizes -- The letters fill the picture. -->\n<p\n    id="a"\n    [style.font-size.px]="13"\n></p>',
                },
            ],
            invalid: [{ code: '<p\n    id="a"\n    class="text-xl"\n></p>', errors: [{ messageId: 'fontSize', line: 1 }] }],
        });
    });

    it('finds font sizes in TypeScript', () => {
        const component = (styles) => `@Component({ selector: 'jhi-example', styles: ${styles} }) class ExampleComponent {}`;
        createTypeScriptRuleTester().run('enforce-text-and-button-sizes', rule, {
            valid: [
                { code: component('`.title { font-size: var(--text-lg); font-weight: 600; font-family: serif }`') },
                { code: component("['.title { font-size: inherit }', `.text { --font-weight: 600; color: red }`]") },
                {
                    code: component('`.icon { /* stylelint-disable-next-line declaration-property-value-allowed-list -- the size of an icon */\n font-size: 2rem; }`'),
                },
                { code: "@Directive({ selector: '[jhiExample]' }) class ExampleDirective {}" },
                { code: "const classes = 'text-sm text-center'; const kind = 'text';" },
                { code: "element.style.fontSize = 'var(--text-sm)'; const style = { fontSize: 'inherit' };" },
                { code: "element.style.fontSize = big ? 'var(--text-lg)' : ''; element.style.setProperty('font-size', 'var(--text-xs)');" },
                { code: "getComputedStyle(element).getPropertyValue('font-size'); element.style.removeProperty('font-size');" },
                { code: "const message = 'Could not load font: ' + name; const html = \"<b style='font-size: var(--text-sm)'></b>\";" },
                // ESLint checks an inline template
                { code: '@Component({ template: `<p class="text-xl"></p>` }) class ExampleComponent {}' },
            ],
            invalid: [
                { code: component('`.title { font-size: 13px; }`'), errors: [fontSize('font-size: 13px')] },
                { code: component("['.title { color: red }', '.text {font: 13px serif}']"), errors: [fontSize('font: 13px serif')] },
                { code: component('`.icon { /* the size of an icon */ font-size: 2rem }`'), errors: [fontSize('font-size: 2rem')] },
                { code: "const styles = '.title { font-size: 13px }';", errors: [fontSize('font-size: 13px')] },
                { code: 'element.innerHTML = `<b class="text-xl" style="font-size:${size}px">${text}</b>`;', errors: [fontSize('text-xl'), fontSize('font-size:')] },
                { code: "@Component({ host: { class: 'sm:text-xl' } }) class ExampleComponent {}", errors: [fontSize('sm:text-xl')] },
                { code: "element.style.fontSize = '13px';", errors: [fontSize('fontSize')] },
                { code: "element.style.setProperty('font-size', '13px');", errors: [fontSize('font-size')] },
                { code: 'const options = { fontSize: 13 };', errors: [fontSize('fontSize')] },
                { code: "element.style.fontSize = big ? '20px' : 'var(--text-sm)';", errors: [fontSize('fontSize')] },
                { code: "renderer.setStyle(element, 'font-size', size);", errors: [fontSize('font-size')] },
                { code: "context.font = 'bold 24px sans-serif'; const label = { font: `${size}px serif` };", errors: [fontSize('font'), fontSize('font')] },
                {
                    code: "element.innerHTML = '<b style=\"font-size:' + size + 'px\">'; const svg = '<text font-size=\"11\">';",
                    errors: [fontSize('font-size:'), fontSize('font-size: 11')],
                },
                {
                    code: "@Component({ host: { '[style.font-size.px]': 'size()', '[class.text-xl]': 'big()' } }) class ExampleComponent {}",
                    errors: [fontSize('[style.font-size.px]'), fontSize('text-xl')],
                },
            ],
        });
    });

    it('finds buttons with their own size in the styles in TypeScript', () => {
        const component = (styles) => `@Component({ selector: 'jhi-example', styles: ${styles} }) class ExampleComponent {}`;
        createTypeScriptRuleTester().run('enforce-text-and-button-sizes', rule, {
            valid: [
                { code: component("['button { color: var(--danger); margin: 0 }', 'button .icon { height: 48px }']") },
                { code: component('`textarea { height: 48px } .bar { width: ${WIDTH}px; ${SHADOW} }`') },
                { code: component('[]') },
                { code: "const options = { styles: 'no stylesheet' };" },
            ],
            invalid: [
                { code: component("['button { height: 48px; }']"), errors: [buttonSize('button { height: 48px }')] },
                { code: component("'[tumAetUiButton] { padding-block: 8px; }'"), errors: [buttonSize('[tumAetUiButton] { padding-block: 8px }')] },
                // A comment in the line above `styles` can explain an exception
                {
                    code: "@Component({\n    selector: 'jhi-example',\n    styles: `\n        button { height: 20px }`,\n}) class A {}",
                    errors: [{ messageId: 'buttonSize', line: 3 }],
                },
                {
                    code: component('[`:host { display: block }`, `.bar > button:hover, a { @media (min-width: 768px) { line-height: ${LINE}px } }`]'),
                    errors: [buttonSize('.bar > button:hover, a { line-height: px }')],
                },
                {
                    code: component(`[\n    // The arrow in front of the button\n    "a::before { content: '›' } a.tumaet-ui-btn { padding: 4px }",\n]`),
                    errors: [buttonSize('a.tumaet-ui-btn { padding: 4px }')],
                },
                {
                    code: component('`jhi-button { min-height: 0; font-size: var(--text-xs) }`'),
                    errors: [buttonSize('jhi-button { min-height: 0 }'), buttonSize('jhi-button { font-size: var(--text-xs) }')],
                },
            ],
        });
    });

    it('keeps the one size of buttons', () => {
        ruleTester.run('enforce-text-and-button-sizes', rule, {
            valid: [
                { code: '<button tumAetUiButton class="ms-2 px-3 w-full"></button>' },
                { code: '<button tumAetUiButton class="size-8 p-0!"></button><button tumAetUiButton class="h-auto py-0 text-sm"></button>' },
                { code: '<button tumAetUiButton class="min-h-40 p-3!" data-button-size-reason="Drop zone for a file"></button>' },
                // Sizes of something in the button
                { code: '<button tumAetUiButton class="[&>svg]:h-4 [&_fa-icon]:text-lg *:h-4 before:h-1 hover:after:size-2"></button>' },
                { code: `<button tumAetUiButton [class]="size() === 'h-6' ? 'ms-1' : 'ms-2'"></button>` },
                { code: '<button tumAetUiButton style="width: 40px" [style.max-width.px]="width()"></button>' },
                { code: '<button tumAetUiButton [style.height.px]="height()" data-button-size-reason="As high as the link in the document"></button>' },
            ],
            invalid: [
                { code: '<button tumAetUiButton class="h-6"></button>', errors: [buttonSize('h-6')] },
                { code: '<button tumAetUiButton class="h-6 {{ other() }}"></button>', errors: [buttonSize('h-6')] },
                { code: '<jhi-button class="h-6" />', errors: [buttonSize('h-6')] },
                { code: '<button jhiDeleteButton class="scale-75 aspect-square"></button>', errors: [buttonSize('scale-75'), buttonSize('aspect-square')] },
                { code: '<a tumAetUiButton class="py-1! text-xs"></a>', errors: [buttonSize('py-1!'), buttonSize('text-xs')] },
                { code: '<a tumAetUiButton class="text-sm/4 pbs-2 [height:20px]"></a>', errors: [buttonSize('text-sm/4'), buttonSize('pbs-2'), buttonSize('[height:20px]')] },
                { code: '<a tumAetUiButton class="[font-size:inherit]"></a>', errors: [buttonSize('[font-size:inherit]')] },
                { code: '<tumaet-ui-button styleClass="p-3" />', errors: [buttonSize('p-3')] },
                { code: '<tumaet-ui-button class="[&>button]:py-1 [&.active]:h-6" />', errors: [buttonSize('[&>button]:py-1'), buttonSize('[&.active]:h-6')] },
                { code: '<tumaet-ui-button class="[&_.tumaet-ui-btn]:h-6" />', errors: [buttonSize('[&_.tumaet-ui-btn]:h-6')] },
                { code: '<div class="[&_button]:py-1"></div>', errors: [buttonSize('[&_button]:py-1')] },
                { code: '<button tumAetUiButton style="font-size: var(--text-xs)"></button>', errors: [buttonSize('font-size: var(--text-xs)')] },
                { code: `<button tumAetUiButton [class]="small() ? 'size-6' : ''"></button>`, errors: [buttonSize('size-6')] },
                { code: '<button tumAetUiButton class="h-6" data-button-size-reason=" "></button>', errors: [buttonSize('h-6')] },
                { code: '<button tumAetUiButton style="height: 20px"></button>', errors: [buttonSize('height: 20px')] },
                { code: '<button tumAetUiButton [style.min-height.px]="20" [style]="{ lineHeight: 1 }"></button>', errors: [buttonSize('min-height'), buttonSize('lineHeight')] },
            ],
        });
    });

    it('finds buttons that are not from TUM AET UI', () => {
        ruleTester.run('enforce-text-and-button-sizes', rule, {
            valid: [
                { code: '<button tumAetUiMenuItem></button><button tumAetUiListItemAction></button>' },
                { code: '<button class="border-0 bg-transparent p-0 underline"></button>' },
                { code: '<button class="border-none bg-transparent"></button>' },
                { code: `<button class="border-0 bg-transparent" [class.bg-(--primary-bg)]="selected()"></button>` },
                { code: '<button type="submit" class="hidden"></button><button type="submit" hidden></button><button type="submit" class="sr-only"></button>' },
                { code: '<a class="rounded bg-primary/10" routerLink="/"></a><div class="bg-primary"></div><a class="hover:bg-primary"></a>' },
                { code: '<button class="toggle-btn" [class.active]="active()"></button>' },
                { code: '<button class="card" data-button-size-reason="A card to choose from"></button>' },
            ],
            invalid: [
                { code: '<button (click)="retry()"></button>', errors: [otherButton] },
                { code: '<button class="rounded border px-3 py-2"></button>', errors: [otherButton] },
                { code: '<button class="border-0 bg-primary"></button>', errors: [otherButton] },
                { code: '<button class="border-0 bg-transparent bg-primary"></button>', errors: [otherButton] },
                { code: '<button class="border-0 bg-transparent" [class.bg-primary]="active()"></button>', errors: [otherButton] },
                { code: '<button class="h-8 rounded border"></button>', errors: [otherButton] },
                { code: '<input type="submit" />', errors: [otherButton] },
                { code: '<a class="rounded bg-primary px-4 py-2" routerLink="/"></a><label class="bg-state-success"></label>', errors: [otherButton, otherButton] },
                { code: '<div role="button" class="bg-(--danger)"></div>', errors: [otherButton] },
                { code: '<button class="hidden sm:block"></button>', errors: [otherButton] },
                { code: '<button class="card" data-button-size-reason=""></button>', errors: [otherButton] },
            ],
        });
    });

    it('finds buttons with their own size in the styles of the component', () => {
        const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'button-sizes-'));
        const template = (code, name = 'example') => ({ code, filename: path.join(directory, `${name}.component.html`) });
        const write = (name, text) => fs.writeFileSync(path.join(directory, name), text);
        write('example.component.ts', "@Component({ templateUrl: './example.component.html', styleUrls: ['./example.component.css', './shared.css'] }) class ExampleComponent {}");
        write('inline.component.ts', "@Component({ templateUrl: './inline.component.html', styles: `.tall { height: 48px }` }) class InlineComponent {}");
        write('other.component.ts', "@Component({ templateUrl: './other.component.html' }) class OtherComponent {}");
        write('list.component.ts', "@Component({ templateUrl: 'list.component.html', styles: ['.a { color: red }', '.listed { height: 48px }'] }) class ListComponent {}");
        write('computed.component.ts', "@Component({ templateUrl: './computed.component.html', styles: `.tall { width: ${WIDTH}px; height: 48px }` }) class ComputedComponent {}");
        ['example', 'inline', 'other', 'list', 'computed'].forEach((name) => write(`${name}.component.html`, ''));
        write('shared.css', '.shared { min-height: 40px }');
        write(
            'example.component.css',
            `.same { height: var(--control-height); padding: 0 4px; font-size: var(--text-sm) }
            .link { min-height: 0; height: 20px; padding: 0 }
            .icon { /* stylelint-disable-next-line declaration-property-value-allowed-list -- the size of an icon */ font-size: 20px }
            .around .inner, .before::before, .row:not(.other) { height: 48px }
            .bar > .tall:hover { height: 48px }
            .plain { border: 0; background: none }
            .filled { background: var(--primary) }
            .parent :is(.first, .last) { height: 48px }
            .tab.active { padding: 8px }
            .sides { padding: 0 12px 0 8px }
            .wide { @media (min-width: 768px) { height: 48px } }
            @media (max-width: 768px) { .padded, .second { padding: 4px } }
            .small { font-size: var(--text-xs) }`,
        );
        ruleTester.run('enforce-text-and-button-sizes', rule, {
            valid: [
                template('<button tumAetUiButton class="same icon around before other unknown parent sides active"></button>'),
                template('<button tumAetUiButton class="link" data-button-size-reason="A link inside a line of text"></button>'),
                template('<div class="tall"></div>'),
                template('<button tumAetUiButton class="tall" data-button-size-reason="A round button that floats above the page"></button>'),
                template('<button tumAetUiButton class="tall"></button>', 'other'),
                template('<button class="plain"></button>'),
            ],
            invalid: [
                { ...template('<button tumAetUiButton class="ms-2 tall"></button>'), errors: [buttonSize('.tall { height: 48px }')] },
                { ...template('<button tumAetUiButton class="shared"></button>'), errors: [buttonSize('.shared { min-height: 40px }')] },
                { ...template('<button tumAetUiButton class="tall"></button>', 'inline'), errors: [buttonSize('.tall { height: 48px }')] },
                {
                    // The state class of another element, `.tab.active`, does not matter.
                    ...template('<button tumAetUiButton class="row active" [class.inner]="true"></button>'),
                    errors: [buttonSize('.inner { height: 48px }'), buttonSize('.row { height: 48px }')],
                },
                { ...template('<tumaet-ui-button styleClass="padded second" />'), errors: [buttonSize('.padded { padding: 4px }'), buttonSize('.second { padding: 4px }')] },
                { ...template('<a tumAetUiButton class="small"></a>'), errors: [buttonSize('.small { font-size: var(--text-xs) }')] },
                { ...template('<button class="small"></button>'), errors: [otherButton] },
                { ...template('<button class="same"></button><a class="filled"></a>'), errors: [otherButton, otherButton] },
                { ...template('<button tumAetUiButton class="link"></button>'), errors: [buttonSize('.link { min-height: 0 }')] },
                { ...template('<button tumAetUiButton class="first"></button>'), errors: [buttonSize('.first { height: 48px }')] },
                { ...template('<button tumAetUiButton class="wide"></button>'), errors: [buttonSize('.wide { height: 48px }')] },
                { ...template('<button tumAetUiButton class="listed"></button>', 'list'), errors: [buttonSize('.listed { height: 48px }')] },
                { ...template('<button tumAetUiButton class="tall"></button>', 'computed'), errors: [buttonSize('.tall { height: 48px }')] },
            ],
        });
        fs.rmSync(directory, { recursive: true });
    });
});

const webapp = fileURLToPath(new URL('../../../src/main/webapp/', import.meta.url));

/** The comments that switch off this rule, the rule for the colours of Tailwind or all rules, without a reason. stylelint checks this itself. */
const unexplained = (text) =>
    Array.from(text.matchAll(/\b(?:eslint|oxlint)-disable(?:-next-line|-line)?(?![\w-])(.*)/g))
        .filter(([, rules]) => !/^\s*[\w@]/.test(rules) || /localRules\/(?:enforce-text-and-button-sizes|no-raw-tailwind-color-palette)(?!.* -- \w)/.test(rules))
        .map(([comment]) => comment);

describe('the exceptions in templates and in TypeScript', () => {
    it('have a reason', () => {
        const files = fs.globSync('app/**/*.{html,ts}', { cwd: webapp }).filter((file) => !file.startsWith('app/openapi/'));
        expect(files.flatMap((file) => unexplained(fs.readFileSync(path.join(webapp, file), 'utf8')).map((comment) => `${file}: ${comment}`))).toEqual([]);
    });

    it.each([
        ['<!-- eslint-disable-next-line localRules/enforce-text-and-button-sizes -- The letters fill the picture. -->', 0],
        ['// eslint-disable-next-line no-console', 0],
        ['<!-- eslint-disable-next-line localRules/enforce-text-and-button-sizes -->', 1],
        ['// oxlint-disable-next-line no-console, localRules/enforce-text-and-button-sizes', 1],
        ['<!-- eslint-disable localRules/no-raw-tailwind-color-palette -- -->', 1],
        ['<!-- eslint-disable -->', 1],
        ['/* eslint-disable */', 1],
        ['// oxlint-disable-next-line', 1],
    ])('are recognized: %s', (comment, number) => {
        expect(unexplained(comment)).toHaveLength(number);
    });
});

describe('the sizes of the application', () => {
    const declarations = (file, property, selector) => {
        const found = {};
        postcss.parse(fs.readFileSync(path.join(webapp, file), 'utf8')).walkDecls(property, ({ parent, prop, value }) => {
            if (!selector || parent.selector === selector) {
                found[prop] = value;
            }
        });
        return found;
    };

    it('are three text sizes and one height of buttons, inputs and selects', () => {
        // A different value changes every page. Update client-colors-and-sizes.mdx together with it.
        expect(declarations('tailwind.css', /^--(?:text-(?!color-|.*--).*|(?:control|title-bar-content)-height)$/)).toEqual({
            '--text-*': 'initial',
            '--text-xs': '0.75rem',
            '--text-sm': '0.875rem',
            '--text-lg': '1.125rem',
            '--control-height': '32px',
            '--title-bar-content-height': 'var(--control-height)',
        });
    });

    it.each([
        ['button', true],
        ['.card > button:hover', true],
        ['input,\nbutton,\nselect', true],
        [':is(a, button).active', true],
        ["button[title='a b']:not(.a, .b)", true],
        ['button:has(> .icon)', true],
        ['a.tumaet-ui-btn', true],
        ['.card jhi-button', true],
        ['[tumAetUiButton]', true],
        ['button span', false],
        [':is(a, button) .icon', false],
        ['button:hover::before', false],
        ['.card:has(> button)', false],
        ['.card:not(button)', false],
        ['.button', false],
        ['.tumaet-ui-btn-icon', false],
    ])('are not changed by a stylesheet: %s', (selector, isButton) => {
        const { overrides } = JSON.parse(fs.readFileSync(new URL('../../stylelint/stylelint.config.json', import.meta.url), 'utf8'));
        const [pattern] = Object.keys(overrides[0].rules['rule-selector-property-disallowed-list'][0]);
        expect(new RegExp(pattern.slice(1, -1)).test(selector)).toBe(isButton);
    });

    it('are the ones of every button', () => {
        expect(declarations('content/css/controls.css', /./, ':root .tumaet-ui-btn')).toEqual({
            'min-height': 'var(--control-height)',
            padding: '5px 10px',
            'font-size': 'var(--text-sm)',
            'line-height': '1.25rem',
        });
    });
});

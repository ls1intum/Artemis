import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { describe, it } from 'vitest';
import rule from './enforce-text-and-button-sizes.mjs';
import { createTemplateRuleTester, createTypeScriptRuleTester } from './rule-tester.mjs';

const ruleTester = createTemplateRuleTester();
const fontSize = (cls) => ({ messageId: 'fontSize', data: { cls } });
const buttonSize = (cls) => ({ messageId: 'buttonSize', data: { cls } });

describe('enforce-text-and-button-sizes', () => {
    it('allows only the three text sizes', () => {
        ruleTester.run('enforce-text-and-button-sizes', rule, {
            valid: [
                { code: '<h2 class="text-lg font-semibold"></h2>' },
                { code: '<p class="text-sm md:text-xs"></p>' },
                { code: '<p class="text-muted-color text-center text-(--body-color) text-(color:--body-color) text-[#fff]"></p>' },
                { code: '<fa-icon size="2x" />' },
                { code: '<p class="text-{{ size }}"></p>' },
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
            ],
        });
    });

    it('finds font sizes in styles of an element', () => {
        ruleTester.run('enforce-text-and-button-sizes', rule, {
            valid: [
                { code: '<p style="width: 40px; font-weight: 600"></p>' },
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
            ],
        });
    });

    it('finds font sizes in the styles of a component', () => {
        const component = (styles) => `@Component({ selector: 'jhi-example', styles: ${styles} }) class ExampleComponent {}`;
        createTypeScriptRuleTester().run('enforce-text-and-button-sizes', rule, {
            valid: [
                { code: component('`.title { font-size: var(--text-lg); font-weight: 600; font-family: serif }`') },
                { code: component("['.title { font-size: inherit }', `.text { --font-size: 13px; color: red }`]") },
                {
                    code: component('`.icon { /* stylelint-disable-next-line declaration-property-value-allowed-list -- the size of an icon */\n font-size: 2rem; }`'),
                },
                { code: "@Directive({ selector: '[jhiExample]' }) class ExampleDirective {}" },
                { code: "const styles = '.title { font-size: 13px }';" },
            ],
            invalid: [
                { code: component('`.title { font-size: 13px; }`'), errors: [fontSize('font-size: 13px')] },
                { code: component("['.title { color: red }', '.text {font: 13px serif}']"), errors: [fontSize('font: 13px serif')] },
                { code: component('`.icon { /* the size of an icon */ font-size: 2rem }`'), errors: [fontSize('font-size: 2rem')] },
            ],
        });
    });

    it('keeps the one size of buttons', () => {
        ruleTester.run('enforce-text-and-button-sizes', rule, {
            valid: [
                { code: '<button tumAetUiButton class="ms-2 px-3 w-full"></button>' },
                { code: '<button tumAetUiButton class="size-8 p-0!"></button>' },
                { code: '<button class="h-6 p-1 text-xs"></button>' },
                { code: '<button tumAetUiButton class="min-h-40 p-3!" data-button-size-reason="Drop zone for a file"></button>' },
                // Sizes of something in the button
                { code: '<button tumAetUiButton class="[&>svg]:h-4 [&_fa-icon]:text-lg *:h-4 before:h-1 hover:after:size-2"></button>' },
                { code: `<button tumAetUiButton [class]="size() === 'h-6' ? 'ms-1' : 'ms-2'"></button>` },
                { code: '<button tumAetUiButton style="width: 40px" [style.max-width.px]="width()"></button>' },
                { code: '<button tumAetUiButton [style.height.px]="height()" data-button-size-reason="As high as the link in the document"></button>' },
            ],
            invalid: [
                { code: '<button tumAetUiButton class="h-6"></button>', errors: [buttonSize('h-6')] },
                { code: '<a tumAetUiButton class="py-1! text-xs"></a>', errors: [buttonSize('py-1!'), buttonSize('text-xs')] },
                { code: '<a tumAetUiButton class="text-sm/4 pbs-2 [height:20px]"></a>', errors: [buttonSize('text-sm/4'), buttonSize('pbs-2'), buttonSize('[height:20px]')] },
                { code: '<tumaet-ui-button styleClass="p-3" />', errors: [buttonSize('p-3')] },
                { code: '<tumaet-ui-button class="[&>button]:py-1 [&.active]:h-6" />', errors: [buttonSize('[&>button]:py-1'), buttonSize('[&.active]:h-6')] },
                { code: '<tumaet-ui-button class="[&_.tumaet-ui-btn]:h-6" />', errors: [buttonSize('[&_.tumaet-ui-btn]:h-6')] },
                { code: `<button tumAetUiButton [class]="small() ? 'size-6' : ''"></button>`, errors: [buttonSize('size-6')] },
                { code: '<button tumAetUiButton class="h-6" data-button-size-reason=" "></button>', errors: [buttonSize('h-6')] },
                { code: '<button tumAetUiButton style="height: 20px"></button>', errors: [buttonSize('height: 20px')] },
                { code: '<button tumAetUiButton [style.min-height.px]="20" [style]="{ lineHeight: 1 }"></button>', errors: [buttonSize('min-height'), buttonSize('lineHeight')] },
            ],
        });
    });

    it('finds buttons with their own size in the stylesheet beside the template', () => {
        const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'button-sizes-'));
        const template = (code, name = 'example') => ({ code, filename: path.join(directory, `${name}.component.html`) });
        fs.writeFileSync(path.join(directory, 'short-name.css'), '.tall { height: 48px }');
        fs.writeFileSync(
            path.join(directory, 'example.component.css'),
            `.same { height: var(--control-height); padding: 0 4px; font-size: var(--text-sm) }
            .link { min-height: 0; height: 20px; padding: 0 }
            .icon { /* stylelint-disable-next-line declaration-property-value-allowed-list -- the size of an icon */ font-size: 20px }
            .around .inner, .before::before, .row:not(.other) { height: 48px }
            .bar > .tall:hover { height: 48px }
            @media (max-width: 768px) { .padded, .second { padding: 4px } }
            .small { font-size: var(--text-xs) }`,
        );
        ruleTester.run('enforce-text-and-button-sizes', rule, {
            valid: [
                template('<button tumAetUiButton class="same link icon around before other unknown"></button>'),
                template('<div class="tall"></div>'),
                template('<button tumAetUiButton class="tall" data-button-size-reason="A round button that floats above the page"></button>'),
                template('<button tumAetUiButton class="tall"></button>', 'without-stylesheet'),
            ],
            invalid: [
                { ...template('<button tumAetUiButton class="ms-2 tall"></button>'), errors: [buttonSize('.tall { height: 48px }')] },
                { ...template('<button tumAetUiButton class="tall"></button>', 'short-name'), errors: [buttonSize('.tall { height: 48px }')] },
                {
                    ...template('<button tumAetUiButton class="row" [class.inner]="true"></button>'),
                    errors: [buttonSize('.row { height: 48px }'), buttonSize('.inner { height: 48px }')],
                },
                { ...template('<tumaet-ui-button styleClass="padded second" />'), errors: [buttonSize('.padded { padding: 4px }'), buttonSize('.second { padding: 4px }')] },
                { ...template('<a tumAetUiButton class="small"></a>'), errors: [buttonSize('.small { font-size: var(--text-xs) }')] },
            ],
        });
        fs.rmSync(directory, { recursive: true });
    });
});

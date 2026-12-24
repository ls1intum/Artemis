import { describe, it } from 'vitest';
import rule from './enforce-text-and-button-sizes.mjs';
import { createTemplateRuleTester } from './rule-tester.mjs';

const ruleTester = createTemplateRuleTester();
const fontSize = (cls) => ({ messageId: 'fontSize', data: { cls } });
const buttonSize = (cls) => ({ messageId: 'buttonSize', data: { cls } });

describe('enforce-text-and-button-sizes', () => {
    it('allows only the three text sizes', () => {
        ruleTester.run('enforce-text-and-button-sizes', rule, {
            valid: [
                { code: '<h2 class="text-lg font-semibold"></h2>' },
                { code: '<p class="text-sm md:text-xs"></p>' },
                { code: '<p class="text-muted-color text-center text-(--body-color) text-[#fff]"></p>' },
                { code: '<fa-icon size="2x" />' },
                { code: '<p class="text-{{ size }}"></p>' },
            ],
            invalid: [
                { code: '<p class="text-base"></p>', errors: [fontSize('text-base')] },
                { code: '<h1 class="m-0 text-xl sm:text-3xl!"></h1>', errors: [fontSize('text-xl'), fontSize('sm:text-3xl!')] },
                { code: '<p class="text-[0.9rem]"></p>', errors: [fontSize('text-[0.9rem]')] },
                { code: '<h1 class="[&>span]:text-2xl"></h1>', errors: [fontSize('[&>span]:text-2xl')] },
                { code: '<h1 class="text-[calc(1rem+1vw)]"></h1>', errors: [fontSize('text-[calc(1rem+1vw)]')] },
                { code: `<p [class]="big() ? 'text-2xl' : 'text-sm'"></p>`, errors: [fontSize('text-2xl')] },
                { code: '<p [class.text-base]="big()"></p>', errors: [fontSize('text-base')] },
                { code: '<tumaet-ui-message styleClass="text-xl" />', errors: [fontSize('text-xl')] },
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
            ],
            invalid: [
                { code: '<button tumAetUiButton class="h-6"></button>', errors: [buttonSize('h-6')] },
                { code: '<a tumAetUiButton class="py-1! text-xs"></a>', errors: [buttonSize('py-1!'), buttonSize('text-xs')] },
                { code: '<tumaet-ui-button styleClass="p-3" />', errors: [buttonSize('p-3')] },
                { code: `<button tumAetUiButton [class]="small() ? 'size-6' : ''"></button>`, errors: [buttonSize('size-6')] },
                { code: '<button tumAetUiButton class="h-6" data-button-size-reason=" "></button>', errors: [buttonSize('h-6')] },
            ],
        });
    });
});

import { afterEach, describe, expect, it, vi } from 'vitest';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormsModule } from '@angular/forms';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { SearchableMultiSelectComponent } from './searchable-multi-select.component';

interface Unit {
    id: number;
    title: string;
}

@Component({
    template: `
        <button type="button" data-testid="before">before</button>
        <jhi-searchable-multi-select
            inputId="units"
            [options]="options()"
            optionLabel="title"
            optionValue="id"
            placeholder="All units"
            ariaLabel="Lecture units"
            [maxSelectedLabels]="2"
            [ngModel]="selected()"
            (ngModelChange)="selected.set($event)"
        />
        <button type="button" data-testid="after">after</button>
    `,
    imports: [SearchableMultiSelectComponent, FormsModule],
})
class HostComponent {
    readonly options = signal<Unit[]>([
        { id: 1, title: 'Arrays' },
        { id: 2, title: 'Équations' },
        { id: 3, title: 'Loops' },
        { id: 4, title: 'Lambdas' },
    ]);
    readonly selected = signal<number[]>([]);
}

describe('SearchableMultiSelectComponent', () => {
    let fixture: ComponentFixture<HostComponent>;

    async function setup(): Promise<void> {
        TestBed.configureTestingModule({ providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        vi.spyOn(TestBed.inject(TranslateService), 'instant').mockImplementation((key: string | string[], params?: object) =>
            key.toString().endsWith('.selected') ? `${(params as { count: number }).count} selected` : key.toString(),
        );
        fixture = TestBed.createComponent(HostComponent);
        fixture.detectChanges();
        await fixture.whenStable();
    }

    function trigger(): HTMLButtonElement {
        return fixture.nativeElement.querySelector('#units');
    }

    /** The accessible name of the field: the texts of the elements its `aria-labelledby` lists. */
    function triggerName(): string {
        return (trigger().getAttribute('aria-labelledby') ?? '')
            .split(' ')
            .map((id) => document.getElementById(id)?.textContent?.trim())
            .join(' ');
    }

    function panel(): HTMLDialogElement | null {
        return document.querySelector('[data-testid="searchable-multi-select-panel"]');
    }

    function search(): HTMLInputElement {
        return document.querySelector('[data-testid="searchable-multi-select-search"]') as HTMLInputElement;
    }

    function options(): HTMLLabelElement[] {
        return Array.from(document.querySelectorAll('[data-testid="searchable-multi-select-option"]'));
    }

    /** The checkboxes of the options, which lie over their rows and take their clicks. */
    function checkboxes(): HTMLInputElement[] {
        return options().map((option) => option.querySelector('input[type="checkbox"]') as HTMLInputElement);
    }

    function checked(): boolean[] {
        return checkboxes().map((checkbox) => checkbox.checked);
    }

    function labels(): string[] {
        return options().map((option) => option.textContent?.trim() ?? '');
    }

    async function open(): Promise<void> {
        trigger().click();
        fixture.detectChanges();
        await fixture.whenStable();
    }

    function type(text: string): void {
        search().value = text;
        search().dispatchEvent(new Event('input'));
        fixture.detectChanges();
    }

    function press(key: string, target: HTMLElement = search()): KeyboardEvent {
        const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
        target.dispatchEvent(event);
        fixture.detectChanges();
        return event;
    }

    afterEach(() => {
        fixture?.destroy();
        vi.restoreAllMocks();
    });

    it('should show the placeholder in a button named by the field and its value, and open a dialog with focus in the search field above a checkbox per option', async () => {
        await setup();

        expect(trigger().tagName).toBe('BUTTON');
        expect(trigger().type).toBe('button');
        expect(trigger().getAttribute('aria-haspopup')).toBe('dialog');
        expect(trigger().getAttribute('aria-expanded')).toBe('false');
        expect(trigger().hasAttribute('aria-controls')).toBe(false);
        expect(trigger().textContent?.trim()).toBe('All units');
        expect(triggerName()).toBe('Lecture units All units');

        await open();

        expect(trigger().getAttribute('aria-expanded')).toBe('true');
        expect(panel()?.tagName).toBe('DIALOG');
        expect(panel()?.open).toBe(true);
        expect(panel()?.getAttribute('aria-label')).toBe('Lecture units');
        expect(trigger().getAttribute('aria-controls')).toBe(panel()?.id);
        expect(document.activeElement).toBe(search());
        expect(search().getAttribute('aria-label')).toBe('artemisApp.hyperion.quizQuestionPool.searchableMultiSelect.search');
        expect(search().hasAttribute('role')).toBe(false);
        const list = panel()!.querySelector('ul')!;
        expect(search().getAttribute('aria-controls')).toBe(list.id);
        expect(labels()).toEqual(['Arrays', 'Équations', 'Loops', 'Lambdas']);
        expect(checked()).toEqual([false, false, false, false]);
        expect(checkboxes().map((checkbox) => checkbox.tabIndex)).toEqual([-1, -1, -1, -1]);
        // no element of the panel claims a role that a native element has
        expect(panel()!.querySelectorAll('[role]')).toHaveLength(0);
    });

    it('should filter by label ignoring case and accents, keep chosen options that match and clear the search', async () => {
        await setup();
        fixture.componentInstance.selected.set([3]);
        fixture.detectChanges();
        await open();

        type('L');
        expect(labels()).toEqual(['Loops', 'Lambdas']);
        expect(checked()).toEqual([true, false]);

        type('equa');
        expect(labels()).toEqual(['Équations']);

        type('xyz');
        expect(options()).toHaveLength(0);
        expect(document.querySelector('[data-testid="searchable-multi-select-empty"]')?.textContent).toContain(
            'artemisApp.hyperion.quizQuestionPool.searchableMultiSelect.noMatches',
        );

        (document.querySelector('[data-testid="searchable-multi-select-clear"]') as HTMLButtonElement).click();
        fixture.detectChanges();
        expect(search().value).toBe('');
        expect(labels()).toHaveLength(4);
        expect(document.activeElement).toBe(search());
    });

    it('should toggle options by click and write the chosen values, listing them in the field and their number beyond the maximum', async () => {
        await setup();
        await open();

        checkboxes()[0].click();
        fixture.detectChanges();
        checkboxes()[2].click();
        fixture.detectChanges();

        expect(fixture.componentInstance.selected()).toEqual([1, 3]);
        expect(checked()).toEqual([true, false, true, false]);
        expect(options().map((option) => option.querySelector('.jhi-sms-box-checked') !== null)).toEqual([true, false, true, false]);
        expect(trigger().textContent?.trim()).toBe('Arrays, Loops');
        expect(triggerName()).toBe('Lecture units Arrays, Loops');

        checkboxes()[3].click();
        fixture.detectChanges();
        expect(trigger().textContent?.trim()).toBe('3 selected');
        expect(triggerName()).toBe('Lecture units 3 selected');

        // a click on the label of a row toggles its checkbox as well
        options()[0].click();
        fixture.detectChanges();
        expect(fixture.componentInstance.selected()).toEqual([3, 4]);
    });

    it('should keep focus in the search field when an option is pressed and make the option under the pointer the active one', async () => {
        await setup();
        await open();

        const mousedown = new MouseEvent('mousedown', { bubbles: true, cancelable: true });
        checkboxes()[1].dispatchEvent(mousedown);
        expect(mousedown.defaultPrevented).toBe(true);

        checkboxes()[2].dispatchEvent(new MouseEvent('mouseenter'));
        fixture.detectChanges();
        expect(search().getAttribute('aria-activedescendant')).toBe(checkboxes()[2].id);
        expect(options()[2].classList).toContain('jhi-sms-option-active');
        expect(options()[0].classList).not.toContain('jhi-sms-option-active');
    });

    it('should move with the arrow keys, toggle with Enter and with Space while the search is empty, and type a space into a search', async () => {
        await setup();
        await open();
        const active = () => search().getAttribute('aria-activedescendant');

        expect(active()).toBe(checkboxes()[0].id);
        press('ArrowDown');
        press('ArrowDown');
        expect(active()).toBe(checkboxes()[2].id);
        press('ArrowUp');
        expect(active()).toBe(checkboxes()[1].id);

        press('Enter');
        expect(fixture.componentInstance.selected()).toEqual([2]);
        press(' ');
        expect(fixture.componentInstance.selected()).toEqual([]);

        type('lo');
        const space = press(' ');
        expect(space.defaultPrevented).toBe(false);
        expect(fixture.componentInstance.selected()).toEqual([]);
        expect(active()).toBe(checkboxes()[0].id);
    });

    it('should move to the first and the last option with Home and End while the search is empty and leave them to a search text', async () => {
        await setup();
        await open();
        const active = () => search().getAttribute('aria-activedescendant');

        expect(press('End').defaultPrevented).toBe(true);
        expect(active()).toBe(checkboxes()[3].id);
        expect(press('Home').defaultPrevented).toBe(true);
        expect(active()).toBe(checkboxes()[0].id);

        type('l');
        press('ArrowDown');
        expect(active()).toBe(checkboxes()[1].id);
        expect(press('Home').defaultPrevented).toBe(false);
        expect(press('End').defaultPrevented).toBe(false);
        expect(active()).toBe(checkboxes()[1].id);
    });

    it('should close on Escape and return focus to the field, and close on Tab so that focus moves on from the field', async () => {
        await setup();
        await open();

        press('Escape');
        expect(trigger().getAttribute('aria-expanded')).toBe('false');
        expect(panel()).toBeNull();
        expect(document.activeElement).toBe(trigger());

        press('ArrowDown', trigger());
        expect(trigger().getAttribute('aria-expanded')).toBe('true');
        const tab = press('Tab');
        expect(tab.defaultPrevented).toBe(false);
        expect(trigger().getAttribute('aria-expanded')).toBe('false');
        expect(document.activeElement).toBe(trigger());
    });

    it('should say that there are no options at all and not open while disabled', async () => {
        await setup();
        fixture.componentInstance.options.set([]);
        fixture.detectChanges();
        await open();

        expect(document.querySelector('[data-testid="searchable-multi-select-empty"]')?.textContent).toContain('artemisApp.hyperion.quizQuestionPool.searchableMultiSelect.empty');
        press('Escape');

        const select = fixture.debugElement.children.find((child) => child.componentInstance instanceof SearchableMultiSelectComponent)!
            .componentInstance as SearchableMultiSelectComponent;
        select.setDisabledState(true);
        fixture.detectChanges();
        await open();

        expect(trigger().disabled).toBe(true);
        expect(trigger().getAttribute('aria-expanded')).toBe('false');
        press('ArrowDown', trigger());
        expect(trigger().getAttribute('aria-expanded')).toBe('false');
    });

    it('should open with the arrow keys from the field and leave Enter and Space to the button, which clicks itself', async () => {
        await setup();

        expect(press('Enter', trigger()).defaultPrevented).toBe(false);
        expect(press(' ', trigger()).defaultPrevented).toBe(false);
        expect(trigger().getAttribute('aria-expanded')).toBe('false');

        expect(press('ArrowUp', trigger()).defaultPrevented).toBe(true);
        await fixture.whenStable();
        expect(trigger().getAttribute('aria-expanded')).toBe('true');
        expect(document.activeElement).toBe(search());
    });

    it('should move focus along the checkboxes when assistive technology focused one, and leave Space on it to the checkbox', async () => {
        await setup();
        await open();

        checkboxes()[1].focus();
        fixture.detectChanges();
        expect(search().getAttribute('aria-activedescendant')).toBe(checkboxes()[1].id);

        press('ArrowDown', checkboxes()[1]);
        expect(document.activeElement).toBe(checkboxes()[2]);
        expect(search().getAttribute('aria-activedescendant')).toBe(checkboxes()[2].id);

        press('Enter', checkboxes()[2]);
        expect(fixture.componentInstance.selected()).toEqual([3]);

        const space = press(' ', checkboxes()[2]);
        expect(space.defaultPrevented).toBe(false);
        expect(fixture.componentInstance.selected()).toEqual([3]);
    });
});

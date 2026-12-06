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

    function trigger(): HTMLElement {
        return fixture.nativeElement.querySelector('#units');
    }

    function search(): HTMLInputElement {
        return document.querySelector('[data-testid="searchable-multi-select-search"]') as HTMLInputElement;
    }

    function options(): HTMLElement[] {
        return Array.from(document.querySelectorAll('[role="option"]'));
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

    it('should show the placeholder, open with focus in the labelled search field and list every option as a multi-select listbox', async () => {
        await setup();

        expect(trigger().getAttribute('role')).toBe('combobox');
        expect(trigger().getAttribute('aria-expanded')).toBe('false');
        expect(trigger().textContent?.trim()).toBe('All units');

        await open();

        expect(trigger().getAttribute('aria-expanded')).toBe('true');
        expect(document.activeElement).toBe(search());
        expect(search().getAttribute('aria-label')).toBe('artemisApp.hyperion.quizQuestionPool.searchableMultiSelect.search');
        const listbox = document.querySelector('[role="listbox"]')!;
        expect(listbox.getAttribute('aria-multiselectable')).toBe('true');
        expect(trigger().getAttribute('aria-controls')).toBe(listbox.id);
        expect(labels()).toEqual(['Arrays', 'Équations', 'Loops', 'Lambdas']);
        expect(options().map((option) => option.getAttribute('aria-selected'))).toEqual(['false', 'false', 'false', 'false']);
    });

    it('should filter by label ignoring case and accents, keep chosen options that match and clear the search', async () => {
        await setup();
        fixture.componentInstance.selected.set([3]);
        fixture.detectChanges();
        await open();

        type('L');
        expect(labels()).toEqual(['Loops', 'Lambdas']);
        expect(options()[0].getAttribute('aria-selected')).toBe('true');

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

        options()[0].click();
        fixture.detectChanges();
        options()[2].click();
        fixture.detectChanges();

        expect(fixture.componentInstance.selected()).toEqual([1, 3]);
        expect(options().map((option) => option.getAttribute('aria-selected'))).toEqual(['true', 'false', 'true', 'false']);
        expect(trigger().textContent?.trim()).toBe('Arrays, Loops');

        options()[3].click();
        fixture.detectChanges();
        expect(trigger().textContent?.trim()).toBe('3 selected');

        options()[0].click();
        fixture.detectChanges();
        expect(fixture.componentInstance.selected()).toEqual([3, 4]);
    });

    it('should move with the arrow keys, toggle with Enter and with Space while the search is empty, and type a space into a search', async () => {
        await setup();
        await open();
        const active = () => search().getAttribute('aria-activedescendant');

        expect(active()).toBe(options()[0].id);
        press('ArrowDown');
        press('ArrowDown');
        expect(active()).toBe(options()[2].id);
        press('ArrowUp');
        expect(active()).toBe(options()[1].id);

        press('Enter');
        expect(fixture.componentInstance.selected()).toEqual([2]);
        press(' ');
        expect(fixture.componentInstance.selected()).toEqual([]);

        type('lo');
        const space = press(' ');
        expect(space.defaultPrevented).toBe(false);
        expect(fixture.componentInstance.selected()).toEqual([]);
        expect(active()).toBe(options()[0].id);
    });

    it('should close on Escape and return focus to the field, and close on Tab so that focus moves on from the field', async () => {
        await setup();
        await open();

        press('Escape');
        expect(trigger().getAttribute('aria-expanded')).toBe('false');
        expect(document.querySelector('[role="listbox"]')).toBeNull();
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

        expect(trigger().getAttribute('aria-disabled')).toBe('true');
        expect(trigger().getAttribute('aria-expanded')).toBe('false');
    });
});

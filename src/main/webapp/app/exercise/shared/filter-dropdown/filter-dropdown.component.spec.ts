import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { BreakpointObserver } from '@angular/cdk/layout';
import { BehaviorSubject, map } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { FilterDropdownComponent, MULTI_SELECT_FILTERS_INLINE_QUERY, SEGMENTED_FILTERS_INLINE_QUERY } from './filter-dropdown.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

/** Exercise the real button and its portaled popover, including changes while the panel remains open. */
describe('Participation filter toolbar', () => {
    let fixture: ComponentFixture<FilterDropdownComponent>;
    let changed: ReturnType<typeof vi.fn<(values: string[]) => void>>;
    let viewport: Record<string, BehaviorSubject<boolean>>;

    beforeEach(async () => {
        // a narrow screen by default: every group is in the popover
        viewport = { [SEGMENTED_FILTERS_INLINE_QUERY]: new BehaviorSubject(false), [MULTI_SELECT_FILTERS_INLINE_QUERY]: new BehaviorSubject(false) };
        await TestBed.configureTestingModule({
            imports: [FilterDropdownComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                {
                    provide: BreakpointObserver,
                    useValue: {
                        // other components on the page may observe other queries, which never match here
                        observe: (query: string) => (viewport[query] ?? new BehaviorSubject(false)).pipe(map((matches) => ({ matches, breakpoints: {} }))),
                        isMatched: (query: string) => !!viewport[query]?.value,
                    },
                },
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(FilterDropdownComponent);
        fixture.componentRef.setInput('groupedFilters', [
            { labelKey: 'Submissions', items: ['BuildFailed', 'NoSubmissions'] },
            { labelKey: 'Results', items: ['Successful', 'Unsuccessful'] },
            { labelKey: 'Assessment', items: ['Manual', 'Automatic'] },
        ]);
        fixture.componentRef.setInput('activeFilters', []);
        changed = vi.fn((values: string[]) => fixture.componentRef.setInput('activeFilters', values));
        fixture.componentInstance.filterChange.subscribe(changed);
        fixture.detectChanges();
        await fixture.whenStable();
    });

    function filterButton(from: ComponentFixture<FilterDropdownComponent> = fixture): HTMLButtonElement {
        return from.nativeElement.querySelector('[data-testid="filter-dropdown-button"]') as HTMLButtonElement;
    }

    async function openPanel(from: ComponentFixture<FilterDropdownComponent> = fixture): Promise<void> {
        filterButton(from).click();
        from.detectChanges();
        await from.whenStable();
        from.detectChanges();
    }

    function panel(): HTMLElement {
        return document.querySelector('.cdk-overlay-container [data-testid="filter-dropdown-content"]') as HTMLElement;
    }

    function resetButton(): HTMLButtonElement {
        return document.querySelector('[data-testid="filter-dropdown-reset"]') as HTMLButtonElement;
    }

    it('is one button that keeps the toolbar at its height, and the groups only exist once the panel is open', async () => {
        expect(fixture.nativeElement.querySelectorAll('button')).toHaveLength(1);
        expect(fixture.nativeElement.querySelectorAll('input, tumaet-ui-checkbox, tumaet-ui-multi-select')).toHaveLength(0);
        expect(panel()).toBeNull();

        await openPanel();

        expect(panel()).not.toBeNull();
        expect(filterButton().getAttribute('aria-expanded')).toBe('true');
    });

    it('shows the number of active filters on the button and in its accessible name', async () => {
        expect(fixture.nativeElement.querySelector('[data-testid="filter-dropdown-count"]')).toBeNull();
        expect(filterButton().getAttribute('aria-label')).toBe('artemisApp.exercise.filter');

        fixture.componentRef.setInput('activeFilters', ['BuildFailed', 'NoSubmissions', 'Manual']);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(fixture.nativeElement.querySelector('[data-testid="filter-dropdown-count"]').textContent).toContain('3');
        expect(filterButton().getAttribute('aria-label')).toBe('artemisApp.exercise.filter (3)');
    });

    function select(label: string, root: ParentNode = panel()): HTMLElement {
        return root.querySelector(`[role="combobox"][aria-label="${label}"]`) as HTMLElement;
    }

    /** Opens the multi-select if needed (it stays open for several selections) and toggles one option. */
    async function pick(trigger: HTMLElement, option: string): Promise<void> {
        if (trigger.getAttribute('aria-expanded') !== 'true') {
            trigger.click();
            fixture.detectChanges();
            await fixture.whenStable();
        }
        const listbox = document.getElementById(trigger.getAttribute('aria-controls')!)!;
        const item = Array.from(listbox.querySelectorAll('[role="option"]')).find((element) => element.textContent?.includes(option)) as HTMLElement;
        item.click();
        fixture.detectChanges();
    }

    it('lists a group with several items as a multi-select that names its group and keeps the other categories when one is toggled', async () => {
        fixture.componentRef.setInput('activeFilters', ['Manual']);
        fixture.detectChanges();
        await openPanel();

        expect(panel().querySelectorAll('[role="combobox"]')).toHaveLength(3);
        const submissions = select('Submissions');
        expect(submissions.textContent).toContain('artemisApp.exercise.showAll');
        expect(select('Assessment').textContent).toContain('artemisApp.exercise.showManual');

        // the panel stays open for several selections
        await pick(submissions, 'artemisApp.exercise.showBuildFailed');
        expect(changed).toHaveBeenLastCalledWith(['Manual', 'BuildFailed']);
        await pick(submissions, 'artemisApp.exercise.showNoSubmissions');
        expect(changed).toHaveBeenLastCalledWith(['Manual', 'BuildFailed', 'NoSubmissions']);
        expect(submissions.textContent).toContain('2 artemisApp.participation.filters.selected');
        expect(filterButton().getAttribute('aria-expanded')).toBe('true');

        await pick(submissions, 'artemisApp.exercise.showBuildFailed');
        expect(changed).toHaveBeenLastCalledWith(['Manual', 'NoSubmissions']);
    });

    it('shows the results in the toolbar on a medium screen and the multi-selects too on a wide one, and counts only the filters in the popover', async () => {
        fixture.componentRef.setInput('groupedFilters', [
            { labelKey: 'Results', items: ['Successful', 'Unsuccessful'], segmented: true },
            { labelKey: 'Submissions', items: ['BuildFailed', 'NoSubmissions'] },
            { labelKey: 'Graded', items: ['Graded'] },
        ]);
        fixture.componentRef.setInput('activeFilters', ['Successful', 'BuildFailed', 'Graded']);
        fixture.detectChanges();
        const toolbar = fixture.nativeElement as HTMLElement;
        const count = () => toolbar.querySelector('[data-testid="filter-dropdown-count"]')?.textContent?.trim();
        expect(toolbar.querySelector('tumaet-ui-button-group, [role="combobox"]')).toBeNull();
        expect(count()).toBe('3');

        viewport[SEGMENTED_FILTERS_INLINE_QUERY].next(true);
        fixture.detectChanges();
        expect(toolbar.querySelectorAll('tumaet-ui-button-group button')).toHaveLength(3);
        expect(select('Submissions', toolbar)).toBeNull();
        expect(count()).toBe('2');

        viewport[MULTI_SELECT_FILTERS_INLINE_QUERY].next(true);
        fixture.detectChanges();
        expect(select('Submissions', toolbar)).not.toBeNull();
        expect(count()).toBe('1');
        expect(filterButton().getAttribute('aria-label')).toBe('artemisApp.exercise.filter (1)');
        // the button is the last element, so that it is on the very right
        expect(toolbar.lastElementChild?.previousElementSibling).toBe(filterButton());

        await openPanel();
        expect(panel().querySelectorAll('tumaet-ui-button-group, [role="combobox"]')).toHaveLength(0);
        expect(panel().querySelectorAll('input[type="checkbox"]')).toHaveLength(1);

        await pick(select('Submissions', toolbar), 'artemisApp.exercise.showNoSubmissions');
        expect(changed).toHaveBeenLastCalledWith(['Successful', 'Graded', 'BuildFailed', 'NoSubmissions']);
    });

    it('gives checkboxes unique ids across toolbar instances and keeps each label associated', async () => {
        const groups = [{ labelKey: 'Practice', items: ['NoPracticeMode'] }];
        fixture.componentRef.setInput('groupedFilters', groups);
        fixture.detectChanges();
        const second = TestBed.createComponent(FilterDropdownComponent);
        try {
            second.componentRef.setInput('groupedFilters', groups);
            second.componentRef.setInput('activeFilters', []);
            second.detectChanges();
            await second.whenStable();
            const secondChanged = vi.fn();
            second.componentInstance.filterChange.subscribe(secondChanged);

            await openPanel(second);
            const secondInput = document.querySelector('.cdk-overlay-container input[type="checkbox"]') as HTMLInputElement;
            expect(secondInput.labels?.[0].textContent).toContain('artemisApp.exercise.showNoPracticeMode');
            secondInput.labels![0].click();
            second.detectChanges();
            expect(secondChanged).toHaveBeenCalledWith(['NoPracticeMode']);
            expect(changed).not.toHaveBeenCalled();

            // a second panel open at the same time must not reuse the id of the first one
            await openPanel();
            const ids = Array.from(document.querySelectorAll('.cdk-overlay-container input[type="checkbox"]')).map((checkbox) => checkbox.id);
            expect(ids).toHaveLength(2);
            expect(new Set(ids).size).toBe(2);
        } finally {
            second.destroy();
        }
    });

    it('combines segmented results, toggles each independently, and clears them with All', async () => {
        fixture.componentRef.setInput('groupedFilters', [
            { labelKey: 'Results', items: ['Successful', 'Unsuccessful'], segmented: true },
            { labelKey: 'Assessment', items: ['Manual', 'Automatic'] },
        ]);
        fixture.componentRef.setInput('activeFilters', ['Manual', 'Automatic']);
        fixture.detectChanges();
        await openPanel();

        const buttons = panel().querySelectorAll('tumaet-ui-button-group button') as NodeListOf<HTMLButtonElement>;
        expect(buttons).toHaveLength(3);
        expect(buttons[0].getAttribute('aria-pressed')).toBe('true');
        buttons[1].click();
        fixture.detectChanges();
        expect(changed).toHaveBeenLastCalledWith(['Manual', 'Automatic', 'Successful']);
        buttons[2].click();
        fixture.detectChanges();
        expect(changed).toHaveBeenLastCalledWith(['Manual', 'Automatic', 'Successful', 'Unsuccessful']);
        expect(buttons[1].getAttribute('aria-pressed')).toBe('true');
        expect(buttons[2].getAttribute('aria-pressed')).toBe('true');
        expect(buttons[0].getAttribute('aria-pressed')).toBe('false');
        buttons[1].click();
        fixture.detectChanges();
        expect(changed).toHaveBeenLastCalledWith(['Manual', 'Automatic', 'Unsuccessful']);
        expect(buttons[1].getAttribute('aria-pressed')).toBe('false');
        buttons[0].click();
        fixture.detectChanges();
        expect(changed).toHaveBeenLastCalledWith(['Manual', 'Automatic']);
    });

    it('renders single-option groups as labeled checkboxes after the groups and combines them with the other selections', async () => {
        fixture.componentRef.setInput('groupedFilters', [
            { labelKey: 'Locked', items: ['Locked'] },
            { labelKey: 'Results', items: ['Successful', 'Unsuccessful'] },
            { labelKey: 'Mode', items: ['NoPracticeMode'] },
        ]);
        fixture.componentRef.setInput('activeFilters', ['Successful', 'Locked']);
        fixture.detectChanges();
        await openPanel();

        // the group first, then the single checkboxes
        expect(panel().firstElementChild?.querySelector('[role="combobox"]')).not.toBeNull();
        const checkboxes = Array.from(panel().querySelectorAll('input[type="checkbox"]')) as HTMLInputElement[];
        expect(checkboxes.map((checkbox) => checkbox.labels?.[0].textContent?.trim())).toEqual(['artemisApp.exercise.showLocked', 'artemisApp.exercise.showNoPracticeMode']);
        expect(checkboxes.map((checkbox) => checkbox.checked)).toEqual([true, false]);

        checkboxes[1].labels![0].click();
        fixture.detectChanges();
        expect(changed).toHaveBeenLastCalledWith(['Successful', 'Locked', 'NoPracticeMode']);
        checkboxes[0].click();
        fixture.detectChanges();
        expect(changed).toHaveBeenLastCalledWith(['Successful', 'NoPracticeMode']);
    });

    it('resets all categories, and the reset is disabled while nothing is selected', async () => {
        await openPanel();
        expect(resetButton().getAttribute('aria-disabled')).toBe('true');
        resetButton().click();
        fixture.detectChanges();
        expect(changed).not.toHaveBeenCalled();

        fixture.componentRef.setInput('activeFilters', ['BuildFailed', 'NoSubmissions', 'Manual']);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(resetButton().getAttribute('aria-disabled')).toBe('false');
        resetButton().click();
        fixture.detectChanges();

        expect(changed).toHaveBeenLastCalledWith([]);
        expect(fixture.nativeElement.querySelector('[data-testid="filter-dropdown-count"]')).toBeNull();
        expect(Array.from(panel().querySelectorAll('[role="combobox"]')).every((trigger) => trigger.textContent?.includes('artemisApp.exercise.showAll'))).toBe(true);
    });

    it('stays open when the groups are refreshed and closes with Escape', async () => {
        await openPanel();
        fixture.componentRef.setInput('groupedFilters', [
            { labelKey: 'Submissions', items: ['BuildFailed', 'NoSubmissions'] },
            { labelKey: 'Results', items: ['Successful', 'Unsuccessful'] },
        ]);
        fixture.detectChanges();
        expect(filterButton().getAttribute('aria-expanded')).toBe('true');

        panel().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        fixture.detectChanges();
        await fixture.whenStable();
        expect(filterButton().getAttribute('aria-expanded')).toBe('false');
    });
});

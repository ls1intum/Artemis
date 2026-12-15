import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { RouterLink } from '@angular/router';
import { MockDirective, MockPipe } from 'ng-mocks';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import type { ExamSupervisionSeatingPlanIdentifierEnum } from 'app/openapi/model/exam-supervision-seating-plan';
import type { ExamSupervisionSeatingPlanEntry } from 'app/openapi/model/exam-supervision-seating-plan-entry';
import { SeatingPlanDisplayComponent, type SeatingPlanDisplayError } from 'app/exam/manage/supervision/seating-plan/seating-plan-display.component';

/**
 * The strings the spec asserts on.
 *
 * The template renders through the translate pipe, so the spec replaces it with this small deterministic map
 * instead of relying on the real translation files. A key without an entry is returned unchanged, which keeps the
 * structural assertions independent of the copy.
 */
const TRANSLATIONS: Record<string, string> = {
    'artemisApp.examSupervision.projector.nextHint': 'Next: {{ range }}',
    'artemisApp.examSupervision.projector.page': 'Page {{ page }} / {{ pages }}',
    'artemisApp.examSupervision.projector.emptyTitle': 'No students in this room',
    'artemisApp.examSupervision.projector.loadError': 'The seating plan could not be loaded.',
    'artemisApp.examSupervision.projector.forbidden': 'You no longer have access. Ask an instructor.',
    'artemisApp.examSupervision.projector.roomNotFound': 'This room is not part of the exam.',
};

/** Interpolates the fixture strings the way ngx-translate does, so the page counter can be asserted as text. */
function translate(key: string, args?: object): string {
    const template = TRANSLATIONS[key];
    if (template === undefined) {
        return key;
    }
    const values = args as Record<string, unknown> | undefined;
    return template.replace(/{{ (\w+) }}/g, (match, name: string) => {
        const value = values?.[name];
        return value === undefined ? match : String(value);
    });
}

/** Creates the entries of a page with a complete label and seat, so only the layout is under test. */
function entriesOf(count: number): ExamSupervisionSeatingPlanEntry[] {
    return Array.from({ length: count }, (_, index) => ({ label: `Last ${index}, First ${index}`, seat: `${index + 1}` }));
}

describe('SeatingPlanDisplayComponent', () => {
    let fixture: ComponentFixture<SeatingPlanDisplayComponent>;

    const defaults = {
        roomNumber: 'MI HS 1',
        roomName: 'Main hall',
        identifier: 'NAME' as ExamSupervisionSeatingPlanIdentifierEnum,
        entries: [] as ExamSupervisionSeatingPlanEntry[],
        pageIndex: 1,
        pageCount: 1,
        progress: 0,
        paused: false,
        offline: false,
    };

    /** Creates the display with the defaults overridden by the given signal inputs. */
    const render = (overrides: Record<string, unknown> = {}): ComponentFixture<SeatingPlanDisplayComponent> => {
        fixture = TestBed.createComponent(SeatingPlanDisplayComponent);
        for (const [name, value] of Object.entries({ ...defaults, ...overrides })) {
            fixture.componentRef.setInput(name, value);
        }
        fixture.detectChanges();
        return fixture;
    };

    const query = (testId: string) => fixture.debugElement.query(By.css(`[data-testid="${testId}"]`));
    const queryAll = (testId: string) => fixture.debugElement.queryAll(By.css(`[data-testid="${testId}"]`));

    beforeEach(() => {
        TestBed.configureTestingModule({ imports: [SeatingPlanDisplayComponent] }).overrideComponent(SeatingPlanDisplayComponent, {
            remove: { imports: [RouterLink, ArtemisTranslatePipe] },
            add: { imports: [MockDirective(RouterLink), MockPipe(ArtemisTranslatePipe, translate)] },
        });
    });

    it.each([5, 23, 24, 115])('should render five columns and at most 23 rows for %i entries', (count) => {
        render({ entries: entriesOf(count) });

        const columns = queryAll('seating-plan-column');
        expect(columns).toHaveLength(5);
        expect(queryAll('seating-plan-row')).toHaveLength(count);
        for (const column of columns) {
            expect(column.queryAll(By.css('[data-testid="seating-plan-row"]')).length).toBeLessThanOrEqual(23);
        }
    });

    it('should fill the columns top to bottom before moving to the next column', () => {
        const entries: ExamSupervisionSeatingPlanEntry[] = ['A', 'B', 'C', 'D', 'E', 'F'].map((label) => ({ label, seat: label }));

        render({ entries });

        const labels = queryAll('seating-plan-column').map((column) =>
            column.queryAll(By.css('.seating-plan-identifier')).map((element) => element.nativeElement.textContent.trim()),
        );
        expect(labels).toEqual([['A', 'B'], ['C', 'D'], ['E', 'F'], [], []]);
    });

    it('should show the page counter as "Page <index> / <count>"', () => {
        render({ entries: entriesOf(1), pageIndex: 2, pageCount: 3 });

        expect(query('seating-plan-page').nativeElement.textContent.trim()).toBe('Page 2 / 3');
    });

    it('should bind the progress to the progress bar value and the host aria value', () => {
        render({ entries: entriesOf(1), pageCount: 2, progress: 0.5 });

        const progressBar = query('seating-plan-progress');
        expect(progressBar.componentInstance.value()).toBe(50);
        expect(progressBar.nativeElement.getAttribute('aria-valuenow')).toBe('50');
    });

    it('should hide the progress bar for a single page', () => {
        render({ entries: entriesOf(1), pageCount: 1 });

        expect(query('seating-plan-progress')).toBeNull();
    });

    it('should drop the width transition while the bar resets or is paused', () => {
        render({ entries: entriesOf(1), pageCount: 2, progress: 0 });

        expect(query('seating-plan-progress').nativeElement.classList).toContain('seating-plan-progress-instant');

        fixture.componentRef.setInput('progress', 0.5);
        fixture.detectChanges();
        expect(query('seating-plan-progress').nativeElement.classList).not.toContain('seating-plan-progress-instant');

        fixture.componentRef.setInput('paused', true);
        fixture.detectChanges();
        expect(query('seating-plan-progress').nativeElement.classList).toContain('seating-plan-progress-instant');
    });

    it('should hint at the first and last student of the next page by surname', () => {
        render({
            entries: entriesOf(2),
            pageCount: 2,
            nextPageEntries: [
                { label: 'Hoffmann, Anna', seat: '1, 1' },
                { label: 'Meyer, Ben', seat: '2, 2' },
                { label: 'Pohl, Clara', seat: '3, 3' },
            ],
        });

        expect(query('seating-plan-next-hint').nativeElement.textContent.trim()).toBe('Next: Hoffmann – Pohl');
    });

    it('should keep a non-name identifier unchanged in the next-page hint', () => {
        render({
            entries: entriesOf(2),
            pageCount: 2,
            identifier: 'REGISTRATION_NUMBER',
            nextPageEntries: [
                { label: '03700101', seat: '1, 1' },
                { label: '03700200', seat: '2, 2' },
            ],
        });

        expect(query('seating-plan-next-hint').nativeElement.textContent.trim()).toBe('Next: 03700101 – 03700200');
    });

    it('should show no next-page hint for a single page or an empty next page', () => {
        render({ entries: entriesOf(2), pageCount: 1 });

        expect(query('seating-plan-next-hint')).toBeNull();
    });

    it.each([
        ['NAME', 'artemisApp.examSupervision.seatingPlan.identifierName'],
        ['REGISTRATION_NUMBER', 'artemisApp.examSupervision.seatingPlan.identifierRegistrationNumber'],
        ['LOGIN', 'artemisApp.examSupervision.seatingPlan.identifierLogin'],
    ])('should label the columns with the %s identifier and keep the header free of it', (identifier, labelKey) => {
        render({ entries: entriesOf(1), identifier });

        const labels = [...fixture.nativeElement.querySelectorAll('.seating-plan-column-label')].map((element: HTMLElement) => element.textContent.trim());
        expect(labels).toEqual(Array(5).fill(labelKey));
        expect(fixture.nativeElement.querySelector('.seating-plan-header-subtitle').textContent.trim()).toBe('artemisApp.examSupervision.seatingPlan.title · MI HS 1');
    });

    it('should show the exam title before the room name once it is known', () => {
        render({ entries: entriesOf(1) });
        expect(query('seating-plan-title').nativeElement.textContent.trim()).toBe('Main hall');

        fixture.componentRef.setInput('examTitle', 'Endterm');
        fixture.detectChanges();
        expect(query('seating-plan-title').nativeElement.textContent.replace(/\s+/g, ' ').trim()).toBe('Endterm · Main hall');
    });

    it.each([
        ['NAME', 'artemisApp.examSupervision.projector.range.name', 'Last 0 – Last 4', 'artemisApp.examSupervision.projector.sortedBy.name'],
        [
            'REGISTRATION_NUMBER',
            'artemisApp.examSupervision.projector.range.registrationNumber',
            'Last 0, First 0 – Last 4, First 4',
            'artemisApp.examSupervision.projector.sortedBy.registrationNumber',
        ],
    ] as const)('should name the range of the page and the sort order for %s', (identifier, rangeLabel, range, sortNote) => {
        render({ entries: entriesOf(5), identifier, pageCount: 2 });

        const rangeBlock = query('seating-plan-range').nativeElement;
        expect(rangeBlock.querySelector('.seating-plan-range-label').textContent.trim()).toBe(rangeLabel);
        expect(rangeBlock.querySelector('.seating-plan-range-value').textContent.trim()).toBe(range);
        expect(query('seating-plan-sort-note').nativeElement.textContent.replace(/\s+/g, ' ').trim()).toBe(`${sortNote} · artemisApp.examSupervision.projector.turnsAutomatically`);
    });

    it('should not claim that a single page turns', () => {
        render({ entries: entriesOf(5), pageCount: 1 });

        expect(query('seating-plan-sort-note').nativeElement.textContent.trim()).toBe('artemisApp.examSupervision.projector.sortedBy.name');
    });

    it('should emit previous, next and pause from the controls', () => {
        render({ entries: entriesOf(1) });
        const previous = vi.fn();
        const next = vi.fn();
        const togglePause = vi.fn();
        fixture.componentInstance.previous.subscribe(previous);
        fixture.componentInstance.next.subscribe(next);
        fixture.componentInstance.togglePause.subscribe(togglePause);

        query('seating-plan-previous').nativeElement.click();
        query('seating-plan-next').nativeElement.click();
        query('seating-plan-pause').nativeElement.click();

        expect(previous).toHaveBeenCalledTimes(1);
        expect(next).toHaveBeenCalledTimes(1);
        expect(togglePause).toHaveBeenCalledTimes(1);
    });

    it('should disable the controls and show the banner when offline', () => {
        render({ entries: entriesOf(1), offline: true });

        expect(query('seating-plan-offline')).toBeTruthy();
        for (const testId of ['seating-plan-previous', 'seating-plan-pause', 'seating-plan-next']) {
            expect(query(testId).nativeElement.disabled).toBe(true);
        }
    });

    it('should keep the controls enabled while online', () => {
        render({ entries: entriesOf(1) });

        for (const testId of ['seating-plan-previous', 'seating-plan-pause', 'seating-plan-next']) {
            expect(query(testId).nativeElement.disabled).toBe(false);
        }
    });

    it('should follow the paused state with the pause button aria-pressed', () => {
        render({ entries: entriesOf(1), paused: false });
        expect(query('seating-plan-pause').nativeElement.getAttribute('aria-pressed')).toBe('false');

        fixture.componentRef.setInput('paused', true);
        fixture.detectChanges();

        expect(query('seating-plan-pause').nativeElement.getAttribute('aria-pressed')).toBe('true');
    });

    it('should render the empty state without a page counter, controls or back link', () => {
        render({ entries: [] });

        expect(query('seating-plan-empty')).toBeTruthy();
        expect(query('seating-plan-back')).toBeNull();
        expect(query('seating-plan-page')).toBeNull();
        expect(query('seating-plan-controls')).toBeNull();
        expect(queryAll('seating-plan-column')).toHaveLength(0);
    });

    it.each<[SeatingPlanDisplayError, string]>([
        ['loadError', 'The seating plan could not be loaded.'],
        ['forbidden', 'You no longer have access. Ask an instructor.'],
        ['roomNotFound', 'This room is not part of the exam.'],
    ])('should render the %s state with a back link and no plan', (error, message) => {
        render({ entries: entriesOf(1), error });

        expect(query('seating-plan-error').nativeElement.textContent).toContain(message);
        expect(query('seating-plan-back')).toBeTruthy();
        expect(query('seating-plan-page')).toBeNull();
        expect(query('seating-plan-controls')).toBeNull();
    });

    it('should render a dash for a missing label or seat and keep both rows', () => {
        const entries: ExamSupervisionSeatingPlanEntry[] = [{ seat: 'A1' }, { label: 'Doe, Jane' }];

        render({ entries });

        expect(queryAll('seating-plan-row')).toHaveLength(2);
        const identifiers = fixture.debugElement.queryAll(By.css('.seating-plan-identifier')).map((element) => element.nativeElement.textContent.trim());
        const seats = queryAll('seating-plan-seat').map((element) => element.nativeElement.textContent.trim());
        expect(identifiers).toEqual(['—', 'Doe, Jane']);
        expect(seats).toEqual(['A1', '—']);
    });
});

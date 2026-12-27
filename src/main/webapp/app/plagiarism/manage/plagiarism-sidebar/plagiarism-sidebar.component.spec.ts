import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockPipe } from 'ng-mocks';
import { PlagiarismComparison } from 'app/plagiarism/shared/entities/PlagiarismComparison';
import { PlagiarismSidebarComponent } from 'app/plagiarism/manage/plagiarism-sidebar/plagiarism-sidebar.component';

describe('Plagiarism Sidebar Component', () => {
    let comp: PlagiarismSidebarComponent;
    let fixture: ComponentFixture<PlagiarismSidebarComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [PlagiarismSidebarComponent, MockPipe(ArtemisTranslatePipe)],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(PlagiarismSidebarComponent);
        comp = fixture.componentInstance;

        comp.pageSize = 10;
    });

    it('displays the run details', () => {
        vi.spyOn(comp.showRunDetailsChange, 'emit');

        comp.displayRunDetails();
        expect(comp.showRunDetailsChange.emit).toHaveBeenCalledWith(true);
    });

    it('computes the number of pages with multiple comparisons', () => {
        const numberOfPages = comp.computeNumberOfPages(12);
        expect(numberOfPages).toBe(2);
    });

    it('computes the number of pages with 0 comparisons', () => {
        const numberOfPages = comp.computeNumberOfPages(0);
        expect(numberOfPages).toBe(0);
    });

    it('computes the number of pages with one comparison', () => {
        const numberOfPages = comp.computeNumberOfPages(1);
        expect(numberOfPages).toBe(1);
    });

    it('computes the number of pages with number of comparisons equal to page size', () => {
        const numberOfPages = comp.computeNumberOfPages(10);
        expect(numberOfPages).toBe(1);
    });

    it('computes the paged index', () => {
        comp.currentPage.set(2);
        const pagedIndex = comp.getPagedIndex(1);

        expect(pagedIndex).toBe(21);
    });

    it('pages left', () => {
        comp.currentPage.set(2);
        comp.handlePageLeft();

        expect(comp.currentPage()).toBe(1);
    });

    it('does not page left', () => {
        comp.currentPage.set(0);
        comp.handlePageLeft();

        expect(comp.currentPage()).toBe(0);
    });

    it('pages right', () => {
        comp.currentPage.set(2);
        comp.numberOfPages.set(3);
        comp.handlePageRight();

        expect(comp.currentPage()).toBe(2);
    });

    it('does not pages right', () => {
        comp.currentPage.set(3);
        comp.numberOfPages.set(3);
        comp.handlePageRight();

        expect(comp.currentPage()).toBe(3);
    });

    it('supports keyboard paging and removes disabled paging controls from the tab order', () => {
        const comparisons = Array.from({ length: 25 }, (_, index) => ({ id: index + 1, submissionA: {}, submissionB: {} }) as PlagiarismComparison);
        fixture.componentRef.setInput('comparisons', comparisons);
        fixture.detectChanges();
        comp.currentPage.set(1);
        fixture.detectChanges();

        const nextPage = fixture.nativeElement.querySelector('.plagiarism-paging-right') as HTMLElement;
        nextPage.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));

        expect(comp.currentPage()).toBe(2);
        fixture.detectChanges();
        expect(nextPage.getAttribute('aria-disabled')).toBe('true');
        expect(nextPage.tabIndex).toBe(-1);

        nextPage.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true, cancelable: true }));
        expect(comp.currentPage()).toBe(2);
    });

    it('should reset pagination on changes', () => {
        // submissionA/submissionB are populated so the rendered template (driven by detectChanges) can read studentLogin.
        const comparisons = Array.from({ length: 12 }, (_, index) => ({ id: index + 1, submissionA: {}, submissionB: {} }) as PlagiarismComparison);
        const pagedComparisons = comparisons.slice(0, 10);

        // The constructor effect resets paging whenever comparisons() changes (replaces the former ngOnChanges).
        fixture.componentRef.setInput('comparisons', comparisons);
        fixture.detectChanges();

        expect(comp.currentPage()).toBe(0);
        expect(comp.numberOfPages()).toBe(2);
        expect(comp.pagedComparisons()).toEqual(pagedComparisons);
    });

    describe('paging and filter hint', () => {
        const createComparisons = (count: number) => Array.from({ length: count }, (_, index) => ({ id: index + 1, submissionA: {}, submissionB: {} }) as PlagiarismComparison);

        const visibleIds = () => comp.pagedComparisons()!.map((comparison) => comparison.id);

        it('only shows the filter hint when the cases are filtered', () => {
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('.filter-disclaimer')).toBeNull();

            fixture.componentRef.setInput('casesFiltered', true);
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('.filter-disclaimer')).not.toBeNull();
        });

        it('shows the comparisons of the page it moves to', () => {
            fixture.componentRef.setInput('comparisons', createComparisons(25));
            fixture.detectChanges();

            comp.handlePageRight();

            expect(visibleIds()).toEqual([11, 12, 13, 14, 15, 16, 17, 18, 19, 20]);

            comp.handlePageRight();

            expect(visibleIds()).toEqual([21, 22, 23, 24, 25]);

            comp.handlePageLeft();

            expect(visibleIds()).toEqual([11, 12, 13, 14, 15, 16, 17, 18, 19, 20]);
        });

        it('returns to the first page when the comparisons change', () => {
            fixture.componentRef.setInput('comparisons', createComparisons(25));
            fixture.detectChanges();
            comp.handlePageRight();

            fixture.componentRef.setInput('comparisons', createComparisons(15));
            fixture.detectChanges();

            expect(comp.currentPage()).toBe(0);
            expect(visibleIds()).toEqual([1, 2, 3, 4, 5, 6, 7, 8, 9, 10]);
        });

        it('keeps a single empty page without comparisons', () => {
            fixture.componentRef.setInput('comparisons', createComparisons(5));
            fixture.detectChanges();

            fixture.componentRef.setInput('comparisons', undefined);
            fixture.detectChanges();

            expect(comp.numberOfPages()).toBe(1);
            expect(comp.pagedComparisons()).toBeUndefined();
        });
    });
});

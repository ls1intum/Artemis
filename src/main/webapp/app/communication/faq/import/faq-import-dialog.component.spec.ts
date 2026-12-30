import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { MockDirective, MockPipe } from 'ng-mocks';
import { Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { FaqImportDialogComponent } from './faq-import-dialog.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { FaqImportApi } from 'app/openapi/api/faq-import-api';
import { FaqImportCandidate } from 'app/openapi/model/faq-import-candidate';
import { FaqImportSearchResult } from 'app/openapi/model/faq-import-search-result';
import { FaqState } from 'app/openapi/model/faq-state';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

const first: FaqImportCandidate = {
    id: 10,
    questionTitle: 'Where are the slides?',
    questionAnswer: 'In the lecture.',
    faqState: FaqState.Accepted,
    courseId: 2,
    courseTitle: 'Previous course',
    courseSemester: 'WS25',
};
const second: FaqImportCandidate = {
    id: 20,
    questionTitle: 'When is the exam?',
    questionAnswer: 'In February.',
    faqState: FaqState.Proposed,
    courseId: 3,
    courseTitle: 'Parallel course',
};
const page = (faqs: FaqImportCandidate[], totalElements = 20): FaqImportSearchResult => ({ resultsOnPage: faqs, numberOfPages: 2, totalElements });

describe('FAQ import dialog', () => {
    let fixture: ComponentFixture<FaqImportDialogComponent>;
    let component: FaqImportDialogComponent;
    const faqImportApi = { searchForImport: vi.fn(), importSelected: vi.fn() };

    beforeEach(async () => {
        faqImportApi.searchForImport.mockReset().mockReturnValue(of(page([first])));
        faqImportApi.importSelected.mockReset().mockReturnValue(of([{ id: 31 }]));
        await TestBed.configureTestingModule({
            imports: [FaqImportDialogComponent],
            providers: [
                { provide: FaqImportApi, useValue: faqImportApi },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        })
            .overrideComponent(FaqImportDialogComponent, {
                remove: { imports: [MarkdownDirective, ArtemisTranslatePipe] },
                add: { imports: [MockDirective(MarkdownDirective), MockPipe(ArtemisTranslatePipe, (key: string) => key)] },
            })
            .compileComponents();
        fixture = TestBed.createComponent(FaqImportDialogComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('courseId', 42);
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.useRealTimers();
        fixture.destroy();
    });

    function checkbox(id: number): HTMLInputElement {
        return document.body.querySelector<HTMLInputElement>(`#faq-import-select-${id}`)!;
    }

    function select(id: number, checked = true): void {
        const input = checkbox(id);
        input.checked = checked;
        input.dispatchEvent(new Event('change', { bubbles: true }));
        fixture.detectChanges();
    }

    it('renders visible FAQs with their course, answer preview, and disabled import until selected', () => {
        expect(faqImportApi.searchForImport).toHaveBeenCalledExactlyOnceWith(42, '', 0);
        const row = document.body.querySelector('[data-testid="faq-import-row-10"]');
        expect(row?.textContent).toContain('Where are the slides?');
        expect(row?.textContent).toContain('Previous course');
        expect(row?.textContent).toContain('WS25');
        const preview = row?.querySelector<HTMLButtonElement>('[data-testid="faq-import-preview-10"] button');
        expect(document.body.querySelector('#faq-import-answer-10')).toBeNull();
        preview?.click();
        fixture.detectChanges();
        expect(document.body.querySelector('#faq-import-answer-10')).not.toBeNull();
        preview?.click();
        fixture.detectChanges();
        expect(document.body.querySelector('#faq-import-answer-10')).toBeNull();
        expect(document.body.querySelector<HTMLButtonElement>('[data-testid="faq-import-submit"] button')?.disabled).toBe(true);
        select(10);
        expect(document.body.querySelector<HTMLButtonElement>('[data-testid="faq-import-submit"] button')?.disabled).toBe(false);
    });

    it('keeps selections across pages and imports exactly the selected IDs', () => {
        select(10);
        faqImportApi.searchForImport.mockReturnValue(of(page([second])));
        component['loadPage'](1);
        fixture.detectChanges();
        select(20);
        faqImportApi.searchForImport.mockReturnValue(of(page([first])));
        component['loadPage'](0);
        fixture.detectChanges();
        expect(checkbox(10).checked).toBe(true);
        expect(component['selectedCount']()).toBe(2);
        const emitted = vi.fn();
        component.imported.subscribe(emitted);
        component['importSelected']();
        expect(faqImportApi.importSelected).toHaveBeenCalledExactlyOnceWith(42, { faqIds: [10, 20] });
        expect(emitted).toHaveBeenCalledExactlyOnceWith(1);
        expect(component.visible()).toBe(false);
    });

    it('selects and deselects the displayed page without clearing other pages', () => {
        select(10);
        faqImportApi.searchForImport.mockReturnValue(of(page([second])));
        component['loadPage'](1);
        component['togglePage'](true);
        expect(component['selectedCount']()).toBe(2);
        expect(component['allOnPageSelected']()).toBe(true);
        component['togglePage'](false);
        expect([...component['selectedIds']()]).toEqual([10]);
        component['clearSelection']();
        expect(component['selectedCount']()).toBe(0);
    });

    it('shows a partial select-all state and can deselect an individual FAQ', () => {
        faqImportApi.searchForImport.mockReturnValue(of(page([first, second])));
        component['loadPage'](0);
        fixture.detectChanges();
        select(10);
        expect(component['someOnPageSelected']()).toBe(true);
        select(10, false);
        expect(component['someOnPageSelected']()).toBe(false);
        expect(component['selectedCount']()).toBe(0);
    });

    it('debounces search, resets pagination, and preserves selection', () => {
        vi.useFakeTimers();
        select(10);
        component['loadPage'](1);
        component['changeSearch'](' exam ');
        component['changeSearch'](' exam dates ');
        vi.advanceTimersByTime(299);
        expect(faqImportApi.searchForImport).toHaveBeenCalledTimes(2);
        vi.advanceTimersByTime(1);
        expect(faqImportApi.searchForImport).toHaveBeenLastCalledWith(42, 'exam dates', 0);
        expect(component['selectedCount']()).toBe(1);
    });

    it('cancels older searches and ignores stale results', () => {
        vi.useFakeTimers();
        const older = new Subject<FaqImportSearchResult>();
        faqImportApi.searchForImport.mockReturnValue(older);
        component['loadPage'](1);
        component['changeSearch']('exam');
        older.next(page([second]));
        expect(component['faqs']()).toEqual([]);
        faqImportApi.searchForImport.mockReturnValue(of(page([first])));
        vi.advanceTimersByTime(300);
        expect(component['faqs']()).toEqual([first]);
    });

    it('shows an empty state and recovers from a failed search', () => {
        faqImportApi.searchForImport.mockReturnValue(throwError(() => new Error('Search failed')));
        component['loadPage'](0);
        fixture.detectChanges();
        expect(document.body.querySelector('[role="alert"]')).not.toBeNull();
        expect(component['loading']()).toBe(false);
        faqImportApi.searchForImport.mockReturnValue(of(page([], 0)));
        component['loadPage'](0);
        fixture.detectChanges();
        expect(document.body.querySelector('tumaet-ui-empty-state')).not.toBeNull();
        expect(component['searchFailed']()).toBe(false);
    });

    it('preserves the selection after import failure and allows retry', () => {
        select(10);
        faqImportApi.importSelected.mockReturnValueOnce(throwError(() => new Error('Access changed')));
        component['importSelected']();
        fixture.detectChanges();
        expect(component.visible()).toBe(true);
        expect(component['selectedCount']()).toBe(1);
        expect(document.body.querySelector('[data-testid="faq-import-error"]')).not.toBeNull();
        component['importSelected']();
        expect(component.visible()).toBe(false);
    });

    it('prevents empty and concurrent import requests', () => {
        component['importSelected']();
        expect(faqImportApi.importSelected).not.toHaveBeenCalled();
        select(10);
        faqImportApi.importSelected.mockReturnValue(new Subject());
        component['importSelected']();
        component['importSelected']();
        fixture.detectChanges();
        expect(faqImportApi.importSelected).toHaveBeenCalledTimes(1);
        expect(checkbox(10).disabled).toBe(true);
    });
    it('reports zero imported FAQs when the server returns no copies', () => {
        select(10);
        faqImportApi.importSelected.mockReturnValue(of([]));
        const emitted = vi.fn();
        component.imported.subscribe(emitted);
        component['importSelected']();
        expect(emitted).toHaveBeenCalledExactlyOnceWith(0);
        expect(component.visible()).toBe(false);
    });
});

describe('FAQ import dialog with the generated client', () => {
    const importUrl = '/api/communication/courses/42/faqs';

    function searchRequest(httpMock: HttpTestingController) {
        const request = httpMock.expectOne((req) => req.method === 'GET' && req.urlWithParams.startsWith(`${importUrl}/for-import?`));
        return { request, query: new URL(request.request.urlWithParams, 'http://localhost').searchParams };
    }

    it('sends the search text and page, shows the page of the answer and reports the copies of an import', () => {
        TestBed.configureTestingModule({
            imports: [FaqImportDialogComponent],
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: TranslateService, useClass: MockTranslateService }],
        }).overrideComponent(FaqImportDialogComponent, {
            remove: { imports: [MarkdownDirective, ArtemisTranslatePipe] },
            add: { imports: [MockDirective(MarkdownDirective), MockPipe(ArtemisTranslatePipe, (key: string) => key)] },
        });
        const fixture = TestBed.createComponent(FaqImportDialogComponent);
        const component = fixture.componentInstance;
        const httpMock = TestBed.inject(HttpTestingController);
        fixture.componentRef.setInput('courseId', 42);
        fixture.detectChanges();

        const firstSearch = searchRequest(httpMock);
        expect([...firstSearch.query.entries()]).toEqual([
            ['searchTerm', ''],
            ['page', '0'],
        ]);
        firstSearch.request.flush({ numberOfPages: 0, totalElements: 0 } satisfies FaqImportSearchResult);
        expect(component['faqs']()).toEqual([]);

        component['searchTerm'].set('C++ & "50%" / ä?');
        component['loadPage'](2);
        const secondSearch = searchRequest(httpMock);
        expect(secondSearch.query.get('searchTerm')).toBe('C++ & "50%" / ä?');
        expect(secondSearch.query.get('page')).toBe('2');
        secondSearch.request.flush({ resultsOnPage: [second], numberOfPages: 3, totalElements: 21 } satisfies FaqImportSearchResult);
        fixture.detectChanges();
        expect(document.body.querySelector('[data-testid="faq-import-row-20"]')).not.toBeNull();
        const paginator = fixture.debugElement.query(By.directive(TumAetUiPaginatorComponent)).componentInstance as TumAetUiPaginatorComponent;
        expect(paginator.totalRecords()).toBe(21);

        const imported = vi.fn();
        component.imported.subscribe(imported);
        component['toggleFaq'](20, true);
        component['toggleFaq'](10, true);
        component['importSelected']();
        const request = httpMock.expectOne({ method: 'POST', url: `${importUrl}/import` });
        expect(request.request.body).toEqual({ faqIds: [20, 10] });
        const copy = { questionTitle: 'Copy', faqState: FaqState.Accepted };
        request.flush(
            [
                { id: 31, ...copy },
                { id: 32, ...copy },
            ],
            { status: 201, statusText: 'Created' },
        );
        expect(imported).toHaveBeenCalledExactlyOnceWith(2);
        expect(component.visible()).toBe(false);
        httpMock.verify();
        fixture.destroy();
    });
});

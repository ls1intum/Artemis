import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HTTP_INTERCEPTORS, HttpErrorResponse, provideHttpClient, withInterceptorsFromDi } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { MockComponent, MockProvider } from 'ng-mocks';
import { NEVER, Subject, of, throwError } from 'rxjs';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FaqService } from 'app/communication/faq/faq.service';
import { Faq } from 'app/communication/shared/entities/faq.model';
import { FaqApi } from 'app/openapi/api/faq-api';
import { FaqState } from 'app/openapi/model/faq-state';

import { FaqComponent } from 'app/communication/faq/faq.component';
import { NotificationInterceptor } from 'app/core/interceptor/notification.interceptor';
import { AlertService } from 'app/foundation/service/alert.service';
import { SortService } from 'app/foundation/service/sort.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { AccountService } from 'app/core/auth/account.service';
import { CustomExerciseCategoryBadgeComponent } from 'app/exercise/exercise-categories/custom-exercise-category-badge/custom-exercise-category-badge.component';
import { FaqCategory } from 'app/communication/shared/entities/faq-category.model';
import { CourseTitleBarService } from 'app/course/shared/services/course-title-bar.service';
import { MockRouterLinkDirective } from 'test/helpers/mocks/directive/mock-router-link.directive';
import enFaq from '../../../i18n/en/faq.json';
import deFaq from '../../../i18n/de/faq.json';

function createFaq(id: number, category: string, color: string): Faq {
    const faq = new Faq();
    faq.id = id;
    faq.questionTitle = 'questionTitle';
    faq.questionAnswer = 'questionAnswer';
    faq.categories = [new FaqCategory(category, color)];
    faq.faqState = FaqState.Proposed;
    return faq;
}

describe('FaqComponent', () => {
    let faqComponentFixture: ComponentFixture<FaqComponent>;
    let faqComponent: FaqComponent;

    let faqService: FaqService;
    let faqApi: FaqApi;
    let alertServiceStub: ReturnType<typeof vi.spyOn>;
    let alertService: AlertService;
    let sortService: SortService;

    let faq1: Faq;
    let faq2: Faq;
    let faq3: Faq;

    let courseId: number;

    afterEach(() => {
        vi.restoreAllMocks();
    });

    beforeEach(() => {
        // In beforeEach:
        faq1 = createFaq(1, 'category1', '#94a11c');
        faq2 = createFaq(2, 'category2', '#0ab84f');
        faq3 = createFaq(3, 'category3', '#0ab84f');

        courseId = 1;

        TestBed.configureTestingModule({
            imports: [FaqComponent, MockRouterLinkDirective, MockComponent(CustomExerciseCategoryBadgeComponent)],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: Router, useClass: MockRouter },
                { provide: AccountService, useClass: MockAccountService },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        data: of({ course: { id: 1 } }),
                        snapshot: {
                            paramMap: convertToParamMap({
                                courseId: '1',
                            }),
                        },
                    },
                },

                MockProvider(FaqService, {
                    findAllForManagement: vi.fn(() => of([faq1, faq2, faq3])),
                    findAllByCourseId: () => of([faq1, faq2, faq3]),
                    applyFilters: () => {
                        return [faq2, faq3];
                    },
                    hasSearchTokens: () => {
                        return true;
                    },
                }),
                MockProvider(FaqApi, {
                    deleteFaq: () => of(undefined),
                    getFaqCategoriesForCourse: () => of([]),
                    getFaqCategoriesForManagement: () => of([]),
                }),
                provideHttpClient(),
            ],
        });

        faqComponentFixture = TestBed.createComponent(FaqComponent);
        faqComponent = faqComponentFixture.componentInstance;

        faqService = TestBed.inject(FaqService);
        faqApi = TestBed.inject(FaqApi);
        alertService = TestBed.inject(AlertService);
        sortService = TestBed.inject(SortService);
    });

    it.each([true, false])('chooses the FAQ audience from known course membership: staff=%s', (staff) => {
        vi.spyOn(TestBed.inject(AccountService), 'isAtLeastTutorInCourse').mockReturnValue(staff);
        const student = vi.spyOn(faqService, 'findAllByCourseId');
        const management = vi.spyOn(faqService, 'findAllForManagement').mockReturnValue(of([faq1]));
        faqComponent.ngOnInit();
        expect(staff ? management : student).toHaveBeenCalledExactlyOnceWith(courseId);
        expect(staff ? student : management).not.toHaveBeenCalled();
    });

    it('should fetch faqs when initialized', () => {
        const findAllSpy = vi.spyOn(faqService, 'findAllForManagement');

        faqComponentFixture.detectChanges();
        expect(findAllSpy).toHaveBeenCalledExactlyOnceWith(1);
        expect(faqComponent.faqs).toHaveLength(3);
        expect(faqComponent.faqs).toEqual([faq1, faq2, faq3]);
    });

    it('should catch error if loading fails', () => {
        const error = { status: 404 };
        const findSpy = vi.spyOn(faqService, 'findAllForManagement').mockReturnValue(throwError(() => new HttpErrorResponse(error)));
        faqComponentFixture.detectChanges();
        expect(findSpy).toHaveBeenCalled();
        expect(faqComponent.faqs).toBeUndefined();
    });

    it('should delete faq', () => {
        const deleteSpy = vi.spyOn(faqApi, 'deleteFaq');
        faqComponentFixture.detectChanges();
        faqComponent.deleteFaq(courseId, faq1.id!);
        expect(deleteSpy).toHaveBeenCalledExactlyOnceWith(courseId, faq1.id!);
        expect(faqComponent.faqs).toHaveLength(2);
        expect(faqComponent.faqs).not.toContain(faq1);
        expect(faqComponent.faqs).toEqual(faqComponent.filteredFaqs());
    });

    it('should not delete faq on error', () => {
        const error = { status: 404 };
        const deleteSpy = vi.spyOn(faqApi, 'deleteFaq').mockReturnValue(throwError(() => new HttpErrorResponse(error)));
        faqComponentFixture.detectChanges();
        faqComponent.deleteFaq(courseId, faq1.id!);
        expect(deleteSpy).toHaveBeenCalledExactlyOnceWith(courseId, faq1.id!);
        expect(faqComponent.faqs).toHaveLength(3);
        expect(faqComponent.faqs).toContain(faq1);
    });

    it('should toggle filter correctly', () => {
        const toggleFilterSpy = vi.spyOn(faqService, 'toggleFilter');
        faqComponentFixture.detectChanges();
        faqComponent.toggleFilters('category2');
        expect(toggleFilterSpy).toHaveBeenCalledOnce();
        expect(faqComponent.filteredFaqs()).toHaveLength(2);
        expect(faqComponent.filteredFaqs()).not.toContain(faq1);
        expect(faqComponent.filteredFaqs()).toEqual([faq2, faq3]);
    });

    it('should refresh the filtered faqs immediately after deletion', () => {
        vi.spyOn(faqApi, 'getFaqCategoriesForManagement').mockReturnValue(NEVER);
        faqComponentFixture.detectChanges();
        faqComponent.filteredFaqs.set([faq1, faq2, faq3]);

        faqComponent.deleteFaq(courseId, faq1.id!);

        expect(faqComponent.filteredFaqs()).toEqual([faq2, faq3]);
    });

    it('should catch error if no categories are found', () => {
        alertServiceStub = vi.spyOn(alertService, 'error');
        const error = { status: 404 };
        vi.spyOn(faqApi, 'getFaqCategoriesForManagement').mockReturnValue(throwError(() => new HttpErrorResponse(error)));
        faqComponentFixture.detectChanges();
        expect(alertServiceStub).toHaveBeenCalledOnce();
    });

    it('should search through already filtered array', () => {
        const searchSpy = vi.spyOn(faqService, 'hasSearchTokens');
        const applyFilterSpy = vi.spyOn(faqService, 'applyFilters');
        faqComponent.setSearchValue('questionTitle');
        faqComponent.refreshFaqList(faqComponent.searchInput.getValue());
        expect(applyFilterSpy).toHaveBeenCalledOnce();
        expect(searchSpy).toHaveBeenCalledTimes(2);
        expect(searchSpy).toHaveBeenCalledWith(faq2, 'questionTitle');
        expect(searchSpy).toHaveBeenCalledWith(faq3, 'questionTitle');
        expect(faqComponent.filteredFaqs()).toHaveLength(2);
        expect(faqComponent.filteredFaqs()).not.toContain(faq1);
        expect(faqComponent.filteredFaqs()).toEqual([faq2, faq3]);
    });

    it('should call sortService when sortRows is called', () => {
        vi.spyOn(sortService, 'sortByProperty').mockReturnValue([]);
        faqComponent.sortRows();
        expect(sortService.sortByProperty).toHaveBeenCalledOnce();
    });

    it('should apply the column header sort and re-sort the filtered faqs', () => {
        const sortSpy = vi.spyOn(sortService, 'sortByProperty').mockImplementation((array) => array);

        faqComponent.onSort({ field: 'questionTitle', order: 1 });

        expect(faqComponent.predicate()).toBe('questionTitle');
        expect(faqComponent.ascending()).toBe(true);
        expect(sortSpy).toHaveBeenCalledWith(faqComponent.filteredFaqs(), 'questionTitle', true);

        faqComponent.onSort({ field: 'faqState', order: -1 });

        expect(faqComponent.predicate()).toBe('faqState');
        expect(faqComponent.ascending()).toBe(false);
        expect(sortSpy).toHaveBeenLastCalledWith(faqComponent.filteredFaqs(), 'faqState', false);
    });

    it('should reject faq properly', () => {
        vi.spyOn(faqService, 'update').mockReturnValue(of(faq1));
        faqComponentFixture.detectChanges();
        faqComponent.rejectFaq(courseId, faq1);
        expect(faqService.update).toHaveBeenCalledExactlyOnceWith(
            courseId,
            expect.objectContaining({
                id: faq1.id,
                faqState: FaqState.Rejected,
                questionTitle: faq1.questionTitle,
                questionAnswer: faq1.questionAnswer,
                categories: faq1.categories,
            }),
        );
        expect(faq1.faqState).toEqual(FaqState.Rejected);
    });

    it('should not change status if rejection fails', () => {
        const error = { status: 500 };
        vi.spyOn(faqService, 'update').mockReturnValue(throwError(() => new HttpErrorResponse(error)));
        faqComponentFixture.detectChanges();
        faqComponent.rejectFaq(courseId, faq1);
        expect(faqService.update).toHaveBeenCalledExactlyOnceWith(
            courseId,
            expect.objectContaining({ id: faq1.id, faqState: FaqState.Rejected, questionTitle: faq1.questionTitle }),
        );
        expect(faq1.faqState).toEqual(FaqState.Proposed);
    });

    it('should accepts proposed faq properly', () => {
        vi.spyOn(faqService, 'update').mockReturnValue(of(faq1));
        faqComponentFixture.detectChanges();
        faqComponent.acceptProposedFaq(courseId, faq1);
        expect(faqService.update).toHaveBeenCalledExactlyOnceWith(
            courseId,
            expect.objectContaining({
                id: faq1.id,
                faqState: FaqState.Accepted,
                questionTitle: faq1.questionTitle,
                questionAnswer: faq1.questionAnswer,
                categories: faq1.categories,
            }),
        );
        expect(faq1.faqState).toEqual(FaqState.Accepted);
    });

    it('should not change status if acceptance fails', () => {
        const error = { status: 500 };
        vi.spyOn(faqService, 'update').mockReturnValue(throwError(() => new HttpErrorResponse(error)));
        faqComponentFixture.detectChanges();
        faqComponent.acceptProposedFaq(courseId, faq1);
        expect(faqService.update).toHaveBeenCalledExactlyOnceWith(
            courseId,
            expect.objectContaining({ id: faq1.id, faqState: FaqState.Accepted, questionTitle: faq1.questionTitle }),
        );
        expect(faq1.faqState).toEqual(FaqState.Proposed);
    });

    it('offers the FAQ for acceptance again when the server refuses the change', async () => {
        const response = new Subject<Faq>();
        vi.spyOn(faqService, 'update').mockReturnValue(response);
        const dialogError = vi.fn();
        faqComponent.dialogError$.subscribe(dialogError);
        faqComponentFixture.detectChanges();
        faqComponent.isAtLeastInstructor.set(true);
        await faqComponentFixture.whenStable();
        const acceptButton = () => faqComponentFixture.nativeElement.querySelector('#faq-2 [aria-label="artemisApp.faq.home.accept"]') as HTMLButtonElement | null;

        acceptButton()!.click();
        await faqComponentFixture.whenStable();
        expect(acceptButton()).toBeNull();

        response.error(new HttpErrorResponse({ status: 400, error: { fieldErrors: [{ objectName: 'updateFaq', field: 'questionAnswer', message: 'NotBlank' }] } }));
        await faqComponentFixture.whenStable();
        expect(acceptButton()).not.toBeNull();
        // The technical HTTP text belongs neither into the page nor into the delete dialog.
        expect(dialogError).not.toHaveBeenCalled();
    });

    it('reports a refused change that the global error alert leaves out', () => {
        vi.spyOn(faqService, 'update').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
        alertServiceStub = vi.spyOn(alertService, 'error');
        faqComponentFixture.detectChanges();
        faqComponent.acceptProposedFaq(courseId, faq1);
        expect(alertServiceStub).toHaveBeenCalledExactlyOnceWith('error.http.404');
    });

    // The alert for a refused request looks up the field as artemisApp.<DTO name without its suffix>.<field>.
    it.each([
        { language: 'en', translations: enFaq.artemisApp },
        { language: 'de', translations: deFaq.artemisApp },
    ])('has a name for each text field the server can refuse in $language', ({ translations }) => {
        for (const fields of [translations.createFaq, translations.updateFaq]) {
            expect(fields.questionTitle).toBeTruthy();
            expect(fields.questionAnswer).toBeTruthy();
        }
    });

    it('reloads FAQs and categories after import', () => {
        faqComponentFixture.detectChanges();
        const faqsSpy = vi.spyOn(faqService, 'findAllForManagement').mockClear();
        const categoriesSpy = vi.spyOn(faqApi, 'getFaqCategoriesForManagement');
        faqComponent.onFaqsImported(2);
        expect(faqsSpy).toHaveBeenCalledExactlyOnceWith(1);
        expect(categoriesSpy).toHaveBeenCalledExactlyOnceWith(1, undefined);
        expect(faqComponent.faqs).toHaveLength(3);
    });

    it.each([true, false])('preserves the active search after import when FAQs reload first: %s', (faqsFirst) => {
        faqComponentFixture.detectChanges();
        faq2.questionTitle = 'matching question';
        faq3.questionTitle = 'unrelated question';
        vi.spyOn(faqService, 'hasSearchTokens').mockImplementation(FaqService.prototype.hasSearchTokens);
        faqComponent.setSearchValue('matching');
        faqComponent.refreshFaqList('matching');
        expect(faqComponent.filteredFaqs()).toEqual([faq2]);
        const faqsResponse = new Subject<Faq[]>();
        const categoriesResponse = new Subject<string[]>();
        vi.spyOn(faqService, 'findAllForManagement').mockReturnValue(faqsResponse);
        vi.spyOn(faqApi, 'getFaqCategoriesForManagement').mockReturnValue(categoriesResponse);

        faqComponent.onFaqsImported(1);
        const reloadFaqs = () => faqsResponse.next([faq1, faq2, faq3]);
        const reloadCategories = () => categoriesResponse.next([]);
        (faqsFirst ? reloadFaqs : reloadCategories)();
        expect(faqComponent.filteredFaqs()).toEqual([faq2]);
        (faqsFirst ? reloadCategories : reloadFaqs)();
        expect(faqComponent.filteredFaqs()).toEqual([faq2]);
        expect(faqComponent.searchInput.getValue()).toBe('matching');
        faqsResponse.complete();
        categoriesResponse.complete();
    });

    it('keeps the edit and delete actions of an FAQ row inline in one group', () => {
        faqComponentFixture.detectChanges();
        faqComponent.isAtLeastInstructor.set(true);
        faqComponentFixture.detectChanges();

        const row = faqComponentFixture.nativeElement.querySelector('#faq-2') as HTMLElement;
        const actions = row.querySelector('[data-testid="faq-row-actions"]') as HTMLElement;
        const edit = actions.querySelector('a[tumAetUiButton]') as HTMLElement;
        const deleteButton = actions.querySelector('#delete-faq-2') as HTMLElement;

        expect(edit).not.toBeNull();
        expect(deleteButton).not.toBeNull();
        // Both buttons are direct children of the same wrapping row, so they share a line when there is room.
        expect(edit.parentElement).toBe(actions);
        expect(deleteButton.parentElement).toBe(actions);
        expect(actions.classList).toContain('flex-wrap');
        expect(actions.querySelector('.flex-col')).toBeNull();
    });

    it('has no empty actions column when a tutor can act on none of the FAQs', () => {
        faqComponentFixture.detectChanges();
        faqComponent.isAtLeastInstructor.set(false);
        const accepted = createFaq(4, 'category4', '#0ab84f');
        accepted.faqState = FaqState.Accepted;
        faqComponent['allFaqs'].set([accepted]);
        faqComponent.filteredFaqs.set([accepted]);
        faqComponentFixture.detectChanges();

        const element = faqComponentFixture.nativeElement as HTMLElement;
        expect(element.querySelectorAll('thead th')).toHaveLength(5);
        expect(element.querySelectorAll('#faq-4 td')).toHaveLength(5);
        expect(element.querySelector('[data-testid="faq-row-actions"]')).toBeNull();

        faqComponent['allFaqs'].set([accepted, faq1]);
        faqComponent.filteredFaqs.set([accepted, faq1]);
        faqComponentFixture.detectChanges();
        expect(element.querySelectorAll('thead th')).toHaveLength(6);

        faqComponent['allFaqs'].set([accepted]);
        faqComponent.filteredFaqs.set([accepted]);
        faqComponent.isAtLeastInstructor.set(true);
        faqComponentFixture.detectChanges();
        expect(element.querySelectorAll('thead th')).toHaveLength(6);
    });

    it('keeps the actions column while a search shows only FAQs without an action', () => {
        faqComponentFixture.detectChanges();
        faqComponent.isAtLeastInstructor.set(false);
        const accepted = createFaq(4, 'category4', '#0ab84f');
        accepted.faqState = FaqState.Accepted;
        faqComponent['allFaqs'].set([accepted, faq1]);
        faqComponent.filteredFaqs.set([accepted]);
        faqComponentFixture.detectChanges();

        const element = faqComponentFixture.nativeElement as HTMLElement;
        expect(element.querySelectorAll('thead th')).toHaveLength(6);
        expect(element.querySelector('thead th:last-child .sr-only')).not.toBeNull();
    });

    it('lists the categories in a popover that is only available when categories exist', () => {
        faqComponentFixture.detectChanges();
        faqComponent.existingCategories.set([new FaqCategory('category1', '#94a11c'), new FaqCategory('category2', '#0ab84f')]);
        faqComponent.hasCategories.set(false);
        faqComponentFixture.detectChanges();
        const view = TestBed.inject(CourseTitleBarService).actionsTemplate()!.createEmbeddedView({});
        view.detectChanges();
        const trigger = (view.rootNodes[0] as HTMLElement).querySelector('#filter-dropdown-button') as HTMLButtonElement;
        expect(trigger.disabled).toBe(true);

        faqComponent.hasCategories.set(true);
        faqComponentFixture.detectChanges();
        view.detectChanges();
        expect(trigger.disabled).toBe(false);
        const toggleFilters = vi.spyOn(faqComponent, 'toggleFilters').mockImplementation(() => {});
        trigger.click();
        view.detectChanges();

        const checkboxes = document.querySelectorAll<HTMLInputElement>('.cdk-overlay-container input[type="checkbox"]');
        expect(Array.from(checkboxes).map((checkbox) => checkbox.id)).toEqual(['category-category1', 'category-category2']);
        checkboxes[1].click();
        expect(toggleFilters).toHaveBeenCalledExactlyOnceWith('category2');
        view.destroy();
        document.querySelectorAll('.cdk-overlay-container').forEach((element) => element.remove());
    });

    it('offers FAQ import to instructors and hides it from tutors', () => {
        faqComponentFixture.detectChanges();
        faqComponent.isAtLeastInstructor.set(true);
        faqComponentFixture.detectChanges();
        const view = TestBed.inject(CourseTitleBarService).actionsTemplate()!.createEmbeddedView({});
        view.detectChanges();
        const actions = view.rootNodes[0] as HTMLElement;
        expect(actions.querySelector('[data-testid="import-faqs"]')).not.toBeNull();
        faqComponent.isAtLeastInstructor.set(false);
        faqComponentFixture.detectChanges();
        view.detectChanges();
        expect(actions.querySelector('[data-testid="import-faqs"]')).toBeNull();
        view.destroy();
    });
});

describe('FaqComponent with the generated client', () => {
    it('deletes the FAQ of the course and shows the deletion alert of the server', () => {
        TestBed.configureTestingModule({
            imports: [FaqComponent],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ActivatedRoute, useValue: { data: NEVER, snapshot: { paramMap: convertToParamMap({ courseId: '1' }) } } },
                MockProvider(AlertService),
                provideHttpClient(withInterceptorsFromDi()),
                provideHttpClientTesting(),
                { provide: HTTP_INTERCEPTORS, useClass: NotificationInterceptor, multi: true },
            ],
        });
        const component = TestBed.createComponent(FaqComponent).componentInstance;
        const httpMock = TestBed.inject(HttpTestingController);
        const success = vi.spyOn(TestBed.inject(AlertService), 'success');

        component.deleteFaq(1, 7);
        httpMock
            .expectOne({ method: 'DELETE', url: '/api/communication/courses/1/faqs/7' })
            .flush(null, { headers: { 'X-artemisApp-alert': 'artemisApp.faq.deleted', 'X-artemisApp-params': '7' } });

        expect(success).toHaveBeenCalledExactlyOnceWith('artemisApp.faq.deleted', { param: '7' });
        httpMock.verify();
    });
});

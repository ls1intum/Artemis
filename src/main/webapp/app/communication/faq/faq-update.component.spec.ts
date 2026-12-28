import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { MockComponent, MockDirective, MockProvider } from 'ng-mocks';
import { of, throwError } from 'rxjs';
import { MockRouterLinkDirective } from 'test/helpers/mocks/directive/mock-router-link.directive';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FaqUpdateComponent } from 'app/communication/faq/faq-update.component';
import { FaqService } from 'app/communication/faq/faq.service';
import { CourseTitleBarComponent } from 'app/course/shared/course-title-bar/course-title-bar.component';
import { CourseTitleBarService } from 'app/course/shared/services/course-title-bar.service';
import { Faq } from 'app/communication/shared/entities/faq.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockResizeObserver } from 'test/helpers/mocks/service/mock-resize-observer';
import { MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { FaqCategory } from 'app/communication/shared/entities/faq-category.model';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { FaqConsistencyComponent } from './faq-consistency.component';
import { RewriteAction } from 'app/hyperion/editor/artemis-intelligence/rewrite.action';
import { ModuleFeature } from 'app/app.constants';

describe('FaqUpdateComponent', () => {
    let faqUpdateComponentFixture: ComponentFixture<FaqUpdateComponent>;
    let faqUpdateComponent: FaqUpdateComponent;
    let faqService: FaqService;
    let profileService: ProfileService;
    let activatedRoute: ActivatedRoute;
    let router: Router;
    let faq1: Faq;
    let courseId: number;

    let alertServiceStub: ReturnType<typeof vi.spyOn>;
    let alertService: AlertService;

    const answerEditor = () => faqUpdateComponentFixture.debugElement.query(By.css('#field_description')).componentInstance as MarkdownEditorMonacoComponent;

    beforeEach(() => {
        vi.useFakeTimers();
    });

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    beforeEach(() => {
        faq1 = new Faq();
        faq1.id = 1;
        faq1.questionTitle = 'questionTitle';
        faq1.questionAnswer = 'questionAnswer';
        faq1.categories = [new FaqCategory('category1', '#94a11c')];
        courseId = 1;
        const mockProfileInfo = {
            activeModuleFeatures: ['hyperion'] as ModuleFeature[],
        };
        TestBed.configureTestingModule({
            imports: [
                FaIconComponent,
                FaqUpdateComponent,
                MockComponent(MarkdownEditorMonacoComponent),
                MockDirective(MarkdownDirective),
                MockRouterLinkDirective,
                MockComponent(FaqConsistencyComponent),
            ],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: Router, useClass: MockRouter },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        parent: {
                            data: of({ course: { id: 1 } }),
                        },
                        snapshot: {
                            paramMap: convertToParamMap({
                                courseId: '1',
                            }),
                        },
                    },
                },
                MockProvider(FaqService, {
                    findForManagement: () => {
                        return of(
                            new HttpResponse({
                                body: faq1,
                                status: 200,
                            }),
                        );
                    },
                    findAllCategoriesForManagement: () => {
                        return of(
                            new HttpResponse({
                                body: [],
                                status: 200,
                            }),
                        );
                    },
                }),

                MockProvider(ProfileService, {
                    // The mock must return a boolean to match the service method signature
                    isModuleFeatureActive: (feature: ModuleFeature) => mockProfileInfo.activeModuleFeatures.includes(feature),
                }),
                { provide: AccountService, useClass: MockAccountService },
                MockProvider(AlertService),
                provideHttpClient(),
            ],
        });

        global.ResizeObserver = MockResizeObserver as unknown as typeof ResizeObserver;

        faqUpdateComponentFixture = TestBed.createComponent(FaqUpdateComponent);
        faqUpdateComponent = faqUpdateComponentFixture.componentInstance;

        faqService = TestBed.inject(FaqService);
        profileService = TestBed.inject(ProfileService);
        alertService = TestBed.inject(AlertService);

        router = TestBed.inject(Router);
        activatedRoute = TestBed.inject(ActivatedRoute);
        faqUpdateComponentFixture.detectChanges();
    });

    it('reloads newly proposed FAQ using management detail', () => {
        const management = vi.spyOn(faqService, 'findForManagement');
        const student = vi.spyOn(faqService, 'find');
        faqUpdateComponent.faq = new Faq();
        faqUpdateComponent['onSaveSuccess'](faq1);
        expect(management).toHaveBeenCalledExactlyOnceWith(faqUpdateComponent.courseId, faq1.id);
        expect(student).not.toHaveBeenCalled();
    });

    it('should create faq', () => {
        faqUpdateComponent.faq = { questionTitle: 'test1' } as Faq;
        faqUpdateComponent.isAtLeastInstructor.set(true);
        const createSpy = vi.spyOn(faqService, 'create').mockReturnValue(
            of(
                new HttpResponse({
                    body: {
                        id: 3,
                        questionTitle: 'test1',
                        course: {
                            id: 1,
                        },
                    } as Faq,
                }),
            ),
        );

        faqUpdateComponent.save();
        vi.advanceTimersByTime(0);

        expect(createSpy).toHaveBeenCalledExactlyOnceWith(courseId, { questionTitle: 'test1', faqState: 'ACCEPTED' });
        expect(faqUpdateComponent.isSaving()).toBe(false);
    });

    it('should propose faq', () => {
        faqUpdateComponent.faq = { questionTitle: 'test1' } as Faq;
        faqUpdateComponent.isAtLeastInstructor.set(false);
        const createSpy = vi.spyOn(faqService, 'create').mockReturnValue(
            of(
                new HttpResponse({
                    body: {
                        id: 3,
                        questionTitle: 'test1',
                        course: {
                            id: 1,
                        },
                    } as Faq,
                }),
            ),
        );

        faqUpdateComponent.save();
        vi.advanceTimersByTime(0);

        expect(createSpy).toHaveBeenCalledExactlyOnceWith(courseId, { questionTitle: 'test1', faqState: 'PROPOSED' });
        expect(faqUpdateComponent.isSaving()).toBe(false);
    });

    it('should edit a faq', () => {
        activatedRoute.parent!.data = of({ course: { id: 1 }, faq: { id: 6 } });
        faqUpdateComponent.isAtLeastInstructor.set(true);
        faqUpdateComponent.faq = { id: 6, questionTitle: 'test1Updated' } as Faq;

        const updateSpy = vi.spyOn(faqService, 'update').mockReturnValue(
            of<HttpResponse<Faq>>(
                new HttpResponse({
                    body: {
                        id: 6,
                        questionTitle: 'test1Updated',
                        questionAnswer: 'answer',
                        course: {
                            id: 1,
                        },
                    } as Faq,
                }),
            ),
        );

        faqUpdateComponent.save();
        vi.advanceTimersByTime(0);
        faqUpdateComponentFixture.changeDetectorRef.detectChanges();
        expect(updateSpy).toHaveBeenCalledExactlyOnceWith(courseId, { id: 6, questionTitle: 'test1Updated', faqState: 'ACCEPTED' });
    });

    it('should propose to edit a faq', () => {
        activatedRoute.parent!.data = of({ course: { id: 1 }, faq: { id: 6 } });
        faqUpdateComponent.isAtLeastInstructor.set(false);
        faqUpdateComponent.faq = { id: 6, questionTitle: 'test1Updated' } as Faq;

        const updateSpy = vi.spyOn(faqService, 'update').mockReturnValue(
            of<HttpResponse<Faq>>(
                new HttpResponse({
                    body: {
                        id: 6,
                        questionTitle: 'test1Updated',
                        questionAnswer: 'answer',
                        course: {
                            id: 1,
                        },
                    } as Faq,
                }),
            ),
        );

        faqUpdateComponent.save();
        vi.advanceTimersByTime(0);
        faqUpdateComponentFixture.changeDetectorRef.detectChanges();
        expect(updateSpy).toHaveBeenCalledExactlyOnceWith(courseId, { id: 6, questionTitle: 'test1Updated', faqState: 'PROPOSED' });
    });

    it('should navigate to previous state', () => {
        activatedRoute = TestBed.inject(ActivatedRoute);
        activatedRoute.parent!.data = of({ course: { id: 1 }, faq: { id: 6, questionTitle: '', course: { id: 1 } } });

        faqUpdateComponent.ngOnInit();
        faqUpdateComponentFixture.changeDetectorRef.detectChanges();

        const navigateSpy = vi.spyOn(router, 'navigate');
        const previousState = vi.spyOn(faqUpdateComponent, 'previousState');
        faqUpdateComponent.previousState();
        vi.advanceTimersByTime(0);
        expect(previousState).toHaveBeenCalledOnce();

        const expectedPath = ['course-management', 1, 'faqs'];
        expect(navigateSpy).toHaveBeenCalledWith(expectedPath);
    });

    it('should render the labelled fields and the cancel and save buttons', () => {
        faqUpdateComponent.faq = { questionTitle: 'title', questionAnswer: 'answer', course: { id: 1, title: 'Course' } } as Faq;
        faqUpdateComponent.validate();
        faqUpdateComponentFixture.changeDetectorRef.detectChanges();
        const element: HTMLElement = faqUpdateComponentFixture.nativeElement;

        expect(element.querySelector('label[for="field_title"]')).not.toBeNull();
        expect(element.querySelector('#field_title')).not.toBeNull();
        expect(element.querySelector('#field_description')).not.toBeNull();
        // The page is part of the course, so the form does not repeat it.
        expect(element.querySelector('#field_course')).toBeNull();

        const saveFaq = vi.spyOn(faqUpdateComponent, 'save').mockImplementation(() => {});
        const save = element.querySelector<HTMLButtonElement>('#save-entity')!;
        save.click();
        expect(saveFaq).toHaveBeenCalledOnce();

        faqUpdateComponent.isSaving.set(true);
        faqUpdateComponentFixture.changeDetectorRef.detectChanges();
        expect(save.getAttribute('aria-disabled')).toBe('true');
        save.click();
        expect(saveFaq).toHaveBeenCalledOnce();

        const previousState = vi.spyOn(faqUpdateComponent, 'previousState').mockImplementation(() => {});
        element.querySelector<HTMLButtonElement>('#cancel-save')!.click();
        expect(previousState).toHaveBeenCalledOnce();
    });

    it.each([
        { isInstructor: true, id: undefined, title: 'artemisApp.faq.home.createLabel', button: 'artemisApp.faq.home.createLabel' },
        { isInstructor: false, id: undefined, title: 'artemisApp.faq.home.proposeLabel', button: 'artemisApp.faq.home.proposeLabel' },
        { isInstructor: true, id: 6, title: 'artemisApp.faq.home.editLabel', button: 'entity.action.save' },
    ])('should name the page and the save button after what happens: $title', ({ isInstructor, id, title, button }) => {
        faqUpdateComponent.isAtLeastInstructor.set(isInstructor);
        faqUpdateComponent.faq = { id, questionTitle: 'title', questionAnswer: 'answer' } as Faq;
        faqUpdateComponentFixture.changeDetectorRef.detectChanges();

        const titleView = TestBed.inject(CourseTitleBarService).titleTemplate()!.createEmbeddedView(undefined);
        titleView.detectChanges();
        expect((titleView.rootNodes[0] as HTMLElement).textContent).toContain(title);
        expect(faqUpdateComponentFixture.nativeElement.querySelector('#save-entity').textContent).toContain(button);
        titleView.destroy();
    });

    it('should let the title bar render the title before the form is initialized', () => {
        activatedRoute.parent!.data = of({ course: { id: 1 }, faq: { id: 6 } });
        // Angular checks the views in the order of their creation, and on the course page the title bar comes first.
        const titleBarFixture = TestBed.createComponent(CourseTitleBarComponent);
        TestBed.createComponent(FaqUpdateComponent);
        titleBarFixture.detectChanges();

        expect(titleBarFixture.nativeElement.querySelector('h5').textContent).toContain('artemisApp.faq.home.editLabel');
    });

    it('should follow the question while the user types', () => {
        faqUpdateComponent.faq = { questionAnswer: 'answer' } as Faq;
        faqUpdateComponent.validate();
        faqUpdateComponentFixture.changeDetectorRef.detectChanges();
        const input: HTMLInputElement = faqUpdateComponentFixture.nativeElement.querySelector('#field_title');

        input.value = 'What is on the exam?';
        input.dispatchEvent(new Event('input'));

        expect(faqUpdateComponent.faq.questionTitle).toBe('What is on the exam?');
        expect(faqUpdateComponent.invalidReasons()).toEqual([]);
    });

    it('should update categories', () => {
        const categories = [new FaqCategory('category1', 'red'), new FaqCategory('category2', 'blue')];
        faqUpdateComponentFixture.changeDetectorRef.detectChanges();
        faqUpdateComponent.updateCategories(categories);
        expect(faqUpdateComponent.faqCategories()).toEqual(categories);
        expect(faqUpdateComponent.faq.categories).toEqual(categories);
    });

    it.each([
        { faq: {}, fields: ['field_title', 'field_description'] },
        { faq: { questionTitle: 'test1' }, fields: ['field_description'] },
        { faq: { questionTitle: ' ', questionAnswer: 'test1' }, fields: ['field_title'] },
        { faq: { questionTitle: 'test', questionAnswer: 'test1' }, fields: [] },
        { faq: { questionTitle: 'q'.repeat(2001), questionAnswer: 'test1' }, fields: ['field_title'] },
        { faq: { questionTitle: 'test', questionAnswer: 'a'.repeat(2001) }, fields: ['field_description'] },
        { faq: { questionTitle: 'q'.repeat(2000), questionAnswer: 'a'.repeat(2000) }, fields: [] },
    ])('should name the fields that are missing or too long: $fields', ({ faq, fields }) => {
        faqUpdateComponent.faq = faq as Faq;
        faqUpdateComponent.validate();
        faqUpdateComponentFixture.changeDetectorRef.detectChanges();

        expect(faqUpdateComponent.invalidReasons().map((reason) => reason.field?.elementId)).toEqual(fields);
        expect(faqUpdateComponentFixture.nativeElement.querySelector('#save-entity').getAttribute('aria-disabled')).toBe(String(fields.length > 0));
    });

    it('should show the limit and the error while the user types', () => {
        const element: HTMLElement = faqUpdateComponentFixture.nativeElement;
        const input = element.querySelector<HTMLInputElement>('#field_title')!;
        input.value = 'What?';
        input.dispatchEvent(new Event('input'));
        answerEditor().markdownChange.emit('a'.repeat(2001));
        faqUpdateComponentFixture.changeDetectorRef.detectChanges();

        expect(element.querySelector('[data-testid="faq-question-counter"]')!.textContent.trim()).toBe('5 / 2000');
        expect(element.querySelector('[data-testid="faq-answer-counter"]')!.textContent.trim()).toBe('2001 / 2000');
        expect(element.querySelector('#field_description_error')).not.toBeNull();
    });

    it('should not save when the last characters, which the editor still holds back, exceed the limit', () => {
        faqUpdateComponent.faq = { questionTitle: 'title', questionAnswer: 'a'.repeat(2000) } as Faq;
        const create = vi.spyOn(faqService, 'create');
        const editor = answerEditor();
        vi.spyOn(editor, 'flushPendingTextChange').mockImplementation(() => editor.markdownChange.emit('a'.repeat(2001)));

        faqUpdateComponent.save();

        expect(create).not.toHaveBeenCalled();
        expect(faqUpdateComponent.isSaving()).toBe(false);
    });

    it('should fail while saving with ErrorResponse', () => {
        alertServiceStub = vi.spyOn(alertService, 'error');
        const error = { status: 404 };
        vi.spyOn(faqService, 'create').mockReturnValue(throwError(() => new HttpErrorResponse(error)));
        faqUpdateComponent.save();
        expect(faqUpdateComponent.isSaving()).toBe(false);
        expect(alertServiceStub).toHaveBeenCalledOnce();
        vi.runAllTimers();
    });

    it('should handleMarkdownChange properly', () => {
        faqUpdateComponent.faq = { questionTitle: 'test1', questionAnswer: 'answer' } as Faq;
        faqUpdateComponent.handleMarkdownChange('test');
        expect(faqUpdateComponent.faq.questionAnswer).toBe('test');
    });

    it('should have no intelligence action when HYPERION is not active', () => {
        const isModuleFeatureActiveSpy = vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(false);
        faqUpdateComponentFixture = TestBed.createComponent(FaqUpdateComponent);
        faqUpdateComponent = faqUpdateComponentFixture.componentInstance;
        faqUpdateComponentFixture.detectChanges();

        expect(isModuleFeatureActiveSpy).toHaveBeenCalledWith('hyperion');

        expect(faqUpdateComponent.artemisIntelligenceActions()).toEqual([]);
    });

    it('should have intelligence action when HYPERION is active', () => {
        const isModuleFeatureActiveSpy = vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(true);

        faqUpdateComponentFixture = TestBed.createComponent(FaqUpdateComponent);
        faqUpdateComponent = faqUpdateComponentFixture.componentInstance;
        faqUpdateComponent.courseId = 1;
        faqUpdateComponentFixture.detectChanges();

        expect(isModuleFeatureActiveSpy).toHaveBeenCalledWith('hyperion');

        const actions = faqUpdateComponent.artemisIntelligenceActions();
        expect(actions).toHaveLength(1);
        expect(actions[0]).toBeInstanceOf(RewriteAction);
    });

    it('should reset renderedConsistencyCheckResultMarkdown when dismissConsistencyCheck is called', () => {
        faqUpdateComponent.renderedConsistencyCheckResultMarkdown.set({
            result: 'Some result',
            inconsistencies: ['Inconsistency 1'],
            suggestions: ['Suggestion 1'],
            improvement: 'Some improvement',
        });

        faqUpdateComponent.dismissConsistencyCheck();

        expect(faqUpdateComponent.renderedConsistencyCheckResultMarkdown()).toEqual({
            result: '',
            inconsistencies: [],
            suggestions: [],
            improvement: '',
        });
    });
});

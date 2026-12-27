import { vi } from 'vitest';
import type { Mocked } from 'vitest';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ReactiveFormsModule } from '@angular/forms';
import { CompetencyTaxonomy } from 'app/atlas/shared/entities/competency.model';
import { TextUnit } from 'app/lecture/shared/entities/lecture-unit/textUnit.model';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { LectureUnitService } from 'app/lecture/manage/lecture-units/services/lecture-unit.service';
import { MockProvider } from 'ng-mocks';
import { of } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import dayjs from 'dayjs/esm';
import { CompetencyFormComponent } from 'app/atlas/manage/forms/competency/competency-form.component';
import { CourseCompetencyFormData } from 'app/atlas/manage/forms/course-competency-form.component';
import { By } from '@angular/platform-browser';
import { CommonCourseCompetencyFormComponent } from 'app/atlas/manage/forms/common-course-competency-form.component';
import { PrerequisiteFormComponent } from 'app/atlas/manage/forms/prerequisite/prerequisite-form.component';
import { PrerequisiteService } from 'app/atlas/manage/services/prerequisite.service';
import { Prerequisite } from 'app/atlas/shared/entities/prerequisite.model';
import { MockResizeObserver } from 'test/helpers/mocks/service/mock-resize-observer';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ThemeService } from 'app/core/theme/shared/theme.service';
import { MockThemeService } from 'test/helpers/mocks/service/mock-theme.service';

describe('PrerequisiteFormComponent', () => {
    let prerequisiteFormComponentFixture: ComponentFixture<PrerequisiteFormComponent>;
    let prerequisiteFormComponent: PrerequisiteFormComponent;

    let translateService: TranslateService;
    const prerequisiteServiceMock = { getAllForCourse: vi.fn() } as unknown as PrerequisiteService;
    const courseCompetencyServiceMock: Mocked<Pick<CourseCompetencyService, 'getCourseCompetencyTitles'>> = {
        getCourseCompetencyTitles: vi.fn(),
    };
    let originalResizeObserver: typeof ResizeObserver | undefined;

    beforeEach(async () => {
        originalResizeObserver = globalThis.ResizeObserver;
        courseCompetencyServiceMock.getCourseCompetencyTitles.mockReturnValue(of(new HttpResponse({ body: [] })));

        await TestBed.configureTestingModule({
            imports: [CompetencyFormComponent, ReactiveFormsModule],
            providers: [
                { provide: PrerequisiteService, useValue: prerequisiteServiceMock },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: CourseCompetencyService, useValue: courseCompetencyServiceMock },
                MockProvider(LectureUnitService),
                { provide: ThemeService, useClass: MockThemeService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        prerequisiteFormComponentFixture = TestBed.createComponent(PrerequisiteFormComponent);
        prerequisiteFormComponent = prerequisiteFormComponentFixture.componentInstance;
        prerequisiteFormComponentFixture.componentRef.setInput('prerequisite', new Prerequisite());
        translateService = TestBed.inject(TranslateService);
        globalThis.ResizeObserver = MockResizeObserver as unknown as typeof ResizeObserver;
    });

    afterEach(() => {
        globalThis.ResizeObserver = originalResizeObserver as typeof ResizeObserver;
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        prerequisiteFormComponentFixture.detectChanges();
        expect(prerequisiteFormComponent).toBeDefined();
    });

    it('should submit valid form', () => {
        vi.useFakeTimers();
        try {
            // stubbing prerequisite service for asynchronous validator
            const getCourseCompetencyTitlesSpy = vi
                .spyOn(courseCompetencyServiceMock, 'getCourseCompetencyTitles')
                .mockReturnValue(of(new HttpResponse({ body: ['test'], status: 200 })));

            const competencyOfResponse: Prerequisite = { id: 1, title: 'test' };

            const response: HttpResponse<Prerequisite[]> = new HttpResponse({
                body: [competencyOfResponse],
                status: 200,
            });

            vi.spyOn(prerequisiteServiceMock, 'getAllForCourse').mockReturnValue(of(response));

            prerequisiteFormComponentFixture.detectChanges();

            const exampleTitle = 'uniqueName';
            prerequisiteFormComponent.titleControl!.setValue(exampleTitle);
            const exampleDescription = 'lorem ipsum';
            prerequisiteFormComponent.descriptionControl!.setValue(exampleDescription);
            const exampleLectureUnit = new TextUnit();
            exampleLectureUnit.id = 1;

            const exampleLecture = new Lecture();
            exampleLecture.id = 1;
            exampleLecture.lectureUnits = [exampleLectureUnit];

            prerequisiteFormComponentFixture.detectChanges();
            vi.advanceTimersByTime(250); // async validator fires after 250ms and fully filled in form should now be valid!
            expect(prerequisiteFormComponent.form.valid).toBeTruthy();
            expect(getCourseCompetencyTitlesSpy).toHaveBeenCalledOnce();
            expect(getCourseCompetencyTitlesSpy).toHaveBeenCalledWith(0, undefined);
            const submitFormSpy = vi.spyOn(prerequisiteFormComponent, 'submitForm');
            const submitFormEventSpy = vi.spyOn(prerequisiteFormComponent.formSubmitted, 'emit');

            const submitButton = prerequisiteFormComponentFixture.debugElement.nativeElement.querySelector('#save-entity');
            submitButton.click();
            prerequisiteFormComponentFixture.detectChanges();

            vi.runOnlyPendingTimers();
            expect(submitFormSpy).toHaveBeenCalledOnce();
            expect(submitFormEventSpy).toHaveBeenCalledOnce();
        } finally {
            vi.useRealTimers();
        }
    });

    it('should correctly set form values in edit mode', () => {
        prerequisiteFormComponentFixture.componentRef.setInput('isEditMode', true);
        const textUnit = new TextUnit();
        textUnit.id = 1;
        const formData: CourseCompetencyFormData = {
            id: 1,
            title: 'test',
            description: 'lorem ipsum',
            softDueDate: dayjs(),
            taxonomy: CompetencyTaxonomy.ANALYZE,
            optional: true,
        };
        prerequisiteFormComponentFixture.componentRef.setInput('formData', formData);
        prerequisiteFormComponentFixture.detectChanges();

        expect(prerequisiteFormComponent.titleControl?.value).toEqual(formData.title);
        expect(prerequisiteFormComponent.descriptionControl?.value).toEqual(formData.description);
        expect(prerequisiteFormComponent.softDueDateControl?.value).toEqual(formData.softDueDate);
        expect(prerequisiteFormComponent.optionalControl?.value).toEqual(formData.optional);
    });

    describe('saving', () => {
        const saveButton = () => prerequisiteFormComponentFixture.nativeElement.querySelector('#save-entity') as HTMLButtonElement;
        const reasonFields = () => {
            const form = prerequisiteFormComponentFixture.debugElement.query(By.directive(CommonCourseCompetencyFormComponent))
                .componentInstance as CommonCourseCompetencyFormComponent;
            return form.invalidReasons().map((reason) => [reason.translateKey, reason.field?.elementId]);
        };
        const submitted = vi.fn();

        beforeEach(() => {
            vi.useFakeTimers();
            submitted.mockClear();
            vi.spyOn(TestBed.inject(CourseCompetencyService), 'getCourseCompetencyTitles').mockReturnValue(of(new HttpResponse({ body: ['used'], status: 200 })));
            prerequisiteFormComponent.formSubmitted.subscribe(submitted);
            prerequisiteFormComponentFixture.detectChanges();
        });

        afterEach(() => vi.useRealTimers());

        function enterTitle(title: string) {
            prerequisiteFormComponent.titleControl!.setValue(title);
            prerequisiteFormComponentFixture.detectChanges();
        }

        function finishTitleCheck() {
            vi.advanceTimersByTime(250);
            prerequisiteFormComponentFixture.detectChanges();
        }

        it('should name the missing title and hold the save back', () => {
            expect(reasonFields()).toEqual([['artemisApp.prerequisite.create.titleRequiredValidationError', 'title']]);
            expect(saveButton().getAttribute('aria-disabled')).toBe('true');

            saveButton().click();

            expect(submitted).not.toHaveBeenCalled();
        });

        it('should name every field that has to be corrected and exists in the form', () => {
            enterTitle('a'.repeat(256));
            prerequisiteFormComponent.descriptionControl!.setValue('a'.repeat(10001));
            prerequisiteFormComponent.form.get('masteryThreshold')!.setValue(101);
            const date = prerequisiteFormComponentFixture.nativeElement.querySelector('#softDueDate-input') as HTMLInputElement;
            date.value = '15.06.';
            date.dispatchEvent(new Event('input'));
            prerequisiteFormComponentFixture.detectChanges();

            expect(reasonFields().map(([, elementId]) => elementId)).toEqual(['title', 'description', 'softDueDate-input', 'masteryThreshold']);
            for (const [, elementId] of reasonFields()) {
                expect(prerequisiteFormComponentFixture.nativeElement.querySelector(`#${elementId}`)).not.toBeNull();
            }
        });

        it('should save once the title check that is still running has succeeded', () => {
            enterTitle('unique');

            saveButton().click();
            prerequisiteFormComponentFixture.detectChanges();
            saveButton().click();
            expect(submitted).not.toHaveBeenCalled();
            expect(saveButton().getAttribute('aria-disabled')).toBe('true');

            finishTitleCheck();

            expect(submitted).toHaveBeenCalledOnce();
            expect(saveButton().getAttribute('aria-disabled')).toBe('false');
        });

        it('should not save a title that turns out to be used, but say so', () => {
            enterTitle('used');

            saveButton().click();
            finishTitleCheck();

            expect(submitted).not.toHaveBeenCalled();
            expect(reasonFields()).toEqual([['artemisApp.courseCompetency.create.titleUniqueValidationError', 'title']]);

            enterTitle('unique');
            finishTitleCheck();
            saveButton().click();

            expect(submitted).toHaveBeenCalledOnce();
        });

        it('should take a waiting save back when the user goes on typing', () => {
            enterTitle('uniq');
            saveButton().click();

            enterTitle('unique');
            finishTitleCheck();

            expect(submitted).not.toHaveBeenCalled();
            expect(saveButton().getAttribute('aria-disabled')).toBe('false');
        });

        it('should pass a cancel on', () => {
            const cancelled = vi.fn();
            prerequisiteFormComponent.onCancel.subscribe(cancelled);

            prerequisiteFormComponentFixture.nativeElement.querySelector('#cancel-save').click();

            expect(cancelled).toHaveBeenCalledOnce();
        });
    });

    it('should suggest taxonomy when title changes', () => {
        prerequisiteFormComponentFixture.detectChanges();

        const commonCourseCompetencyFormComponent = prerequisiteFormComponentFixture.debugElement.query(By.directive(CommonCourseCompetencyFormComponent)).componentInstance;
        const suggestTaxonomySpy = vi.spyOn(commonCourseCompetencyFormComponent, 'suggestTaxonomies');
        const translateSpy = createTranslateSpy();

        const titleInput = prerequisiteFormComponentFixture.nativeElement.querySelector('#title');
        titleInput.value = 'Building a tool: create a plan and implement something!';
        titleInput.dispatchEvent(new Event('input'));

        expect(suggestTaxonomySpy).toHaveBeenCalledOnce();
        expect(translateSpy).toHaveBeenCalledTimes(12);
        expect(commonCourseCompetencyFormComponent.suggestedTaxonomies()).toEqual([
            'artemisApp.courseCompetency.taxonomies.REMEMBER',
            'artemisApp.courseCompetency.taxonomies.UNDERSTAND',
        ]);
    });

    it('should suggest taxonomy when description changes', () => {
        prerequisiteFormComponentFixture.detectChanges();

        const commonCourseCompetencyFormComponent = prerequisiteFormComponentFixture.debugElement.query(By.directive(CommonCourseCompetencyFormComponent)).componentInstance;
        const suggestTaxonomySpy = vi.spyOn(commonCourseCompetencyFormComponent, 'suggestTaxonomies');
        const translateSpy = createTranslateSpy();

        prerequisiteFormComponent.descriptionControl!.setValue('Building a tool: create a plan and implement something!');

        expect(suggestTaxonomySpy).toHaveBeenCalledOnce();
        expect(translateSpy).toHaveBeenCalledTimes(12);
        expect(commonCourseCompetencyFormComponent.suggestedTaxonomies()).toEqual([
            'artemisApp.courseCompetency.taxonomies.REMEMBER',
            'artemisApp.courseCompetency.taxonomies.UNDERSTAND',
        ]);
    });

    it('validator should verify title is unique', () => {
        vi.useFakeTimers();
        try {
            const existingTitles = ['nameExisting'];
            vi.spyOn(courseCompetencyServiceMock, 'getCourseCompetencyTitles').mockReturnValue(
                of(
                    new HttpResponse({
                        body: existingTitles,
                        status: 200,
                    }),
                ),
            );
            prerequisiteFormComponentFixture.componentRef.setInput('isEditMode', true);
            prerequisiteFormComponentFixture.componentRef.setInput('formData', { id: 7, title: 'initialName' } as CourseCompetencyFormData);
            prerequisiteFormComponentFixture.detectChanges();

            const titleControl = prerequisiteFormComponent.titleControl!;
            vi.advanceTimersByTime(250);
            expect(titleControl.errors?.titleUnique).toBeUndefined();

            titleControl.setValue('anotherName');
            vi.advanceTimersByTime(250);
            expect(titleControl.errors?.titleUnique).toBeUndefined();

            titleControl.setValue('');
            vi.advanceTimersByTime(250);
            expect(titleControl.errors?.titleUnique).toBeUndefined();

            titleControl.setValue('nameExisting');
            vi.advanceTimersByTime(250);
            expect(titleControl.errors?.titleUnique).toBeDefined();
        } finally {
            vi.useRealTimers();
        }
    });

    it('validator should exclude the edited prerequisite id when checking titles', () => {
        vi.useFakeTimers();
        try {
            const getTitlesSpy = vi.spyOn(courseCompetencyServiceMock, 'getCourseCompetencyTitles').mockReturnValue(
                of(
                    new HttpResponse({
                        body: [],
                        status: 200,
                    }),
                ),
            );
            prerequisiteFormComponentFixture.componentRef.setInput('isEditMode', true);
            prerequisiteFormComponentFixture.componentRef.setInput('courseId', 42);
            prerequisiteFormComponentFixture.componentRef.setInput('formData', { id: 7, title: 'initialName' } as CourseCompetencyFormData);
            prerequisiteFormComponentFixture.detectChanges();

            prerequisiteFormComponent.titleControl!.setValue('changed title');
            vi.advanceTimersByTime(250);

            expect(getTitlesSpy).toHaveBeenLastCalledWith(42, 7);
        } finally {
            vi.useRealTimers();
        }
    });

    function createTranslateSpy() {
        return vi.spyOn(translateService, 'instant').mockImplementation((key) => {
            switch (key) {
                case 'artemisApp.courseCompetency.keywords.REMEMBER':
                    return 'Something';
                case 'artemisApp.courseCompetency.keywords.UNDERSTAND':
                    return 'invent, build';
                default:
                    return key;
            }
        });
    }
});

import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { MockComponent, MockDirective, MockProvider } from 'ng-mocks';
import { AlertService } from 'app/foundation/service/alert.service';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { of, throwError } from 'rxjs';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { By } from '@angular/platform-browser';
import { CourseCompetencyApi } from 'app/openapi/api/course-competency-api';
import { CourseCompetencyProgress } from 'app/openapi/model/course-competency-progress';
import { LectureService } from 'app/lecture/manage/services/lecture.service';
import { CompetencyLectureUnitLink } from 'app/atlas/shared/entities/competency.model';
import { TextUnit } from 'app/lecture/shared/entities/lecture-unit/textUnit.model';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { Prerequisite } from 'app/atlas/shared/entities/prerequisite.model';
import { EditPrerequisiteComponent } from 'app/atlas/manage/edit/edit-prerequisite.component';
import { PrerequisiteService } from 'app/atlas/manage/services/prerequisite.service';
import { PrerequisiteFormComponent } from 'app/atlas/manage/forms/prerequisite/prerequisite-form.component';
import { MockResizeObserver } from 'test/helpers/mocks/service/mock-resize-observer';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('EditPrerequisiteComponent', () => {
    let editPrerequisiteComponentFixture: ComponentFixture<EditPrerequisiteComponent>;
    let editPrerequisiteComponent: EditPrerequisiteComponent;
    const courseProgress: CourseCompetencyProgress = { competencyId: 7, numberOfStudents: 8, numberOfMasteredStudents: 5, averageStudentScore: 90 };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [EditPrerequisiteComponent, MockComponent(PrerequisiteFormComponent), MockDirective(TranslateDirective)],
            providers: [
                MockProvider(LectureService),
                MockProvider(PrerequisiteService),
                provideHttpClient(),
                provideHttpClientTesting(),
                MockProvider(AlertService),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: Router, useClass: MockRouter },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        paramMap: of(convertToParamMap({ prerequisiteId: 7 })),
                        snapshot: { paramMap: convertToParamMap({ prerequisiteId: 7 }) },
                        parent: {
                            parent: {
                                paramMap: of(convertToParamMap({ courseId: 42 })),
                                snapshot: { paramMap: convertToParamMap({ courseId: 42 }) },
                            },
                        },
                    },
                },
            ],
        })
            .overrideComponent(EditPrerequisiteComponent, {
                remove: { imports: [PrerequisiteFormComponent, TranslateDirective] },
                add: { imports: [MockComponent(PrerequisiteFormComponent), MockDirective(TranslateDirective)] },
            })
            .compileComponents();

        global.ResizeObserver = MockResizeObserver as unknown as typeof ResizeObserver;

        editPrerequisiteComponentFixture = TestBed.createComponent(EditPrerequisiteComponent);
        editPrerequisiteComponent = editPrerequisiteComponentFixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        editPrerequisiteComponentFixture.detectChanges();
        expect(editPrerequisiteComponent).toBeDefined();
    });

    it('should set form data correctly', () => {
        // mocking competency service
        const prerequisiteService = TestBed.inject(PrerequisiteService);
        const lectureUnit = new TextUnit();
        lectureUnit.id = 1;

        const competencyOfResponse = new Prerequisite();
        competencyOfResponse.id = 7;
        competencyOfResponse.title = 'test';
        competencyOfResponse.description = 'lorem ipsum';
        competencyOfResponse.optional = true;
        competencyOfResponse.lectureUnitLinks = [new CompetencyLectureUnitLink(competencyOfResponse, lectureUnit, 1)];

        const findByIdSpy = vi.spyOn(prerequisiteService, 'findById').mockReturnValue(of(competencyOfResponse));

        editPrerequisiteComponentFixture.detectChanges();
        TestBed.inject(HttpTestingController).expectOne({ method: 'GET', url: '/api/atlas/courses/42/course-competencies/7/course-progress' }).flush(courseProgress);
        editPrerequisiteComponentFixture.detectChanges();
        const competencyFormComponent = editPrerequisiteComponentFixture.debugElement.query(By.directive(PrerequisiteFormComponent)).componentInstance;
        expect(findByIdSpy).toHaveBeenCalledWith(7, 42);

        expect(editPrerequisiteComponent.prerequisite().courseProgress).toEqual(courseProgress);
        expect(editPrerequisiteComponent.formData()).toMatchObject({
            id: competencyOfResponse.id,
            title: competencyOfResponse.title,
            description: competencyOfResponse.description,
            optional: competencyOfResponse.optional,
        });
        expect(competencyFormComponent.formData()).toEqual(editPrerequisiteComponent.formData());
    });

    it('should send PUT request upon form submission and navigate', () => {
        const router: Router = TestBed.inject(Router);
        const prerequisiteService = TestBed.inject(PrerequisiteService);

        const textUnit = new TextUnit();
        textUnit.id = 1;

        const competencyDatabase = new Prerequisite();
        competencyDatabase.id = 7;
        competencyDatabase.title = 'test';
        competencyDatabase.description = 'lorem ipsum';
        competencyDatabase.optional = true;
        competencyDatabase.lectureUnitLinks = [new CompetencyLectureUnitLink(competencyDatabase, textUnit, 1)];

        const findByIdSpy = vi.spyOn(prerequisiteService, 'findById').mockReturnValue(of(competencyDatabase));
        vi.spyOn(TestBed.inject(CourseCompetencyApi), 'getCompetencyCourseProgress').mockReturnValue(of(courseProgress));
        editPrerequisiteComponentFixture.detectChanges();
        expect(findByIdSpy).toHaveBeenCalledOnce();
        expect(editPrerequisiteComponent.prerequisite()).toEqual(competencyDatabase);

        const changedUnit: Prerequisite = {
            ...competencyDatabase,
            title: 'Changed',
            optional: false,
        };

        const updatedSpy = vi.spyOn(prerequisiteService, 'update').mockReturnValue(of(changedUnit));
        const navigateSpy = vi.spyOn(router, 'navigate');

        const competencyForm = editPrerequisiteComponentFixture.debugElement.query(By.directive(PrerequisiteFormComponent)).componentInstance;
        competencyForm.formSubmitted.emit({
            title: changedUnit.title,
            description: changedUnit.description,
            masteryThreshold: changedUnit.masteryThreshold,
            optional: changedUnit.optional,
            lectureUnitLinks: changedUnit.lectureUnitLinks,
        });

        expect(updatedSpy).toHaveBeenCalledWith(expect.objectContaining(changedUnit), 42);
        expect(navigateSpy).toHaveBeenCalledOnce();
    });

    it('should keep the stored mastery threshold when only the title changes', () => {
        const prerequisiteService = TestBed.inject(PrerequisiteService);
        const stored = new Prerequisite();
        stored.id = 7;
        stored.title = 'Stored title';
        stored.masteryThreshold = 75;
        vi.spyOn(prerequisiteService, 'findById').mockReturnValue(of(stored));
        vi.spyOn(TestBed.inject(CourseCompetencyApi), 'getCompetencyCourseProgress').mockReturnValue(of(courseProgress));
        const updateSpy = vi.spyOn(prerequisiteService, 'update').mockReturnValue(of(stored));
        editPrerequisiteComponentFixture.detectChanges();
        const form = editPrerequisiteComponentFixture.debugElement.query(By.directive(PrerequisiteFormComponent)).componentInstance;
        const loaded = form.formData();
        expect(loaded.masteryThreshold).toBe(75);

        form.formSubmitted.emit({ ...loaded, title: 'New title' });

        expect(updateSpy).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ title: 'New title', masteryThreshold: 75 }), 42);
    });

    it('should stay on the page and keep the input after a failed update', () => {
        const router = TestBed.inject(Router);
        const prerequisiteService = TestBed.inject(PrerequisiteService);
        const stored = new Prerequisite();
        stored.id = 7;
        stored.title = 'Stored title';
        vi.spyOn(prerequisiteService, 'findById').mockReturnValue(of(stored));
        vi.spyOn(TestBed.inject(CourseCompetencyApi), 'getCompetencyCourseProgress').mockReturnValue(of(courseProgress));
        vi.spyOn(prerequisiteService, 'update').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        const navigateSpy = vi.spyOn(router, 'navigate');
        editPrerequisiteComponentFixture.detectChanges();
        const form = () => editPrerequisiteComponentFixture.debugElement.query(By.directive(PrerequisiteFormComponent))?.componentInstance;
        const formBeforeSaving = form();

        formBeforeSaving.formSubmitted.emit({ title: 'New title' });
        editPrerequisiteComponentFixture.detectChanges();

        expect(navigateSpy).not.toHaveBeenCalled();
        // The same form, so whatever the user typed is still in it.
        expect(form()).toBe(formBeforeSaving);
        expect(editPrerequisiteComponent.isSaving()).toBe(false);
    });
});

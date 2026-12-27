import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { MockComponent, MockDirective, MockProvider } from 'ng-mocks';
import { AlertService } from 'app/foundation/service/alert.service';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { of, throwError } from 'rxjs';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { By } from '@angular/platform-browser';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { LectureService } from 'app/lecture/manage/services/lecture.service';
import { CompetencyLectureUnitLink, CourseCompetencyProgress } from 'app/atlas/shared/entities/competency.model';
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
    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [EditPrerequisiteComponent, MockComponent(PrerequisiteFormComponent), MockDirective(TranslateDirective)],
            providers: [
                MockProvider(LectureService),
                MockProvider(PrerequisiteService),
                MockProvider(CourseCompetencyService),
                MockProvider(AlertService),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: Router, useClass: MockRouter },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        paramMap: of(convertToParamMap({ prerequisiteId: 1 })),
                        snapshot: { paramMap: convertToParamMap({ prerequisiteId: 1 }) },
                        parent: {
                            parent: {
                                paramMap: of(convertToParamMap({ courseId: 1 })),
                                snapshot: { paramMap: convertToParamMap({ courseId: 1 }) },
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
        competencyOfResponse.id = 1;
        competencyOfResponse.title = 'test';
        competencyOfResponse.description = 'lorem ipsum';
        competencyOfResponse.optional = true;
        competencyOfResponse.lectureUnitLinks = [new CompetencyLectureUnitLink(competencyOfResponse, lectureUnit, 1)];

        const competencyCourseProgressResponse: HttpResponse<CourseCompetencyProgress> = new HttpResponse({
            body: { competencyId: 1, numberOfStudents: 8, numberOfMasteredStudents: 5, averageStudentScore: 90 } as CourseCompetencyProgress,
            status: 200,
        });

        const findByIdSpy = vi.spyOn(prerequisiteService, 'findById').mockReturnValue(of(competencyOfResponse));
        const getCourseProgressSpy = vi.spyOn(TestBed.inject(CourseCompetencyService), 'getCourseProgress').mockReturnValue(of(competencyCourseProgressResponse));

        editPrerequisiteComponentFixture.detectChanges();
        const competencyFormComponent = editPrerequisiteComponentFixture.debugElement.query(By.directive(PrerequisiteFormComponent)).componentInstance;
        expect(findByIdSpy).toHaveBeenCalledWith(1, 1);
        expect(getCourseProgressSpy).toHaveBeenCalledWith(1, 1);

        expect(editPrerequisiteComponent.prerequisite().courseProgress).toEqual(competencyCourseProgressResponse.body);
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
        competencyDatabase.id = 1;
        competencyDatabase.title = 'test';
        competencyDatabase.description = 'lorem ipsum';
        competencyDatabase.optional = true;
        competencyDatabase.lectureUnitLinks = [new CompetencyLectureUnitLink(competencyDatabase, textUnit, 1)];

        const findByIdSpy = vi.spyOn(prerequisiteService, 'findById').mockReturnValue(of(competencyDatabase));
        vi.spyOn(TestBed.inject(CourseCompetencyService), 'getCourseProgress').mockReturnValue(
            of(
                new HttpResponse({
                    body: {},
                    status: 200,
                }),
            ),
        );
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

        expect(updatedSpy).toHaveBeenCalledWith(expect.objectContaining(changedUnit), 1);
        expect(navigateSpy).toHaveBeenCalledOnce();
    });

    it('should keep the stored mastery threshold when only the title changes', () => {
        const prerequisiteService = TestBed.inject(PrerequisiteService);
        const stored = new Prerequisite();
        stored.id = 1;
        stored.title = 'Stored title';
        stored.masteryThreshold = 75;
        vi.spyOn(prerequisiteService, 'findById').mockReturnValue(of(stored));
        vi.spyOn(TestBed.inject(CourseCompetencyService), 'getCourseProgress').mockReturnValue(of(new HttpResponse<CourseCompetencyProgress>()));
        const updateSpy = vi.spyOn(prerequisiteService, 'update').mockReturnValue(of(stored));
        editPrerequisiteComponentFixture.detectChanges();
        const form = editPrerequisiteComponentFixture.debugElement.query(By.directive(PrerequisiteFormComponent)).componentInstance;
        const loaded = form.formData();
        expect(loaded.masteryThreshold).toBe(75);

        form.formSubmitted.emit({ ...loaded, title: 'New title' });

        expect(updateSpy).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ title: 'New title', masteryThreshold: 75 }), 1);
    });

    it('should stay on the page and keep the input after a failed update', () => {
        const router = TestBed.inject(Router);
        const prerequisiteService = TestBed.inject(PrerequisiteService);
        const stored = new Prerequisite();
        stored.id = 1;
        stored.title = 'Stored title';
        vi.spyOn(prerequisiteService, 'findById').mockReturnValue(of(stored));
        vi.spyOn(TestBed.inject(CourseCompetencyService), 'getCourseProgress').mockReturnValue(of(new HttpResponse<CourseCompetencyProgress>()));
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

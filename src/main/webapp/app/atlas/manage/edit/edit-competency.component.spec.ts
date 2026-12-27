import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AlertService } from 'app/foundation/service/alert.service';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { of, throwError } from 'rxjs';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { By } from '@angular/platform-browser';
import { EditCompetencyComponent } from 'app/atlas/manage/edit/edit-competency.component';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { LectureService } from 'app/lecture/manage/services/lecture.service';
import { Competency, CourseCompetencyProgress } from 'app/atlas/shared/entities/competency.model';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { CompetencyFormComponent } from 'app/atlas/manage/forms/competency/competency-form.component';
import { MockResizeObserver } from 'test/helpers/mocks/service/mock-resize-observer';
import { MockComponent, MockDirective, MockProvider } from 'ng-mocks';
import { ProfileService } from '../../../core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('EditCompetencyComponent', () => {
    let editCompetencyComponentFixture: ComponentFixture<EditCompetencyComponent>;
    let editCompetencyComponent: EditCompetencyComponent;
    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [EditCompetencyComponent, MockComponent(CompetencyFormComponent), MockDirective(TranslateDirective)],
            providers: [
                MockProvider(LectureService),
                MockProvider(CompetencyService),
                MockProvider(CourseCompetencyService),
                MockProvider(AlertService),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: Router, useClass: MockRouter },
                { provide: ProfileService, useClass: MockProfileService },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        paramMap: of(convertToParamMap({ competencyId: 1 })),
                        snapshot: { paramMap: convertToParamMap({ competencyId: 1 }) },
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
            .overrideComponent(EditCompetencyComponent, {
                remove: { imports: [CompetencyFormComponent, TranslateDirective] },
                add: { imports: [MockComponent(CompetencyFormComponent), MockDirective(TranslateDirective)] },
            })
            .compileComponents();

        global.ResizeObserver = MockResizeObserver as unknown as typeof ResizeObserver;

        editCompetencyComponentFixture = TestBed.createComponent(EditCompetencyComponent);
        editCompetencyComponent = editCompetencyComponentFixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        editCompetencyComponentFixture.detectChanges();
        expect(editCompetencyComponent).toBeDefined();
    });

    it('should set form data correctly', () => {
        // mocking competency service
        const competencyService = TestBed.inject(CompetencyService);

        const competencyOfResponse = new Competency();
        competencyOfResponse.id = 1;
        competencyOfResponse.title = 'test';
        competencyOfResponse.description = 'lorem ipsum';
        competencyOfResponse.optional = true;

        const courseProgress: CourseCompetencyProgress = { competencyId: 1, numberOfStudents: 8, numberOfMasteredStudents: 5, averageStudentScore: 90 };
        const competencyCourseProgressResponse: HttpResponse<CourseCompetencyProgress> = new HttpResponse({
            body: courseProgress,
            status: 200,
        });

        const findByIdSpy = vi.spyOn(competencyService, 'findById').mockReturnValue(of(competencyOfResponse));
        const getCourseProgressSpy = vi.spyOn(TestBed.inject(CourseCompetencyService), 'getCourseProgress').mockReturnValue(of(competencyCourseProgressResponse));

        editCompetencyComponentFixture.detectChanges();
        const competencyFormComponent = editCompetencyComponentFixture.debugElement.query(By.directive(CompetencyFormComponent)).componentInstance;
        expect(findByIdSpy).toHaveBeenCalledWith(1, 1);
        expect(getCourseProgressSpy).toHaveBeenCalledWith(1, 1);

        expect(editCompetencyComponent.competency().courseProgress).toEqual(courseProgress);
        expect(editCompetencyComponent.formData()).toMatchObject({
            id: competencyOfResponse.id,
            title: competencyOfResponse.title,
            description: competencyOfResponse.description,
            optional: competencyOfResponse.optional,
        });
        expect(competencyFormComponent.formData()).toEqual(editCompetencyComponent.formData());
    });

    it('should send PUT request upon form submission and navigate', () => {
        const router: Router = TestBed.inject(Router);
        const competencyService = TestBed.inject(CompetencyService);

        const competencyDatabase = new Competency();
        competencyDatabase.id = 1;
        competencyDatabase.title = 'test';
        competencyDatabase.description = 'lorem ipsum';
        competencyDatabase.optional = true;

        const findByIdSpy = vi.spyOn(competencyService, 'findById').mockReturnValue(of(competencyDatabase));
        vi.spyOn(TestBed.inject(CourseCompetencyService), 'getCourseProgress').mockReturnValue(
            of(
                new HttpResponse({
                    body: {},
                    status: 200,
                }),
            ),
        );
        editCompetencyComponentFixture.detectChanges();
        expect(findByIdSpy).toHaveBeenCalledOnce();
        expect(editCompetencyComponent.competency()).toEqual(competencyDatabase);

        const changedUnit: Competency = {
            ...competencyDatabase,
            title: 'Changed',
            optional: false,
        };

        const updatedSpy = vi.spyOn(competencyService, 'update').mockReturnValue(of(changedUnit));
        const navigateSpy = vi.spyOn(router, 'navigate');

        const competencyForm = editCompetencyComponentFixture.debugElement.query(By.directive(CompetencyFormComponent)).componentInstance;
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
        const competencyService = TestBed.inject(CompetencyService);
        const stored = new Competency();
        stored.id = 1;
        stored.title = 'Stored title';
        stored.masteryThreshold = 75;
        vi.spyOn(competencyService, 'findById').mockReturnValue(of(stored));
        vi.spyOn(TestBed.inject(CourseCompetencyService), 'getCourseProgress').mockReturnValue(of(new HttpResponse<CourseCompetencyProgress>()));
        const updateSpy = vi.spyOn(competencyService, 'update').mockReturnValue(of(stored));
        editCompetencyComponentFixture.detectChanges();
        const form = editCompetencyComponentFixture.debugElement.query(By.directive(CompetencyFormComponent)).componentInstance;
        const loaded = form.formData();
        expect(loaded.masteryThreshold).toBe(75);

        form.formSubmitted.emit({ ...loaded, title: 'New title' });

        expect(updateSpy).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ title: 'New title', masteryThreshold: 75 }), 1);
    });

    it('should stay on the page and keep the input after a failed update', () => {
        const router = TestBed.inject(Router);
        const competencyService = TestBed.inject(CompetencyService);
        const stored = new Competency();
        stored.id = 1;
        stored.title = 'Stored title';
        vi.spyOn(competencyService, 'findById').mockReturnValue(of(stored));
        vi.spyOn(TestBed.inject(CourseCompetencyService), 'getCourseProgress').mockReturnValue(of(new HttpResponse<CourseCompetencyProgress>()));
        vi.spyOn(competencyService, 'update').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        const navigateSpy = vi.spyOn(router, 'navigate');
        editCompetencyComponentFixture.detectChanges();
        const form = () => editCompetencyComponentFixture.debugElement.query(By.directive(CompetencyFormComponent))?.componentInstance;
        const formBeforeSaving = form();

        formBeforeSaving.formSubmitted.emit({ title: 'New title' });
        editCompetencyComponentFixture.detectChanges();

        expect(navigateSpy).not.toHaveBeenCalled();
        // The same form, so whatever the user typed is still in it.
        expect(form()).toBe(formBeforeSaving);
        expect(editCompetencyComponent.isSaving()).toBe(false);
    });
});

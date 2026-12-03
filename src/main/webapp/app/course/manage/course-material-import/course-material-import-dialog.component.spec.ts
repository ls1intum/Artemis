import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CourseSummaryDTO } from 'app/course/shared/entities/course-summary.model';
import { CourseMaterialImportDialogComponent } from './course-material-import-dialog.component';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { CourseMaterialImportService } from './course-material-import.service';
import { CourseForImportDTOPagingService } from 'app/course/shared/services/course-for-import-dto-paging-service';
import { AlertService } from 'app/foundation/service/alert.service';
import { of, throwError } from 'rxjs';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FormsModule } from '@angular/forms';
import { CourseForImportDTO, CourseRelation } from 'app/course/shared/entities/course.model';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

describe('CourseMaterialImportDialogComponent', () => {
    let component: CourseMaterialImportDialogComponent;
    let fixture: ComponentFixture<CourseMaterialImportDialogComponent>;
    let importService: CourseMaterialImportService;
    let courseSearchService: CourseForImportDTOPagingService;
    let alertService: AlertService;

    const mockCourses: CourseForImportDTO[] = [
        { id: 1, title: 'Course 1', shortName: 'C1', semester: 'WS2024' },
        { id: 2, title: 'Course 2', shortName: 'C2', semester: 'SS2024' },
        { id: 3, title: 'Course 3', shortName: 'C3', semester: 'WS2023' },
    ];

    const mockSummary: CourseSummaryDTO = {
        numberOfStudents: 100,
        numberOfTutors: 5,
        numberOfEditors: 2,
        numberOfInstructors: 3,
        numberOfParticipations: 500,
        numberOfSubmissions: 1000,
        numberOfResults: 800,
        numberOfConversations: 50,
        numberOfPosts: 200,
        numberOfAnswerPosts: 150,
        numberOfCompetencies: 10,
        numberOfCompetencyProgress: 1000,
        numberOfLearnerProfiles: 100,
        numberOfIrisChatSessions: 25,
        numberOfLLMTraces: 100,
        numberOfBuilds: 500,
        numberOfExams: 2,
        numberOfExercises: 15,
        numberOfProgrammingExercises: 5,
        numberOfTextExercises: 3,
        numberOfModelingExercises: 4,
        numberOfQuizExercises: 2,
        numberOfFileUploadExercises: 1,
        numberOfLectures: 8,
        numberOfFaqs: 12,
        numberOfTutorialGroups: 6,
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [
                CourseMaterialImportDialogComponent,
                FormsModule,
                MockComponent(TumAetUiDialogComponent),
                TumAetUiButtonDirective,
                FaIconComponent,
                MockComponent(TumAetUiCheckboxComponent),
                MockComponent(TumAetUiProgressSpinnerComponent),
            ],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                MockProvider(CourseMaterialImportService),
                MockProvider(CourseForImportDTOPagingService),
                MockProvider(AlertService),
            ],
        })
            .overrideComponent(CourseMaterialImportDialogComponent, {
                set: {
                    imports: [
                        FormsModule,
                        MockComponent(TumAetUiDialogComponent),
                        TumAetUiButtonDirective,
                        FaIconComponent,
                        MockComponent(TumAetUiCheckboxComponent),
                        MockComponent(TumAetUiProgressSpinnerComponent),
                        MockComponent(TumAetUiTableLayoutComponent),
                        MockComponent(TumAetUiPaginatorComponent),
                        MockDirective(TranslateDirective),
                        MockPipe(ArtemisTranslatePipe),
                    ],
                },
            })
            .compileComponents();

        fixture = TestBed.createComponent(CourseMaterialImportDialogComponent);
        component = fixture.componentInstance;
        importService = TestBed.inject(CourseMaterialImportService);
        courseSearchService = TestBed.inject(CourseForImportDTOPagingService);
        alertService = TestBed.inject(AlertService);

        // Set required input
        fixture.componentRef.setInput('targetCourseId', 999);

        // Initialize component and apply mocks
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    describe('open and close', () => {
        it('should set show to true when open is called', () => {
            expect(component.show()).toBe(false);
            component.open();
            expect(component.show()).toBe(true);
        });

        it('should set show to false when close is called', () => {
            component.open();
            expect(component.show()).toBe(true);
            component.close();
            expect(component.show()).toBe(false);
        });

        it('should reset state when close is called', () => {
            component.searchTerm.set('search term');
            component.selectedCourse.set(mockCourses[0]);
            component.currentStep.set('selectOptions');

            component.close();

            expect(component.searchTerm()).toBe('');
            expect(component.selectedCourse()).toBeUndefined();
            expect(component.currentStep()).toBe('selectCourse');
        });
    });

    describe('course loading', () => {
        it('should load courses when dialog opens', async () => {
            vi.spyOn(courseSearchService, 'search').mockReturnValue(
                of({
                    resultsOnPage: mockCourses,
                    numberOfPages: 1,
                }),
            );

            component.open();
            // Manually call loadCourses since effect uses untracked
            await component.loadCourses();

            expect(courseSearchService.search).toHaveBeenCalled();
            expect(component.courses()).toHaveLength(3);
        });

        it('should ask the server to rank the courses related to the target course first', async () => {
            vi.spyOn(courseSearchService, 'search').mockReturnValue(of({ resultsOnPage: mockCourses, numberOfPages: 1 }));

            component.open();
            await component.loadCourses();

            expect(courseSearchService.search).toHaveBeenCalledWith(expect.anything(), { courseId: 999 });
        });

        it.each([
            [CourseRelation.PREVIOUS_INSTANCE, 'artemisApp.course.import.relation.PREVIOUS_INSTANCE'],
            [CourseRelation.SAME_SERIES, 'artemisApp.course.import.relation.SAME_SERIES'],
            [CourseRelation.TEST_COURSE, 'artemisApp.course.import.relation.TEST_COURSE'],
            [CourseRelation.MAIN_COURSE, 'artemisApp.course.import.relation.MAIN_COURSE'],
        ])('should label a %s course', (relation, key) => {
            expect(component.relationLabelKey({ id: 1, relation })).toBe(key);
        });

        it('should not label a course without a known relation', () => {
            expect(component.relationLabelKey({ id: 1, relation: CourseRelation.OTHER })).toBeUndefined();
            expect(component.relationLabelKey({ id: 1 })).toBeUndefined();
        });

        it('should filter out target course from results', async () => {
            const coursesWithTarget = [...mockCourses, { id: 999, title: 'Target Course', shortName: 'TC', semester: 'WS2024' }];
            vi.spyOn(courseSearchService, 'search').mockReturnValue(
                of({
                    resultsOnPage: coursesWithTarget,
                    numberOfPages: 1,
                }),
            );

            component.open();
            await component.loadCourses();

            expect(component.courses()).toHaveLength(3);
            expect(component.courses().find((c) => c.id === 999)).toBeUndefined();
        });

        it('should handle error when loading courses', async () => {
            // Use status 403 since status 500 intentionally doesn't show alerts
            vi.spyOn(courseSearchService, 'search').mockReturnValue(throwError(() => ({ status: 403 })));
            const alertSpy = vi.spyOn(alertService, 'error');

            component.open();
            await component.loadCourses();

            expect(alertSpy).toHaveBeenCalledWith('error.http.403');
        });
    });

    describe('course selection', () => {
        beforeEach(() => {
            vi.spyOn(importService, 'getImportSummary').mockReturnValue(of(mockSummary));
        });

        it('should load summary when course is selected', async () => {
            await component.selectCourse(mockCourses[0]);

            expect(importService.getImportSummary).toHaveBeenCalledWith(999, 1);
            expect(component.sourceSummary()).toEqual(mockSummary);
            expect(component.currentStep()).toBe('selectOptions');
        });

        it('should go back to course selection', async () => {
            await component.selectCourse(mockCourses[0]);

            expect(component.currentStep()).toBe('selectOptions');

            component.backToCourseSelection();

            expect(component.currentStep()).toBe('selectCourse');
            expect(component.selectedCourse()).toBeUndefined();
            expect(component.sourceSummary()).toBeUndefined();
        });
    });

    describe('computed properties', () => {
        beforeEach(async () => {
            vi.spyOn(importService, 'getImportSummary').mockReturnValue(of(mockSummary));
            await component.selectCourse(mockCourses[0]);
        });

        it('should correctly compute hasExercises', () => {
            expect(component.hasExercises()).toBe(true);
        });

        it('should correctly compute hasLectures', () => {
            expect(component.hasLectures()).toBe(true);
        });

        it('should correctly compute hasExams', () => {
            expect(component.hasExams()).toBe(true);
        });

        it('should correctly compute hasCompetencies', () => {
            expect(component.hasCompetencies()).toBe(true);
        });

        it('should correctly compute hasTutorialGroups', () => {
            expect(component.hasTutorialGroups()).toBe(true);
        });

        it('should correctly compute hasFaqs', () => {
            expect(component.hasFaqs()).toBe(true);
        });

        it('should return false for canImport when no options selected', () => {
            expect(component.canImport()).toBe(false);
        });

        it('should return true for canImport when at least one option is selected', () => {
            component.importExercises.set(true);
            expect(component.canImport()).toBe(true);
        });
    });

    describe('import options with empty source', () => {
        const emptySummary: CourseSummaryDTO = {
            ...mockSummary,
            numberOfExercises: 0,
            numberOfLectures: 0,
            numberOfExams: 0,
            numberOfCompetencies: 0,
            numberOfTutorialGroups: 0,
            numberOfFaqs: 0,
        };

        beforeEach(async () => {
            vi.spyOn(importService, 'getImportSummary').mockReturnValue(of(emptySummary));
            await component.selectCourse(mockCourses[0]);
        });

        it('should return false for all has* computeds when source is empty', () => {
            expect(component.hasExercises()).toBe(false);
            expect(component.hasLectures()).toBe(false);
            expect(component.hasExams()).toBe(false);
            expect(component.hasCompetencies()).toBe(false);
            expect(component.hasTutorialGroups()).toBe(false);
            expect(component.hasFaqs()).toBe(false);
        });

        it('should return false for canImport even when options are selected if source is empty', () => {
            component.importExercises.set(true);
            component.importLectures.set(true);
            expect(component.canImport()).toBe(false);
        });
    });

    describe('execute import', () => {
        beforeEach(async () => {
            vi.spyOn(importService, 'getImportSummary').mockReturnValue(of(mockSummary));
            await component.selectCourse(mockCourses[0]);
        });

        it('should call importMaterial service and close dialog on success', async () => {
            vi.spyOn(importService, 'importMaterial').mockReturnValue(
                of({
                    exercisesImported: 15,
                    lecturesImported: 0,
                    examsImported: 0,
                    competenciesImported: 0,
                    tutorialGroupsImported: 0,
                    faqsImported: 0,
                    errors: [],
                }),
            );
            const successSpy = vi.spyOn(alertService, 'success');
            const closeSpy = vi.spyOn(component, 'close');
            const emitSpy = vi.spyOn(component.importCompleted, 'emit');

            component.importExercises.set(true);
            await component.executeImport();

            expect(importService.importMaterial).toHaveBeenCalledWith(999, {
                sourceCourseId: 1,
                importExercises: true,
                importLectures: false,
                importExams: false,
                importCompetencies: false,
                importTutorialGroups: false,
                importFaqs: false,
            });
            expect(successSpy).toHaveBeenCalled();
            expect(closeSpy).toHaveBeenCalled();
            expect(emitSpy).toHaveBeenCalledWith({ targetCourseId: 999, result: expect.objectContaining({ exercisesImported: 15 }) });
        });

        it('should warn instead of reporting success when the server reports failed items', async () => {
            vi.spyOn(importService, 'importMaterial').mockReturnValue(
                of({
                    exercisesImported: 1,
                    lecturesImported: 0,
                    examsImported: 0,
                    competenciesImported: 0,
                    tutorialGroupsImported: 0,
                    faqsImported: 0,
                    errors: ["Failed to import exercise 'Sorting': boom", "Failed to import exercise 'Trees': bang"],
                }),
            );
            const successSpy = vi.spyOn(alertService, 'success');
            const warningSpy = vi.spyOn(alertService, 'warning');
            const closeSpy = vi.spyOn(component, 'close');
            const emitSpy = vi.spyOn(component.importCompleted, 'emit');

            component.importExercises.set(true);
            await component.executeImport();

            expect(warningSpy).toHaveBeenCalledOnce();
            expect(warningSpy).toHaveBeenCalledWith('artemisApp.course.import.partialSuccess', {
                errors: "Failed to import exercise 'Sorting': boom; Failed to import exercise 'Trees': bang",
            });
            expect(successSpy).not.toHaveBeenCalled();
            // Whatever was imported must still refresh the course, so the dialog closes and announces the import.
            expect(closeSpy).toHaveBeenCalled();
            expect(emitSpy).toHaveBeenCalledWith({ targetCourseId: 999, result: expect.objectContaining({ exercisesImported: 1 }) });
        });

        it('reports an empty result without a success alert', async () => {
            const result = { exercisesImported: 0, lecturesImported: 0, examsImported: 0, competenciesImported: 0, tutorialGroupsImported: 0, faqsImported: 0 };
            vi.spyOn(importService, 'importMaterial').mockReturnValue(of(result));
            const info = vi.spyOn(alertService, 'info');
            const completed = vi.spyOn(component.importCompleted, 'emit');
            component.importExercises.set(true);
            await component.executeImport();
            expect(info).toHaveBeenCalledWith('artemisApp.course.import.noneImported');
            expect(completed).toHaveBeenCalledWith({ targetCourseId: 999, result });
        });

        it('keeps the import open and emits no completion when the request fails', async () => {
            vi.spyOn(importService, 'importMaterial').mockReturnValue(throwError(() => new Error('offline')));
            const close = vi.spyOn(component, 'close');
            const completed = vi.spyOn(component.importCompleted, 'emit');
            component.importExercises.set(true);
            await component.executeImport();
            expect(close).not.toHaveBeenCalled();
            expect(completed).not.toHaveBeenCalled();
            expect(component.isImporting()).toBe(false);
        });

        it('should not execute import when canImport is false', async () => {
            vi.spyOn(importService, 'importMaterial');

            // No options selected
            await component.executeImport();

            expect(importService.importMaterial).not.toHaveBeenCalled();
        });

        it('should not execute import when no course is selected', async () => {
            vi.spyOn(importService, 'importMaterial');

            component.selectedCourse.set(undefined);
            component.importExercises.set(true);
            await component.executeImport();

            expect(importService.importMaterial).not.toHaveBeenCalled();
        });
    });

    describe('search and pagination', () => {
        beforeEach(() => {
            vi.spyOn(courseSearchService, 'search').mockReturnValue(
                of({
                    resultsOnPage: mockCourses,
                    numberOfPages: 3,
                }),
            );
        });

        it('should reset page on search change', async () => {
            component.first.set(20);
            component.onSearchChange();
            await fixture.whenStable();

            expect(component.first()).toBe(0);
            expect(courseSearchService.search).toHaveBeenCalled();
        });

        it('should update pagination on page change', async () => {
            component.onPageChange(1);
            await fixture.whenStable();

            expect(component.first()).toBe(10);
            expect(component.rows()).toBe(10);
            expect(courseSearchService.search).toHaveBeenCalled();
        });
    });

    describe('header title', () => {
        it('should return selectCourse translation for first step', () => {
            component.currentStep.set('selectCourse');
            expect(component.headerTitle()).toBeDefined();
        });

        it('should return selectOptions translation for second step', () => {
            component.currentStep.set('selectOptions');
            expect(component.headerTitle()).toBeDefined();
        });
    });
});

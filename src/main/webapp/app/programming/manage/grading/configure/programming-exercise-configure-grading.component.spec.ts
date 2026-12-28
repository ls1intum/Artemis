import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DebugElement } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, ActivatedRouteSnapshot, Params, Router } from '@angular/router';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ProgrammingExerciseGradingStatistics } from 'app/programming/shared/entities/programming-exercise-test-case-statistics.model';
import { ProgrammingExerciseTestCase, Visibility } from 'app/programming/shared/entities/programming-exercise-test-case.model';
import { ProgrammingExercise, ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { StaticCodeAnalysisCategory, StaticCodeAnalysisCategoryState } from 'app/programming/shared/entities/static-code-analysis-category.model';
import { CategoryIssuesChartComponent } from 'app/programming/manage/grading/charts/category-issues-chart.component';
import { ScaCategoryDistributionChartComponent } from 'app/programming/manage/grading/charts/sca-category-distribution-chart.component';
import { TestCaseDistributionChartComponent } from 'app/programming/manage/grading/charts/test-case-distribution-chart.component';
import { TestCasePassedBuildsChartComponent } from 'app/programming/manage/grading/charts/test-case-passed-builds-chart.component';
import { ProgrammingExerciseConfigureGradingActionsComponent } from 'app/programming/manage/grading/configure-actions/programming-exercise-configure-grading-actions.component';
import { ProgrammingExerciseConfigureGradingStatusComponent } from 'app/programming/manage/grading/configure-status/programming-exercise-configure-grading-status.component';
import {
    ChartFilterType,
    EditableField,
    ProgrammingExerciseConfigureGradingComponent,
} from 'app/programming/manage/grading/configure/programming-exercise-configure-grading.component';
import { ProgrammingExerciseGradingSubmissionPolicyConfigurationActionsComponent } from 'app/programming/manage/grading/configure-submission-policy/programming-exercise-grading-submission-policy-configuration-actions.component';
import { ProgrammingExerciseGradingTableActionsComponent } from 'app/programming/manage/grading/table-actions/programming-exercise-grading-table-actions.component';
import { ProgrammingExerciseGradingService, StaticCodeAnalysisCategoryUpdate } from 'app/programming/manage/services/programming-exercise-grading.service';
import { ProgrammingExerciseWebsocketService } from 'app/programming/manage/services/programming-exercise-websocket.service';
import { ProgrammingExerciseService, ProgrammingExerciseTestCaseStateDTO } from 'app/programming/manage/services/programming-exercise.service';
import { ProgrammingBuildRunService } from 'app/programming/shared/services/programming-build-run.service';
import { ProgrammingExerciseReEvaluateButtonComponent } from 'app/programming/shared/actions/re-evaluate-button/programming-exercise-re-evaluate-button.component';
import { ProgrammingExerciseTriggerAllButtonComponent } from 'app/programming/shared/actions/trigger-all-button/programming-exercise-trigger-all-button.component';
import { SubmissionPolicyUpdateComponent } from 'app/exercise/submission-policy/submission-policy-update.component';
import { FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { RemoveKeysPipe } from 'app/foundation/pipes/remove-keys.pipe';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { TableEditableFieldComponent } from 'app/shared-ui/table/editable-field/table-editable-field.component';
import dayjs from 'dayjs/esm';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { Observable, Subject, of } from 'rxjs';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Course } from 'app/course/shared/entities/course.model';
import { MockActivatedRouteWithSubjects } from 'test/helpers/mocks/activated-route/mock-activated-route-with-subjects';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockFeatureToggleService } from 'test/helpers/mocks/service/mock-feature-toggle.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockProgrammingBuildRunService } from 'test/helpers/mocks/service/mock-programming-build-run.service';
import { MockProgrammingExerciseGradingService } from 'test/helpers/mocks/service/mock-programming-exercise-grading.service';
import { MockProgrammingExerciseWebsocketService } from 'test/helpers/mocks/service/mock-programming-exercise-websocket.service';
import { MockProgrammingExerciseService } from 'test/helpers/mocks/service/mock-programming-exercise.service';
import { expectElementToBeEnabled, getElement } from 'test/helpers/utils/general-test.utils';
import { ProgrammingExerciseGradingTasksTableComponent } from 'app/programming/manage/grading/tasks/programming-exercise-grading-tasks-table/programming-exercise-grading-tasks-table.component';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiDialogRef, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { MockDialogService } from 'test/helpers/mocks/service/mock-dialog.service';

import { SubmissionPolicyService } from 'app/programming/manage/services/submission-policy.service';
import { SubmissionPolicy, SubmissionPolicyType } from 'app/exercise/shared/entities/submission/submission-policy.model';

describe('ProgrammingExerciseConfigureGradingComponent', () => {
    let comp: ProgrammingExerciseConfigureGradingComponent;
    let fixture: ComponentFixture<ProgrammingExerciseConfigureGradingComponent>;
    let debugElement: DebugElement;

    let route: ActivatedRoute;
    let gradingService: ProgrammingExerciseGradingService;
    let programmingExerciseService: ProgrammingExerciseService;
    let dialogService: TumAetUiDialogService;

    let updateCategoriesStub: ReturnType<typeof vi.spyOn>;
    let resetCategoriesStub: ReturnType<typeof vi.spyOn>;
    let testCasesChangedStub: ReturnType<typeof vi.spyOn>;
    let getExerciseTestCaseStateStub: ReturnType<typeof vi.spyOn>;
    let loadExerciseStub: ReturnType<typeof vi.spyOn>;
    let loadStatisticsStub: ReturnType<typeof vi.spyOn>;
    let importCategoriesFromExerciseStub: ReturnType<typeof vi.spyOn>;
    let programmingExerciseWebsocketService: ProgrammingExerciseWebsocketService;

    let routeSubject: Subject<Params>;
    let testCasesChangedSubject: Subject<boolean>;
    let getExerciseTestCaseStateSubject: Subject<{ body: ProgrammingExerciseTestCaseStateDTO }>;

    const resetTableButton = '#reset-table-button';
    const testCasesNoUnsavedChanges = '#test-case-status-no-unsaved-changes';
    const testCasesUpdated = '#test-case-status-updated';
    const testCasesNoUpdated = '#test-case-status-no-updated';

    const exerciseId = 1;
    const exercise = {
        id: exerciseId,
        staticCodeAnalysisEnabled: true,
        maxPoints: 42,
        programmingLanguage: ProgrammingLanguage.JAVA,
    } as ProgrammingExercise;
    const testCases = [
        {
            id: 1,
            testName: 'testBubbleSort',
            active: true,
            weight: 1,
            bonusMultiplier: 1,
            bonusPoints: 0,
            visibility: Visibility.Always,
        },
        {
            id: 2,
            testName: 'testMergeSort',
            active: true,
            weight: 1,
            bonusMultiplier: 1,
            bonusPoints: 0,
            visibility: Visibility.AfterDueDate,
        },
        {
            id: 3,
            testName: 'otherTest',
            active: false,
            weight: 1,
            bonusMultiplier: 1,
            bonusPoints: 0,
            visibility: Visibility.Always,
        },
        {
            id: 4,
            testName: 'invisibleTestToStudents',
            active: true,
            weight: 1,
            bonusMultiplier: 1,
            bonusPoints: 0,
            visibility: Visibility.Never,
        },
    ] as ProgrammingExerciseTestCase[];
    const codeAnalysisCategories1 = [
        {
            id: 1,
            name: 'Bad Practice',
            state: StaticCodeAnalysisCategoryState.Graded,
            penalty: 1,
            maxPenalty: 10,
        },
        {
            id: 2,
            name: 'Styling',
            state: StaticCodeAnalysisCategoryState.Feedback,
            penalty: 0,
            maxPenalty: 0,
        },
    ] as StaticCodeAnalysisCategory[];
    const gradingStatistics = {
        numParticipations: 5,
        testCaseStatsMap: {
            testBubbleSort: { numPassed: 2, numFailed: 3 },
            testMergeSort: { numPassed: 1, numFailed: 4 },
            otherTest: { numPassed: 1, numFailed: 0 },
        },
        categoryIssuesMap: {
            'Bad Practice': { 1: 2, 2: 2, 3: 1 },
            Styling: { 0: 3, 2: 1, 5: 1 },
        },
    } as ProgrammingExerciseGradingStatistics;

    const getExerciseTestCasteStateDTO = (released: boolean, hasStudentResult: boolean, testCasesChanged: boolean, buildAndTestStudentSubmissionsAfterDueDate?: dayjs.Dayjs) => ({
        body: {
            released,
            hasStudentResult,
            testCasesChanged,
            buildAndTestStudentSubmissionsAfterDueDate,
        },
    });

    const getResetButton = () => {
        return getElement(debugElement, resetTableButton);
    };

    const getNoUnsavedChangesBadge = () => {
        return getElement(debugElement, testCasesNoUnsavedChanges);
    };

    const getUpdatedTestCaseBadge = () => {
        return getElement(debugElement, testCasesUpdated);
    };

    const getNoUpdatedTestCaseBadge = () => {
        return getElement(debugElement, testCasesNoUpdated);
    };

    const course = { id: 1, accuracyOfScores: 3 } as Course;
    let courseResponse: Observable<HttpResponse<Course>>;

    beforeEach(async () => {
        courseResponse = of(new HttpResponse({ body: course }));
        await TestBed.configureTestingModule({
            imports: [
                FaIconComponent,
                ProgrammingExerciseConfigureGradingComponent,
                ProgrammingExerciseConfigureGradingStatusComponent,
                ProgrammingExerciseGradingTableActionsComponent,
                TableEditableFieldComponent,
                MockComponent(ProgrammingExerciseConfigureGradingActionsComponent),
                MockComponent(ProgrammingExerciseGradingTasksTableComponent),
                MockComponent(ProgrammingExerciseGradingSubmissionPolicyConfigurationActionsComponent),
                MockComponent(SubmissionPolicyUpdateComponent),
                MockComponent(ProgrammingExerciseReEvaluateButtonComponent),
                MockComponent(ProgrammingExerciseTriggerAllButtonComponent),
                MockComponent(TestCasePassedBuildsChartComponent),
                MockComponent(TestCaseDistributionChartComponent),
                MockComponent(CategoryIssuesChartComponent),
                MockComponent(ScaCategoryDistributionChartComponent),
                MockPipe(RemoveKeysPipe),
                MockDirective(TranslateDirective),
            ],
            providers: [
                { provide: ProgrammingExerciseService, useFactory: () => Object.assign(new MockProgrammingExerciseService(), { findForExam: vi.fn() }) },
                { provide: ProgrammingExerciseWebsocketService, useClass: MockProgrammingExerciseWebsocketService },
                { provide: ProgrammingExerciseGradingService, useClass: MockProgrammingExerciseGradingService },
                { provide: ProgrammingBuildRunService, useClass: MockProgrammingBuildRunService },
                LocalStorageService,
                SessionStorageService,
                { provide: ActivatedRoute, useClass: MockActivatedRouteWithSubjects },
                { provide: Router, useClass: MockRouter },
                { provide: FeatureToggleService, useClass: MockFeatureToggleService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: TumAetUiDialogService, useClass: MockDialogService },
                MockProvider(AlertService),
                MockProvider(CourseManagementService, { findForManagement: () => courseResponse }),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(ProgrammingExerciseConfigureGradingComponent);
        debugElement = fixture.debugElement;
        comp = fixture.componentInstance as ProgrammingExerciseConfigureGradingComponent;

        gradingService = fixture.debugElement.injector.get(ProgrammingExerciseGradingService);
        route = fixture.debugElement.injector.get(ActivatedRoute);
        const router = fixture.debugElement.injector.get(Router);
        programmingExerciseWebsocketService = fixture.debugElement.injector.get(ProgrammingExerciseWebsocketService);
        programmingExerciseService = fixture.debugElement.injector.get(ProgrammingExerciseService);
        dialogService = fixture.debugElement.injector.get(TumAetUiDialogService);

        updateCategoriesStub = vi.spyOn(gradingService, 'updateCodeAnalysisCategories');
        resetCategoriesStub = vi.spyOn(gradingService, 'resetCategories');
        loadStatisticsStub = vi.spyOn(gradingService, 'getGradingStatistics');
        importCategoriesFromExerciseStub = vi.spyOn(gradingService, 'importCategoriesFromExercise');

        // @ts-ignore
        (router as MockRouter).setUrl('/');
        routeSubject = new Subject();
        // @ts-ignore
        (route as MockActivatedRouteWithSubjects).setSubject(routeSubject);
        route.snapshot = { paramMap: route.snapshot.paramMap, pathFromRoot: [{ params: {} }] } as ActivatedRouteSnapshot;

        testCasesChangedStub = vi.spyOn(programmingExerciseWebsocketService, 'getTestCaseState');
        getExerciseTestCaseStateStub = vi.spyOn(programmingExerciseService, 'getProgrammingExerciseTestCaseState');
        loadExerciseStub = vi.spyOn(programmingExerciseService, 'find');

        getExerciseTestCaseStateSubject = new Subject();

        testCasesChangedSubject = new Subject<boolean>();
        testCasesChangedStub.mockReturnValue(testCasesChangedSubject);
        getExerciseTestCaseStateStub.mockReturnValue(getExerciseTestCaseStateSubject);

        loadStatisticsStub.mockReturnValue(of(gradingStatistics));
        loadExerciseStub.mockReturnValue(of({ body: exercise }));
    });

    afterEach(() => {
        vi.restoreAllMocks();
        testCases.forEach((testCase) => {
            testCase.weight = 1;
            testCase.bonusMultiplier = 1;
            testCase.bonusPoints = 0;
        });
    });

    const initGradingComponent = ({
        tab = 'test-cases',
        released = true,
        hasStudentResult = true,
        testCasesChanged = false,
        hasBuildAndTestAfterDueDate = true,
        buildAndTestAfterDueDate = dayjs(),
        showInactive = false,
    } = {}) => {
        comp.ngOnInit();
        comp.showInactive = showInactive;

        routeSubject.next({ exerciseId, tab });
        getExerciseTestCaseStateSubject.next(
            getExerciseTestCasteStateDTO(released, hasStudentResult, testCasesChanged, hasBuildAndTestAfterDueDate ? buildAndTestAfterDueDate : undefined),
        );

        (gradingService as unknown as MockProgrammingExerciseGradingService).nextTestCases(testCases);
        (gradingService as unknown as MockProgrammingExerciseGradingService).nextCategories(codeAnalysisCategories1);
    };

    it('loads exam grading details from an ancestor exam route', () => {
        const examSnapshot = new ActivatedRouteSnapshot();
        examSnapshot.params = { examId: 7 };
        vi.spyOn(examSnapshot, 'pathFromRoot', 'get').mockReturnValue([examSnapshot]);
        route.snapshot = examSnapshot;
        const examFind = vi.spyOn(programmingExerciseService, 'findForExam').mockReturnValue(of(new HttpResponse({ body: exercise })));
        initGradingComponent();
        expect(examFind).toHaveBeenCalledExactlyOnceWith(exerciseId);
        expect(loadExerciseStub).not.toHaveBeenCalled();
        expect(comp.programmingExercise).toEqual(exercise);
    });

    it('should show the updatedTests badge when the exercise is released and has student results', () => {
        initGradingComponent();

        fixture.changeDetectorRef.detectChanges();

        expect(getNoUnsavedChangesBadge()).not.toBeNull();
        expect(getNoUpdatedTestCaseBadge()).not.toBeNull();
    });

    it('should not show the updatedTests badge when the exercise is released and has no student results', () => {
        initGradingComponent({ released: true, hasStudentResult: false });

        fixture.changeDetectorRef.detectChanges();

        expect(getNoUnsavedChangesBadge()).not.toBeNull();
        expect(getNoUpdatedTestCaseBadge()).toBeNull();
    });

    it('should not show the updatedTests badge when the exercise is not released and has student results (edge case)', () => {
        initGradingComponent({ released: false, hasStudentResult: true });

        fixture.changeDetectorRef.detectChanges();

        expect(getNoUnsavedChangesBadge()).not.toBeNull();
        expect(getNoUpdatedTestCaseBadge()).toBeNull();
    });

    it('should show that there are updated test cases if the testCasesChanged flat is set', () => {
        initGradingComponent({ testCasesChanged: true });

        fixture.changeDetectorRef.detectChanges();

        expect(getUpdatedTestCaseBadge()).not.toBeNull();
        expect(getNoUpdatedTestCaseBadge()).toBeNull();
    });

    it('should reset all categories when the reset button is clicked', () => {
        initGradingComponent({ tab: 'code-analysis' });
        fixture.changeDetectorRef.detectChanges();

        comp.updateEditedField(codeAnalysisCategories1[0], EditableField.STATE)(StaticCodeAnalysisCategoryState.Feedback);
        comp.updateEditedField(codeAnalysisCategories1[1], EditableField.STATE)(StaticCodeAnalysisCategoryState.Feedback);

        comp.updateEditedField(codeAnalysisCategories1[0], EditableField.PENALTY)(3);
        comp.updateEditedField(codeAnalysisCategories1[1], EditableField.PENALTY)(4);

        comp.updateEditedField(codeAnalysisCategories1[0], EditableField.MAX_PENALTY)(15);
        comp.updateEditedField(codeAnalysisCategories1[1], EditableField.MAX_PENALTY)(15);

        const updatedCategories: StaticCodeAnalysisCategory[] = [
            { ...codeAnalysisCategories1[0], state: StaticCodeAnalysisCategoryState.Feedback, penalty: 3, maxPenalty: 15 },
            { ...codeAnalysisCategories1[1], state: StaticCodeAnalysisCategoryState.Feedback, penalty: 4, maxPenalty: 15 },
        ];
        updateCategoriesStub.mockReturnValue(of(updatedCategories));

        // Save tests.
        comp.saveCategories();

        fixture.changeDetectorRef.detectChanges();

        expect(updateCategoriesStub).toHaveBeenCalledOnce();
        expect(comp.changedCategoryIds()).toHaveLength(0);

        testCasesChangedSubject.next(true);

        // Reset button is now enabled because the categories were saved.
        expect(comp.hasUpdatedGradingConfig()).toBe(true);

        fixture.changeDetectorRef.detectChanges();

        resetCategoriesStub.mockReturnValue(of(codeAnalysisCategories1));

        // Reset the stub to ensure that it function is called exactly once on category reset
        loadStatisticsStub.mockReset();

        const resetButton = getResetButton();
        expectElementToBeEnabled(resetButton);
        resetButton.click();

        fixture.changeDetectorRef.detectChanges();

        expect(resetCategoriesStub).toHaveBeenCalledOnce();
        expect(resetCategoriesStub).toHaveBeenCalledWith(exerciseId);
        expect(loadStatisticsStub).toHaveBeenCalledOnce();
        expect(loadStatisticsStub).toHaveBeenCalledWith(exerciseId);
        expect(comp.staticCodeAnalysisCategoriesForTable()).toEqual(codeAnalysisCategories1);
        expect(comp.changedCategoryIds()).toHaveLength(0);
    });

    it('should import a configuration from a different exercise', () => {
        const dialogRef = new TumAetUiDialogRef<ProgrammingExercise>(vi.fn(), vi.fn());
        const dialogOpenSpy = vi.spyOn(dialogService, 'open').mockReturnValue(dialogRef);

        initGradingComponent({ tab: 'code-analysis' });
        fixture.changeDetectorRef.detectChanges();

        const button = debugElement.query(By.css('#import-configuration-button'));

        button.nativeElement.click();

        // Verify dialog was opened with correct data
        expect(dialogOpenSpy).toHaveBeenCalledOnce();
        const dialogConfig = dialogOpenSpy.mock.calls[0][1] as { data?: { exerciseType?: string; programmingLanguage?: string } };
        expect(dialogConfig?.data?.exerciseType).toEqual(ExerciseType.PROGRAMMING);
        expect(dialogConfig?.data?.programmingLanguage).toEqual(ProgrammingLanguage.JAVA);

        // Simulate dialog closing with a selected exercise
        dialogRef.close({ id: 456 } as ProgrammingExercise);

        expect(importCategoriesFromExerciseStub).toHaveBeenCalledOnce();
        expect(importCategoriesFromExerciseStub).toHaveBeenCalledWith(exercise.id, 456);
    });

    it('should import categories and update the component', () => {
        initGradingComponent();

        const newConfiguration = new StaticCodeAnalysisCategory();
        importCategoriesFromExerciseStub.mockReturnValue(of(newConfiguration));

        comp.importCategories(5);

        expect(comp.staticCodeAnalysisCategoriesForTable()).toBe(newConfiguration);
        expect(comp.staticCodeAnalysisCategoriesForCharts()).toBe(newConfiguration);
        expect(comp.backupStaticCodeAnalysisCategories).toBe(newConfiguration);
    });

    it('should update sca category when an input field is updated', () => {
        initGradingComponent({ tab: 'code-analysis' });

        const gradedCategories = comp.staticCodeAnalysisCategoriesForTable().filter((category) => category.state === StaticCodeAnalysisCategoryState.Graded);
        expect(gradedCategories).not.toHaveLength(0);

        comp.updateEditedCategoryField(gradedCategories[0], EditableField.PENALTY)(20);
        comp.updateEditedCategoryField(gradedCategories[0], EditableField.MAX_PENALTY)(100);

        expect(comp.changedCategoryIds()).toEqual([gradedCategories[0].id]);

        const updatedCategory: StaticCodeAnalysisCategory = { ...gradedCategories[0], penalty: 20, maxPenalty: 100 };

        // Save weight.
        updateCategoriesStub.mockReturnValue(of([updatedCategory]));
        comp.saveCategories();

        expect(updateCategoriesStub).toHaveBeenCalledOnce();
        expect(updateCategoriesStub).toHaveBeenCalledWith(exerciseId, [StaticCodeAnalysisCategoryUpdate.from(updatedCategory)]);

        const categoryThatWasUpdated = comp.staticCodeAnalysisCategoriesForTable().find((category) => category.id === updatedCategory.id)!;
        expect(categoryThatWasUpdated.penalty).toBe(20);
        expect(categoryThatWasUpdated.maxPenalty).toBe(100);
        expect(comp.changedCategoryIds()).toHaveLength(0);

        testCasesChangedSubject.next(true);
        // Trigger button is now enabled because the tests were saved.
        expect(comp.hasUpdatedGradingConfig()).toBe(true);
    });

    it('should show the points of the test cases only once the course that specifies their rounding has loaded', () => {
        const courseSubject = new Subject<HttpResponse<Course>>();
        courseResponse = courseSubject;

        initGradingComponent();

        expect(comp.isLoading()).toBe(true);
        expect(comp.testCasePoints).toEqual({});

        courseSubject.next(new HttpResponse({ body: course }));
        courseSubject.complete();
        (gradingService as unknown as MockProgrammingExerciseGradingService).nextTestCases(testCases);

        expect(comp.isLoading()).toBe(false);
        expect(comp.course()).toBe(course);
        expect(Object.keys(comp.testCasePoints)).not.toHaveLength(0);
    });

    it('should not subscribe to the updates of the test cases when the page was left before the course loaded', () => {
        const courseSubject = new Subject<HttpResponse<Course>>();
        courseResponse = courseSubject;
        const subscribeForTestCaseUpdates = vi.spyOn(comp as any, 'subscribeForTestCaseUpdates');

        initGradingComponent();
        fixture.destroy();
        courseSubject.next(new HttpResponse({ body: course }));
        courseSubject.complete();

        expect(subscribeForTestCaseUpdates).not.toHaveBeenCalled();
    });

    it('should load the grading statistics correctly', () => {
        initGradingComponent({ tab: 'code-analysis' });
        fixture.changeDetectorRef.detectChanges();
        fixture.changeDetectorRef.detectChanges();

        expect(loadStatisticsStub).toHaveBeenCalledTimes(3);
        expect(loadStatisticsStub).toHaveBeenCalledWith(exerciseId);

        expect(comp.maxIssuesPerCategory()).toBe(5);
        expect(comp.gradingStatistics()).toEqual(gradingStatistics);

        expect(comp.staticCodeAnalysisCategoriesForCharts()).toEqual(codeAnalysisCategories1);

        const issuesMapForFirstCategory = comp.getIssuesMap(codeAnalysisCategories1[0].name);
        expect(issuesMapForFirstCategory).toEqual(gradingStatistics.categoryIssuesMap?.[codeAnalysisCategories1[0].name]);
        const issuesMapForSecondCategory = comp.getIssuesMap(codeAnalysisCategories1[1].name);
        expect(issuesMapForSecondCategory).toEqual(gradingStatistics.categoryIssuesMap?.[codeAnalysisCategories1[1].name]);
    });

    it('should not require confirmation if there are no unsaved changes', () => {
        initGradingComponent();

        expect(comp.canDeactivate()).toBe(true);
    });

    it('should require confirmation if there are unsaved changes', () => {
        initGradingComponent();
        comp.changedTestCaseIds.set([1, 2, 3]);

        // Ignore window confirm
        window.confirm = () => {
            return false;
        };

        expect(comp.canDeactivate()).toBe(false);
    });

    describe('test chart interaction', () => {
        it('should filter sca table correctly', () => {
            initGradingComponent({ tab: 'code-analysis' });
            fixture.changeDetectorRef.detectChanges();
            const scaCategoriesDisplayedByChart = comp.staticCodeAnalysisCategoriesForCharts();
            const expectedCategory = {
                id: 1,
                name: 'Bad Practice',
                state: StaticCodeAnalysisCategoryState.Graded,
                penalty: 1,
                maxPenalty: 10,
            };

            comp.filterByChart(1, ChartFilterType.CATEGORIES);

            expect(comp.staticCodeAnalysisCategoriesForTable()).toHaveLength(1);
            expect(comp.staticCodeAnalysisCategoriesForTable()).toEqual([expectedCategory]);
            expect(comp.staticCodeAnalysisCategoriesForCharts()).toEqual(scaCategoriesDisplayedByChart);
        });

        it('should update category accordingly if modified while chart filtering', () => {
            initGradingComponent({ tab: 'code-analysis' });
            fixture.changeDetectorRef.detectChanges();
            fixture.changeDetectorRef.detectChanges();
            comp.filterByChart(1, ChartFilterType.CATEGORIES);
            fixture.changeDetectorRef.detectChanges();
            const gradedCategory = comp.staticCodeAnalysisCategoriesForTable().find((category) => category.id === 1)!;
            comp.updateEditedCategoryField(gradedCategory, EditableField.PENALTY)(10);
            comp.updateEditedCategoryField(gradedCategory, EditableField.MAX_PENALTY)(50);

            const currentlyDisplayedCategory = {
                id: 1,
                name: 'Bad Practice',
                state: StaticCodeAnalysisCategoryState.Graded,
                penalty: 10,
                maxPenalty: 50,
            };

            expect(comp.staticCodeAnalysisCategoriesForTable()).toHaveLength(1);
            expect(comp.staticCodeAnalysisCategoriesForTable()).toEqual([currentlyDisplayedCategory]);
            expect(comp.staticCodeAnalysisCategoriesForCharts()).toContainEqual(currentlyDisplayedCategory);

            // we reset the table
            comp.filterByChart(-5, ChartFilterType.CATEGORIES);
            const expectedCategories = codeAnalysisCategories1
                .filter((category) => category.state !== StaticCodeAnalysisCategoryState.Inactive)
                .map((category) => (category.id !== 1 ? category : currentlyDisplayedCategory));

            expect(comp.staticCodeAnalysisCategoriesForTable()).toEqual(expectedCategories);
        });
    });

    describe('SCA category sort comparators', () => {
        const categoryColumnComparator = (field: string) => comp.codeAnalysisColumns().find((column) => column.field === field)!.sortComparator!;

        const makeCategory = (overrides: Partial<StaticCodeAnalysisCategory>): StaticCodeAnalysisCategory =>
            ({ id: 0, name: 'cat', state: StaticCodeAnalysisCategoryState.Inactive, penalty: 0, maxPenalty: 0, ...overrides }) as StaticCodeAnalysisCategory;

        it('should order categories by semantic state (Inactive < Feedback < Graded)', () => {
            const comparator = categoryColumnComparator('state');
            const inactive = makeCategory({ state: StaticCodeAnalysisCategoryState.Inactive });
            const feedback = makeCategory({ state: StaticCodeAnalysisCategoryState.Feedback });
            const graded = makeCategory({ state: StaticCodeAnalysisCategoryState.Graded });

            const sorted = [graded, inactive, feedback].sort(comparator);
            expect(sorted.map((category) => category.state)).toEqual([
                StaticCodeAnalysisCategoryState.Inactive,
                StaticCodeAnalysisCategoryState.Feedback,
                StaticCodeAnalysisCategoryState.Graded,
            ]);
        });

        it('should order by state first, then by penalty within graded categories (penalty ignored for non-graded)', () => {
            const comparator = categoryColumnComparator('penalty');
            const gradedLow = makeCategory({ state: StaticCodeAnalysisCategoryState.Graded, penalty: 1 });
            const gradedHigh = makeCategory({ state: StaticCodeAnalysisCategoryState.Graded, penalty: 5 });
            const feedbackHighPenalty = makeCategory({ state: StaticCodeAnalysisCategoryState.Feedback, penalty: 99 });

            const sorted = [gradedHigh, feedbackHighPenalty, gradedLow].sort(comparator);
            expect(sorted).toEqual([feedbackHighPenalty, gradedLow, gradedHigh]);
        });

        it('should order by state first, then by maxPenalty within graded categories', () => {
            const comparator = categoryColumnComparator('maxPenalty');
            const gradedLow = makeCategory({ state: StaticCodeAnalysisCategoryState.Graded, maxPenalty: 3 });
            const gradedHigh = makeCategory({ state: StaticCodeAnalysisCategoryState.Graded, maxPenalty: 10 });
            const feedbackHighMax = makeCategory({ state: StaticCodeAnalysisCategoryState.Feedback, maxPenalty: 99 });

            const sorted = [gradedHigh, feedbackHighMax, gradedLow].sort(comparator);
            expect(sorted).toEqual([feedbackHighMax, gradedLow, gradedHigh]);
        });

        it('should order by total detected issues, using state as a tie-breaker', () => {
            comp.gradingStatistics.set(gradingStatistics);
            const comparator = categoryColumnComparator('detectedIssues');
            // 'Bad Practice' (Graded) and 'Styling' (Feedback) both sum to 5 issues → the tie is broken by state.
            const badPractice = codeAnalysisCategories1[0];
            const styling = codeAnalysisCategories1[1];
            const noIssues = makeCategory({ name: 'Unknown', state: StaticCodeAnalysisCategoryState.Graded });

            expect(comparator(styling, badPractice)).toBeLessThan(0);
            expect(comparator(badPractice, styling)).toBeGreaterThan(0);
            // 0 issues sorts before categories with 5 issues regardless of state.
            expect(comparator(noIssues, badPractice)).toBeLessThan(0);
        });
    });
    describe('submission policy lifecycle', () => {
        beforeEach(() => {
            comp.programmingExercise = { ...exercise, submissionPolicy: { type: SubmissionPolicyType.LOCK_REPOSITORY, submissionLimit: 5, active: false } };
        });

        it('commits a newly created policy only after the server accepts it', () => {
            const response = new Subject<SubmissionPolicy>();
            const policy = comp.programmingExercise.submissionPolicy!;
            const add = vi.spyOn(TestBed.inject(SubmissionPolicyService), 'addSubmissionPolicyToProgrammingExercise').mockReturnValue(response);
            comp.hadPolicyBefore.set(false);
            comp.updateSubmissionPolicy();
            expect(add).toHaveBeenCalledExactlyOnceWith(policy, 1);
            expect(comp.isSaving()).toBe(true);
            expect(comp.hadPolicyBefore()).toBe(false);
            response.next({ ...policy, id: 9 });
            expect(comp.programmingExercise.submissionPolicy?.id).toBe(9);
            expect(comp.hadPolicyBefore()).toBe(true);
            expect(comp.isSaving()).toBe(false);
            response.complete();
        });

        it('removes an existing policy selected as NONE after the server accepts it', () => {
            comp.programmingExercise.submissionPolicy = { type: SubmissionPolicyType.NONE };
            comp.hadPolicyBefore.set(true);
            const response = new Subject<HttpResponse<void>>();
            const remove = vi.spyOn(TestBed.inject(SubmissionPolicyService), 'removeSubmissionPolicyFromProgrammingExercise').mockReturnValue(response);
            comp.updateSubmissionPolicy();
            expect(remove).toHaveBeenCalledExactlyOnceWith(1);
            expect(comp.programmingExercise.submissionPolicy?.type).toBe(SubmissionPolicyType.NONE);
            expect(comp.isSaving()).toBe(true);
            response.next(new HttpResponse<void>());
            expect(comp.programmingExercise.submissionPolicy).toBeUndefined();
            expect(comp.hadPolicyBefore()).toBe(false);
            expect(comp.isSaving()).toBe(false);
            response.complete();
        });

        it.each([false, true])('updates an existing policy and releases saving after rejected=%s', (rejected) => {
            const response = new Subject<SubmissionPolicy>();
            const policy = comp.programmingExercise.submissionPolicy;
            const update = vi.spyOn(TestBed.inject(SubmissionPolicyService), 'updateSubmissionPolicyToProgrammingExercise').mockReturnValue(response);
            comp.hadPolicyBefore.set(true);
            comp.updateSubmissionPolicy();
            expect(update).toHaveBeenCalledExactlyOnceWith(policy, 1);
            expect(comp.isSaving()).toBe(true);
            if (rejected) response.error(new Error('Rejected'));
            else {
                response.next(policy!);
                response.complete();
            }
            expect(comp.isSaving()).toBe(false);
            expect(comp.programmingExercise.submissionPolicy).toBe(policy);
            expect(comp.hadPolicyBefore()).toBe(true);
        });

        it.each([false, true])('changes policy activation only after successful response, initially active=%s', (active) => {
            comp.programmingExercise.submissionPolicy!.active = active;
            const response = new Subject<HttpResponse<void>>();
            const method = active ? 'disableSubmissionPolicyOfProgrammingExercise' : 'enableSubmissionPolicyOfProgrammingExercise';
            const toggle = vi.spyOn(TestBed.inject(SubmissionPolicyService), method).mockReturnValue(response);
            comp.toggleSubmissionPolicy();
            expect(toggle).toHaveBeenCalledExactlyOnceWith(1);
            expect(comp.isSaving()).toBe(true);
            expect(comp.programmingExercise.submissionPolicy?.active).toBe(active);
            response.next(new HttpResponse<void>());
            expect(comp.programmingExercise.submissionPolicy?.active).toBe(!active);
            expect(comp.isSaving()).toBe(false);
            response.complete();
        });
    });
});

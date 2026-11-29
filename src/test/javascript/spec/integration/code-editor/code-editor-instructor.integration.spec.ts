import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { type MockInstance } from 'vitest';

// Mock y-monaco so MonacoBinding does not require a real Monaco editor instance. Without this,
// Vite tries to transform the real y-monaco.js, whose `monaco-editor/esm/...` deep import is not
// covered by the bare `monaco-editor` -> mock alias and fails to resolve.
vi.mock('y-monaco', () => {
    // Use a real `function` (not an arrow) so the production code can invoke it with `new`.
    const MockMonacoBinding = vi.fn(function (this: any) {
        this.destroy = vi.fn();
    });
    return { MonacoBinding: MockMonacoBinding };
});

import { ComponentFixture, TestBed } from '@angular/core/testing';
import dayjs from 'dayjs/esm';
import { provideTranslateService } from '@ngx-translate/core';
import { JhiLanguageHelper } from 'app/core/language/shared/language.helper';
import { AccountService } from 'app/core/auth/account.service';
import { ActivatedRoute, Params, Router } from '@angular/router';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { BehaviorSubject, of, Subject, throwError } from 'rxjs';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { CommitState, DomainType, FileType, RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { problemStatement } from 'test/helpers/sample/problemStatement.json';
import { MockProgrammingExerciseParticipationService } from 'test/helpers/mocks/service/mock-programming-exercise-participation.service';
import { CodeEditorInstructorAndEditorContainerComponent } from 'app/programming/manage/code-editor/instructor-and-editor-container/code-editor-instructor-and-editor-container.component';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { MockCourseExerciseService } from 'test/helpers/mocks/service/mock-course-exercise.service';
import {
    CodeEditorBuildLogService,
    CodeEditorRepositoryFileService,
    CodeEditorRepositoryService,
} from 'app/programming/shared/code-editor/services/code-editor-repository.service';
import { ResultService } from 'app/exercise/result/result.service';
import { ResultApi } from 'app/openapi/api/result-api';
import { DomainService } from 'app/programming/shared/code-editor/services/code-editor-domain.service';
import { TemplateProgrammingExerciseParticipation } from 'app/exercise/shared/entities/participation/template-programming-exercise-participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { Course } from 'app/course/shared/entities/course.model';
import { HyperionGenerationActivityFacade } from 'app/hyperion/exercise-generation/hyperion-generation-activity.facade';
import { CodeEditorFileSyncService } from 'app/exercise/synchronization/services/code-editor-file-sync.service';
import { ExerciseEditorSyncTarget } from 'app/exercise/synchronization/services/exercise-editor-sync.service';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { SolutionProgrammingExerciseParticipation } from 'app/exercise/shared/entities/participation/solution-programming-exercise-participation.model';
import { MockActivatedRouteWithSubjects } from 'test/helpers/mocks/activated-route/mock-activated-route-with-subjects';
import { MockResultService } from 'test/helpers/mocks/service/mock-result.service';
import { MockCodeEditorRepositoryService } from 'test/helpers/mocks/service/mock-code-editor-repository.service';
import { MockCodeEditorBuildLogService } from 'test/helpers/mocks/service/mock-code-editor-build-log.service';
import { MockCodeEditorRepositoryFileService } from 'test/helpers/mocks/service/mock-code-editor-repository-file.service';
import { MockParticipationWebsocketService } from 'test/helpers/mocks/service/mock-participation-websocket.service';
import { MockParticipationService } from 'test/helpers/mocks/service/mock-participation.service';
import { MockProgrammingExerciseService } from 'test/helpers/mocks/service/mock-programming-exercise.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { MockComponent, MockPipe, MockProvider } from 'ng-mocks';
import { CodeEditorContainerComponent } from 'app/programming/manage/code-editor/container/code-editor-container.component';
import { IncludedInScoreBadgeComponent } from 'app/exercise/exercise-headers/included-in-score-badge/included-in-score-badge.component';
import { ProgrammingExerciseInstructorExerciseStatusComponent } from 'app/programming/manage/status/programming-exercise-instructor-exercise-status.component';
import { UpdatingResultComponent } from 'app/exercise/result/updating-result/updating-result.component';
import { ProgrammingExerciseStudentTriggerBuildButtonComponent } from 'app/programming/shared/actions/trigger-build-button/student/programming-exercise-student-trigger-build-button.component';
import { ProgrammingExerciseEditableInstructionComponent } from 'app/programming/manage/instructions-editor/programming-exercise-editable-instruction.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CodeEditorGridComponent } from 'app/programming/shared/code-editor/layout/code-editor-grid/code-editor-grid.component';
import { CodeEditorActionsComponent } from 'app/programming/shared/code-editor/actions/code-editor-actions.component';
import { CodeEditorFileBrowserComponent } from 'app/programming/manage/code-editor/file-browser/code-editor-file-browser.component';
import { CodeEditorBuildOutputComponent } from 'app/programming/manage/code-editor/build-output/code-editor-build-output.component';
import { KeysPipe } from 'app/foundation/pipes/keys.pipe';
import { CodeEditorInstructionsComponent } from 'app/programming/shared/code-editor/instructions/code-editor-instructions.component';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ProgrammingExerciseInstructionComponent } from 'app/programming/shared/instructions-render/programming-exercise-instruction.component';
import { ProgrammingExerciseInstructionAnalysisComponent } from 'app/programming/manage/instructions-editor/analysis/programming-exercise-instruction-analysis.component';
import { ResultComponent } from 'app/exercise/result/result.component';
import { ProgrammingExerciseInstructionStepWizardComponent } from 'app/programming/shared/instructions-render/step-wizard/programming-exercise-instruction-step-wizard.component';
import { ProgrammingExerciseInstructionTaskStatusComponent } from 'app/programming/shared/instructions-render/task/programming-exercise-instruction-task-status.component';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { CodeEditorMonacoComponent } from 'app/programming/shared/code-editor/monaco/code-editor-monaco.component';
import { MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';

describe('CodeEditorInstructorIntegration', () => {
    let comp: CodeEditorInstructorAndEditorContainerComponent;
    let containerFixture: ComponentFixture<CodeEditorInstructorAndEditorContainerComponent>;
    let domainService: DomainService;
    let route: ActivatedRoute;

    let checkIfRepositoryIsCleanStub: MockInstance;
    let getRepositoryContentStub: MockInstance;
    let subscribeForLatestResultOfParticipationStub: MockInstance;
    let getFeedbackDetailsForResultStub: MockInstance;
    let getBuildLogsStub: MockInstance;
    let findWithParticipationsStub: MockInstance;
    let getLatestResultWithFeedbacksStub: MockInstance;
    let navigateSpy: MockInstance;

    let checkIfRepositoryIsCleanSubject: Subject<{ isClean: boolean }>;
    let getRepositoryContentSubject: Subject<{ [fileName: string]: FileType }>;
    let subscribeForLatestResultOfParticipationSubject: BehaviorSubject<Result | null>;
    let findWithParticipationsSubject: Subject<{ body: ProgrammingExercise }>;
    let routeSubject: Subject<Params>;

    const mockProfileInfo = { activeModuleFeatures: ['iris'] } as ProfileInfo;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [
                FaIconComponent,
                CodeEditorInstructorAndEditorContainerComponent,
                CodeEditorContainerComponent,
                KeysPipe,
                CodeEditorInstructionsComponent,
                MockComponent(CodeEditorGridComponent),
                MockComponent(CodeEditorActionsComponent),
                MockComponent(CodeEditorFileBrowserComponent),
                MockComponent(CodeEditorMonacoComponent),
                CodeEditorBuildOutputComponent,
                MockPipe(ArtemisDatePipe),
                MockComponent(IncludedInScoreBadgeComponent),
                ProgrammingExerciseInstructorExerciseStatusComponent,
                UpdatingResultComponent,
                MockComponent(ProgrammingExerciseStudentTriggerBuildButtonComponent),
                ProgrammingExerciseEditableInstructionComponent,
                MockComponent(MarkdownEditorMonacoComponent),
                ProgrammingExerciseInstructionComponent,
                MockComponent(ProgrammingExerciseInstructionAnalysisComponent),
                MockPipe(ArtemisTranslatePipe),
                MockComponent(ResultComponent),
                MockComponent(ProgrammingExerciseInstructionStepWizardComponent),
                MockComponent(ProgrammingExerciseInstructionTaskStatusComponent),
            ],
            providers: [
                JhiLanguageHelper,
                { provide: Router, useClass: MockRouter },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ActivatedRoute, useClass: MockActivatedRouteWithSubjects },
                SessionStorageService,
                { provide: ResultService, useClass: MockResultService },
                LocalStorageService,
                { provide: CourseExerciseService, useClass: MockCourseExerciseService },
                { provide: CodeEditorRepositoryService, useClass: MockCodeEditorRepositoryService },
                { provide: CodeEditorRepositoryFileService, useClass: MockCodeEditorRepositoryFileService },
                { provide: CodeEditorBuildLogService, useClass: MockCodeEditorBuildLogService },
                { provide: ParticipationWebsocketService, useClass: MockParticipationWebsocketService },
                { provide: ResultService, useClass: MockResultService },
                { provide: ParticipationService, useFactory: () => Object.assign(new MockParticipationService(), { delete: vi.fn() }) },
                {
                    provide: ProgrammingExerciseParticipationService,
                    useClass: MockProgrammingExerciseParticipationService,
                },
                { provide: ProgrammingExerciseService, useClass: MockProgrammingExerciseService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                // Keeps CodeEditorActionsComponent and ResultComponent from opening real dialogs.
                { provide: TumAetUiDialogService, useValue: { open: vi.fn(() => ({ onClose: of(undefined) })) } },
                MockProvider(ProfileService, {
                    getProfileInfo: () => mockProfileInfo,
                }),
                provideHttpClient(),
                provideHttpClientTesting(),
                provideTranslateService(),
            ],
        }).compileComponents();
        containerFixture = TestBed.createComponent(CodeEditorInstructorAndEditorContainerComponent);
        comp = containerFixture.componentInstance;
        const codeEditorRepositoryService = TestBed.inject(CodeEditorRepositoryService);
        const codeEditorRepositoryFileService = TestBed.inject(CodeEditorRepositoryFileService);
        const participationWebsocketService = TestBed.inject(ParticipationWebsocketService);
        const resultApi = TestBed.inject(ResultApi);
        const buildLogService = TestBed.inject(CodeEditorBuildLogService);
        const programmingExerciseParticipationService = TestBed.inject(ProgrammingExerciseParticipationService);
        const programmingExerciseService = TestBed.inject(ProgrammingExerciseService);
        domainService = TestBed.inject(DomainService);
        route = TestBed.inject(ActivatedRoute);
        TestBed.inject(Router);
        checkIfRepositoryIsCleanSubject = new Subject<{ isClean: boolean }>();
        getRepositoryContentSubject = new Subject<{ [fileName: string]: FileType }>();
        subscribeForLatestResultOfParticipationSubject = new BehaviorSubject<Result | null>(null);
        findWithParticipationsSubject = new Subject<{ body: ProgrammingExercise }>();
        routeSubject = new Subject<Params>();
        // @ts-ignore
        (route as MockActivatedRouteWithSubjects).setSubject(routeSubject);
        checkIfRepositoryIsCleanStub = vi.spyOn(codeEditorRepositoryService, 'getStatus');
        getRepositoryContentStub = vi.spyOn(codeEditorRepositoryFileService, 'getRepositoryContent');
        subscribeForLatestResultOfParticipationStub = vi.spyOn(participationWebsocketService, 'subscribeForLatestResultOfParticipation');
        getFeedbackDetailsForResultStub = vi.spyOn(resultApi, 'getResultDetails');
        getLatestResultWithFeedbacksStub = vi
            .spyOn(programmingExerciseParticipationService, 'getLatestResultWithFeedback')
            .mockReturnValue(throwError(() => new Error('no result')));
        getBuildLogsStub = vi.spyOn(buildLogService, 'getBuildLogs');
        navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate');
        findWithParticipationsStub = vi.spyOn(programmingExerciseService, 'findWithTemplateAndSolutionParticipationAndResults');
        findWithParticipationsStub.mockReturnValue(findWithParticipationsSubject);
        subscribeForLatestResultOfParticipationStub.mockReturnValue(subscribeForLatestResultOfParticipationSubject);
        getRepositoryContentStub.mockReturnValue(getRepositoryContentSubject);
        checkIfRepositoryIsCleanStub.mockReturnValue(checkIfRepositoryIsCleanSubject);
    });

    afterEach(() => {
        vi.restoreAllMocks();

        subscribeForLatestResultOfParticipationSubject = new BehaviorSubject<Result | null>(null);
        subscribeForLatestResultOfParticipationStub.mockReturnValue(subscribeForLatestResultOfParticipationSubject);

        routeSubject = new Subject<Params>();
        // @ts-ignore
        (route as MockActivatedRouteWithSubjects).setSubject(routeSubject);

        findWithParticipationsSubject = new Subject<{ body: ProgrammingExercise }>();
        findWithParticipationsStub.mockReturnValue(findWithParticipationsSubject);

        checkIfRepositoryIsCleanSubject = new Subject<{ isClean: boolean }>();
        checkIfRepositoryIsCleanStub.mockReturnValue(checkIfRepositoryIsCleanSubject);

        getRepositoryContentSubject = new Subject<{ [p: string]: FileType }>();
        getRepositoryContentStub.mockReturnValue(getRepositoryContentSubject);
    });

    const initContainer = (exercise: ProgrammingExercise, routeParams?: any) => {
        comp.ngOnInit();
        routeSubject.next({ exerciseId: 1, ...routeParams });
        expect(comp.codeEditorContainer()).toBeUndefined(); // Have to use this as it's a component
        expect(findWithParticipationsStub).toHaveBeenCalledOnce();
        expect(findWithParticipationsStub).toHaveBeenCalledWith(exercise.id);
        expect(comp.loadingState()).toBe(comp.LOADING_STATE.INITIALIZING);
    };

    it('stops collaboration at course end and keeps staff repositories read-only when switching repositories', () => {
        vi.useFakeTimers();
        try {
            const course = new Course();
            course.id = 1;
            course.endDate = dayjs().add(1, 'minute');
            const exercise = new ProgrammingExercise(course, undefined);
            exercise.id = 1;
            exercise.templateParticipation!.id = 3;
            exercise.templateParticipation!.repositoryUri = 'template';
            exercise.solutionParticipation!.id = 4;
            exercise.solutionParticipation!.repositoryUri = 'solution';
            exercise.studentParticipations = [{ id: 5 }];

            initContainer(exercise);
            findWithParticipationsSubject.next({ body: exercise });
            containerFixture.detectChanges();
            const editor = comp.codeEditorContainer()!;
            const sync = editor.fileSyncService()!;
            const stop = vi.spyOn(sync, 'reset');
            const init = vi.spyOn(sync, 'init');
            const openFile = vi.spyOn(sync, 'openFile');
            expect(editor.editable()).toBe(true);

            vi.advanceTimersByTime(60_001);
            containerFixture.detectChanges();
            expect(editor.editable()).toBe(false);
            expect(editor.fileSyncService()).toBeUndefined();
            expect(stop).toHaveBeenCalled();

            domainService.setDomain([DomainType.PARTICIPATION, exercise.solutionParticipation!]);
            containerFixture.detectChanges();
            editor.onFileLoad.emit('Solution.java');
            expect(comp.selectedRepository).toBe(RepositoryType.SOLUTION);
            expect(editor.editable()).toBe(false);
            expect(init).not.toHaveBeenCalled();
            expect(openFile).not.toHaveBeenCalled();

            domainService.setDomain([DomainType.PARTICIPATION, exercise.studentParticipations[0]]);
            containerFixture.detectChanges();
            expect(comp.selectedRepository).toBe(RepositoryType.ASSIGNMENT);
            expect(editor.editable()).toBe(true);
            expect(editor.fileSyncService()).toBeUndefined();
        } finally {
            vi.useRealTimers();
        }
    });

    it('changes the collaboration target when switching from the template to an auxiliary repository and then to tests', () => {
        const exercise = new ProgrammingExercise({ id: 1 }, undefined);
        exercise.id = 1;
        exercise.templateParticipation!.id = 3;
        exercise.templateParticipation!.repositoryUri = 'template';
        exercise.auxiliaryRepositories = [{ id: 7, name: 'test-data' }];
        const sync = TestBed.inject(CodeEditorFileSyncService);
        const init = vi.spyOn(sync, 'init');
        const stop = vi.spyOn(sync, 'reset');

        initContainer(exercise);
        findWithParticipationsSubject.next({ body: exercise });
        containerFixture.detectChanges();
        routeSubject.next({ exerciseId: 1, repositoryType: RepositoryType.AUXILIARY, repositoryId: 7 });
        containerFixture.detectChanges();
        expect(comp.selectedAuxiliaryRepositoryName).toBe('test-data');
        expect(comp.codeEditorContainer()!.selectedAuxiliaryRepositoryId()).toBe(7);
        expect(init).toHaveBeenLastCalledWith(1, ExerciseEditorSyncTarget.AUXILIARY_REPOSITORY, 7);

        stop.mockClear();
        init.mockClear();
        routeSubject.next({ exerciseId: 1, repositoryType: RepositoryType.TESTS });
        containerFixture.detectChanges();
        expect(stop).toHaveBeenCalledBefore(init);
        expect(init).toHaveBeenCalledExactlyOnceWith(1, ExerciseEditorSyncTarget.TESTS_REPOSITORY, undefined);
        expect(comp.codeEditorContainer()!.selectedAuxiliaryRepositoryId()).toBeUndefined();
    });

    it('creates an assignment repository and returns to the template when the selected assignment is deleted', () => {
        const exercise = new ProgrammingExercise({ id: 1 }, undefined);
        exercise.id = 1;
        exercise.isAtLeastInstructor = true;
        exercise.templateParticipation!.id = 3;
        exercise.templateParticipation!.repositoryUri = 'template';
        const assignment: ProgrammingExerciseStudentParticipation = { id: 5, repositoryUri: 'assignment' };
        const created = new Subject<ProgrammingExerciseStudentParticipation>();
        const deleted = new Subject<HttpResponse<void>>();
        const start = vi.spyOn(TestBed.inject(CourseExerciseService), 'startExercise').mockReturnValue(created);
        const remove = vi.spyOn(TestBed.inject(ParticipationService), 'delete').mockReturnValue(deleted);

        initContainer(exercise);
        findWithParticipationsSubject.next({ body: exercise });
        containerFixture.detectChanges();
        comp.createAssignmentParticipation();
        expect(start).toHaveBeenCalledWith(1, exercise);
        expect(comp.loadingState()).toBe(comp.LOADING_STATE.CREATING_ASSIGNMENT_REPO);
        created.next(assignment);
        expect(comp.exercise()?.studentParticipations).toEqual([assignment]);
        expect(comp.loadingState()).toBe(comp.LOADING_STATE.CLEAR);

        domainService.setDomain([DomainType.PARTICIPATION, assignment]);
        expect(comp.selectedRepository).toBe(RepositoryType.ASSIGNMENT);
        comp.deleteAssignmentParticipation();
        expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.TEMPLATE, 3], { relativeTo: route });
        expect(remove).toHaveBeenCalledWith(5, { deleteBuildPlan: true, deleteRepository: true });
        expect(comp.loadingState()).toBe(comp.LOADING_STATE.DELETING_ASSIGNMENT_REPO);
        deleted.next(new HttpResponse<void>());
        expect(comp.exercise()?.studentParticipations).toEqual([]);
        expect(comp.loadingState()).toBe(comp.LOADING_STATE.CLEAR);
    });

    it('preserves real editor files after remote invalidation blocks a repository switch, but allows saved uncommitted navigation', async () => {
        const course = new Course();
        course.id = 1;
        const exercise = new ProgrammingExercise(course, undefined);
        exercise.id = 1;
        exercise.problemStatement = problemStatement;
        exercise.templateParticipation!.id = 3;
        exercise.templateParticipation!.repositoryUri = 'template';
        exercise.solutionParticipation!.id = 4;
        exercise.solutionParticipation!.repositoryUri = 'solution';
        initContainer(exercise);
        findWithParticipationsSubject.next({ body: exercise });
        containerFixture.detectChanges();
        const editor = comp.codeEditorContainer()!;
        editor.onFileContentChange({ fileName: 'App.java', text: 'unsaved local code' });
        const initialize = vi.spyOn(editor, 'initializeProperties');
        const reset = vi.spyOn(TestBed.inject(CodeEditorFileSyncService), 'reset');
        const setDomain = vi.spyOn(domainService, 'setDomain');

        containerFixture.debugElement.injector.get(HyperionGenerationActivityFacade).exerciseContentsInvalidated.next('saved');
        containerFixture.detectChanges();
        expect(editor.editable()).toBe(false);

        const switched = await comp.selectSolutionParticipation();
        comp.saveChangesAndSelectDomain([DomainType.PARTICIPATION, exercise.solutionParticipation!]);

        expect(editor.unsavedFiles).toEqual({ 'App.java': 'unsaved local code' });
        expect(switched).toBe(false);
        expect(navigateSpy).not.toHaveBeenCalled();
        expect(setDomain).not.toHaveBeenCalled();
        expect(initialize).not.toHaveBeenCalled();
        expect(reset).not.toHaveBeenCalled();
        expect(comp.selectedRepository).toBe(RepositoryType.TEMPLATE);

        editor.unsavedFiles = {};
        editor.commitState = CommitState.UNCOMMITTED_CHANGES;
        await comp.selectSolutionParticipation();

        expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.SOLUTION, 4], expect.any(Object));
    });

    it('should load the exercise and select the template participation if no participation id is provided', () => {
        vi.resetModules();
        const result = { id: 9 } as Result;
        const submission = { id: 1, buildFailed: false, results: [result] } as Submission;
        result.submission = submission;

        // @ts-ignore
        const exercise = {
            id: 1,
            problemStatement,
            studentParticipations: [{ id: 2, repositoryUri: 'test' }],
            templateParticipation: { id: 3, repositoryUri: 'test2', submissions: [submission] },
            solutionParticipation: { id: 4, repositoryUri: 'test3' },
            course: { id: 1 },
        } as ProgrammingExercise;
        exercise.studentParticipations = exercise.studentParticipations?.map((p) => {
            p.exercise = exercise;
            return p;
        });
        exercise.templateParticipation = { ...exercise.templateParticipation, programmingExercise: exercise };
        exercise.solutionParticipation = { ...exercise.solutionParticipation, programmingExercise: exercise };

        getFeedbackDetailsForResultStub.mockReturnValue(of([]));
        const setDomainSpy = vi.spyOn(domainService, 'setDomain');
        // @ts-ignore
        (comp.router as MockRouter).setUrl('code-editor-instructor/1');
        initContainer(exercise);

        findWithParticipationsSubject.next({ body: exercise });

        expect(getLatestResultWithFeedbacksStub).not.toHaveBeenCalled();
        expect(setDomainSpy).toHaveBeenCalledOnce();
        expect(setDomainSpy).toHaveBeenCalledWith([DomainType.PARTICIPATION, exercise.templateParticipation]);
        expect(comp.exercise()).toEqual(exercise);
        expect(comp.selectedRepository).toBe(RepositoryType.TEMPLATE);
        expect(comp.selectedParticipation).toEqual(comp.selectedParticipation);
        expect(comp.loadingState()).toBe(comp.LOADING_STATE.CLEAR);
        expect(comp.domainChangeSubscription).toBeDefined(); // External complex object

        containerFixture.detectChanges();
        expect(comp.codeEditorContainer()!.grid()).toBeDefined(); // Have to use this as it's a component

        checkIfRepositoryIsCleanSubject.next({ isClean: true });
        getRepositoryContentSubject.next({ file: FileType.FILE, folder: FileType.FOLDER });
        containerFixture.changeDetectorRef.detectChanges();

        // Submission could be built
        expect(getBuildLogsStub).not.toHaveBeenCalled();
        // The build output attaches the loaded details to the result, so the instructions find them and do not load them again
        expect(getFeedbackDetailsForResultStub).toHaveBeenCalledOnce();

        expect(comp.codeEditorContainer()!.grid()).toBeDefined(); // Have to use this as it's a component
        expect(comp.codeEditorContainer()!.fileBrowser()).toBeDefined(); // Have to use this as it's a component
        expect(comp.codeEditorContainer()!.actions()).toBeDefined(); // Have to use this as it's a component
        expect(comp.editableInstructions()).toBeDefined(); // Have to use this as it's a component
        expect(comp.editableInstructions()!.participation()).toEqual(exercise.templateParticipation);
        expect(comp.resultComp()).toBeDefined(); // Have to use this as it's a component
        expect(comp.codeEditorContainer()!.buildOutput()).toBeDefined(); // Have to use this as it's a component

        // Called once by each build-output, instructions, result and twice by instructor-exercise-status (=templateParticipation,solutionParticipation) &
        expect(subscribeForLatestResultOfParticipationStub).toHaveBeenCalledTimes(5);
    });

    it('should go into error state when loading the exercise failed', () => {
        const exercise = {
            id: 1,
            studentParticipations: [{ id: 2 }],
            templateParticipation: { id: 3 },
            solutionParticipation: { id: 4 },
        } as ProgrammingExercise;
        const setDomainSpy = vi.spyOn(domainService, 'setDomain');
        initContainer(exercise);

        findWithParticipationsSubject.error('fatal error');

        expect(setDomainSpy).not.toHaveBeenCalled();
        expect(comp.loadingState()).toBe(comp.LOADING_STATE.FETCHING_FAILED);
        expect(comp.selectedRepository).toBeUndefined();

        containerFixture.changeDetectorRef.detectChanges();
        expect(comp.codeEditorContainer()).toBeUndefined();
    });

    it('should load test repository if specified in url', () => {
        const exercise = {
            id: 1,
            problemStatement,
            studentParticipations: [{ id: 2 }],
            templateParticipation: { id: 3 },
            solutionParticipation: { id: 4 },
            course: { id: 1 },
        } as ProgrammingExercise;
        const setDomainSpy = vi.spyOn(domainService, 'setDomain');
        // @ts-ignore
        (comp.router as MockRouter).setUrl(`code-editor/TESTS`);
        comp.ngOnDestroy();
        initContainer(exercise, { repositoryType: 'TESTS' });

        findWithParticipationsSubject.next({ body: exercise });

        expect(setDomainSpy).toHaveBeenCalledOnce();
        expect(setDomainSpy).toHaveBeenCalledWith([DomainType.TEST_REPOSITORY, exercise]);
        expect(comp.selectedParticipation).toEqual(exercise.templateParticipation);
        expect(comp.selectedRepository).toBe(RepositoryType.TESTS);
        expect(getBuildLogsStub).not.toHaveBeenCalled();
        expect(getFeedbackDetailsForResultStub).not.toHaveBeenCalled();

        containerFixture.changeDetectorRef.detectChanges();

        expect(comp.codeEditorContainer()).toBeDefined(); // Have to use this as it's a component
        expect(comp.editableInstructions()).toBeDefined(); // Have to use this as it's a component
        expect(comp.editableInstructions()!.participation()).toEqual(exercise.templateParticipation);
        expect(comp.resultComp()).toBeUndefined();
        expect(comp.codeEditorContainer()!.buildOutput()).toBeUndefined();
    });

    const checkSolutionRepository = (exercise: ProgrammingExercise) => {
        expect(comp.selectedRepository).toBe(RepositoryType.SOLUTION);
        expect(comp.selectedParticipation).toEqual(exercise.solutionParticipation);
        expect(comp.codeEditorContainer()).toBeDefined(); // Have to use this as it's a component
        expect(comp.editableInstructions()).toBeDefined(); // Have to use this as it's a component
        expect(comp.resultComp()).toBeDefined(); // Have to use this as it's a component
        expect(comp.codeEditorContainer()!.buildOutput()).toBeDefined(); // Have to use this as it's a component
        expect(comp.codeEditorContainer()!.buildOutput()!.participation()).toEqual(exercise.solutionParticipation);
        expect(comp.editableInstructions()!.participation()).toEqual(exercise.solutionParticipation);
    };

    it('should be able to switch between the repos and update the child components accordingly', () => {
        // @ts-ignore
        const exercise = {
            id: 1,
            course: { id: 1 },
            problemStatement,
        } as ProgrammingExercise;
        exercise.templateParticipation = {
            id: 3,
            repositoryUri: 'test2',
            programmingExercise: exercise,
        } as TemplateProgrammingExerciseParticipation;
        exercise.solutionParticipation = {
            id: 4,
            repositoryUri: 'test3',
            programmingExercise: exercise,
        } as SolutionProgrammingExerciseParticipation;
        // @ts-ignore
        exercise.studentParticipations = [
            {
                id: 2,
                repositoryUri: 'test',
                exercise,
            } as ProgrammingExerciseStudentParticipation,
        ];

        const setDomainSpy = vi.spyOn(domainService, 'setDomain');

        // Start with assignment repository
        // @ts-ignore
        (comp.router as MockRouter).setUrl(`code-editor/USER/2`);

        comp.ngOnInit();
        routeSubject.next({ exerciseId: 1, repositoryId: 2, repositoryType: 'USER' });
        findWithParticipationsSubject.next({ body: exercise });

        containerFixture.changeDetectorRef.detectChanges();

        expect(comp.selectedRepository).toBe(RepositoryType.ASSIGNMENT);
        expect(comp.selectedParticipation).toEqual(exercise.studentParticipations[0]);
        expect(comp.codeEditorContainer()).toBeDefined(); // Have to use this as it's a component
        expect(comp.editableInstructions()).toBeDefined(); // Have to use this as it's a component
        expect(comp.resultComp()).toBeDefined(); // Have to use this as it's a component
        expect(comp.codeEditorContainer()!.buildOutput()).toBeDefined(); // Have to use this as it's a component
        expect(comp.codeEditorContainer()!.buildOutput()!.participation()).toEqual(exercise.studentParticipations[0]);
        expect(comp.editableInstructions()!.participation()).toEqual(exercise.studentParticipations[0]);

        // New select solution repository
        // @ts-ignore
        (comp.router as MockRouter).setUrl('code-editor/SOLUTION/4');
        routeSubject.next({ exerciseId: 1, repositoryId: 4 });

        containerFixture.changeDetectorRef.detectChanges();

        checkSolutionRepository(exercise);

        expect(findWithParticipationsStub).toHaveBeenCalledOnce();
        expect(findWithParticipationsStub).toHaveBeenCalledWith(exercise.id);
        expect(setDomainSpy).toHaveBeenCalledTimes(2);
        expect(setDomainSpy).toHaveBeenNthCalledWith(1, [DomainType.PARTICIPATION, exercise.studentParticipations[0]]);
        expect(setDomainSpy).toHaveBeenNthCalledWith(2, [DomainType.PARTICIPATION, exercise.solutionParticipation]);
    });

    it('should not be able to select a repository without repositoryUri', () => {
        // @ts-ignore
        const exercise = {
            id: 1,
            course: { id: 1 },
            problemStatement,
        } as ProgrammingExercise;
        // @ts-ignore
        exercise.studentParticipations = [
            {
                id: 2,
                repositoryUri: 'test',
                exercise,
            } as ProgrammingExerciseStudentParticipation,
        ];
        exercise.templateParticipation = {
            id: 3,
            programmingExercise: exercise,
        } as TemplateProgrammingExerciseParticipation;
        exercise.solutionParticipation = {
            id: 4,
            repositoryUri: 'test3',
            programmingExercise: exercise,
        } as SolutionProgrammingExerciseParticipation;

        const setDomainSpy = vi.spyOn(domainService, 'setDomain');

        // Start with assignment repository
        // @ts-ignore
        (comp.router as MockRouter).setUrl('code-editor-instructor/1/3');
        comp.ngOnInit();
        routeSubject.next({ exerciseId: 1, participationId: 3 });
        findWithParticipationsSubject.next({ body: exercise });

        containerFixture.changeDetectorRef.detectChanges();

        expect(setDomainSpy).toHaveBeenCalledOnce();
        expect(setDomainSpy).toHaveBeenCalledWith([DomainType.PARTICIPATION, exercise.solutionParticipation]);
        checkSolutionRepository(exercise);
    });

    describe('Repository Navigation', () => {
        const exercise = {
            id: 1,
            problemStatement,
            studentParticipations: [{ id: 2 }],
            templateParticipation: { id: 3 },
            solutionParticipation: { id: 4 },
            course: { id: 1 },
        } as ProgrammingExercise;

        beforeEach(() => {
            comp.exercise.set(exercise);
        });

        it('should navigate to template participation repository from auxiliary repository', () => {
            comp.selectedRepository = RepositoryType.AUXILIARY;
            comp.selectTemplateParticipation();
            expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.TEMPLATE, exercise.templateParticipation!.id], expect.any(Object));
        });

        it('should navigate to template participation repository from test repository', () => {
            comp.selectedRepository = RepositoryType.TESTS;
            comp.selectTemplateParticipation();
            expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.TEMPLATE, exercise.templateParticipation!.id], expect.any(Object));
        });

        it('should navigate to solution participation repository from auxiliary repository', () => {
            comp.selectedRepository = RepositoryType.AUXILIARY;
            comp.selectSolutionParticipation();
            expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.SOLUTION, exercise.solutionParticipation!.id], expect.any(Object));
        });

        it('should navigate to solution participation repository from test repository', () => {
            comp.selectedRepository = RepositoryType.TESTS;
            comp.selectSolutionParticipation();
            expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.SOLUTION, exercise.solutionParticipation!.id], expect.any(Object));
        });

        it('should navigate to assignment participation repository from auxiliary repository', () => {
            comp.selectedRepository = RepositoryType.AUXILIARY;
            comp.selectAssignmentParticipation();
            expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.USER, exercise.studentParticipations![0].id], expect.any(Object));
        });

        it('should navigate to assignment participation repository from test repository', () => {
            comp.selectedRepository = RepositoryType.TESTS;
            comp.selectAssignmentParticipation();
            expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.USER, exercise.studentParticipations![0].id], expect.any(Object));
        });

        it('should navigate to test repository from auxiliary repository', () => {
            comp.selectedRepository = RepositoryType.AUXILIARY;
            comp.selectTestRepository();
            expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.TESTS, 'test'], expect.any(Object));
        });

        it('should navigate to test repository from test repository', () => {
            comp.selectedRepository = RepositoryType.TESTS;
            comp.selectTestRepository();
            expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.TESTS, 'test'], expect.any(Object));
        });

        it('should navigate to auxiliary repository with provided repositoryId', () => {
            const repositoryId = 4;
            comp.selectedRepository = RepositoryType.AUXILIARY;
            comp.selectAuxiliaryRepository(repositoryId);
            expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.AUXILIARY, repositoryId], expect.any(Object));
        });

        it('should navigate to auxiliary repository from test repository', () => {
            const repositoryId = 4;
            comp.selectedRepository = RepositoryType.TESTS;
            comp.selectAuxiliaryRepository(repositoryId);
            expect(navigateSpy).toHaveBeenCalledWith(['../..', RepositoryType.AUXILIARY, repositoryId], expect.any(Object));
        });
    });
});

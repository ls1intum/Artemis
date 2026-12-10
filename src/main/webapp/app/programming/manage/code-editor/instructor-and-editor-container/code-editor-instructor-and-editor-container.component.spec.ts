import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { HyperionExerciseGenerationApi } from 'app/openapi/api/hyperion-exercise-generation-api';
import { By } from '@angular/platform-browser';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { NO_ERRORS_SCHEMA } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { DiffReviewBannerComponent } from 'app/programming/shared/diff-review-banner/diff-review-banner.component';
import { ProgrammingExerciseProblemComponent } from 'app/programming/manage/update/update-components/problem/programming-exercise-problem.component';
import { ProgrammingExerciseEditableInstructionComponent } from 'app/programming/manage/instructions-editor/programming-exercise-editable-instruction.component';
import { programmingExerciseCreationConfigMock } from 'test/helpers/mocks/programming-exercise-creation-config-mock';
import { ProblemStatementSyncService, ProblemStatementSyncState } from 'app/exercise/synchronization/services/problem-statement-sync.service';
import { AccountService } from 'app/core/auth/account.service';
import { HttpErrorResponse } from '@angular/common/http';
import { HyperionJobRegistryService } from 'app/hyperion/exercise-generation/state/hyperion-job-registry.service';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { EmptyError } from 'rxjs';

vi.mock('y-monaco', () => {
    const mockDestroy = vi.fn();
    const MockMonacoBinding = vi.fn(function (this: any) {
        this.destroy = mockDestroy;
    });
    (MockMonacoBinding as any).__mockDestroy = mockDestroy;
    return { MonacoBinding: MockMonacoBinding };
});
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Injector, Provider, Signal, WritableSignal, signal } from '@angular/core';
import { Observable, Subject, of, throwError } from 'rxjs';
import { CodeEditorFileSyncService, FileSyncState } from 'app/exercise/synchronization/services/code-editor-file-sync.service';
import { CodeEditorInstructorAndEditorContainerComponent } from 'app/programming/manage/code-editor/instructor-and-editor-container/code-editor-instructor-and-editor-container.component';
import { DomainChange, DomainType, RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { CodeEditorRepositoryFileService, CodeEditorRepositoryService } from 'app/programming/shared/code-editor/services/code-editor-repository.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MODULE_FEATURE_HYPERION, PROFILE_LOCALCI } from 'app/app.constants';
import { ActivatedRoute, Router, provideRouter, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideLocationMocks } from '@angular/common/testing';
import { codeEditorManagementRoutes } from '../code-editor-management-routes';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { MockProgrammingExerciseService } from 'test/helpers/mocks/service/mock-programming-exercise.service';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { MockCourseExerciseService } from 'test/helpers/mocks/service/mock-course-exercise.service';
import { DomainService } from 'app/programming/shared/code-editor/services/code-editor-domain.service';
import { Location } from '@angular/common';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { MockParticipationService } from 'test/helpers/mocks/service/mock-participation.service';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ArtemisIntelligenceService } from 'app/hyperion/editor/artemis-intelligence/artemis-intelligence.service';
import { ConsistencyCheckService } from 'app/programming/manage/consistency-check/consistency-check.service';
import { ConsistencyCheckResponse } from 'app/openapi/model/consistency-check-response';
import { ProblemStatementService } from 'app/hyperion/problem-statement/problem-statement.service';
import { ConsistencyCheckError, ErrorType } from 'app/programming/shared/entities/consistency-check-result.model';

import { ConsistencyIssue } from 'app/openapi/model/consistency-issue';
import { Course } from 'app/course/shared/entities/course.model';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { ExerciseReviewCommentService, ReviewAdaptationAvailability } from 'app/exercise/review/exercise-review-comment.service';
import { ExerciseEditorSyncService } from 'app/exercise/synchronization/services/exercise-editor-sync.service';
import {
    CodeEditorInstructorBaseContainerComponent,
    LOADING_STATE,
} from 'app/programming/manage/code-editor/instructor-and-editor-container/code-editor-instructor-base-container.component';
import { CommentThreadLocationType } from 'app/exercise/shared/entities/review/comment-thread.model';
import { CommentType } from 'app/exercise/shared/entities/review/comment.model';
import { CommentContentType } from 'app/exercise/shared/entities/review/comment-content.model';
import { HyperionGenerationActivityFacade } from 'app/hyperion/exercise-generation/hyperion-generation-activity.facade';
import { HyperionExerciseGenerationService } from 'app/hyperion/exercise-generation/hyperion-exercise-generation.service';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import dayjs from 'dayjs/esm';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';

type ComponentInternalsOverrides = {
    codeEditorContainer: Signal<any>;
    editableInstructions: Signal<any>;
    showConsistencyIssuesToolbar: WritableSignal<boolean>;
    fileSyncService: any;
    currentFileBinding: any;
    applyDomainChange: (domainType: any, domainValue: any) => void;
    jumpToLocation: (issue: any) => void;
    navigateToLocation: (location: any) => void;
    onFileSyncLoad: (fileName: string) => void;
    createFileBinding: (syncState: any, model: any, editorInstance: any) => void;
    teardownFileBinding: () => void;
};
type ComponentInternals = Omit<CodeEditorInstructorAndEditorContainerComponent, keyof ComponentInternalsOverrides> & ComponentInternalsOverrides;
const internals = (c: CodeEditorInstructorAndEditorContainerComponent): ComponentInternals => c as unknown as ComponentInternals;

interface CodeEditorContainerStub {
    flushPendingEditorChanges?: () => void;
    actions?: () => {
        onSave?: ReturnType<typeof vi.fn>;
        saveBeforeSwitching?: ReturnType<typeof vi.fn>;
        setDiscardPending?: ReturnType<typeof vi.fn>;
        executeRefresh?: () => Observable<boolean>;
    };
    discardPendingChanges?: ReturnType<typeof vi.fn>;
    allowNextUnloadWithoutConfirmation?: ReturnType<typeof vi.fn>;
    canDeactivate?: () => boolean;
    hasCleanRepositoryState?: () => boolean;
    repositoryLoading?: () => boolean;
    hasReviewCommentDrafts?: () => boolean;
    selectedFile?: string;
    selectedRepository?: ReturnType<typeof vi.fn>;
    problemStatementIdentifier?: string;
    jumpToLine?: ReturnType<typeof vi.fn>;
    initializeProperties?: ReturnType<typeof vi.fn>;
    monacoEditor?: () => any;
    openEditorBottomPanel?: ReturnType<typeof vi.fn>;
}

function setCodeEditorContainer(comp: CodeEditorInstructorAndEditorContainerComponent, stub: CodeEditorContainerStub | undefined): void {
    const completeStub = stub
        ? {
              allowNextUnloadWithoutConfirmation: vi.fn(),
              openEditorBottomPanel: vi.fn(),
              canDeactivate: () => true,
              hasCleanRepositoryState: () => true,
              repositoryLoading: () => false,
              hasReviewCommentDrafts: () => false,
              flushPendingEditorChanges: vi.fn(),
              discardPendingChanges: vi.fn(),
              ...stub,
          }
        : undefined;
    internals(comp).codeEditorContainer = (() => completeStub) as unknown as Signal<any>;
}

function getCodeEditorContainer(comp: CodeEditorInstructorAndEditorContainerComponent): any {
    return internals(comp).codeEditorContainer();
}

function setEditableInstructions(comp: CodeEditorInstructorAndEditorContainerComponent, stub: any): void {
    internals(comp).editableInstructions = (() => stub) as unknown as Signal<any>;
}

function createDefaultContainerStub(): CodeEditorContainerStub {
    const actions = { onSave: vi.fn(), saveBeforeSwitching: vi.fn().mockResolvedValue(undefined) };
    const monacoEditor = { clearReviewCommentDrafts: vi.fn() };
    return {
        actions: () => actions,
        canDeactivate: () => true,
        hasCleanRepositoryState: () => true,
        repositoryLoading: () => false,
        hasReviewCommentDrafts: () => false,
        selectedFile: undefined as string | undefined,
        selectedRepository: vi.fn().mockReturnValue('SOLUTION'),
        problemStatementIdentifier: 'problem_statement.md',
        jumpToLine: vi.fn(),
        initializeProperties: vi.fn(),
        monacoEditor: () => monacoEditor,
        openEditorBottomPanel: vi.fn(),
    };
}

function createMockExercise(overrides: Partial<ProgrammingExercise> = {}): ProgrammingExercise {
    const mockCourse = new Course();
    mockCourse.id = 1;

    const exercise = new ProgrammingExercise(mockCourse, undefined);
    exercise.id = 42;
    exercise.problemStatement = 'Test problem statement';
    exercise.projectType = ProjectType.GRADLE_GRADLE;
    exercise.templateParticipation!.id = 420;
    exercise.solutionParticipation!.id = 421;

    return Object.assign(exercise, overrides);
}

function getBaseProviders(additionalProviders: Provider[] = []): Provider[] {
    return [
        {
            provide: HyperionExerciseGenerationApi,
            useValue: { getGenerationCapabilities: () => of({ supported: true, canGenerate: true, canAdapt: true, canCreateVariant: true }) },
        },
        { provide: AlertService, useClass: MockAlertService },
        { provide: ProfileService, useClass: MockProfileService },
        { provide: Router, useClass: MockRouter },
        { provide: ProgrammingExerciseService, useClass: MockProgrammingExerciseService },
        { provide: ProgrammingExerciseParticipationService, useValue: { retrieveCommitHistoryForTemplateSolutionOrTests: vi.fn() } },
        { provide: CourseExerciseService, useClass: MockCourseExerciseService },
        { provide: DomainService, useValue: { setDomain: vi.fn() } },
        { provide: Location, useValue: { replaceState: vi.fn() } },
        { provide: ParticipationService, useClass: MockParticipationService },
        { provide: ActivatedRoute, useValue: { params: of({}) } },
        { provide: TumAetUiConfirmationService, useValue: { confirm: vi.fn(), close: vi.fn() } },
        { provide: CodeEditorRepositoryService, useValue: { pull: vi.fn(() => of(void 0)) } },
        { provide: CodeEditorRepositoryFileService, useValue: { getRepositoryContent: vi.fn(() => of({})) } },
        { provide: TranslateService, useClass: MockTranslateService },
        { provide: ConsistencyCheckService, useValue: { checkConsistencyForProgrammingExercise: vi.fn() } },
        { provide: ArtemisIntelligenceService, useValue: { consistencyCheck: vi.fn(), isLoading: () => false } },
        { provide: ExerciseEditorSyncService, useValue: { connect: vi.fn(), disconnect: vi.fn(), subscribeToUpdates: vi.fn(() => of()) } },
        {
            provide: HyperionGenerationActivityFacade,
            useValue: {
                connect: vi.fn(),
                generationCompleted: new Subject(),
                generationReverted: new Subject(),
                exerciseContentsInvalidated: new Subject(),
                jobId: signal<string | undefined>(undefined),
                ownedByCaller: signal(true),
                running: signal(false),
                statusLoading: signal(false),
                statusLoadFailed: signal(false),
                attachToJob: vi.fn(),
            },
        },
        { provide: HyperionJobRegistryService, useValue: { track: vi.fn() } },
        ...additionalProviders,
    ];
}

async function configureTestBed(additionalProviders: Provider[] = [], renderTemplate = false): Promise<void> {
    const reviewCommentProvider = additionalProviders.find((p: any) => p.provide === ExerciseReviewCommentService);
    const componentProviders = reviewCommentProvider ? [reviewCommentProvider] : [];

    await TestBed.configureTestingModule({
        imports: [CodeEditorInstructorAndEditorContainerComponent, ProgrammingExerciseProblemComponent],
        providers: getBaseProviders(additionalProviders),
    })
        .overrideComponent(ProgrammingExerciseProblemComponent, {
            remove: { imports: [ProgrammingExerciseEditableInstructionComponent] },
            add: { imports: [MockComponent(ProgrammingExerciseEditableInstructionComponent)] },
        })
        .overrideComponent(CodeEditorInstructorAndEditorContainerComponent, {
            set: renderTemplate
                ? {
                      imports: [DiffReviewBannerComponent, MockDirective(TranslateDirective), MockPipe(ArtemisTranslatePipe), FaIconComponent],
                      schemas: [NO_ERRORS_SCHEMA],
                      providers: componentProviders,
                  }
                : { template: '', imports: [], providers: componentProviders },
        })
        .compileComponents();
}

describe('CodeEditorInstructorAndEditorContainerComponent', () => {
    let fixture: ComponentFixture<CodeEditorInstructorAndEditorContainerComponent>;
    let comp: CodeEditorInstructorAndEditorContainerComponent;

    let alertService: AlertService;
    let profileService: ProfileService;
    let artemisIntelligenceService: ArtemisIntelligenceService;
    let consistencyCheckService: ConsistencyCheckService;
    let reviewCommentService: {
        setExercise: ReturnType<typeof vi.fn>;
        reloadThreads: ReturnType<typeof vi.fn>;
        getSelectedFeedbackThreadIdsForRepository: ReturnType<typeof vi.fn>;
        threads: WritableSignal<any[]>;
        connectAdaptation: ReturnType<typeof vi.fn>;
    };

    const mockIssues: ConsistencyIssue[] = [
        {
            severity: 'HIGH',
            category: 'CONSTRUCTOR_PARAMETER_MISMATCH',
            description: 'Problem statement inconsistency',
            suggestedFix: 'Review the problem statement file.',
            relatedLocations: [
                {
                    type: 'PROBLEM_STATEMENT',
                    filePath: 'problem_statement.md',
                    startLine: 1,
                    endLine: 42,
                },
            ],
        },
        {
            severity: 'MEDIUM',
            category: 'METHOD_PARAMETER_MISMATCH',
            description: 'Template repository issue',
            suggestedFix: 'Fix template repository references.',
            relatedLocations: [
                {
                    type: 'TEMPLATE_REPOSITORY',
                    filePath: 'src/template/Example.java',
                    startLine: 5,
                    endLine: 50,
                },
            ],
        },
        {
            severity: 'MEDIUM',
            category: 'ATTRIBUTE_TYPE_MISMATCH',
            description: 'Solution repository issue',
            suggestedFix: 'Fix solution repository references.',
            relatedLocations: [
                {
                    type: 'SOLUTION_REPOSITORY',
                    filePath: 'src/solution/Solution.java',
                    startLine: 3,
                    endLine: 60,
                },
            ],
        },
        {
            severity: 'LOW',
            category: 'IDENTIFIER_NAMING_INCONSISTENCY',
            description: 'Tests repository issue',
            suggestedFix: 'Adjust tests in test repository.',
            relatedLocations: [
                {
                    type: 'TESTS_REPOSITORY',
                    filePath: 'src/tests/ExampleTest.java',
                    startLine: 10,
                    endLine: 70,
                },
            ],
        },
        {
            // A multi-location issue for testing next/previous navigation
            severity: 'HIGH',
            category: 'VISIBILITY_MISMATCH',
            description: 'Multi-location navigation test issue',
            suggestedFix: 'Resolve inconsistencies across artifacts.',
            relatedLocations: [
                {
                    type: 'TESTS_REPOSITORY',
                    filePath: 'src/template/A.java',
                    startLine: 10,
                    endLine: 20,
                },
                {
                    type: 'TESTS_REPOSITORY',
                    filePath: 'src/template/B.java',
                    startLine: 30,
                    endLine: 40,
                },
                {
                    type: 'SOLUTION_REPOSITORY',
                    filePath: 'src/template/C.java',
                    startLine: 50,
                    endLine: 60,
                },
            ],
        },
    ];

    const createConsistencyThreads = (issues: ConsistencyIssue[]) =>
        issues.map((issue, index) => {
            const firstLocation = issue.relatedLocations[0];
            const targetType = (() => {
                switch (firstLocation?.type) {
                    case 'TEMPLATE_REPOSITORY':
                        return CommentThreadLocationType.TEMPLATE_REPO;
                    case 'SOLUTION_REPOSITORY':
                        return CommentThreadLocationType.SOLUTION_REPO;
                    case 'TESTS_REPOSITORY':
                        return CommentThreadLocationType.TEST_REPO;
                    case 'PROBLEM_STATEMENT':
                    default:
                        return CommentThreadLocationType.PROBLEM_STATEMENT;
                }
            })();

            const lineNumber = firstLocation?.endLine ?? firstLocation?.startLine ?? 1;
            const filePath = targetType === CommentThreadLocationType.PROBLEM_STATEMENT ? undefined : firstLocation?.filePath;
            const timestamp = new Date(2024, 0, index + 1).toISOString();

            return {
                id: index + 1,
                exerciseId: 42,
                targetType,
                filePath,
                initialFilePath: filePath,
                lineNumber,
                initialLineNumber: lineNumber,
                outdated: false,
                resolved: false,
                comments: [
                    {
                        id: index + 1_000,
                        threadId: index + 1,
                        type: CommentType.CONSISTENCY_CHECK,
                        authorName: 'Hyperion',
                        createdDate: timestamp,
                        lastModifiedDate: timestamp,
                        content: {
                            contentType: CommentContentType.CONSISTENCY_CHECK,
                            severity: issue.severity,
                            category: issue.category,
                            text: issue.description,
                        },
                    },
                ],
            };
        });

    beforeEach(async () => {
        reviewCommentService = {
            setExercise: vi.fn(),
            reloadThreads: vi.fn(),
            getSelectedFeedbackThreadIdsForRepository: vi.fn(() => []),
            threads: signal([]),
            connectAdaptation: vi.fn(),
        };
        reviewCommentService.reloadThreads.mockImplementation((onLoaded?: () => void) => onLoaded?.());

        await configureTestBed([{ provide: ExerciseReviewCommentService, useValue: reviewCommentService }]);

        alertService = TestBed.inject(AlertService);
        profileService = TestBed.inject(ProfileService);
        artemisIntelligenceService = TestBed.inject(ArtemisIntelligenceService);
        consistencyCheckService = TestBed.inject(ConsistencyCheckService);

        vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(true);

        fixture = TestBed.createComponent(CodeEditorInstructorAndEditorContainerComponent);
        comp = fixture.componentInstance;

        comp.exercise.set(createMockExercise({ isAtLeastEditor: true }));

        setCodeEditorContainer(comp, createDefaultContainerStub());
        setEditableInstructions(comp, {
            jumpToLine: vi.fn(),
            clearReviewCommentDrafts: vi.fn(),
        });
        comp.selectTemplateParticipation = vi.fn().mockResolvedValue(undefined);
        comp.selectSolutionParticipation = vi.fn().mockResolvedValue(undefined);
        comp.selectTestRepository = vi.fn().mockResolvedValue(undefined);
    });

    it.each([
        ['default off', false, {}, false],
        ['exam', true, { exerciseGroup: { id: 1 } }, false],
        ['unsupported language', true, { programmingLanguage: ProgrammingLanguage.PYTHON }, false],
        ['unsupported project', true, { projectType: ProjectType.MAVEN_BLACKBOX }, false],
        ['not an editor', true, { isAtLeastEditor: false }, false],
        ['not yet persisted', true, { id: undefined }, false],
        ['supported course exercise', true, {}, true],
    ] as const)('uses the same cross-page protocol for %s', (_name, enabled, overrides, expected) => {
        vi.mocked(profileService.isModuleFeatureActive).mockReturnValue(enabled);
        const exercise = createMockExercise({ programmingLanguage: ProgrammingLanguage.JAVA, isAtLeastEditor: true, ...overrides });
        const codeFixture = TestBed.createComponent(CodeEditorInstructorAndEditorContainerComponent);
        const settingsFixture = TestBed.createComponent(ProgrammingExerciseProblemComponent);
        try {
            codeFixture.componentInstance.exercise.set(exercise);
            settingsFixture.componentRef.setInput('programmingExercise', exercise);
            settingsFixture.componentRef.setInput('programmingExerciseCreationConfig', {
                ...programmingExerciseCreationConfigMock,
                problemStatementLoaded: true,
                templateParticipationResultLoaded: true,
            });
            settingsFixture.componentRef.setInput('isEditFieldDisplayedRecord', { problemStatement: true });
            vi.spyOn(settingsFixture.componentInstance.aiOps, 'loadTemplate').mockImplementation(() => {});
            settingsFixture.detectChanges();
            const editor = settingsFixture.debugElement.query(By.directive(ProgrammingExerciseEditableInstructionComponent))
                .componentInstance as ProgrammingExerciseEditableInstructionComponent;
            expect(editor.canonicalBaseIsolation()).toBe(expected);
            expect(codeFixture.componentInstance['generationSupported']()).toBe(expected);
        } finally {
            codeFixture.destroy();
            settingsFixture.destroy();
        }
    });

    it('synchronizes settings and code-editor peers through their actual protocol inputs and both saved baselines', () => {
        vi.useFakeTimers();
        const exercise = createMockExercise({ programmingLanguage: ProgrammingLanguage.JAVA, isAtLeastEditor: true, problemStatement: 'base' });
        comp.exercise.set(exercise);
        const settingsFixture = TestBed.createComponent(ProgrammingExerciseProblemComponent);
        settingsFixture.componentRef.setInput('programmingExercise', exercise);
        settingsFixture.componentRef.setInput('programmingExerciseCreationConfig', {
            ...programmingExerciseCreationConfigMock,
            problemStatementLoaded: true,
            templateParticipationResultLoaded: true,
        });
        settingsFixture.componentRef.setInput('isEditFieldDisplayedRecord', { problemStatement: true });
        vi.spyOn(settingsFixture.componentInstance.aiOps, 'loadTemplate').mockImplementation(() => {});
        settingsFixture.detectChanges();
        const settingsEditor = settingsFixture.debugElement.query(By.directive(ProgrammingExerciseEditableInstructionComponent))
            .componentInstance as ProgrammingExerciseEditableInstructionComponent;
        const settingsMessages = new Subject<any>();
        const codeMessages = new Subject<any>();
        const peer = (sessionId: string, incoming: Subject<any>, outgoing: Subject<any>) => {
            const injector = Injector.create({
                providers: [
                    ProblemStatementSyncService,
                    { provide: AccountService, useValue: { userIdentity: () => undefined } },
                    {
                        provide: ExerciseEditorSyncService,
                        useValue: {
                            sessionId,
                            subscribeToUpdates: () => incoming,
                            sendSynchronizationUpdate: (_id: number, message: any) => outgoing.next({ ...message, sessionId }),
                        },
                    },
                ],
            });
            return injector.get(ProblemStatementSyncService);
        };
        const settings = peer('settings', settingsMessages, codeMessages);
        const code = peer('code', codeMessages, settingsMessages);
        try {
            const settingsState = settings.init(42, 'base', settingsEditor.canonicalBaseIsolation());
            vi.advanceTimersByTime(500);
            let codeState: ProblemStatementSyncState = code.init(42, 'base', comp['generationSupported']());
            code.stateReplaced$.subscribe((state) => (codeState = state));
            vi.advanceTimersByTime(500);
            settingsState.text.insert(settingsState.text.length, ' settings');
            expect(codeState.text.toString()).toBe('base settings');
            settings.acknowledgeCanonicalSave(42, 'base settings', settingsState.doc);
            expect(codeState.doc.getMap('problem-statement-canonical').get('content')).toBe('base settings');
            codeState.text.insert(codeState.text.length, ' code');
            expect(settingsState.text.toString()).toBe('base settings code');
            code.acknowledgeCanonicalSave(42, 'base settings code', codeState.doc);
            expect(settingsState.doc.getMap('problem-statement-canonical').get('content')).toBe('base settings code');
        } finally {
            settings.reset();
            code.reset();
            settingsFixture.destroy();
            vi.useRealTimers();
        }
    });

    afterEach(() => {
        window.history.replaceState({}, '', window.location.href);
        fixture?.destroy();
        vi.clearAllMocks();
    });

    describe('Review Comments', () => {
        it('loadExercise sets review context and reloads threads when returned exercise has an id', () => {
            const superLoadSpy = vi.spyOn(CodeEditorInstructorBaseContainerComponent.prototype, 'loadExercise').mockReturnValue(of({ id: 55 } as any));

            comp.loadExercise(55).subscribe();

            expect(superLoadSpy).toHaveBeenCalledWith(55);
            expect(reviewCommentService.setExercise).toHaveBeenCalledWith(55);
            expect(reviewCommentService.reloadThreads).toHaveBeenCalledOnce();

            superLoadSpy.mockRestore();
        });

        it('loadExercise does not set review context when returned exercise has no id', () => {
            const superLoadSpy = vi.spyOn(CodeEditorInstructorBaseContainerComponent.prototype, 'loadExercise').mockReturnValue(of({} as any));

            comp.loadExercise(55).subscribe();

            expect(superLoadSpy).toHaveBeenCalledWith(55);
            expect(reviewCommentService.setExercise).not.toHaveBeenCalled();
            expect(reviewCommentService.reloadThreads).not.toHaveBeenCalled();

            superLoadSpy.mockRestore();
        });

        it('onCommit clears draft widgets and reloads threads', () => {
            const clearEditorDraftsSpy = vi.spyOn(getCodeEditorContainer(comp).monacoEditor(), 'clearReviewCommentDrafts');

            comp.onCommit();

            expect(clearEditorDraftsSpy).toHaveBeenCalledOnce();
            expect(reviewCommentService.reloadThreads).toHaveBeenCalledOnce();
        });

        it('onProblemStatementSaved clears markdown drafts and reloads threads', () => {
            const mockInstructions = internals(comp).editableInstructions();
            const clearInstructionDraftsSpy = vi.spyOn(mockInstructions, 'clearReviewCommentDrafts');

            comp.onProblemStatementSaved();

            expect(clearInstructionDraftsSpy).toHaveBeenCalledOnce();
            expect(reviewCommentService.reloadThreads).toHaveBeenCalledOnce();
        });
    });

    it('ignores a stale exercise response after navigating to another exercise', async () => {
        const routeParams = new Subject<Record<string, string>>();
        (TestBed.inject(ActivatedRoute) as any).params = routeParams;
        const firstLoad = new Subject<ProgrammingExercise>();
        const secondLoad = new Subject<ProgrammingExercise>();
        vi.spyOn(comp, 'loadExercise').mockImplementation((exerciseId) => (exerciseId === 41 ? firstLoad : secondLoad));
        vi.spyOn(comp, 'saveChangesAndSelectDomain').mockResolvedValue(undefined);

        comp.ngOnInit();
        routeParams.next({ exerciseId: '41', repositoryType: RepositoryType.TESTS, repositoryId: '0' });
        await Promise.resolve();
        routeParams.next({ exerciseId: '42', repositoryType: RepositoryType.TESTS, repositoryId: '0' });
        await Promise.resolve();
        secondLoad.next(createMockExercise({ id: 42, title: 'Current exercise' }));
        firstLoad.next(createMockExercise({ id: 41, title: 'Stale exercise' }));

        expect(comp.exercise()!.id).toBe(42);
        expect(comp.exercise()!.title).toBe('Current exercise');
    });

    describe('Consistency Checks', () => {
        const error1 = new ConsistencyCheckError();
        error1.programmingExercise = { id: 42 } as any;
        error1.type = ErrorType.TEMPLATE_BUILD_PLAN_MISSING;

        it('does not run the consistency check for a user below the editor role', () => {
            const check1Spy = vi.spyOn(consistencyCheckService, 'checkConsistencyForProgrammingExercise').mockReturnValue(of([]));
            comp.exercise.set(createMockExercise({ isAtLeastEditor: false }));

            expect((comp as any).consistencyBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.requiresEditor');
            comp.checkConsistencies(comp.exercise()!);

            expect(check1Spy).not.toHaveBeenCalled();
        });

        it('runs full consistency check and shows success when no issues', () => {
            const check1Spy = vi.spyOn(consistencyCheckService, 'checkConsistencyForProgrammingExercise').mockReturnValue(of([]));
            const check2Spy = vi
                .spyOn(artemisIntelligenceService, 'consistencyCheck')
                .mockReturnValue(of({ timestamp: new Date().toISOString(), issues: [] } as ConsistencyCheckResponse));
            const successSpy = vi.spyOn(alertService, 'success');

            comp.checkConsistencies(comp.exercise()!);

            expect(consistencyCheckService.checkConsistencyForProgrammingExercise).toHaveBeenCalledWith(42);
            expect(artemisIntelligenceService.consistencyCheck).toHaveBeenCalledWith(42);

            expect(check1Spy).toHaveBeenCalledOnce();
            expect(check2Spy).toHaveBeenCalledOnce();
            expect(successSpy).toHaveBeenCalledOnce();
            expect(reviewCommentService.reloadThreads).toHaveBeenCalledOnce();
        });

        it('shows success when no new consistency threads are persisted after consistency check', () => {
            const check1Spy = vi.spyOn(consistencyCheckService, 'checkConsistencyForProgrammingExercise').mockReturnValue(of([]));
            const check2Spy = vi
                .spyOn(artemisIntelligenceService, 'consistencyCheck')
                .mockReturnValue(of({ timestamp: new Date().toISOString(), issues: [mockIssues[0]] } as ConsistencyCheckResponse));
            const successSpy = vi.spyOn(alertService, 'success');
            const warningSpy = vi.spyOn(alertService, 'warning');

            comp.checkConsistencies(comp.exercise()!);

            expect(check1Spy).toHaveBeenCalledOnce();
            expect(check2Spy).toHaveBeenCalledOnce();
            expect(successSpy).toHaveBeenCalledOnce();
            expect(warningSpy).not.toHaveBeenCalled();
            expect(comp.showConsistencyIssuesToolbar()).toBe(false);
        });

        it('shows warning and toolbar when new consistency threads are persisted after consistency check', () => {
            const check1Spy = vi.spyOn(consistencyCheckService, 'checkConsistencyForProgrammingExercise').mockReturnValue(of([]));
            const check2Spy = vi
                .spyOn(artemisIntelligenceService, 'consistencyCheck')
                .mockReturnValue(of({ timestamp: new Date().toISOString(), issues: [] } as ConsistencyCheckResponse));
            const successSpy = vi.spyOn(alertService, 'success');
            const warningSpy = vi.spyOn(alertService, 'warning');
            reviewCommentService.reloadThreads.mockImplementationOnce((onLoaded?: () => void) => {
                reviewCommentService.threads.set(createConsistencyThreads([mockIssues[0]]) as any);
                onLoaded?.();
            });

            comp.checkConsistencies(comp.exercise()!);

            expect(check1Spy).toHaveBeenCalledOnce();
            expect(check2Spy).toHaveBeenCalledOnce();
            expect(warningSpy).toHaveBeenCalledOnce();
            expect(successSpy).not.toHaveBeenCalled();
            expect(comp.showConsistencyIssuesToolbar()).toBe(true);
        });

        it('shows success when no new issues are reported, even if persisted consistency threads already exist', () => {
            reviewCommentService.threads.set(createConsistencyThreads([mockIssues[0]]) as any);
            const check1Spy = vi.spyOn(consistencyCheckService, 'checkConsistencyForProgrammingExercise').mockReturnValue(of([]));
            const check2Spy = vi
                .spyOn(artemisIntelligenceService, 'consistencyCheck')
                .mockReturnValue(of({ timestamp: new Date().toISOString(), issues: [] } as ConsistencyCheckResponse));
            const successSpy = vi.spyOn(alertService, 'success');
            const warningSpy = vi.spyOn(alertService, 'warning');

            comp.checkConsistencies(comp.exercise()!);

            expect(check1Spy).toHaveBeenCalledOnce();
            expect(check2Spy).toHaveBeenCalledOnce();
            expect(successSpy).toHaveBeenCalledOnce();
            expect(warningSpy).not.toHaveBeenCalled();
            expect(comp.showConsistencyIssuesToolbar()).toBe(false);
        });

        it('error when first consistency check fails', () => {
            const check1Spy = vi.spyOn(consistencyCheckService, 'checkConsistencyForProgrammingExercise').mockReturnValue(of([error1]));
            const check2Spy = vi
                .spyOn(artemisIntelligenceService, 'consistencyCheck')
                .mockReturnValue(of({ timestamp: new Date().toISOString(), issues: [] } as ConsistencyCheckResponse));
            const failSpy = vi.spyOn(alertService, 'error');

            comp.checkConsistencies(comp.exercise()!);
            expect(consistencyCheckService.checkConsistencyForProgrammingExercise).toHaveBeenCalledWith(42);

            expect(check1Spy).toHaveBeenCalledOnce();
            expect(check2Spy).not.toHaveBeenCalled();
            expect(failSpy).toHaveBeenCalledOnce();
            expect(reviewCommentService.reloadThreads).not.toHaveBeenCalled();
        });

        it('error when exercise id undefined', () => {
            const check1Spy = vi.spyOn(consistencyCheckService, 'checkConsistencyForProgrammingExercise').mockReturnValue(of([error1]));
            const check2Spy = vi
                .spyOn(artemisIntelligenceService, 'consistencyCheck')
                .mockReturnValue(of({ timestamp: new Date().toISOString(), issues: [] } as ConsistencyCheckResponse));
            const failSpy = vi.spyOn(alertService, 'error');

            comp.checkConsistencies({ id: undefined } as any);

            expect(check1Spy).not.toHaveBeenCalled();
            expect(check2Spy).not.toHaveBeenCalled();
            expect(failSpy).toHaveBeenCalledOnce();
        });

        it('check isLoading propagates correctly', () => {
            (artemisIntelligenceService as any).isLoading = () => true;
            expect(comp.isCheckingConsistency()).toBe(true);

            (artemisIntelligenceService as any).isLoading = () => false;
            expect(comp.isCheckingConsistency()).toBe(false);
        });

        it('should toggle toolbar and select first issue if none selected', () => {
            reviewCommentService.threads.set(createConsistencyThreads(mockIssues) as any);
            expect(comp.showConsistencyIssuesToolbar()).toBe(false);

            comp.toggleConsistencyIssuesToolbar();
            expect(comp.showConsistencyIssuesToolbar()).toBe(true);

            const sorted = comp.sortedIssues();
            expect(comp.selectedIssue()).toEqual(sorted[0]);
        });

        it('should exclude resolved consistency threads from the navigation list', () => {
            const threads = createConsistencyThreads(mockIssues);
            threads[0].resolved = true;
            threads[3].resolved = true;
            reviewCommentService.threads.set(threads as any);

            const sorted = comp.sortedIssues();
            expect(sorted).toHaveLength(mockIssues.length - 2);
            expect(sorted.some((issue) => issue.threadId === threads[0].id)).toBe(false);
            expect(sorted.some((issue) => issue.threadId === threads[3].id)).toBe(false);

            comp.toggleConsistencyIssuesToolbar();
            expect(comp.selectedIssue()).toEqual(sorted[0]);
        });

        it('should navigate global next', () => {
            reviewCommentService.threads.set(createConsistencyThreads(mockIssues) as any);
            const sorted = comp.sortedIssues();

            // Start at first issue
            comp.selectedIssue.set(sorted[0]);

            const jumpSpy = vi.spyOn(internals(comp), 'jumpToLocation').mockImplementation(() => {});

            // Next step
            comp.navigateGlobal(1);

            expect(comp.selectedIssue()).toBe(sorted[1]);
            expect(jumpSpy).toHaveBeenCalledWith(sorted[1]);

            comp.navigateGlobal(1);
            expect(comp.selectedIssue()).toBe(sorted[2]);
        });

        it('should navigate global previous and wrap around', () => {
            reviewCommentService.threads.set(createConsistencyThreads(mockIssues) as any);
            const sorted = comp.sortedIssues();

            // Start at first issue
            comp.selectedIssue.set(sorted[0]);

            const jumpSpy = vi.spyOn(internals(comp), 'jumpToLocation').mockImplementation(() => {});

            const lastIssue = sorted[sorted.length - 1];

            comp.navigateGlobal(-1);

            expect(comp.selectedIssue()).toBe(lastIssue);
            expect(jumpSpy).toHaveBeenCalledWith(lastIssue);
        });

        it('navigates to PROBLEM_STATEMENT and calls jumpToLine', () => {
            reviewCommentService.threads.set(createConsistencyThreads(mockIssues) as any);
            const issue = comp.sortedIssues().find((sortedIssue) => sortedIssue.targetType === CommentThreadLocationType.PROBLEM_STATEMENT)!;

            const mockEditable = { jumpToLine: vi.fn() };
            setEditableInstructions(comp, mockEditable);
            const jumpSpy = mockEditable.jumpToLine;

            internals(comp).jumpToLocation(issue);

            expect(getCodeEditorContainer(comp).selectedFile).toBe('problem_statement.md');
            expect(jumpSpy).toHaveBeenCalledWith(issue.lineNumber);
        });

        it('onEditorLoaded jumps immediately when file is already selected without triggering onFileLoad', () => {
            const targetFile = 'src/tests/ExampleTest.java';
            const targetLine = 42;
            comp.fileToJumpOn = targetFile;
            comp.lineJumpOnFileLoad = targetLine;
            getCodeEditorContainer(comp).selectedFile = targetFile;

            const onFileLoadSpy = vi.spyOn(comp, 'onFileLoad');
            const onFileSyncLoadSpy = vi.spyOn(internals(comp), 'onFileSyncLoad');

            comp.onEditorLoaded();

            expect(onFileLoadSpy).not.toHaveBeenCalled();
            expect(onFileSyncLoadSpy).not.toHaveBeenCalled();
            expect(getCodeEditorContainer(comp).jumpToLine).toHaveBeenCalledWith(targetLine);
            expect(getCodeEditorContainer(comp).selectedFile).toBe(targetFile);
            expect(comp.fileToJumpOn).toBeUndefined();
            expect(comp.lineJumpOnFileLoad).toBeUndefined();
        });

        it('onEditorLoaded sets selectedFile when file is not selected yet', () => {
            const targetFile = 'src/tests/ExampleTest.java';
            comp.fileToJumpOn = targetFile;
            getCodeEditorContainer(comp).selectedFile = 'some/other/file.java';

            const onFileLoadSpy = vi.spyOn(comp, 'onFileLoad');

            comp.onEditorLoaded();

            expect(onFileLoadSpy).not.toHaveBeenCalled();
            expect(getCodeEditorContainer(comp).selectedFile).toBe(targetFile);
        });

        it('onEditorLoaded keeps deferred jump state until onFileLoad is called', () => {
            const targetFile = 'src/tests/ExampleTest.java';
            const targetLine = 42;
            comp.fileToJumpOn = targetFile;
            comp.lineJumpOnFileLoad = targetLine;
            getCodeEditorContainer(comp).selectedFile = 'some/other/file.java';

            comp.onEditorLoaded();

            expect(getCodeEditorContainer(comp).selectedFile).toBe(targetFile);
            expect(comp.fileToJumpOn).toBe(targetFile);
            expect(comp.lineJumpOnFileLoad).toBe(targetLine);

            comp.onFileLoad(targetFile);

            expect(getCodeEditorContainer(comp).jumpToLine).toHaveBeenCalledWith(targetLine);
            expect(comp.fileToJumpOn).toBeUndefined();
            expect(comp.lineJumpOnFileLoad).toBeUndefined();
        });

        it('onFileLoad jumps to line and clears lineJumpOnFileLoad when file matches', () => {
            const targetFile = 'src/solution/Solution.java';
            const targetLine = 60;

            comp.fileToJumpOn = targetFile;
            comp.lineJumpOnFileLoad = targetLine;

            comp.onFileLoad(targetFile);

            expect(getCodeEditorContainer(comp).jumpToLine).toHaveBeenCalledWith(targetLine);
            expect(comp.lineJumpOnFileLoad).toBeUndefined();
        });

        it('onFileLoad does nothing if file does not match fileToJumpOn', () => {
            comp.fileToJumpOn = 'src/solution/Solution.java';
            comp.lineJumpOnFileLoad = 60;

            comp.onFileLoad('src/tests/ExampleTest.java');

            expect(getCodeEditorContainer(comp).jumpToLine).not.toHaveBeenCalled();
            expect(comp.lineJumpOnFileLoad).toBe(60);
        });

        it('onFileLoad does nothing if lineJumpOnFileLoad is undefined', () => {
            const targetFile = 'src/solution/Solution.java';

            comp.fileToJumpOn = targetFile;
            comp.lineJumpOnFileLoad = undefined;

            comp.onFileLoad(targetFile);

            expect(getCodeEditorContainer(comp).jumpToLine).not.toHaveBeenCalled();
            expect(comp.lineJumpOnFileLoad).toBeUndefined();
            expect(comp.fileToJumpOn).toBeUndefined();
        });

        it('shows error and clears jump state when repository selection fails', () => {
            const issue = {
                targetType: CommentThreadLocationType.TEST_REPO,
                filePath: 'src/tests/ExampleTest.java',
                lineNumber: 70,
            };
            getCodeEditorContainer(comp).selectedRepository = vi.fn().mockReturnValue('SOLUTION');

            const error = new Error('repo selection failed');
            vi.spyOn(comp, 'selectTestRepository').mockImplementation(() => {
                throw error;
            });

            const alertErrorSpy = vi.spyOn(alertService, 'error');
            const onEditorLoadedSpy = vi.spyOn(comp, 'onEditorLoaded');

            internals(comp).jumpToLocation(issue);

            expect(alertErrorSpy).toHaveBeenCalled();
            expect(comp.lineJumpOnFileLoad).toBeUndefined();
            expect(comp.fileToJumpOn).toBeUndefined();
            expect(onEditorLoadedSpy).not.toHaveBeenCalled();
        });

        it('navigateToLocation selects template repo when target is TEMPLATE_REPO and current repo differs', () => {
            getCodeEditorContainer(comp).selectedRepository = vi.fn().mockReturnValue(RepositoryType.SOLUTION);
            const selectTemplateSpy = vi.spyOn(comp, 'selectTemplateParticipation');
            const onEditorLoadedSpy = vi.spyOn(comp, 'onEditorLoaded');

            internals(comp).navigateToLocation({ targetType: CommentThreadLocationType.TEMPLATE_REPO, filePath: 'src/template/A.java', lineNumber: 10 });

            expect(selectTemplateSpy).toHaveBeenCalledOnce();
            expect(onEditorLoadedSpy).not.toHaveBeenCalled();
        });

        it('navigateToLocation selects solution repo when target is SOLUTION_REPO and current repo differs', () => {
            getCodeEditorContainer(comp).selectedRepository = vi.fn().mockReturnValue(RepositoryType.TEMPLATE);
            const selectSolutionSpy = vi.spyOn(comp, 'selectSolutionParticipation');
            const onEditorLoadedSpy = vi.spyOn(comp, 'onEditorLoaded');

            internals(comp).navigateToLocation({ targetType: CommentThreadLocationType.SOLUTION_REPO, filePath: 'src/solution/B.java', lineNumber: 11 });

            expect(selectSolutionSpy).toHaveBeenCalledOnce();
            expect(onEditorLoadedSpy).not.toHaveBeenCalled();
        });

        it('does not load a deferred file while its target repository is still initializing', () => {
            const selectedRepository = vi.fn().mockReturnValue(RepositoryType.TEMPLATE);
            getCodeEditorContainer(comp).selectedRepository = selectedRepository;

            internals(comp).navigateToLocation({ targetType: CommentThreadLocationType.SOLUTION_REPO, filePath: 'src/solution/B.java' });
            comp.onEditorLoaded();

            expect(getCodeEditorContainer(comp).selectedFile).toBeUndefined();

            comp.onRepositoryFilesLoaded();

            expect(getCodeEditorContainer(comp).selectedFile).toBeUndefined();

            selectedRepository.mockReturnValue(RepositoryType.SOLUTION);
            comp.onRepositoryFilesLoaded();

            expect(getCodeEditorContainer(comp).selectedFile).toBe('src/solution/B.java');
        });

        it('navigateToLocation selects test repo when target is TEST_REPO and current repo differs', () => {
            getCodeEditorContainer(comp).selectedRepository = vi.fn().mockReturnValue(RepositoryType.SOLUTION);
            const selectTestSpy = vi.spyOn(comp, 'selectTestRepository');
            const onEditorLoadedSpy = vi.spyOn(comp, 'onEditorLoaded');

            internals(comp).navigateToLocation({ targetType: CommentThreadLocationType.TEST_REPO, filePath: 'src/test/C.java', lineNumber: 12 });

            expect(selectTestSpy).toHaveBeenCalledOnce();
            expect(onEditorLoadedSpy).not.toHaveBeenCalled();
        });

        it('navigateToLocation selects auxiliary repo when target is AUXILIARY_REPO and current repo differs', () => {
            getCodeEditorContainer(comp).selectedRepository = vi.fn().mockReturnValue(RepositoryType.TEMPLATE);
            comp.selectAuxiliaryRepository = vi.fn();
            const selectAuxSpy = vi.spyOn(comp, 'selectAuxiliaryRepository');
            const onEditorLoadedSpy = vi.spyOn(comp, 'onEditorLoaded');

            internals(comp).navigateToLocation({
                targetType: CommentThreadLocationType.AUXILIARY_REPO,
                auxiliaryRepositoryId: 77,
                filePath: 'src/aux/D.java',
                lineNumber: 13,
            });

            expect(selectAuxSpy).toHaveBeenCalledWith(77);
            expect(onEditorLoadedSpy).not.toHaveBeenCalled();
        });

        it('navigateToLocation selects auxiliary repo when already in AUXILIARY but repository id differs', () => {
            getCodeEditorContainer(comp).selectedRepository = vi.fn().mockReturnValue(RepositoryType.AUXILIARY);
            comp.selectedRepositoryId = 12;
            comp.selectAuxiliaryRepository = vi.fn();
            const selectAuxSpy = vi.spyOn(comp, 'selectAuxiliaryRepository');
            const onEditorLoadedSpy = vi.spyOn(comp, 'onEditorLoaded');

            internals(comp).navigateToLocation({
                targetType: CommentThreadLocationType.AUXILIARY_REPO,
                auxiliaryRepositoryId: 77,
                filePath: 'src/aux/D.java',
                lineNumber: 13,
            });

            expect(selectAuxSpy).toHaveBeenCalledWith(77);
            expect(onEditorLoadedSpy).not.toHaveBeenCalled();
        });

        it('navigateToLocation selects auxiliary repo when auxiliaryRepositoryId is 0', () => {
            getCodeEditorContainer(comp).selectedRepository = vi.fn().mockReturnValue(RepositoryType.TEMPLATE);
            comp.selectAuxiliaryRepository = vi.fn();
            const selectAuxSpy = vi.spyOn(comp, 'selectAuxiliaryRepository');
            const onEditorLoadedSpy = vi.spyOn(comp, 'onEditorLoaded');

            internals(comp).navigateToLocation({
                targetType: CommentThreadLocationType.AUXILIARY_REPO,
                auxiliaryRepositoryId: 0,
                filePath: 'src/aux/D.java',
                lineNumber: 13,
            });

            expect(selectAuxSpy).toHaveBeenCalledWith(0);
            expect(onEditorLoadedSpy).not.toHaveBeenCalled();
        });

        it('should reset showConsistencyIssuesToolbar when re-running consistency check', () => {
            reviewCommentService.threads.set(createConsistencyThreads(mockIssues) as any);
            internals(comp).showConsistencyIssuesToolbar.set(true);
            comp.selectedIssue.set(comp.sortedIssues()[0]);

            vi.spyOn(consistencyCheckService, 'checkConsistencyForProgrammingExercise').mockReturnValue(of([]));
            vi.spyOn(artemisIntelligenceService, 'consistencyCheck').mockReturnValue(of({ timestamp: new Date().toISOString(), issues: [] } as ConsistencyCheckResponse));
            vi.spyOn(alertService, 'success');

            comp.checkConsistencies(comp.exercise()!);

            expect(comp.showConsistencyIssuesToolbar()).toBe(false);
            expect(comp.selectedIssue()).toBeUndefined();
        });
    });

    it('saves text buffered while the previous save was pending before leaving', async () => {
        let buffered = true;
        let dirty = false;
        let finishSave!: () => void;
        const flushPendingEditorChanges = vi.fn(() => {
            if (buffered) {
                dirty = true;
                buffered = false;
            }
        });
        const saveBeforeSwitching = vi.fn(async () => {
            dirty = false;
        });
        saveBeforeSwitching.mockImplementationOnce(() => new Promise<void>((resolve) => (finishSave = resolve)));
        setCodeEditorContainer(comp, { flushPendingEditorChanges, canDeactivate: () => !dirty, actions: () => ({ saveBeforeSwitching }) });

        const leaving = comp.saveBeforeLeaving();
        expect(saveBeforeSwitching).toHaveBeenCalledOnce();
        dirty = false;
        buffered = true;
        finishSave();

        expect(await leaving).toBe(true);
        expect(saveBeforeSwitching).toHaveBeenCalledTimes(2);
    });

    it.each([false, true])('confirms discarding an EMPTY save before direct domain selection (confirmed: %s)', async (confirmed) => {
        const confirm = vi.spyOn(window, 'confirm').mockReturnValue(confirmed);
        const setDiscardPending = vi.fn();
        const discardPendingChanges = vi.fn();
        setCodeEditorContainer(comp, {
            actions: () => ({ saveBeforeSwitching: vi.fn().mockRejectedValue(new EmptyError()), setDiscardPending }),
            discardPendingChanges,
        });
        const domain: DomainChange = [DomainType.TEST_REPOSITORY, comp.exercise()!];
        const setDomain = TestBed.inject(DomainService).setDomain as ReturnType<typeof vi.fn>;

        await comp.saveChangesAndSelectDomain(domain);

        expect(confirm).toHaveBeenCalledExactlyOnceWith('pendingChanges');
        expect(discardPendingChanges).toHaveBeenCalledTimes(confirmed ? 1 : 0);
        expect(setDomain).toHaveBeenCalledTimes(confirmed ? 1 : 0);
        expect(setDiscardPending.mock.calls).toEqual(confirmed ? [[true], [false]] : []);
    });

    it('initializes the route domain while generation status is still hydrating', () => {
        setCodeEditorContainer(comp, undefined);
        vi.spyOn(comp as any, 'isProblemStatementEditingLocked').mockReturnValue(true);
        const setDomain = TestBed.inject(DomainService).setDomain as ReturnType<typeof vi.fn>;
        const domain: DomainChange = [DomainType.TEST_REPOSITORY, comp.exercise()!];

        comp.saveChangesAndSelectDomain(domain);

        expect(setDomain).toHaveBeenCalledExactlyOnceWith(domain);
    });

    it('can navigate to a clean repository while exercise generation locks mutations', async () => {
        vi.spyOn(comp as any, 'isProblemStatementEditingLocked').mockReturnValue(true);
        const router = TestBed.inject(Router);

        await CodeEditorInstructorBaseContainerComponent.prototype.selectTemplateParticipation.call(comp);
        await CodeEditorInstructorBaseContainerComponent.prototype.selectTestRepository.call(comp);

        expect(router.navigate).toHaveBeenCalledTimes(2);
        expect(router.navigate).toHaveBeenCalledWith(['../..', RepositoryType.TEMPLATE, comp.exercise()!.templateParticipation!.id], expect.anything());
        expect(router.navigate).toHaveBeenCalledWith(['../..', RepositoryType.TESTS, 'test'], expect.anything());
    });

    it.each([false, true])('waits for saving before switching and stays on failure (%s)', async (failure) => {
        vi.spyOn(window, 'confirm').mockReturnValue(false);
        let finishSave!: () => void;
        let failSave!: () => void;
        const saveBeforeSwitching = vi.fn().mockReturnValue(
            new Promise<void>((resolve, reject) => {
                finishSave = resolve;
                failSave = () => reject(new Error('save failed'));
            }),
        );
        setCodeEditorContainer(comp, { actions: () => ({ saveBeforeSwitching }) });
        vi.spyOn(comp as any, 'isProblemStatementEditingLocked').mockReturnValue(false);
        const setDomain = TestBed.inject(DomainService).setDomain as ReturnType<typeof vi.fn>;
        const domain: DomainChange = [DomainType.TEST_REPOSITORY, comp.exercise()!];

        const switching = comp.saveChangesAndSelectDomain(domain);

        expect(saveBeforeSwitching).toHaveBeenCalledOnce();
        expect(setDomain).not.toHaveBeenCalled();
        if (failure) failSave();
        else finishSave();
        await switching;
        if (failure) expect(setDomain).not.toHaveBeenCalled();
        else expect(setDomain).toHaveBeenCalledExactlyOnceWith(domain);
    });
});

describe('CodeEditorInstructorAndEditorContainerComponent - navigation', () => {
    afterEach(() => vi.restoreAllMocks());

    it('keeps the route and repository on a failed save and allows retrying the same destination', async () => {
        vi.spyOn(window, 'confirm').mockReturnValue(false);
        const editorRoute = codeEditorManagementRoutes.find((route) => route.path === ':repositoryType/:repositoryId')!;
        await TestBed.configureTestingModule({
            imports: [CodeEditorInstructorAndEditorContainerComponent],
            providers: [
                ...getBaseProviders().filter(
                    (provider) => typeof provider !== 'object' || !('provide' in provider) || ![Router, ActivatedRoute, Location].includes(provider.provide),
                ),
                provideRouter(
                    [{ path: 'exercises/:exerciseId/code-editor', children: [{ ...editorRoute, canActivate: [] }] }],
                    withRouterConfig({ onSameUrlNavigation: 'reload' }),
                ),
                provideLocationMocks(),
                { provide: DomainService, useClass: DomainService },
                { provide: CodeEditorFileSyncService, useValue: { reset: vi.fn(), init: vi.fn() } },
            ],
        })
            .overrideComponent(CodeEditorInstructorAndEditorContainerComponent, { set: { template: '', imports: [], providers: [] } })
            .compileComponents();
        const exercise = createMockExercise();
        exercise.templateParticipation!.repositoryUri = 'https://example.org/template.git';
        exercise.solutionParticipation!.repositoryUri = 'https://example.org/solution.git';
        vi.spyOn(CodeEditorInstructorAndEditorContainerComponent.prototype, 'loadExercise').mockReturnValue(of(exercise));
        const harness = await RouterTestingHarness.create();
        const originalUrl = '/exercises/42/code-editor/TEMPLATE/420';
        const destination = '/exercises/42/code-editor/SOLUTION/421';
        const component = await harness.navigateByUrl(originalUrl, CodeEditorInstructorAndEditorContainerComponent);
        let failSave!: () => void;
        let saveStarted!: () => void;
        const started = new Promise<void>((resolve) => (saveStarted = resolve));
        const saveBeforeSwitching = vi
            .fn()
            .mockResolvedValue(undefined)
            .mockImplementationOnce(
                () =>
                    new Promise<void>((_resolve, reject) => {
                        failSave = () => reject(new Error('save failed'));
                        saveStarted();
                    }),
            );
        setCodeEditorContainer(component, { ...createDefaultContainerStub(), actions: () => ({ saveBeforeSwitching }) });
        const router = TestBed.inject(Router);
        const navigation = router.navigateByUrl(destination);
        await started;
        expect(router.url).toBe(originalUrl);
        expect(component.loadingState()).toBe(LOADING_STATE.CLEAR);
        expect(component.selectedParticipation?.id).toBe(420);
        failSave();
        expect(await navigation).toBe(false);
        expect(router.url).toBe(originalUrl);
        expect(component.selectedParticipation?.id).toBe(420);

        expect(await router.navigateByUrl(destination)).toBe(true);
        await harness.fixture.whenStable();
        expect(router.url).toBe(destination);
        expect(component.selectedParticipation?.id).toBe(421);
        expect(component.loadingState()).toBe(LOADING_STATE.CLEAR);
    });

    it.each(['ide/test', 'ide/420', 'TEMPLATE/420'])('allows confirmed discard, but preserves edits when another guard cancels (%s)', async (path) => {
        let allowDestination = false;
        await TestBed.configureTestingModule({
            imports: [CodeEditorInstructorAndEditorContainerComponent],
            providers: [
                ...getBaseProviders().filter(
                    (provider) => typeof provider !== 'object' || !('provide' in provider) || ![Router, ActivatedRoute, Location].includes(provider.provide),
                ),
                provideRouter([
                    { path: 'exercises/:exerciseId/code-editor', children: codeEditorManagementRoutes.map((route) => ({ ...route, canActivate: [] })) },
                    { path: 'away', children: [], canActivate: [() => allowDestination] },
                ]),
                provideLocationMocks(),
                { provide: DomainService, useClass: DomainService },
                { provide: CodeEditorFileSyncService, useValue: { reset: vi.fn(), init: vi.fn() } },
            ],
        })
            .overrideComponent(CodeEditorInstructorAndEditorContainerComponent, { set: { template: '', imports: [], providers: [] } })
            .compileComponents();
        const exercise = createMockExercise();
        exercise.templateParticipation!.repositoryUri = 'https://example.org/template.git';
        exercise.solutionParticipation!.repositoryUri = 'https://example.org/solution.git';
        vi.spyOn(CodeEditorInstructorAndEditorContainerComponent.prototype, 'loadExercise').mockReturnValue(of(exercise));
        const harness = await RouterTestingHarness.create();
        const component = await harness.navigateByUrl(`/exercises/42/code-editor/${path}`, CodeEditorInstructorAndEditorContainerComponent);
        const router = TestBed.inject(Router);
        const originalUrl = router.url;
        let dirty = true;
        const setDiscardPending = vi.fn();
        const saveBeforeSwitching = vi.fn(async () => {
            if (dirty) throw new Error('offline');
        });
        const discardPendingChanges = vi.fn(() => (dirty = false));
        setCodeEditorContainer(component, {
            ...createDefaultContainerStub(),
            canDeactivate: () => !dirty,
            initializeProperties: vi.fn(() => (dirty = false)),
            discardPendingChanges,
            actions: () => ({ saveBeforeSwitching, setDiscardPending }),
        });
        const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
        expect(await router.navigateByUrl('/away')).toBe(false);
        expect(router.url).toBe(originalUrl);
        expect(dirty).toBe(true);
        expect(setDiscardPending).not.toHaveBeenCalled();

        confirm.mockReturnValue(true);
        expect(await router.navigateByUrl('/away')).toBe(false);
        expect(router.url).toBe(originalUrl);
        expect(dirty).toBe(true);
        expect(discardPendingChanges).not.toHaveBeenCalled();
        expect(setDiscardPending.mock.calls).toEqual([[true], [false]]);

        const reused = path !== 'ide/test';
        const destination = reused ? `/exercises/42/code-editor/${path.startsWith('ide/') ? 'ide/421' : 'SOLUTION/421'}` : '/away';
        allowDestination = !reused;
        expect(await router.navigateByUrl(destination)).toBe(true);
        await harness.fixture.whenStable();
        expect(router.url).toBe(destination);
        expect(confirm).toHaveBeenCalledTimes(3);
        if (reused) {
            expect(dirty).toBe(false);
            expect(component.selectedParticipation?.id).toBe(421);
            expect(setDiscardPending.mock.calls).toEqual([[true], [false], [true], [false]]);
            dirty = true;
            allowDestination = true;
            expect(await router.navigateByUrl('/away')).toBe(true);
        }
        expect(setDiscardPending).toHaveBeenLastCalledWith(true);
    });
});

describe('CodeEditorInstructorAndEditorContainerComponent - shared diff banner bindings', () => {
    afterEach(() => vi.restoreAllMocks());

    it('retains the instructor generation lock and its distinct diff callbacks', async () => {
        await configureTestBed([], true);
        // Keep the real page template and isolate unrelated editor/network lifecycle work.
        vi.spyOn(CodeEditorInstructorBaseContainerComponent.prototype, 'ngOnInit').mockImplementation(() => {});
        const fixture = TestBed.createComponent(CodeEditorInstructorAndEditorContainerComponent);
        const comp = fixture.componentInstance;
        comp.exercise.set(createMockExercise({ problemStatement: 'Original' }));
        comp.showDiff.set(true);
        comp.aiOps.allowSplitView.set(true);
        comp.aiOps.addedLineCount.set(5);
        comp.aiOps.removedLineCount.set(3);
        const revert = vi.spyOn(comp, 'revertAllRefinement').mockImplementation(() => {});
        const done = vi.spyOn(comp, 'closeDiff').mockImplementation(() => {});
        fixture.detectChanges();
        const banner = fixture.debugElement.query(By.directive(DiffReviewBannerComponent)).componentInstance as DiffReviewBannerComponent;
        expect(banner.actionsDisabled()).toBe(false);
        expect(banner.addedLineCount()).toBe(5);
        expect(banner.removedLineCount()).toBe(3);
        banner.allowSplitView.set(false);
        expect(comp.aiOps.allowSplitView()).toBe(false);
        banner.revertRequested.emit();
        banner.doneRequested.emit();
        expect(revert).toHaveBeenCalledOnce();
        expect(done).toHaveBeenCalledOnce();
        comp.generationRefreshFailed.set(true);
        fixture.detectChanges();
        expect(banner.actionsDisabled()).toBe(true);
        comp.generationRefreshFailed.set(false);
        comp.aiOps.isGeneratingOrRefining.set(true);
        fixture.detectChanges();
        expect(banner.actionsDisabled()).toBe(true);
        comp.aiOps.isGeneratingOrRefining.set(false);
        fixture.detectChanges();
        expect(banner.actionsDisabled()).toBe(false);
    });
});

describe('CodeEditorInstructorAndEditorContainerComponent - Diff Editor', () => {
    let fixture: ComponentFixture<CodeEditorInstructorAndEditorContainerComponent>;
    let comp: CodeEditorInstructorAndEditorContainerComponent;

    beforeEach(async () => {
        await configureTestBed();

        fixture = TestBed.createComponent(CodeEditorInstructorAndEditorContainerComponent);
        comp = fixture.componentInstance;
        comp.exercise.set(createMockExercise({ problemStatement: 'Original' }));
    });

    afterEach(() => {
        fixture?.destroy();
        window.history.replaceState({}, '', window.location.href);
        vi.clearAllMocks();
    });

    it('should accept refinement and update problem statement', () => {
        // Simulate refinement setting up diff mode
        comp.showDiff.set(true);

        comp.closeDiff();

        expect(comp.showDiff()).toBe(false);
    });

    it('should revert refinement', () => {
        comp.showDiff.set(true);
        // Mock the internal editableInstructions to have revertAll and getCurrentContent methods
        const mockEditable = {
            revertAll: vi.fn(),
            getCurrentContent: vi.fn().mockReturnValue('Reverted content'),
        };
        setEditableInstructions(comp, mockEditable);

        comp.revertAllRefinement();

        expect(mockEditable.revertAll).toHaveBeenCalled();
        expect(comp.showDiff()).toBe(false);
    });
});

describe('CodeEditorInstructorAndEditorContainerComponent - Problem Statement Refinement', () => {
    // Validation, error handling, and edge cases are covered by problem-statement.service.spec.ts.
    // These tests only verify the component wires up to ProblemStatementService correctly.

    let fixture: ComponentFixture<CodeEditorInstructorAndEditorContainerComponent>;
    let comp: CodeEditorInstructorAndEditorContainerComponent;
    let problemStatementService: {
        refineTargeted: ReturnType<typeof vi.fn>;
        refineGlobally: ReturnType<typeof vi.fn>;
        generateProblemStatement: ReturnType<typeof vi.fn>;
        loadTemplate: ReturnType<typeof vi.fn>;
    };

    beforeEach(async () => {
        await configureTestBed([
            {
                provide: ProblemStatementService,
                useValue: { refineTargeted: vi.fn(), refineGlobally: vi.fn(), generateProblemStatement: vi.fn(), loadTemplate: vi.fn() },
            },
        ]);

        problemStatementService = TestBed.inject(ProblemStatementService) as unknown as {
            refineTargeted: ReturnType<typeof vi.fn>;
            refineGlobally: ReturnType<typeof vi.fn>;
            generateProblemStatement: ReturnType<typeof vi.fn>;
            loadTemplate: ReturnType<typeof vi.fn>;
        };

        fixture = TestBed.createComponent(CodeEditorInstructorAndEditorContainerComponent);
        comp = fixture.componentInstance;
        comp.exercise.set(createMockExercise({ problemStatement: 'Original problem statement', isAtLeastEditor: true }));
    });

    afterEach(() => {
        fixture?.destroy();
        vi.useRealTimers();
        vi.clearAllMocks();
    });

    it('should delegate inline refinement to service and show diff on success', () => {
        problemStatementService.refineTargeted.mockReturnValue(of({ success: true, content: 'Refined content' }));

        comp.onInlineRefinement({ instruction: 'Improve this', startLine: 1, endLine: 2, startColumn: 1, endColumn: 10 });

        expect(problemStatementService.refineTargeted).toHaveBeenCalledWith(
            comp.exercise(),
            'Original problem statement',
            expect.objectContaining({ instruction: 'Improve this' }),
            expect.any(Function),
        );
        expect(comp.showDiff()).toBe(true);
    });

    it('should preserve refinement prompt when popover hides (prompt is never cleared on dismiss)', () => {
        comp.refinementPrompt.set('Some prompt');
        // The prompt signal should persist since there's no onHide handler clearing it
        expect(comp.refinementPrompt()).toBe('Some prompt');
    });

    it('blocks competing AI mutations while exercise generation is running', () => {
        const consistencyService = TestBed.inject(ConsistencyCheckService);
        (comp as any).generationStartPending.set(true);
        comp.refinementPrompt.set('Improve clarity');

        expect((comp as any).refineBlockedReason()).toBe('artemisApp.review.adaptExercise.runInProgress');
        expect((comp as any).consistencyBlockedReason()).toBe('artemisApp.review.adaptExercise.runInProgress');

        comp.submitRefinement();
        comp.onInlineRefinement({ instruction: 'Improve this', startLine: 1, endLine: 2, startColumn: 1, endColumn: 10 });
        comp.checkConsistencies(comp.exercise()!);

        expect(problemStatementService.refineGlobally).not.toHaveBeenCalled();
        expect(problemStatementService.refineTargeted).not.toHaveBeenCalled();
        expect(consistencyService.checkConsistencyForProgrammingExercise).not.toHaveBeenCalled();
    });

    it('blocks refinement and the consistency check for a user below the editor role', () => {
        const consistencyService = TestBed.inject(ConsistencyCheckService);
        comp.exercise.set(createMockExercise({ problemStatement: 'Original problem statement', isAtLeastEditor: false }));
        comp.refinementPrompt.set('Improve clarity');

        expect((comp as any).refineBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.requiresEditor');
        expect((comp as any).consistencyBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.requiresEditor');

        comp.submitRefinement();
        comp.checkConsistencies(comp.exercise()!);

        expect(problemStatementService.refineGlobally).not.toHaveBeenCalled();
        expect(consistencyService.checkConsistencyForProgrammingExercise).not.toHaveBeenCalled();
    });

    it('reports the busy problem-statement operation as the refinement blocker', () => {
        comp.aiOps.isGeneratingOrRefining.set(true);

        expect((comp as any).refineBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.problemStatementBusy');
        expect((comp as any).consistencyBlockedReason()).toBeUndefined();
    });

    it('should delegate global refinement to service and show diff on success', () => {
        problemStatementService.refineGlobally.mockReturnValue(of({ success: true, content: 'Refined content' }));

        comp.aiOps.templateLoaded.set(true);
        comp.aiOps.templateProblemStatement.set('Template');
        comp.aiOps.currentProblemStatement.set('Original problem statement');
        comp.refinementPrompt.set('Improve clarity');

        comp.submitRefinement();

        expect(problemStatementService.refineGlobally).toHaveBeenCalledWith(comp.exercise(), 'Original problem statement', 'Improve clarity', expect.any(Function));
        expect(comp.showDiff()).toBe(true);
    });

    it('should not submit when prompt is empty', () => {
        comp.refinementPrompt.set('   ');
        comp.submitRefinement();
        expect(problemStatementService.refineGlobally).not.toHaveBeenCalled();
        expect(problemStatementService.generateProblemStatement).not.toHaveBeenCalled();
    });
});

describe('CodeEditorInstructorBaseContainerComponent - file sync binding', () => {
    let fixture: ComponentFixture<CodeEditorInstructorAndEditorContainerComponent>;
    let comp: CodeEditorInstructorAndEditorContainerComponent;

    /** Minimal monaco model/editor doubles sufficient for binding tests. */
    function makeMonacoDoubles() {
        const model = { setValue: vi.fn(), setEOL: vi.fn(), onDidChangeContent: vi.fn(() => ({ dispose: vi.fn() })) } as any;
        const editorInstance = { getModel: vi.fn(() => model), getEditor: vi.fn(), getText: vi.fn(() => 'content') } as any;
        return { model, editorInstance };
    }

    beforeEach(async () => {
        await configureTestBed();
        fixture = TestBed.createComponent(CodeEditorInstructorAndEditorContainerComponent);
        comp = fixture.componentInstance;
        comp.exercise.set(createMockExercise());
    });

    afterEach(() => {
        fixture?.destroy();
        vi.clearAllMocks();
    });

    /** Builds the fileSyncService stub used by all three tests. */
    function makeFileSyncStub(stateReplaced$: Subject<{ filePath: string } & FileSyncState>, openFileResult: any = {}) {
        return {
            isInitialized: vi.fn(() => true),
            openFile: vi.fn(() => openFileResult),
            closeFile: vi.fn(),
            reset: vi.fn(),
            stateReplaced$: stateReplaced$.asObservable(),
        };
    }

    /** Builds the codeEditorContainer stub used by all three tests. monacoEditor is a viewChild() signal. */
    function makeContainerStub(model: any, fileText = '') {
        const monacoEditor = {
            binaryFileSelected: vi.fn(() => false),
            editor: vi.fn(() => ({
                getModel: vi.fn(() => model),
                getEditor: vi.fn(() => ({})),
                getText: vi.fn(() => fileText),
            })),
        };
        return {
            monacoEditor: () => monacoEditor,
        };
    }

    it('normalizes CRLF fallback content and enforces LF EOL before binding', () => {
        const stateReplaced$ = new Subject<{ filePath: string } & FileSyncState>();
        const { model } = makeMonacoDoubles();
        const openFile = vi.fn(() => ({ doc: {}, text: { toString: () => '', toJSON: () => '' }, awareness: {} }));

        internals(comp).fileSyncService = {
            isInitialized: vi.fn(() => true),
            openFile,
            closeFile: vi.fn(),
            reset: vi.fn(),
            stateReplaced$: stateReplaced$.asObservable(),
        };
        const createFileBindingSpy = vi.spyOn(internals(comp), 'createFileBinding').mockImplementation(() => undefined);

        setCodeEditorContainer(comp, makeContainerStub(model, 'line1\r\nline2\r\n'));

        internals(comp).onFileSyncLoad('src/Main.java');

        expect(openFile).toHaveBeenCalledWith('src/Main.java', 'line1\nline2\n');
        expect(model.setEOL).toHaveBeenCalledOnce();
        expect(model.setValue).toHaveBeenCalledWith('');
        expect(createFileBindingSpy).toHaveBeenCalledOnce();
    });

    it('stateReplaced$ for the active file tears down the old binding, sets model value, and rebinds', () => {
        const stateReplaced$ = new Subject<{ filePath: string } & FileSyncState>();
        const { model } = makeMonacoDoubles();

        const oldBinding = { destroy: vi.fn() };
        const newBinding = { destroy: vi.fn() };
        let bindingCallCount = 0;

        internals(comp).fileSyncService = makeFileSyncStub(stateReplaced$, { doc: {}, text: { toString: () => '', toJSON: () => '' }, awareness: {} });

        const createFileBindingSpy = vi.spyOn(internals(comp), 'createFileBinding').mockImplementation(() => {
            internals(comp).currentFileBinding = [oldBinding, newBinding][bindingCallCount++];
        });

        setCodeEditorContainer(comp, makeContainerStub(model));

        // Load the file — creates the first binding and subscribes to stateReplaced$
        internals(comp).onFileSyncLoad('src/Main.java');
        expect(createFileBindingSpy).toHaveBeenCalledOnce();

        // Emit a state replacement for the same file
        const newText = { toString: () => 'replacement text', toJSON: () => 'replacement text' } as any;
        stateReplaced$.next({ filePath: 'src/Main.java', doc: {} as any, text: newText, awareness: {} as any });

        // Old binding must be destroyed before model mutation
        expect(oldBinding.destroy).toHaveBeenCalled();
        // Model must be seeded with new content
        expect(model.setValue).toHaveBeenCalledWith('replacement text');
        // A new binding must be created
        expect(createFileBindingSpy).toHaveBeenCalledTimes(2);
    });

    it('stateReplaced$ for a different file does not affect the active binding', () => {
        const stateReplaced$ = new Subject<{ filePath: string } & FileSyncState>();
        const { model } = makeMonacoDoubles();
        const binding = { destroy: vi.fn() };

        internals(comp).fileSyncService = makeFileSyncStub(stateReplaced$, { doc: {}, text: { toString: () => '', toJSON: () => '' }, awareness: {} });

        const createFileBindingSpy = vi.spyOn(internals(comp), 'createFileBinding').mockImplementation(() => {
            internals(comp).currentFileBinding = binding;
        });

        setCodeEditorContainer(comp, makeContainerStub(model));

        internals(comp).onFileSyncLoad('src/Main.java');

        // Emit for a DIFFERENT file — must be ignored
        stateReplaced$.next({ filePath: 'src/Other.java', doc: {} as any, text: { toString: () => 'other', toJSON: () => 'other' } as any, awareness: {} as any });

        expect(binding.destroy).not.toHaveBeenCalled();
        expect(model.setValue).not.toHaveBeenCalledWith('other');
        // createFileBinding still only called once (initial load)
        expect(createFileBindingSpy).toHaveBeenCalledOnce();
    });

    it('double-destroy guard in the real createFileBinding prevents the underlying destroy from being invoked twice', async () => {
        // Retrieve the mock destroy spy injected by the module-level vi.mock('y-monaco').
        const yMonaco = await import('y-monaco');
        const innerDestroy: ReturnType<typeof vi.fn> = (yMonaco.MonacoBinding as any).__mockDestroy;
        innerDestroy.mockClear();

        const fakeSyncState = { doc: {} as any, text: {} as any, awareness: {} as any };
        const fakeModel = {} as any;
        const fakeEditor = {} as any;

        // Call the REAL createFileBinding — not a mock — so we exercise the actual guard.
        internals(comp).createFileBinding(fakeSyncState, fakeModel, fakeEditor);
        const firstBinding = internals(comp).currentFileBinding;

        // Call destroy twice; the second call must be a no-op (guard in production code).
        firstBinding.destroy();
        firstBinding.destroy();

        expect(innerDestroy).toHaveBeenCalledOnce();

        // teardownFileBinding must also be idempotent when called more than once.
        internals(comp).teardownFileBinding();
        internals(comp).teardownFileBinding();
        // No error thrown — guard works
    });

    describe('onFileSyncLoad early-return guards', () => {
        it('does nothing when fileSyncService is not initialized', () => {
            const createFileBindingSpy = vi.spyOn(internals(comp), 'createFileBinding');
            internals(comp).fileSyncService = { isInitialized: vi.fn(() => false), reset: vi.fn(), stateReplaced$: new Subject().asObservable() };

            internals(comp).onFileSyncLoad('src/Main.java');

            expect(createFileBindingSpy).not.toHaveBeenCalled();
        });

        it('does nothing when monacoEditor is not available', () => {
            const createFileBindingSpy = vi.spyOn(internals(comp), 'createFileBinding');
            internals(comp).fileSyncService = { isInitialized: vi.fn(() => true), reset: vi.fn(), stateReplaced$: new Subject().asObservable() };
            setCodeEditorContainer(comp, { monacoEditor: undefined });

            internals(comp).onFileSyncLoad('src/Main.java');

            expect(createFileBindingSpy).not.toHaveBeenCalled();
        });

        it('does nothing when a binary file is selected', () => {
            const createFileBindingSpy = vi.spyOn(internals(comp), 'createFileBinding');
            internals(comp).fileSyncService = { isInitialized: vi.fn(() => true), reset: vi.fn(), stateReplaced$: new Subject().asObservable() };
            const monacoEditor = { binaryFileSelected: vi.fn(() => true) };
            setCodeEditorContainer(comp, { monacoEditor: () => monacoEditor });

            internals(comp).onFileSyncLoad('src/Image.png');

            expect(createFileBindingSpy).not.toHaveBeenCalled();
        });

        it('does nothing when the model is not available', () => {
            const createFileBindingSpy = vi.spyOn(internals(comp), 'createFileBinding');
            internals(comp).fileSyncService = { isInitialized: vi.fn(() => true), openFile: vi.fn(), reset: vi.fn(), stateReplaced$: new Subject().asObservable() };
            const monacoEditor = {
                binaryFileSelected: vi.fn(() => false),
                editor: vi.fn(() => ({ getModel: vi.fn(() => undefined), getEditor: vi.fn(() => ({})), getText: vi.fn(() => '') })),
            };
            setCodeEditorContainer(comp, { monacoEditor: () => monacoEditor });

            internals(comp).onFileSyncLoad('src/Main.java');

            expect(createFileBindingSpy).not.toHaveBeenCalled();
        });

        it('does nothing when openFile returns undefined', () => {
            const createFileBindingSpy = vi.spyOn(internals(comp), 'createFileBinding');
            const model = { setValue: vi.fn(), setEOL: vi.fn() };
            internals(comp).fileSyncService = {
                isInitialized: vi.fn(() => true),
                openFile: vi.fn(() => undefined),
                closeFile: vi.fn(),
                reset: vi.fn(),
                stateReplaced$: new Subject().asObservable(),
            };
            const monacoEditor = {
                binaryFileSelected: vi.fn(() => false),
                editor: vi.fn(() => ({ getModel: vi.fn(() => model), getEditor: vi.fn(() => ({})), getText: vi.fn(() => '') })),
            };
            setCodeEditorContainer(comp, { monacoEditor: () => monacoEditor });

            internals(comp).onFileSyncLoad('src/Main.java');

            expect(createFileBindingSpy).not.toHaveBeenCalled();
        });
    });
});

describe('CodeEditorInstructorAndEditorContainerComponent - Adapt exercise', () => {
    let fixture: ComponentFixture<CodeEditorInstructorAndEditorContainerComponent>;
    let comp: CodeEditorInstructorAndEditorContainerComponent;
    let generationService: { generate: ReturnType<typeof vi.fn> };
    let attachToJob: ReturnType<typeof vi.fn>;
    let confirm: ReturnType<typeof vi.fn>;
    let openEditorBottomPanel: ReturnType<typeof vi.fn>;
    let selectedIds: WritableSignal<number[]>;
    let reviewCommentService: {
        setExercise: ReturnType<typeof vi.fn>;
        reloadThreads: ReturnType<typeof vi.fn>;
        getSelectedFeedbackThreadIdsForRepository: ReturnType<typeof vi.fn>;
        threads: WritableSignal<any[]>;
        selectThreadAsFeedback: ReturnType<typeof vi.fn>;
        toggleThreadFeedbackSelection: ReturnType<typeof vi.fn>;
        selectedFeedbackThreads: ReturnType<typeof vi.fn>;
        selectedFeedbackThreadIds: WritableSignal<number[]>;
        clearSelectedFeedback: ReturnType<typeof vi.fn>;
        connectAdaptation: ReturnType<typeof vi.fn>;
    };
    /** What the container connected; the mock mirrors the real service's guard so a thread request honours it. */
    let adaptation: ReviewAdaptationAvailability | undefined;

    const consistencyThread = (id: number) => ({
        id,
        targetType: CommentThreadLocationType.SOLUTION_REPO,
        filePath: 'src/Solution.java',
        lineNumber: 12,
        outdated: false,
        resolved: false,
        comments: [
            {
                id: id * 10,
                type: CommentType.CONSISTENCY_CHECK,
                createdDate: new Date(2024, 0, 1).toISOString(),
                content: {
                    contentType: CommentContentType.CONSISTENCY_CHECK,
                    severity: 'HIGH',
                    category: 'METHOD_PARAMETER_MISMATCH',
                    text: 'Fix method signature',
                },
            },
        ],
    });

    const userThread = (id: number) => ({
        id,
        targetType: CommentThreadLocationType.SOLUTION_REPO,
        filePath: 'src/Solution.java',
        lineNumber: 15,
        outdated: false,
        resolved: false,
        comments: [
            { id: id * 10, type: CommentType.USER, createdDate: new Date(2024, 0, 1).toISOString(), content: { contentType: CommentContentType.USER, text: 'please rename' } },
        ],
    });

    beforeEach(async () => {
        selectedIds = signal<number[]>([]);
        adaptation = undefined;
        reviewCommentService = {
            setExercise: vi.fn(),
            reloadThreads: vi.fn((onLoaded?: () => void) => onLoaded?.()),
            getSelectedFeedbackThreadIdsForRepository: vi.fn(() => []),
            threads: signal([]),
            selectThreadAsFeedback: vi.fn((threadId: number) => selectedIds.update((ids) => (ids.includes(threadId) ? ids : [...ids, threadId]))),
            toggleThreadFeedbackSelection: vi.fn((threadId: number) =>
                selectedIds.update((ids) => (ids.includes(threadId) ? ids.filter((id) => id !== threadId) : [...ids, threadId])),
            ),
            selectedFeedbackThreads: vi.fn(() => reviewCommentService.threads().filter((thread) => selectedIds().includes(thread.id))),
            selectedFeedbackThreadIds: selectedIds,
            clearSelectedFeedback: vi.fn(() => selectedIds.set([])),
            connectAdaptation: vi.fn((availability: ReviewAdaptationAvailability) => (adaptation = availability)),
        };
        generationService = { generate: vi.fn(() => of({ jobId: 'job-adapt-1' })) };
        confirm = vi.fn((options) => options.accept?.());

        await configureTestBed([
            { provide: ExerciseReviewCommentService, useValue: reviewCommentService },
            { provide: HyperionExerciseGenerationService, useValue: generationService },
            { provide: TumAetUiConfirmationService, useValue: { confirm, close: vi.fn() } },
        ]);

        const adaptProfileService = TestBed.inject(ProfileService);
        vi.spyOn(adaptProfileService, 'isModuleFeatureActive').mockReturnValue(true);
        vi.spyOn(adaptProfileService, 'isProfileActive').mockImplementation((profile: string) => profile === PROFILE_LOCALCI);

        fixture = TestBed.createComponent(CodeEditorInstructorAndEditorContainerComponent);
        comp = fixture.componentInstance;
        comp.exercise.set(
            createMockExercise({
                problemStatement: 'Implement the specified behavior and cover all required edge cases.',
                programmingLanguage: ProgrammingLanguage.JAVA,
                isAtLeastEditor: true,
                releaseDate: dayjs().add(1, 'day'),
            }),
        );

        TestBed.tick();
        attachToJob = vi.fn();
        openEditorBottomPanel = vi.fn();
        setCodeEditorContainer(comp, { ...createDefaultContainerStub(), openEditorBottomPanel });
        (comp as any).generationActivity = {
            jobId: signal<string | undefined>(undefined),
            ownedByCaller: signal(true),
            attachToJob,
            running: signal(false),
            statusLoading: () => false,
            statusLoadFailed: () => false,
        };
    });

    afterEach(() => {
        fixture?.destroy();
        window.history.replaceState({}, '', window.location.href);
        vi.clearAllMocks();
    });

    // The specs run with an empty template, so these stand in for what the rendered tumaet-ui-dialog emits.
    const confirmAdaptDialog = (instructions?: string) => (comp as any).onAdaptDialogConfirmed({ instructions });
    const dismissAdaptDialog = () => {
        comp.adaptDialogVisible.set(false);
        (comp as any).onAdaptDialogHidden();
    };

    it('opens adaptation while the repository loads but keeps submitting blocked, without reporting unsaved edits', () => {
        const loading = signal(true);
        setCodeEditorContainer(comp, { repositoryLoading: loading });
        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.repositorySetupBusy');
        (comp as any).openAdaptDialog();
        expect(comp.adaptDialogVisible()).toBe(true);
        confirmAdaptDialog('Too early');
        expect(generationService.generate).not.toHaveBeenCalled();
        loading.set(false);
        expect((comp as any).adaptBlockedReason()).toBeUndefined();
    });

    it.each([true, false])("opens the owner's exact run when running=%s", (running) => {
        comp['generationActivity'].jobId.set('job-target');
        comp['generationActivity'].ownedByCaller.set(true);
        comp['generationActivity'].running.set(running);

        comp['generationLink']();

        expect(TestBed.inject(Router).createUrlTree).toHaveBeenCalledWith([], { queryParams: { aiRun: 'authoring:42:job-target' }, queryParamsHandling: 'merge' });
    });

    it.each([true, false])('opens the authorized latest view for a non-owner when running=%s', (running) => {
        comp['generationActivity'].jobId.set('another-editors-job');
        comp['generationActivity'].ownedByCaller.set(false);
        comp['generationActivity'].running.set(running);

        comp['generationLink']();

        expect(TestBed.inject(Router).createUrlTree).toHaveBeenCalledWith([], { queryParams: { aiRun: 'authoring:42:latest' }, queryParamsHandling: 'merge' });
    });

    it('allows a variant of a released source without allowing in-place adaptation', () => {
        comp.exercise.update((exercise) => Object.assign(exercise!, { releaseDate: dayjs().subtract(1, 'day') }));
        TestBed.tick();
        expect((comp as any).variantOffered()).toBe(true);
        expect((comp as any).variantBlockedReason()).toBeUndefined();
        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.released');
        (comp as any).openVariantDialog();
        expect(comp.variantDialogVisible()).toBe(true);
        expect(generationService.generate).not.toHaveBeenCalled();
    });

    it('keeps local edits and review drafts safe before opening the variant wizard', () => {
        setCodeEditorContainer(comp, { canDeactivate: () => false });
        (comp as any).openVariantDialog();
        expect(comp.variantDialogVisible()).toBe(false);
        setCodeEditorContainer(comp, { hasReviewCommentDrafts: () => true });
        (comp as any).openVariantDialog();
        expect(comp.variantDialogVisible()).toBe(false);
    });

    it('does not offer programming variants for exam sources', () => {
        comp.exercise.update((exercise) => Object.assign(exercise!, { exerciseGroup: { id: 123 } }));
        expect((comp as any).variantOffered()).toBe(false);
        (comp as any).openVariantDialog();
        expect(comp.variantDialogVisible()).toBe(false);
    });

    it('connects the adaptation availability to the review threads', () => {
        expect(reviewCommentService.connectAdaptation).toHaveBeenCalledOnce();
        expect(adaptation!.offered()).toBe(true);
        expect(adaptation!.blockedReason()).toBeUndefined();
        expect((comp as any).adaptOffered()).toBe(true);
        expect((comp as any).adaptUnavailableReason()).toBeUndefined();
    });

    it.each([ProjectType.GRADLE_GRADLE, ProjectType.PLAIN_GRADLE])('supports Java generation for project type %s', (projectType) => {
        // Mutating the exercise in place mirrors production, where the object identity is kept and the change is
        // published through the always-notifying exercise signal.
        comp.exercise.update((exercise) => Object.assign(exercise!, { projectType: projectType as ProjectType | undefined }));
        TestBed.tick();

        expect((comp as any).adaptBlockedReason()).toBeUndefined();
        expect((comp as any).adaptOffered()).toBe(true);
    });

    it.each([undefined, null, ProjectType.MAVEN_BLACKBOX, ProjectType.PLAIN, ProjectType.XCODE, ProjectType.FACT, ProjectType.GCC])(
        'blocks Java generation for unsupported project type %s',
        (projectType) => {
            comp.exercise.update((exercise) => Object.assign(exercise!, { projectType }));

            expect((comp as any).adaptOffered()).toBe(false);
            expect((comp as any).adaptBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.unsupportedProjectType');
            expect((comp as any).adaptUnavailableReason()).toBe('artemisApp.hyperion.generation.blocker.unsupportedProjectType');
            (comp as any).openAdaptDialog();
            expect(comp.adaptDialogVisible()).toBe(false);
            expect(generationService.generate).not.toHaveBeenCalled();
        },
    );

    it('names the missing editor role first, before any exercise blocker', () => {
        comp.exercise.set(createMockExercise({ programmingLanguage: ProgrammingLanguage.JAVA, isAtLeastEditor: false, releaseDate: undefined }));

        expect((comp as any).adaptOffered()).toBe(false);
        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.requiresEditor');
        expect((comp as any).refineBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.requiresEditor');
        expect((comp as any).consistencyBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.requiresEditor');
    });

    it('reports the run state as the adapt blocker once the exercise itself qualifies', () => {
        (comp as any).generationActivity = { jobId: () => undefined, attachToJob, running: () => true, statusLoading: () => false, statusLoadFailed: () => false };

        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.review.adaptExercise.runInProgress');
        expect((comp as any).refineBlockedReason()).toBe('artemisApp.review.adaptExercise.runInProgress');
        expect((comp as any).consistencyBlockedReason()).toBe('artemisApp.review.adaptExercise.runInProgress');
        expect((comp as any).progressLink()).toBeDefined();
        expect(TestBed.inject(Router).createUrlTree).toHaveBeenCalledWith([], { queryParams: { aiRun: 'authoring:42:latest' }, queryParamsHandling: 'merge' });
        // The run already shows as the progress link's status dot, so the menu trigger does not spin for it as well.
        expect((comp as any).aiActionsBusy()).toBe(false);
    });

    it('reports a pending start, a pending reload and a failed reload as adapt blockers', () => {
        (comp as any).generationStartPending.set(true);
        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.review.adaptExercise.starting');
        (comp as any).generationStartPending.set(false);

        (comp as any).generationRefreshPending.set(true);
        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.review.adaptExercise.reloadRequired');
        comp.adaptDialogVisible.set(true);
        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.review.adaptExercise.reloadDraftRequired');
        comp.adaptDialogVisible.set(false);
        (comp as any).generationRefreshPending.set(false);

        (comp as any).generationRefreshFailed.set(true);
        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.review.adaptExercise.reloadRequired');
        expect((comp as any).progressLink()).toBeDefined();
        expect(TestBed.inject(Router).createUrlTree).toHaveBeenCalledWith([], { queryParams: { aiRun: 'authoring:42:latest' }, queryParamsHandling: 'merge' });
    });

    it('reports the busy consistency check as the consistency blocker only', () => {
        vi.spyOn(TestBed.inject(ArtemisIntelligenceService), 'isLoading').mockReturnValue(true);

        expect((comp as any).consistencyBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.consistencyCheckBusy');
        expect((comp as any).adaptBlockedReason()).toBeUndefined();
        expect((comp as any).aiActionsBusy()).toBe(true);
        comp.checkConsistencies(comp.exercise()!);
        expect(TestBed.inject(ConsistencyCheckService).checkConsistencyForProgrammingExercise).not.toHaveBeenCalled();
    });

    it('checks for dirty editor state before opening the adaptation dialog', () => {
        setCodeEditorContainer(comp, { canDeactivate: () => false });
        const warningSpy = vi.spyOn(TestBed.inject(AlertService), 'warning');

        (comp as any).openAdaptDialog();

        expect(comp.adaptDialogVisible()).toBe(false);
        expect(generationService.generate).not.toHaveBeenCalled();
        expect(warningSpy).toHaveBeenCalledWith('artemisApp.hyperion.generationActivity.saveChangesFirst');
    });

    it('offers the generation page and explains the lost status while it is unavailable', () => {
        (comp as any).generationActivity = { jobId: () => undefined, running: () => false, statusLoading: () => false, statusLoadFailed: () => true };

        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.review.adaptExercise.statusUnavailable');
        expect((comp as any).refineBlockedReason()).toBe('artemisApp.review.adaptExercise.statusUnavailable');
        expect((comp as any).consistencyBlockedReason()).toBe('artemisApp.review.adaptExercise.statusUnavailable');
        expect((comp as any).progressLink()).toBeDefined();
        expect(TestBed.inject(Router).createUrlTree).toHaveBeenCalledWith([], { queryParams: { aiRun: 'authoring:42:latest' }, queryParamsHandling: 'merge' });
        expect((comp as any).aiActionsBusy()).toBe(false);
        expect(TestBed.inject(Router).navigate).not.toHaveBeenCalled();
    });

    it('reports the hydrating status as the adapt blocker', () => {
        (comp as any).generationActivity = { jobId: () => undefined, attachToJob, running: () => false, statusLoading: () => true, statusLoadFailed: () => false };

        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.review.adaptExercise.checkingStatus');
        expect((comp as any).aiActionsBusy()).toBe(false);
    });

    it('keeps the editor locked while generation status is hydrating', () => {
        (comp as any).generationActivity = { jobId: () => undefined, attachToJob, running: () => false, statusLoading: () => true, statusLoadFailed: () => false };

        expect((comp as any).isExerciseGenerationRunning()).toBe(true);
    });

    it('locks staff and practice repository files at course end while preserving graded assignment access', () => {
        const exercise = createMockExercise({ course: { endDate: dayjs().subtract(1, 'day') } });
        for (const repository of [RepositoryType.TEMPLATE, RepositoryType.SOLUTION, RepositoryType.TESTS, RepositoryType.AUXILIARY]) {
            comp.selectedRepository = repository;
            expect(comp['isRepositoryEditable'](exercise)).toBe(false);
        }
        comp.selectedRepository = RepositoryType.ASSIGNMENT;
        comp.selectedParticipation = { testRun: true };
        expect(comp['isRepositoryEditable'](exercise)).toBe(false);
        comp.selectedParticipation = { testRun: false };
        expect(comp['isRepositoryEditable'](exercise)).toBe(true);
    });

    it('keeps all exercise editing locked when generation status could not be verified', () => {
        (comp as any).generationActivity = { jobId: () => undefined, attachToJob, running: () => false, statusLoading: () => false, statusLoadFailed: () => true };

        expect((comp as any).isExerciseGenerationRunning()).toBe(false);
        expect((comp as any).isProblemStatementEditingLocked()).toBe(true);

        (comp as any).openAdaptDialog();
        confirmAdaptDialog('Run status unknown');

        expect(generationService.generate).not.toHaveBeenCalled();
    });

    it.each([
        ['status is loading', { statusLoading: true, statusLoadFailed: false }],
        ['status loading failed', { statusLoading: false, statusLoadFailed: true }],
    ])('opens Adapt exercise but guards submission while generation %s', (_description, status) => {
        (comp as any).generationActivity = {
            jobId: () => undefined,
            attachToJob,
            running: () => false,
            statusLoading: () => status.statusLoading,
            statusLoadFailed: () => status.statusLoadFailed,
        };

        expect((comp as any).isExerciseGenerationActionBlocked()).toBe(true);
        expect((comp as any).adaptBlockedReason()).toBeDefined();

        (comp as any).openAdaptDialog();
        confirmAdaptDialog('Run state unknown');

        expect(reviewCommentService.selectThreadAsFeedback).not.toHaveBeenCalled();
        expect(comp.adaptDialogVisible()).toBe(true);
        expect(generationService.generate).not.toHaveBeenCalled();
    });

    it('defers a retained completion until the child and repository are ready, then reloads once without a dirty warning', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        const warning = vi.spyOn(TestBed.inject(AlertService), 'warning');
        const loading = signal(true);
        const child = signal<CodeEditorContainerStub | undefined>(undefined);
        internals(comp).codeEditorContainer = child.asReadonly();
        (comp as any).onHyperionGenerationCompleted({ jobId: 'retained', mode: 'ADAPT', liveExerciseChanged: true });
        expect((comp as any).isProblemStatementEditingLocked()).toBe(true);
        TestBed.tick();
        expect(reloadEditor).not.toHaveBeenCalled();
        expect(warning).not.toHaveBeenCalled();
        expect(comp.generationRefreshFailed()).toBe(false);
        expect((comp as any).isProblemStatementEditingLocked()).toBe(true);
        child.set({ ...createDefaultContainerStub(), repositoryLoading: loading });
        TestBed.tick();
        expect(reloadEditor).not.toHaveBeenCalled();
        loading.set(false);
        TestBed.tick();
        expect(reloadEditor).toHaveBeenCalledOnce();
        expect(warning).not.toHaveBeenCalled();
        expect(comp.generationRefreshFailed()).toBe(false);
        (comp as any).onHyperionGenerationCompleted({ jobId: 'retained', mode: 'ADAPT', liveExerciseChanged: true });
        TestBed.tick();
        expect(reloadEditor).toHaveBeenCalledOnce();
    });

    it.each(['code edit', 'uncommitted repository', 'statement edit', 'code review draft', 'statement review draft'])(
        'preserves a real %s detected after deferred repository loading',
        (dirtyState) => {
            const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
            const warning = vi.spyOn(TestBed.inject(AlertService), 'warning');
            const clearDrafts = vi.fn();
            const loading = signal(true);
            setCodeEditorContainer(comp, { repositoryLoading: loading });
            (comp as any).onHyperionGenerationCompleted({ jobId: 'retained', mode: 'ADAPT', liveExerciseChanged: true });
            TestBed.tick();
            expect(warning).not.toHaveBeenCalled();
            setCodeEditorContainer(comp, {
                repositoryLoading: loading,
                canDeactivate: () => dirtyState !== 'code edit',
                hasCleanRepositoryState: () => dirtyState !== 'uncommitted repository',
                hasReviewCommentDrafts: () => dirtyState === 'code review draft',
                monacoEditor: () => ({ clearReviewCommentDrafts: clearDrafts }),
            });
            setEditableInstructions(comp, {
                unsavedChangesValue: () => dirtyState === 'statement edit',
                hasReviewCommentDrafts: () => dirtyState === 'statement review draft',
            });
            loading.set(false);
            TestBed.tick();
            expect(clearDrafts).not.toHaveBeenCalled();
            expect(reloadEditor).not.toHaveBeenCalled();
            expect(comp.generationRefreshFailed()).toBe(true);
            expect(warning).toHaveBeenCalledExactlyOnceWith('artemisApp.hyperion.generationActivity.refreshBlockedByLocalEdits');
        },
    );

    it('discards a deferred completion when the exercise changes', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        const loading = signal(true);
        setCodeEditorContainer(comp, { repositoryLoading: loading });
        (comp as any).onHyperionGenerationCompleted({ jobId: 'old-exercise', mode: 'ADAPT', liveExerciseChanged: true });
        TestBed.tick();
        (comp as any).invalidateHyperionLifecycleState();
        comp.exercise.update((exercise) => Object.assign(exercise!, { id: 43 }));
        loading.set(false);
        TestBed.tick();
        expect(reloadEditor).not.toHaveBeenCalled();
        expect(comp.generationRefreshFailed()).toBe(false);
    });

    it('reloads a clean editor after a persisted generation changes the exercise', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => true, hasCleanRepositoryState: () => true });
        setEditableInstructions(comp, { unsavedChangesValue: () => false });

        (comp as any).onHyperionGenerationCompleted({ jobId: 'job-1', mode: 'GENERATE', liveExerciseChanged: true });

        expect(reloadEditor).toHaveBeenCalledOnce();
        expect((comp as any).generationRefreshPending()).toBe(true);
    });

    it('refreshes a clean editor when a saved run disappears after undo in another tab', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => true, hasCleanRepositoryState: () => true });
        setEditableInstructions(comp, { unsavedChangesValue: () => false });
        TestBed.inject(HyperionGenerationActivityFacade).exerciseContentsInvalidated.next('saved');
        expect(reloadEditor).toHaveBeenCalledOnce();
        expect((comp as any).appliedGenerationRefresh?.jobId).toBe('saved');
        expect((comp as any).generationRefreshPending()).toBe(true);
    });

    it('preserves dirty edits and offers guarded reload after undo in another tab', () => {
        confirm.mockImplementation(() => undefined);
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => false, hasCleanRepositoryState: () => false });
        setEditableInstructions(comp, { unsavedChangesValue: () => true });
        TestBed.inject(HyperionGenerationActivityFacade).exerciseContentsInvalidated.next('saved');
        expect(reloadEditor).not.toHaveBeenCalled();
        expect((comp as any).isProblemStatementEditingLocked()).toBe(true);
        expect((comp as any).pendingGenerationRefreshJobId).toBe('saved');
        (comp as any).retryHyperionRefresh();
        expect(confirm).toHaveBeenCalledWith(expect.objectContaining({ key: 'hyperionReloadSavedExerciseConfirmation', accept: expect.any(Function) }));
        expect(reloadEditor).not.toHaveBeenCalled();
    });

    it.each(['remote invalidation', 'active generation'])('preserves unsaved code across every repository-switch entry point after %s', async (lockSource) => {
        const unsavedFiles = { 'App.java': 'local edit' };
        const onSave = vi.fn();
        const initializeProperties = vi.fn();
        setCodeEditorContainer(comp, {
            canDeactivate: () => Object.keys(unsavedFiles).length === 0,
            hasCleanRepositoryState: () => false,
            actions: () => ({ onSave }),
            initializeProperties,
        });
        setEditableInstructions(comp, { unsavedChangesValue: () => false });
        const activity = TestBed.inject(HyperionGenerationActivityFacade);
        (comp as any).generationActivity = activity;
        if (lockSource === 'remote invalidation') {
            activity.exerciseContentsInvalidated.next('saved');
        } else {
            (activity.running as WritableSignal<boolean>).set(true);
        }
        expect((comp as any).isProblemStatementEditingLocked()).toBe(true);
        const reset = vi.spyOn(internals(comp).fileSyncService, 'reset');
        const domain: DomainChange = [DomainType.TEST_REPOSITORY, comp.exercise()!];
        const selectedRepository = comp.selectedRepository;

        expect(
            await Promise.all([
                comp.selectTemplateParticipation(),
                comp.selectSolutionParticipation(),
                comp.selectAssignmentParticipation(),
                comp.selectTestRepository(),
                comp.selectAuxiliaryRepository(7),
            ]),
        ).toEqual([false, false, false, false, false]);
        comp.saveChangesAndSelectDomain(domain);
        internals(comp).applyDomainChange(...domain);

        expect(TestBed.inject(Router).navigate).not.toHaveBeenCalled();
        expect(TestBed.inject(DomainService).setDomain).not.toHaveBeenCalled();
        expect(onSave).not.toHaveBeenCalled();
        expect(initializeProperties).not.toHaveBeenCalled();
        expect(reset).not.toHaveBeenCalled();
        expect(comp.selectedRepository).toBe(selectedRepository);
    });

    it('blocks deferred cross-repository review jumps but keeps same-repository jumps available while dirty and locked', () => {
        comp.generationStartPending.set(true);
        setCodeEditorContainer(comp, { canDeactivate: () => false, selectedRepository: vi.fn(() => RepositoryType.SOLUTION) });
        const onEditorLoaded = vi.spyOn(comp, 'onEditorLoaded').mockImplementation(() => undefined);
        const warning = vi.spyOn(TestBed.inject(AlertService), 'warning');

        internals(comp).navigateToLocation({ targetType: CommentThreadLocationType.TEMPLATE_REPO, filePath: 'Template.java', lineNumber: 10 });

        expect(comp.fileToJumpOn).toBeUndefined();
        expect(comp.lineJumpOnFileLoad).toBeUndefined();
        expect(TestBed.inject(Router).navigate).not.toHaveBeenCalled();
        expect(onEditorLoaded).not.toHaveBeenCalled();
        expect(warning).toHaveBeenCalledWith('artemisApp.hyperion.generationActivity.repositorySwitchBlockedByLocalEdits');

        internals(comp).navigateToLocation({ targetType: CommentThreadLocationType.SOLUTION_REPO, filePath: 'Solution.java', lineNumber: 12 });

        expect(comp.fileToJumpOn).toBe('Solution.java');
        expect(comp.lineJumpOnFileLoad).toBe(12);
        expect(onEditorLoaded).toHaveBeenCalledOnce();
    });

    it('warns and does not reload when a generation revert arrives while the editor is dirty', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => false, hasCleanRepositoryState: () => false });
        const warning = vi.spyOn(TestBed.inject(AlertService), 'warning');

        TestBed.inject(HyperionGenerationActivityFacade).generationReverted.next('2024-01-01T00:00:00Z');

        expect(reloadEditor).not.toHaveBeenCalled();
        expect(warning).toHaveBeenCalledWith('artemisApp.hyperion.generationActivity.refreshBlockedByLocalEdits');
    });

    it('reloads a clean editor exactly once when a generation revert arrives', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => true, hasCleanRepositoryState: () => true });
        setEditableInstructions(comp, { unsavedChangesValue: () => false });

        TestBed.inject(HyperionGenerationActivityFacade).generationReverted.next('2024-01-01T00:00:00Z');

        expect(reloadEditor).toHaveBeenCalledOnce();
        expect((comp as any).generationRefreshPending()).toBe(true);
    });

    it('does not double-reload when a generation revert fires twice, guarded by generationRefreshPending rather than a job-id dedup', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => true, hasCleanRepositoryState: () => true });
        setEditableInstructions(comp, { unsavedChangesValue: () => false });

        TestBed.inject(HyperionGenerationActivityFacade).generationReverted.next('2024-01-01T00:00:00Z');
        TestBed.inject(HyperionGenerationActivityFacade).generationReverted.next('2024-01-01T00:00:01Z');

        expect(reloadEditor).toHaveBeenCalledOnce();
    });

    it('preserves edits made while generation is running even when the editor was clean at admission', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => true, hasCleanRepositoryState: () => true });
        setEditableInstructions(comp, { unsavedChangesValue: () => false });
        (comp as any).openAdaptDialog();
        confirmAdaptDialog('Improve the exercise');

        (comp as any).problemStatementHasUnsavedChanges.set(true);
        setCodeEditorContainer(comp, { canDeactivate: () => false, hasCleanRepositoryState: () => false });
        setEditableInstructions(comp, { unsavedChangesValue: () => true });

        (comp as any).onHyperionGenerationCompleted({ jobId: 'job-1', mode: 'ADAPT', liveExerciseChanged: true });

        expect(reloadEditor).not.toHaveBeenCalled();
        expect(generationService.generate).toHaveBeenCalledWith(42, { mode: 'ADAPT', prompt: 'Improve the exercise', selectedFeedbackThreadIds: undefined });
        expect((comp as any).generationRefreshPending()).toBe(false);
        expect((comp as any).generationRefreshFailed()).toBe(true);
    });

    it('does not reload while a review comment draft is open', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => true, hasCleanRepositoryState: () => true, hasReviewCommentDrafts: () => true });
        setEditableInstructions(comp, { unsavedChangesValue: () => false, hasReviewCommentDrafts: () => false });

        (comp as any).onHyperionGenerationCompleted({ jobId: 'job-1', mode: 'ADAPT', liveExerciseChanged: true });

        expect(reloadEditor).not.toHaveBeenCalled();
        expect((comp as any).generationRefreshFailed()).toBe(true);
    });

    it('does not reload while a problem statement review draft is open', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => true, hasCleanRepositoryState: () => true, hasReviewCommentDrafts: () => false });
        setEditableInstructions(comp, { unsavedChangesValue: () => false, hasReviewCommentDrafts: () => true });

        (comp as any).onHyperionGenerationCompleted({ jobId: 'job-1', mode: 'ADAPT', liveExerciseChanged: true });

        expect(reloadEditor).not.toHaveBeenCalled();
        expect((comp as any).generationRefreshFailed()).toBe(true);
    });

    it('does not replay the same job refresh after the resulting page reload', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        const warning = vi.spyOn(TestBed.inject(AlertService), 'warning');
        const completion = { jobId: 'job-1', mode: 'ADAPT' as const, liveExerciseChanged: true };
        setCodeEditorContainer(comp, { canDeactivate: () => true, hasCleanRepositoryState: () => true });

        (comp as any).onHyperionGenerationCompleted(completion);

        (comp as any).generationRefreshPending.set(false);
        setCodeEditorContainer(comp, { canDeactivate: () => false, hasCleanRepositoryState: () => false });
        (comp as any).onHyperionGenerationCompleted(completion);

        expect(reloadEditor).toHaveBeenCalledOnce();
        expect((comp as any).generationRefreshFailed()).toBe(false);
        expect(warning).not.toHaveBeenCalledWith('artemisApp.hyperion.generationActivity.refreshBlockedByLocalEdits');
    });

    it('preserves and locks local edits instead of reloading stale editor state', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => false, hasCleanRepositoryState: () => false });
        const warning = vi.spyOn(TestBed.inject(AlertService), 'warning');

        (comp as any).onHyperionGenerationCompleted({ jobId: 'job-1', mode: 'GENERATE', liveExerciseChanged: true });

        expect(reloadEditor).not.toHaveBeenCalled();
        expect((comp as any).generationRefreshFailed()).toBe(true);
        expect((comp as any).generationRefreshBaselineUnknown()).toBe(true);
        expect((comp as any).isProblemStatementEditingLocked()).toBe(true);
        expect(warning).toHaveBeenCalledWith('artemisApp.hyperion.generationActivity.refreshBlockedByLocalEdits');
    });

    it('keeps dirty local edits and the safety lock when reloading the saved exercise is rejected', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        confirm.mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => false, hasCleanRepositoryState: () => false });

        (comp as any).onHyperionGenerationCompleted({ jobId: 'job-dirty', mode: 'GENERATE', liveExerciseChanged: true });
        (comp as any).retryHyperionRefresh();

        expect(confirm).toHaveBeenCalledWith(
            expect.objectContaining({
                key: 'hyperionReloadSavedExerciseConfirmation',
                header: 'artemisApp.hyperion.generationActivity.reloadSavedExerciseConfirmHeader',
                message: 'artemisApp.hyperion.generationActivity.reloadSavedExerciseConfirmMessage',
                rejectLabel: 'entity.action.cancel',
                acceptLabel: 'artemisApp.hyperion.generationActivity.reloadSavedExercise',
                acceptSeverity: 'danger',
                accept: expect.any(Function),
            }),
        );

        expect(reloadEditor).not.toHaveBeenCalled();
        expect((comp as any).generationRefreshPending()).toBe(false);
        expect((comp as any).generationRefreshFailed()).toBe(true);
        expect((comp as any).generationRefreshBaselineUnknown()).toBe(true);
        expect((comp as any).isProblemStatementEditingLocked()).toBe(true);
        expect(window.history.state.appliedHyperionGenerationRefresh).toBeUndefined();
    });

    it('accepts reloading the saved exercise while dirty and marks that exact job before the full reload', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        confirm.mockImplementation(() => undefined);
        const allowNextUnloadWithoutConfirmation = vi.fn();
        setCodeEditorContainer(comp, { canDeactivate: () => false, hasCleanRepositoryState: () => false, allowNextUnloadWithoutConfirmation });

        (comp as any).onHyperionGenerationCompleted({ jobId: 'job-dirty', mode: 'ADAPT', liveExerciseChanged: true });
        (comp as any).retryHyperionRefresh();
        confirm.mock.calls.at(-1)![0].accept();

        expect(window.history.state.appliedHyperionGenerationRefresh).toEqual({ exerciseId: 42, jobId: 'job-dirty' });
        expect((comp as any).generationRefreshPending()).toBe(true);
        expect(allowNextUnloadWithoutConfirmation).toHaveBeenCalledOnce();
        expect(reloadEditor).toHaveBeenCalledOnce();
    });

    it('reloads exactly once when the saved-exercise confirmation accept callback is repeated', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        confirm.mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => false, hasCleanRepositoryState: () => false });

        (comp as any).onHyperionGenerationCompleted({ jobId: 'job-dirty', mode: 'GENERATE', liveExerciseChanged: true });
        (comp as any).retryHyperionRefresh();
        const accept = confirm.mock.calls.at(-1)![0].accept;

        accept();
        accept();

        expect(reloadEditor).toHaveBeenCalledOnce();
        expect(window.history.state.appliedHyperionGenerationRefresh).toEqual({ exerciseId: 42, jobId: 'job-dirty' });
    });

    it('does not refresh editor content after a rejected generation completes', () => {
        const loadSpy = vi.spyOn(TestBed.inject(ProgrammingExerciseService), 'findWithTemplateAndSolutionParticipationAndResults');

        (comp as any).onHyperionGenerationCompleted({
            jobId: 'job-1',
            mode: 'ADAPT',
            verdict: { mechanicallyVerified: false, solutionPassed: false, templateFailed: true, testCount: 2 },
        });

        expect(loadSpy).not.toHaveBeenCalled();
    });

    it('reloads review threads without refreshing editor content after a needs-review generation', () => {
        const loadSpy = vi.spyOn(TestBed.inject(ProgrammingExerciseService), 'findWithTemplateAndSolutionParticipationAndResults');

        (comp as any).onHyperionGenerationCompleted({
            jobId: 'job-1',
            mode: 'GENERATE',
            completionStatus: 'NEEDS_REVIEW',
            verdict: { mechanicallyVerified: false, solutionPassed: false, templateFailed: true, testCount: 2 },
            liveExerciseChanged: false,
        });

        expect(reviewCommentService.reloadThreads).toHaveBeenCalledOnce();
        expect(loadSpy).not.toHaveBeenCalled();
    });

    it('reloads review threads and the clean editor when a saved generation needs instructor review', () => {
        const reloadEditor = vi.spyOn(comp as any, 'reloadEditor').mockImplementation(() => undefined);
        setCodeEditorContainer(comp, { canDeactivate: () => true, hasCleanRepositoryState: () => true });
        setEditableInstructions(comp, { unsavedChangesValue: () => false });

        (comp as any).onHyperionGenerationCompleted({
            jobId: 'job-1',
            mode: 'GENERATE',
            completionStatus: 'NEEDS_REVIEW',
            liveExerciseChanged: true,
        });

        expect(reviewCommentService.reloadThreads).toHaveBeenCalledOnce();
        expect(reloadEditor).toHaveBeenCalledOnce();
    });

    it('opens Adapt exercise while another run is active, explains it, links to the run, and keeps submitting blocked', () => {
        const running = signal(true);
        vi.spyOn(comp['generationActivity'], 'running').mockImplementation(running);
        expect(comp['adaptUnavailableReason']()).toBeUndefined();
        expect(comp['adaptBlockedReason']()).toBe('artemisApp.review.adaptExercise.runInProgress');
        expect(comp['progressLink']()).toBeDefined();
        comp['openAdaptDialog']();
        expect(comp.adaptDialogVisible()).toBe(true);
        expect(comp['generationStartPending']()).toBe(false);
        confirmAdaptDialog('Wait for the other run');
        expect(generationService.generate).not.toHaveBeenCalled();
        running.set(false);
        expect(comp['adaptBlockedReason']()).toBeUndefined();
        confirmAdaptDialog('Now adapt');
        expect(generationService.generate).toHaveBeenCalledOnce();
    });

    it('keeps the dialog open if a run starts between opening and confirmation', () => {
        const running = signal(false);
        vi.spyOn(comp['generationActivity'], 'running').mockImplementation(running);
        comp['openAdaptDialog']();
        running.set(true);
        confirmAdaptDialog('Do not lose this request');
        expect(comp.adaptDialogVisible()).toBe(true);
        expect(generationService.generate).not.toHaveBeenCalled();
    });

    it('keeps the dialog and selected feedback on request failure and closes only after a successful retry', () => {
        reviewCommentService.threads.set([userThread(7)]);
        comp['openAdaptDialog']();
        const pending = new Subject<{ jobId: string }>();
        generationService.generate.mockReturnValueOnce(pending);
        comp['onAdaptDialogConfirmed']({ instructions: 'Clarify examples', selectedFeedbackThreadIds: [7] });
        expect(comp.adaptDialogVisible()).toBe(true);
        expect(comp['generationStartPending']()).toBe(true);
        comp['onAdaptDialogConfirmed']({ instructions: 'Duplicate', selectedFeedbackThreadIds: [] });
        expect(generationService.generate).toHaveBeenCalledTimes(1);
        pending.error(new Error('Unavailable'));
        expect(comp.adaptDialogVisible()).toBe(true);
        expect(comp.adaptSubmissionError()).toBe('artemisApp.review.adaptExercise.startFailed');
        expect(selectedIds()).toEqual([7]);
        comp['onAdaptDialogConfirmed']({ instructions: 'Clarify examples', selectedFeedbackThreadIds: [7] });
        expect(generationService.generate).toHaveBeenLastCalledWith(42, { mode: 'ADAPT', prompt: 'Clarify examples', selectedFeedbackThreadIds: [7] });
        expect(comp.adaptDialogVisible()).toBe(false);
        expect(comp.adaptSubmissionError()).toBeUndefined();
    });

    it('does not silently reload away a draft when another run saves changes', () => {
        const reloadEditor = vi.fn();
        comp['reloadEditor'] = reloadEditor;
        comp['openAdaptDialog']();
        comp['onHyperionGenerationCompleted']({ jobId: 'other-run', mode: 'ADAPT', liveExerciseChanged: true });
        expect(reloadEditor).not.toHaveBeenCalled();
        expect(comp.adaptDialogVisible()).toBe(true);
        expect(comp['adaptBlockedReason']()).toBe('artemisApp.review.adaptExercise.reloadDraftRequired');
        confirmAdaptDialog('My instructions');
        expect(generationService.generate).not.toHaveBeenCalled();
    });

    it.each([
        ['statusLoading', 'checkingStatus'],
        ['statusLoadFailed', 'statusUnavailable'],
    ] as const)('explains %s in the dialog without submitting an adaptation', (state, reason) => {
        vi.spyOn(comp['generationActivity'], state).mockReturnValue(true);
        expect(comp['adaptBlockedReason']()).toBe('artemisApp.review.adaptExercise.' + reason);
        comp['openAdaptDialog']();
        expect(comp.adaptDialogVisible()).toBe(true);
        confirmAdaptDialog('Blocked');
        expect(generationService.generate).not.toHaveBeenCalled();
    });

    it.each(['generationCapacityUnavailable', 'exerciseGenerationRunning'])('explains %s while retaining the feedback for retry', (errorKey) => {
        generationService.generate.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503, error: { errorKey } })));
        reviewCommentService.threads.set([userThread(7)]);
        comp['openAdaptDialog']();
        comp['onAdaptDialogConfirmed']({ instructions: 'Keep my request', selectedFeedbackThreadIds: [7] });
        expect(comp.adaptDialogVisible()).toBe(true);
        expect(comp.adaptSubmissionError()).toBe('error.' + errorKey);
        expect(selectedIds()).toEqual([7]);
    });

    it('offers unselected instructor comments in the dialog and submits only the chosen threads', () => {
        reviewCommentService.threads.set([userThread(7), userThread(8)]);
        selectedIds.set([]);
        comp['openAdaptDialog']();
        expect(comp.adaptDialogFindings().map((finding) => finding.threadId)).toEqual([7, 8]);
        expect(comp.adaptDialogSelectedIds()).toEqual([]);
        comp['onAdaptDialogConfirmed']({ selectedFeedbackThreadIds: [8] });
        expect(generationService.generate).toHaveBeenCalledWith(42, { mode: 'ADAPT', prompt: undefined, selectedFeedbackThreadIds: [8] });
    });

    it('includes instructor feedback but excludes resolved and outdated threads from adaptation', () => {
        const resolvedConsistencyThread = { ...consistencyThread(9), resolved: true };
        const outdatedConsistencyThread = { ...consistencyThread(10), outdated: true };
        const activeConsistencyThread = consistencyThread(11);
        reviewCommentService.threads.set([userThread(7), resolvedConsistencyThread, outdatedConsistencyThread, activeConsistencyThread]);
        selectedIds.set([7, 9, 10, 11]);

        expect(comp.selectedAdaptFeedbackCount()).toBe(2);

        (comp as any).openAdaptDialog();
        expect(comp.adaptDialogFindings().map((finding) => finding.description)).toEqual(['please rename', 'Fix method signature']);

        confirmAdaptDialog('also rename the method');

        expect(generationService.generate).toHaveBeenCalledExactlyOnceWith(42, {
            mode: 'ADAPT',
            prompt: 'also rename the method',
            selectedFeedbackThreadIds: [7, 11],
        });
    });

    it('openAdaptDialog with no selected threads dispatches an ADAPT run with undefined ids', () => {
        (comp as any).openAdaptDialog();
        confirmAdaptDialog('also rename the method');

        expect(generationService.generate).toHaveBeenCalledExactlyOnceWith(42, {
            mode: 'ADAPT',
            prompt: 'also rename the method',
            selectedFeedbackThreadIds: undefined,
        });
        expect(attachToJob).toHaveBeenCalledExactlyOnceWith('job-adapt-1', 'ADAPT');
        expect(TestBed.inject(HyperionJobRegistryService).track).toHaveBeenCalledWith(expect.objectContaining({ jobId: 'job-adapt-1', exerciseId: 42, mode: 'ADAPT' }));
    });

    it('does not dispatch a run when the adapt dialog is dismissed', () => {
        (comp as any).openAdaptDialog();
        dismissAdaptDialog();

        expect(generationService.generate).not.toHaveBeenCalled();
        expect(attachToJob).not.toHaveBeenCalled();
    });

    it('closes the adapt dialog on destruction and ignores a late confirmation', () => {
        (comp as any).openAdaptDialog();
        fixture.destroy();

        confirmAdaptDialog('late adaptation');

        expect(comp.adaptDialogVisible()).toBe(false);
        expect(generationService.generate).not.toHaveBeenCalled();
    });

    it('does not dispatch adaptation when the dialog is confirmed after navigating to another exercise', () => {
        (comp as any).openAdaptDialog();
        (comp as any).invalidateHyperionLifecycleState();
        comp.exercise.set(createMockExercise({ id: 84 }));

        confirmAdaptDialog('late adaptation');

        expect(comp.adaptDialogVisible()).toBe(false);
        expect(generationService.generate).not.toHaveBeenCalled();
    });

    it('shows an inline error without a duplicate toast when starting the ADAPT run fails', () => {
        generationService.generate.mockReturnValue(throwError(() => new Error('boom')));
        const alertService = TestBed.inject(AlertService);
        const errorSpy = vi.spyOn(alertService, 'error');

        (comp as any).openAdaptDialog();
        confirmAdaptDialog('also rename the method');

        expect(generationService.generate).toHaveBeenCalledOnce();
        expect(attachToJob).not.toHaveBeenCalled();
        expect(errorSpy).not.toHaveBeenCalled();
        expect(comp.adaptSubmissionError()).toBe('artemisApp.review.adaptExercise.startFailed');
    });

    it('does not start duplicate ADAPT runs while the start request is pending', () => {
        const pending = new Subject<{ jobId: string }>();
        generationService.generate.mockReturnValue(pending);

        (comp as any).startAdaptation('tighten tests');
        (comp as any).startAdaptation('tighten tests');

        expect(generationService.generate).toHaveBeenCalledOnce();
        pending.next({ jobId: 'job-adapt-pending' });
        pending.complete();
        expect(attachToJob).toHaveBeenCalledExactlyOnceWith('job-adapt-pending', 'ADAPT');
    });

    it('ignores an adaptation start response after navigating to another exercise', () => {
        const pending = new Subject<{ jobId: string }>();
        generationService.generate.mockReturnValue(pending);

        (comp as any).startAdaptation('tighten tests');
        comp.exercise.set(createMockExercise({ id: 84 }));
        pending.next({ jobId: 'adapt-for-previous-exercise' });
        pending.complete();

        expect(reviewCommentService.clearSelectedFeedback).not.toHaveBeenCalled();
        expect(attachToJob).not.toHaveBeenCalled();
        expect(openEditorBottomPanel).not.toHaveBeenCalled();
    });

    it('ignores an adaptation start failure after navigating to another exercise', () => {
        const pending = new Subject<{ jobId: string }>();
        generationService.generate.mockReturnValue(pending);
        const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');

        (comp as any).startAdaptation('tighten tests');
        comp.exercise.set(createMockExercise({ id: 84 }));
        pending.error(new Error('late failure'));

        expect(errorSpy).not.toHaveBeenCalled();
    });

    it('does not start ADAPT when local changes are unsaved', () => {
        setCodeEditorContainer(comp, { canDeactivate: () => false });
        selectedIds.set([9]);
        const alertService = TestBed.inject(AlertService);
        const warningSpy = vi.spyOn(alertService, 'warning');

        (comp as any).startAdaptation('tighten tests');

        expect(generationService.generate).not.toHaveBeenCalled();
        expect(reviewCommentService.clearSelectedFeedback).not.toHaveBeenCalled();
        expect(selectedIds()).toEqual([9]);
        expect(attachToJob).not.toHaveBeenCalled();
        expect(warningSpy).toHaveBeenCalledWith('artemisApp.hyperion.generationActivity.saveChangesFirst');
    });

    it('offers no adaptation or feedback selection for an exam exercise', () => {
        comp.exercise.set(createMockExercise({ programmingLanguage: ProgrammingLanguage.JAVA, isAtLeastEditor: true, exerciseGroup: new ExerciseGroup() }));
        expect((comp as any).adaptOffered()).toBe(false);
        expect((comp as any).generationSupported()).toBe(false);
        const availability = reviewCommentService.connectAdaptation.mock.calls.at(-1)![0] as ReviewAdaptationAvailability;
        expect(availability.offered()).toBe(false);
        expect(availability.feedbackOffered!()).toBe(false);
    });

    it('reports repository setup to the review threads while it blocks adaptation', () => {
        const availability = reviewCommentService.connectAdaptation.mock.calls.at(-1)![0] as ReviewAdaptationAvailability;
        comp.loadingState.set(LOADING_STATE.CREATING_ASSIGNMENT_REPO);
        expect(availability.blockedReason()).toBe('artemisApp.hyperion.generation.blocker.repositorySetupBusy');
        comp.loadingState.set(LOADING_STATE.CLEAR);
        expect(availability.blockedReason()).toBeUndefined();
    });

    it('reports why a released exercise cannot be adapted to the review threads', () => {
        comp.exercise.update((exercise) => Object.assign(exercise!, { releaseDate: dayjs().subtract(1, 'day') }));
        const availability = reviewCommentService.connectAdaptation.mock.calls.at(-1)![0] as ReviewAdaptationAvailability;

        expect(comp['hyperionGenerationSupported']).toBe(true);
        expect(availability.offered()).toBe(true);
        expect(comp['adaptBlockedReason']()).toBe('artemisApp.hyperion.generation.blocker.released');
        expect(availability.blockedReason()).toBe('artemisApp.hyperion.generation.blocker.released');
    });

    it('does not offer adaptation when whole-exercise generation is disabled', () => {
        const jenkinsProfileService = TestBed.inject(ProfileService);
        vi.spyOn(jenkinsProfileService, 'isModuleFeatureActive').mockImplementation((feature) => feature === MODULE_FEATURE_HYPERION);

        const jenkinsFixture = TestBed.createComponent(CodeEditorInstructorAndEditorContainerComponent);
        const jenkinsComp = jenkinsFixture.componentInstance;
        setCodeEditorContainer(jenkinsComp, { canDeactivate: () => true });
        jenkinsComp.exercise.set(createMockExercise({ programmingLanguage: ProgrammingLanguage.JAVA, isAtLeastEditor: true }));
        const jenkinsAttach = vi.fn();
        (jenkinsComp as any).generationActivity = {
            jobId: () => undefined,
            attachToJob: jenkinsAttach,
            running: () => false,
            statusLoading: () => false,
            statusLoadFailed: () => false,
        };

        expect((jenkinsComp as any).hyperionEnabled).toBe(true);
        expect((jenkinsComp as any).hyperionGenerationSupported).toBe(false);
        const availability = reviewCommentService.connectAdaptation.mock.calls.at(-1)![0] as ReviewAdaptationAvailability;
        expect(availability.offered()).toBe(false);
        expect(availability.feedbackOffered!()).toBe(false);

        expect((jenkinsComp as any).adaptOffered()).toBe(false);
        expect((jenkinsComp as any).generationSupported()).toBe(false);

        (jenkinsComp as any).openAdaptDialog();
        expect(jenkinsComp.adaptDialogVisible()).toBe(false);
        expect(generationService.generate).not.toHaveBeenCalled();
        expect(jenkinsAttach).not.toHaveBeenCalled();
        jenkinsFixture.destroy();
    });

    it('keeps retained activity visible but explains why no new generation is offered after release or participation', () => {
        const localCiProfileService = TestBed.inject(ProfileService);
        vi.spyOn(localCiProfileService, 'isModuleFeatureActive').mockReturnValue(true);
        vi.spyOn(localCiProfileService, 'isProfileActive').mockReturnValue(true);

        comp.exercise.set(createMockExercise({ programmingLanguage: ProgrammingLanguage.JAVA, isAtLeastEditor: true, releaseDate: dayjs().subtract(1, 'minute') }));
        expect((comp as any).generationSupported()).toBe(true);
        expect((comp as any).adaptOffered()).toBe(true);
        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.released');
        expect((comp as any).adaptUnavailableReason()).toBe('artemisApp.hyperion.generation.blocker.released');

        // A draft without a release date is what an instructor authors on; it stays adaptable.
        comp.exercise.set(createMockExercise({ programmingLanguage: ProgrammingLanguage.JAVA, isAtLeastEditor: true, releaseDate: undefined }));
        TestBed.tick();
        expect((comp as any).generationSupported()).toBe(true);
        expect((comp as any).adaptBlockedReason()).toBeUndefined();

        const unreleased = { programmingLanguage: ProgrammingLanguage.JAVA, isAtLeastEditor: true, releaseDate: dayjs().add(1, 'day') };
        comp.exercise.set(createMockExercise({ ...unreleased, studentParticipations: [{} as any] }));
        expect((comp as any).generationSupported()).toBe(true);
        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.studentParticipations');

        comp.exercise.set(createMockExercise({ ...unreleased, numberOfParticipations: 1 }));
        expect((comp as any).generationSupported()).toBe(true);
        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.studentParticipations');

        comp.exercise.set(createMockExercise({ ...unreleased, studentParticipations: [], numberOfParticipations: 1 }));
        expect((comp as any).adaptBlockedReason()).toBe('artemisApp.hyperion.generation.blocker.studentParticipations');
        expect((comp as any).adaptUnavailableReason()).toBe('artemisApp.hyperion.generation.blocker.studentParticipations');
    });
});

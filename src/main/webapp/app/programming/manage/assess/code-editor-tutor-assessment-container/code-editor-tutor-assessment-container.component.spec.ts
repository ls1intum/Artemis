import { AssessmentNoteComponent } from 'app/assessment/manage/assessment-note/assessment-note.component';
import { AssessmentNote } from 'app/assessment/shared/entities/assessment-note.model';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { DebugElement } from '@angular/core';
import { Location } from '@angular/common';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { BehaviorSubject, NEVER, Observable, Subject, asapScheduler, firstValueFrom, of, scheduled, throwError } from 'rxjs';
import { outputToObservable } from '@angular/core/rxjs-interop';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockDialogService } from 'test/helpers/mocks/service/mock-dialog.service';
import { MockParticipationWebsocketService } from 'test/helpers/mocks/service/mock-participation-websocket.service';
import { User } from 'app/account/user/user.model';
import { AccountService } from 'app/core/auth/account.service';
import { By } from '@angular/platform-browser';
import { MockComponent } from 'ng-mocks';
import { RepositoryFileService } from 'app/programming/shared/services/repository.service';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { ProgrammingAssessmentManualResultService } from 'app/programming/manage/assess/manual-result/programming-assessment-manual-result.service';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Complaint } from 'app/assessment/shared/entities/complaint.model';
import { ComplaintService } from 'app/assessment/shared/services/complaint.service';
import { MockRepositoryFileService } from 'test/helpers/mocks/service/mock-repository-file.service';

import { CodeEditorTutorAssessmentContainerComponent } from 'app/programming/manage/assess/code-editor-tutor-assessment-container/code-editor-tutor-assessment-container.component';
import { canLeaveCodeEditorTutorAssessmentContainer } from 'app/programming/manage/assess/code-editor-tutor-assessment-container/code-editor-tutor-assessment-container.guard';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { ResultComponent } from 'app/exercise/result/result.component';
import { Visibility } from 'app/programming/shared/entities/programming-exercise-test-case.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { AssessmentLayoutComponent } from 'app/assessment/manage/assessment-layout/assessment-layout.component';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { Course } from 'app/course/shared/entities/course.model';
import { ProgrammingSubmissionService } from 'app/programming/shared/services/programming-submission.service';
import { ComplaintResponse } from 'app/assessment/shared/entities/complaint-response.model';
import { ActivatedRoute, ActivatedRouteSnapshot, ParamMap, Router, RouterStateSnapshot, UrlTree, convertToParamMap, provideRouter } from '@angular/router';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { CodeEditorRepositoryFileService } from 'app/programming/shared/code-editor/services/code-editor-repository.service';
import { CodeEditorFileBrowserComponent } from 'app/programming/manage/code-editor/file-browser/code-editor-file-browser.component';
import { CodeEditorContainerComponent } from 'app/programming/manage/code-editor/container/code-editor-container.component';
import { FileType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AssessmentAfterComplaint } from 'app/assessment/manage/complaints-for-tutor/complaints-for-tutor.component';
import { TreeViewItem } from 'app/programming/shared/code-editor/treeview/models/tree-view-item';
import { AlertService } from 'app/foundation/service/alert.service';
import { ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING } from 'app/assessment/shared/util/assessment-availability.util';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { MODULE_FEATURE_ATHENA } from 'app/app.constants';
import { MockAthenaService } from 'test/helpers/mocks/service/mock-athena.service';
import { AthenaService } from 'app/assessment/shared/services/athena.service';
import { MockResizeObserver } from 'test/helpers/mocks/service/mock-resize-observer';
import { EntityResponseType } from 'app/exercise/result/result.service';
import { CodeEditorMonacoComponent } from 'app/programming/shared/code-editor/monaco/code-editor-monaco.component';
import dayjs from 'dayjs/esm';
import { MonacoEditorLineHighlight } from 'app/editor/monaco-editor/model/monaco-editor-line-highlight.model';
import { MonacoEditorComponent } from 'app/editor/monaco-editor/monaco-editor.component';
import { CodeEditorHeaderComponent } from 'app/programming/manage/code-editor/header/code-editor-header.component';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { ComplaintDTO } from 'app/assessment/shared/entities/complaint-dto.model';
import { FeedbackSuggestionsBannerComponent } from 'app/assessment/manage/feedback-suggestions-banner/feedback-suggestions-banner.component';
import { AiExperienceOptInService } from 'app/logos/ai-experience-opt-in.service';
import { LLMSelectionDecision } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

/**
 * Typed view onto the component's private members and methods the spec needs to reach,
 * so they can be accessed without a blanket `(comp as any)` cast.
 */
type ContainerInternalsOverrides = {
    athenaService: AthenaService;
    loadFeedbackSuggestions: () => Promise<void>;
    onSubmissionReceived: (submissionId: string, submission?: ProgrammingSubmission) => Promise<void>;
    handleReceivedSubmission: (submission: ProgrammingSubmission) => Promise<void>;
    assessmentLoadGeneration: number;
};
type ContainerInternals = Omit<CodeEditorTutorAssessmentContainerComponent, keyof ContainerInternalsOverrides> & ContainerInternalsOverrides;
const internals = (c: CodeEditorTutorAssessmentContainerComponent): ContainerInternals => c as unknown as ContainerInternals;

/**
 * Drains the pending microtask queue (identity promise, asap-scheduled submission emission, and the chained
 * async handlers) without scheduling a macrotask. Staying on the microtask queue keeps the framework's zoneless
 * initial change detection — which runs on a macrotask — from re-invoking ngOnInit and inflating call counts.
 */
async function flushMicrotasks(): Promise<void> {
    for (let i = 0; i < 10; i++) {
        await Promise.resolve();
    }
}

function addFeedbackAndValidateScore(comp: CodeEditorTutorAssessmentContainerComponent, pointsAwarded: number, scoreExpected: number) {
    comp.unreferencedFeedback.update((feedbacks) => [
        ...feedbacks,
        {
            type: FeedbackType.MANUAL_UNREFERENCED,
            detailText: 'unreferenced feedback',
            credits: pointsAwarded,
        },
    ]);
    comp.validateFeedback();
    expect(comp.manualResult()?.score).toEqual(scoreExpected);
}

describe('CodeEditorTutorAssessmentContainerComponent', () => {
    let comp: CodeEditorTutorAssessmentContainerComponent;
    let fixture: ComponentFixture<CodeEditorTutorAssessmentContainerComponent>;
    let debugElement: DebugElement;
    let programmingAssessmentManualResultService: ProgrammingAssessmentManualResultService;
    let complaintService: ComplaintService;
    let accountService: AccountService;
    let programmingSubmissionService: ProgrammingSubmissionService;
    let programmingExerciseService: ProgrammingExerciseService;
    let repositoryFileService: CodeEditorRepositoryFileService;
    let router: Router;

    let updateAfterComplaintStub: ReturnType<typeof vi.spyOn>;
    let findBySubmissionIdForAssessmentStub: ReturnType<typeof vi.spyOn>;
    let getIdentityStub: ReturnType<typeof vi.spyOn>;
    let getProgrammingSubmissionForExerciseWithoutAssessmentStub: ReturnType<typeof vi.spyOn>;
    let lockAndGetProgrammingSubmissionParticipationStub: ReturnType<typeof vi.spyOn>;
    let findWithParticipationsStub: ReturnType<typeof vi.spyOn>;

    const user = <User>{ id: 99 };
    // Rebuilt fresh in beforeEach (not module-scope consts): `manualResult` now shares object identity with
    // participation().submissions[0].results[0] (see the signal's declaration for why), so production code
    // mutates this object in place. Module-scope consts would leak those mutations (feedbacks, rated, score,
    // circular-reference stripping, ...) across unrelated tests.
    let result: Result;
    let complaint: Complaint;
    let exercise: ProgrammingExercise;
    let participation: ProgrammingExerciseStudentParticipation;
    let submission: ProgrammingSubmission;
    let unassessedSubmission: ProgrammingSubmission;
    let afterComplaintResult: Result;
    let afterOverrideResult: Result;
    let overrideEntityResponse: EntityResponseType;

    const route = (): ActivatedRoute =>
        ({
            params: of({ submissionId: 123 }),
            queryParamMap: of(convertToParamMap({ testRun: false })),
            snapshot: { queryParams: { 'correction-round': '0', testRun: 'false' } },
        }) as any as ActivatedRoute;
    const fileContent = 'This is the content of a file';
    const templateFileSessionReturn: { [fileName: string]: string } = { 'folder/file1': fileContent };

    beforeEach(async () => {
        result = {
            feedbacks: [new Feedback()],
            score: 80,
            successful: true,
            submission: new ProgrammingSubmission(),
            assessor: user,
            hasComplaint: true,
            assessmentType: AssessmentType.SEMI_AUTOMATIC,
            id: 2,
        };
        result.submission!.id = 1;

        complaint = <Complaint>{ id: 1, complaintText: 'Why only 80%?', result };
        exercise = {
            id: 1,
            templateParticipation: {
                id: 3,
                repositoryUri: 'test2',
                results: [{ id: 9, submission: { id: 1, buildFailed: false } }],
            },
            maxPoints: 100,
            gradingInstructions: 'Grading Instructions',
            course: <Course>{},
        } as unknown as ProgrammingExercise;

        participation = new ProgrammingExerciseStudentParticipation();
        participation.exercise = exercise;
        participation.id = 1;
        participation.student = { login: 'student1' } as User;
        participation.repositoryUri = 'http://student1@artemis.tum.de/git/TEST/test-repo-student1.git';
        result.submission!.participation = participation;

        submission = new ProgrammingSubmission();
        submission.results = [result];
        submission.participation = participation;
        submission.id = 1234;
        submission.commitHash = '0123456789abcdef0123456789abcdef01234567';
        submission.latestResult = result;
        participation.submissions = [submission];

        unassessedSubmission = new ProgrammingSubmission();
        unassessedSubmission.id = 12;

        afterComplaintResult = new Result();
        afterComplaintResult.score = 100;

        afterOverrideResult = new Result();
        afterOverrideResult.feedbacks = [
            {
                type: FeedbackType.AUTOMATIC,
                testCase: { testName: 'testCase1' },
                detailText: 'testCase1 failed',
                credits: 0,
            },
        ];
        afterOverrideResult.assessor = user;

        overrideEntityResponse = new HttpResponse({ body: afterOverrideResult });

        await TestBed.configureTestingModule({
            imports: [CodeEditorMonacoComponent],
            providers: [
                provideRouter([]),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ParticipationWebsocketService, useClass: MockParticipationWebsocketService },
                { provide: RepositoryFileService, useClass: MockRepositoryFileService },
                { provide: TumAetUiDialogService, useValue: { open: vi.fn() } },
                SessionStorageService,
                LocalStorageService,
                { provide: AthenaService, useClass: MockAthenaService },
                { provide: ActivatedRoute, useValue: route() },
                { provide: Router, useClass: MockRouter },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: TumAetUiDialogService, useClass: MockDialogService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(CodeEditorMonacoComponent, { set: { imports: [MonacoEditorComponent, MockComponent(CodeEditorHeaderComponent)] } })
            .compileComponents();
        // Ignore console errors
        console.error = () => {
            return false;
        };
        fixture = TestBed.createComponent(CodeEditorTutorAssessmentContainerComponent);
        comp = fixture.componentInstance;
        debugElement = fixture.debugElement;
        router = TestBed.inject(Router);
        programmingAssessmentManualResultService = TestBed.inject(ProgrammingAssessmentManualResultService);
        programmingSubmissionService = TestBed.inject(ProgrammingSubmissionService);
        complaintService = TestBed.inject(ComplaintService);
        accountService = TestBed.inject(AccountService);
        programmingExerciseService = TestBed.inject(ProgrammingExerciseService);
        repositoryFileService = TestBed.inject(CodeEditorRepositoryFileService);
        updateAfterComplaintStub = vi.spyOn(programmingAssessmentManualResultService, 'updateAfterComplaint').mockReturnValue(of(afterComplaintResult));
        // Defer the submission emission onto the microtask queue (asapScheduler) so the accountService.identity()
        // promise — queued first inside ngOnInit — resolves before the submission is handled. This preserves the
        // original ordering (identity then submission, so checkPermissions sees the resolved userId) without the
        // real-timer delay that fakeAsync/tick previously relied on and that does not work under zoneless.
        lockAndGetProgrammingSubmissionParticipationStub = vi
            .spyOn(programmingSubmissionService, 'lockAndGetProgrammingSubmissionParticipation')
            .mockReturnValue(scheduled([submission], asapScheduler));
        findBySubmissionIdForAssessmentStub = vi.spyOn(complaintService, 'findBySubmissionIdForAssessment').mockReturnValue(of({ body: complaint } as HttpResponse<ComplaintDTO>));
        getIdentityStub = vi.spyOn(accountService, 'identity').mockReturnValue(new Promise((promise) => promise(user)));
        getProgrammingSubmissionForExerciseWithoutAssessmentStub = vi
            .spyOn(programmingSubmissionService, 'getSubmissionWithoutAssessment')
            .mockReturnValue(of(unassessedSubmission));
        findWithParticipationsStub = vi.spyOn(programmingExerciseService, 'findWithTemplateAndSolutionParticipation');
        findWithParticipationsStub.mockReturnValue(of({ body: exercise }));
        // Mock the ResizeObserver, which is not available in the test environment. Assign the mock class directly:
        // a vi.fn().mockImplementation returning a new instance is not usable as a constructor under vitest.
        global.ResizeObserver = MockResizeObserver as unknown as typeof ResizeObserver;
        // Athena active by default; the "module inactive" case is covered explicitly below.
        vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATHENA] } as ProfileInfo);
        // AccountService is not mocked in this spec (individual methods are spied as needed), so without this,
        // refreshAiExperience()'s real HTTP call would hang forever waiting for a response nothing ever flushes.
        vi.spyOn(TestBed.inject(AiExperienceOptInService), 'refreshAiExperience').mockReturnValue(of(undefined));
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it.each([false, true])('reports the edits inline cards still debounce before it saves or submits (%s)', async (submit) => {
        const feedback = { id: 405, type: FeedbackType.MANUAL, reference: 'file:file1.java_line:1', detailText: 'Saved', credits: 0 } as Feedback;
        result.feedbacks = [feedback];
        comp.participation.set(participation);
        comp.exercise.set(exercise);
        comp.submission.set(submission);
        comp.manualResult.set(result);
        // A card that was still waiting for its debounce reports its last change on flush.
        const flush = vi.fn(() => {
            feedback.credits = 2;
            comp.onUpdateFeedback([feedback]);
            return true;
        });
        vi.spyOn(comp, 'codeEditorContainer').mockReturnValue({ flushInlineFeedback: flush } as unknown as CodeEditorContainerComponent);
        const save = vi.spyOn(programmingAssessmentManualResultService, 'saveAssessment').mockReturnValue(new Subject<HttpResponse<Result>>());

        if (submit) {
            await comp.submit();
        } else {
            comp.save();
        }

        expect(flush).toHaveBeenCalledOnce();
        expect(flush.mock.invocationCallOrder[0]).toBeLessThan(save.mock.invocationCallOrder[0]);
        expect(save.mock.calls[0][1].feedbacks?.[0].credits).toBe(2);
    });

    it.each([false, true])('does not send an assessment that the edit a card reports on flush leaves invalid (%s)', async (submit) => {
        // The header enabled Save and Submit, for example for Ctrl+S, before the card reported that the tutor cleared the points.
        const feedback = { id: 406, type: FeedbackType.MANUAL, reference: 'file:file1.java_line:1', detailText: 'Comment', credits: 1 } as Feedback;
        result.feedbacks = [feedback];
        comp.participation.set(participation);
        comp.exercise.set(exercise);
        comp.submission.set(submission);
        comp.manualResult.set(result);
        comp.onUpdateFeedback([feedback]);
        expect(comp.assessmentsAreValid()).toBe(true);
        const flush = vi.fn(() => {
            feedback.credits = undefined;
            comp.onUpdateFeedback([feedback]);
            return true;
        });
        vi.spyOn(comp, 'codeEditorContainer').mockReturnValue({ flushInlineFeedback: flush } as unknown as CodeEditorContainerComponent);
        const save = vi.spyOn(programmingAssessmentManualResultService, 'saveAssessment').mockReturnValue(new Subject<HttpResponse<Result>>());
        const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');

        if (submit) {
            await comp.submit();
        } else {
            comp.save();
        }

        expect(save).not.toHaveBeenCalled();
        expect(errorSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.programmingAssessment.invalidAssessments');
        expect(comp.saveBusy()).toBe(false);
        expect(comp.submitBusy()).toBe(false);
    });

    it('still saves incomplete feedback with an assessment note, like the Save button', () => {
        const feedback = { id: 407, type: FeedbackType.MANUAL, reference: 'file:file1.java_line:1', detailText: 'Comment', credits: 1 } as Feedback;
        result.feedbacks = [feedback];
        result.assessmentNote = { note: 'Check this again' };
        comp.participation.set(participation);
        comp.exercise.set(exercise);
        comp.submission.set(submission);
        comp.manualResult.set(result);
        const flush = vi.fn(() => {
            feedback.credits = undefined;
            comp.onUpdateFeedback([feedback]);
            return true;
        });
        vi.spyOn(comp, 'codeEditorContainer').mockReturnValue({ flushInlineFeedback: flush } as unknown as CodeEditorContainerComponent);
        const save = vi.spyOn(programmingAssessmentManualResultService, 'saveAssessment').mockReturnValue(new Subject<HttpResponse<Result>>());

        comp.save();

        expect(comp.assessmentsAreValid()).toBe(false);
        expect(save).toHaveBeenCalledOnce();
    });

    it('lets the tutor leave without a prompt when nothing changed', () => {
        const confirmSpy = vi.spyOn(window, 'confirm');
        comp.submission.set(submission);
        const canLeave = () =>
            TestBed.runInInjectionContext(() =>
                canLeaveCodeEditorTutorAssessmentContainer(comp, {} as ActivatedRouteSnapshot, {} as RouterStateSnapshot, {} as RouterStateSnapshot),
            );

        expect(canLeave()).toBe(true);
        comp.hasPendingChanges = true;
        confirmSpy.mockReturnValue(false);
        expect(canLeave()).toBe(false);
        expect(confirmSpy).toHaveBeenCalledOnce();
    });

    it.each([false, true])('preserves live result references when a save or submit fails (%s)', async (submit) => {
        const feedback = { id: 404, type: FeedbackType.MANUAL, reference: 'file:file1.java_line:1', detailText: 'Saved', result } as Feedback;
        result.submission = submission;
        result.feedbacks = [feedback];
        submission.results = [result];
        const liveResults = submission.results;
        comp.participation.set(participation);
        comp.exercise.set(exercise);
        comp.submission.set(submission);
        comp.manualResult.set(result);
        const response = new Subject<HttpResponse<Result>>();
        const save = vi.spyOn(programmingAssessmentManualResultService, 'saveAssessment').mockReturnValue(response);

        if (submit) {
            await comp.submit();
        } else {
            comp.save();
        }

        const request = save.mock.calls[0][1];
        expect(request).not.toBe(result);
        expect(request.submission).not.toBe(submission);
        expect(request.submission?.results).toEqual([]);
        expect(request.feedbacks?.[0]).not.toBe(feedback);
        expect(request.feedbacks?.[0].result).toBeUndefined();
        expect(comp.inlineFeedbackReadOnly()).toBe(true);
        expect(submission.results).toBe(liveResults);
        expect(feedback.result).toBe(result);

        response.error(new HttpErrorResponse({ status: 500, error: { errorKey: 'saveFailed' } }));
        await flushMicrotasks();

        expect(comp.manualResult()).toBe(result);
        expect(submission.results).toBe(liveResults);
        expect(result.feedbacks).toEqual([feedback]);
        expect(feedback.result).toBe(result);
        expect(comp.inlineFeedbackReadOnly()).toBe(false);
    });

    it('should highlight lines that were changed', async () => {
        // Stub
        const getFilesWithContentStub = vi.spyOn(repositoryFileService, 'getFilesWithContent');
        getFilesWithContentStub.mockReturnValue(of(templateFileSessionReturn));
        // Stub for code editor
        const getFileStub = vi.spyOn(repositoryFileService, 'getFile');
        const fileSubject = new BehaviorSubject({ fileContent: 'new file text' });
        getFileStub.mockReturnValue(fileSubject);

        // Data for file browser
        const treeItems = [
            new TreeViewItem({
                internalDisabled: false,
                internalChecked: false,
                internalCollapsed: false,
                text: 'folder/file1',
                value: 'file1',
            } as any),
        ];

        const repositoryFiles = {
            folder: FileType.FOLDER,
            'folder/file1': FileType.FILE,
        };

        // Initialize component and children
        const feedbackLoaded = firstValueFrom(outputToObservable(comp.onFeedbackLoaded));
        fixture.detectChanges();
        // wait until data is loaded from CodeEditorTutorAssessmentContainer
        await feedbackLoaded;
        // Let the remainder of the init observable chain settle (template/solution fetch + getFilesWithContent,
        // which finally sets loadingParticipation = false so the code editor and its file browser render).
        await flushMicrotasks();
        fixture.changeDetectorRef.detectChanges();

        // Setup tree for file browser
        const codeEditorFileBrowserComp = fixture.debugElement.query(By.directive(CodeEditorFileBrowserComponent)).componentInstance;
        codeEditorFileBrowserComp.filesTreeViewItem.set(treeItems);
        codeEditorFileBrowserComp.repositoryFiles.set(repositoryFiles);
        fixture.changeDetectorRef.detectChanges();
        codeEditorFileBrowserComp.selectedFileChange.emit('folder/file1');
        fixture.changeDetectorRef.detectChanges();
        codeEditorFileBrowserComp.isLoadingFiles.set(false);
        fixture.changeDetectorRef.detectChanges();
        const browserComponent = fixture.debugElement.query(By.directive(CodeEditorFileBrowserComponent)).componentInstance;
        expect(browserComponent).toBeDefined();
        expect(browserComponent.filesTreeViewItem()).toHaveLength(1);

        const codeEditorMonacoComp: CodeEditorMonacoComponent = fixture.debugElement.query(By.directive(CodeEditorMonacoComponent)).componentInstance;
        codeEditorMonacoComp.loadingCount.set(0);
        const highlightedLines: MonacoEditorLineHighlight[] = await firstValueFrom(outputToObservable(codeEditorMonacoComp.onHighlightLines));
        expect(highlightedLines).toHaveLength(1);

        getFilesWithContentStub.mockRestore();
        getFileStub.mockRestore();
        fixture.destroy();
    });

    it('should show exactly the submitted commit and not the working copy of the repository', async () => {
        vi.spyOn(repositoryFileService, 'getFilesWithContent').mockReturnValue(of(templateFileSessionReturn));
        const feedbackLoaded = firstValueFrom(outputToObservable(comp.onFeedbackLoaded));
        fixture.detectChanges();
        await feedbackLoaded;
        await flushMicrotasks();
        fixture.changeDetectorRef.detectChanges();

        const codeEditorContainer: CodeEditorContainerComponent = fixture.debugElement.query(By.directive(CodeEditorContainerComponent)).componentInstance;
        expect(codeEditorContainer.commitId()).toBe(submission.commitHash);
        const codeEditorFileBrowser: CodeEditorFileBrowserComponent = fixture.debugElement.query(By.directive(CodeEditorFileBrowserComponent)).componentInstance;
        expect(codeEditorFileBrowser.commitId()).toBe(submission.commitHash);
        const codeEditorMonaco: CodeEditorMonacoComponent = fixture.debugElement.query(By.directive(CodeEditorMonacoComponent)).componentInstance;
        expect(codeEditorMonaco.commitId()).toBe(submission.commitHash);
        fixture.destroy();
    });

    it('should use jhi-assessment-layout', () => {
        const assessmentLayout = fixture.debugElement.query(By.directive(AssessmentLayoutComponent));
        expect(assessmentLayout).toBeDefined();
    });

    it('should load the grading criteria on initialisation', async () => {
        comp.ngOnInit();
        await flushMicrotasks();

        expect(findWithParticipationsStub).toHaveBeenCalledWith(exercise.id, false, true);
    });

    it('should load an anonymous submission for tutor assessment', async () => {
        const anonymousSubmission = structuredClone(submission);
        const anonymousParticipation = anonymousSubmission.participation as ProgrammingExerciseStudentParticipation;
        delete anonymousParticipation.student;
        delete anonymousParticipation.repositoryUri;
        lockAndGetProgrammingSubmissionParticipationStub.mockReturnValue(scheduled([anonymousSubmission], asapScheduler));

        comp.ngOnInit();
        await flushMicrotasks();

        expect(comp.loadingInitialSubmission()).toBe(false);
        expect(comp.participationCouldNotBeFetched()).toBe(false);
        expect(comp.participation()?.id).toBe(participation.id);
        expect(comp.participation()?.student).toBeUndefined();
        expect(comp.participation()?.repositoryUri).toBeUndefined();
        expect(comp.exercise()?.id).toBe(exercise.id);
        expect(comp.manualResult()?.id).toBe(result.id);
        expect(comp.isAssessor()).toBe(true);
    });

    it('should update assessor correctly if the manual assessment is overridden', async () => {
        const user2 = <User>{ id: 100 };
        const updateAfterNewAssessment = vi.spyOn(programmingAssessmentManualResultService, 'saveAssessment').mockReturnValue(of(overrideEntityResponse));
        result.assessor = user2;
        result.hasComplaint = false;
        comp.ngOnInit();
        await flushMicrotasks();
        expect(comp.isAssessor()).toBe(false);
        addFeedbackAndValidateScore(comp, 0, 0);
        await comp.submit();
        fixture.changeDetectorRef.detectChanges();
        const alertElementSubmit = debugElement.queryAll(By.css('jhi-alert'));
        expect(alertElementSubmit).not.toBeNull();

        expect(getIdentityStub).toHaveBeenCalled();
        expect(updateAfterNewAssessment).toHaveBeenCalledOnce();
        expect(comp.isAssessor()).toBe(true);
    });

    it('should be able to override directly after submitting', () => {
        vi.spyOn(programmingAssessmentManualResultService, 'saveAssessment');

        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.isAtLeastInstructor = true;
        exercise.dueDate = dayjs();
        comp.exercise.set(exercise);
        comp.isAssessor.set(true);
        comp.participation.set(participation);
        comp.manualResult.set(result);
        comp.submit();
        expect(comp.canOverride).toBe(true);
    });

    it('should merge new feedback suggestions directly into the editable feedback, skipping duplicates of existing manual feedback', async () => {
        const existingUnreferenced = { text: 'unreferenced test', detailText: 'some detail', reference: undefined, type: FeedbackType.MANUAL_UNREFERENCED, credits: 1 } as Feedback;
        const existingReferenced = {
            text: 'referenced test',
            detailText: 'some detail',
            reference: 'file:src/Test.java_line:1',
            type: FeedbackType.MANUAL,
            credits: 1,
        } as Feedback;
        comp.unreferencedFeedback.set([existingUnreferenced]);
        comp.referencedFeedback.set([existingReferenced]);
        comp.manualResult.set({ feedbacks: [existingUnreferenced, existingReferenced] } as Result);

        const feedbackSuggestionsStub = vi.spyOn(internals(comp).athenaService, 'getProgrammingFeedbackSuggestions');
        feedbackSuggestionsStub.mockReturnValue(
            of([
                { text: 'FeedbackSuggestion:accepted:unreferenced test', detailText: 'some detail' },
                {
                    text: 'FeedbackSuggestion:accepted:referenced test',
                    detailText: 'some detail',
                    reference: 'file:src/Test.java_line:1',
                },
                {
                    text: 'FeedbackSuggestion:accepted:suggestion to pass',
                    detailText: 'some detail',
                    reference: 'file:src/Test.java_line:2',
                    type: FeedbackType.MANUAL,
                    credits: 1,
                },
            ] as Feedback[]),
        );
        comp.submission.set({ id: undefined } as ProgrammingSubmission); // Needed for loadFeedbackSuggestions
        await internals(comp).loadFeedbackSuggestions();

        // Only the genuinely new suggestion is merged in, directly as editable feedback - no separate pending/accept-discard state.
        expect(comp.referencedFeedback()).toContainEqual(
            expect.objectContaining({ text: 'FeedbackSuggestion:accepted:suggestion to pass', reference: 'file:src/Test.java_line:2' }),
        );
        expect(comp.unreferencedFeedback()).toEqual([existingUnreferenced]);
        expect(comp.hasAcceptedFeedbackSuggestions()).toBe(true);
        // Auto-accepted suggestions are unsaved changes: navigating away must warn like any other edit.
        expect(comp.hasPendingChanges).toBe(true);
    });

    it('should render newly auto-accepted AI feedback suggestions as inline widgets in the code editor', async () => {
        // Reproduces the reported bug: AI feedback suggestions get merged into the editable feedback list, but
        // never reach the Monaco editor's `feedbacks` input, so no inline widget appears on the line.
        const getFilesWithContentStub = vi.spyOn(repositoryFileService, 'getFilesWithContent');
        getFilesWithContentStub.mockReturnValue(of(templateFileSessionReturn));
        const getFileStub = vi.spyOn(repositoryFileService, 'getFile');
        getFileStub.mockReturnValue(new BehaviorSubject({ fileContent: 'new file text' }));

        const feedbackLoaded = firstValueFrom(outputToObservable(comp.onFeedbackLoaded));
        fixture.detectChanges();
        await feedbackLoaded;
        await flushMicrotasks();
        fixture.changeDetectorRef.detectChanges();

        const codeEditorMonacoComp: CodeEditorMonacoComponent = fixture.debugElement.query(By.directive(CodeEditorMonacoComponent)).componentInstance;
        expect(codeEditorMonacoComp.feedbacks()).toEqual(result.feedbacks);

        const suggestion = {
            text: 'FeedbackSuggestion:accepted:new suggestion',
            detailText: 'some detail',
            reference: 'file:folder/file1_line:0',
            type: FeedbackType.MANUAL,
            credits: 1,
        } as Feedback;
        vi.spyOn(internals(comp).athenaService, 'getProgrammingFeedbackSuggestions').mockReturnValue(of([suggestion]));

        await internals(comp).loadFeedbackSuggestions();
        fixture.changeDetectorRef.detectChanges();

        expect(codeEditorMonacoComp.feedbacks()).toContainEqual(expect.objectContaining({ reference: 'file:folder/file1_line:0' }));

        getFilesWithContentStub.mockRestore();
        getFileStub.mockRestore();
    });

    it('should reset hasAcceptedFeedbackSuggestions when a new submission is received', async () => {
        // Simulate the banner still being shown for a previously loaded submission's auto-accepted suggestions.
        comp.hasAcceptedFeedbackSuggestions.set(true);

        submission.results![0].feedbacks = [
            {
                detailText: 'text',
                credits: 1,
                type: FeedbackType.MANUAL_UNREFERENCED,
            },
        ];
        await internals(comp).onSubmissionReceived('123', submission);

        expect(comp.hasAcceptedFeedbackSuggestions()).toBe(false);
    });

    it('should show complaint for result with complaint and check assessor', async () => {
        comp.ngOnInit();
        // Flush the identity() microtask and the asap-scheduled submission chain. Assertions are captured before any
        // macrotask, so the framework's zoneless initial change detection cannot re-run ngOnInit and inflate counts.
        await flushMicrotasks();

        expect(getIdentityStub).toHaveBeenCalledOnce();
        expect(lockAndGetProgrammingSubmissionParticipationStub).toHaveBeenCalledOnce();
        expect(findBySubmissionIdForAssessmentStub).toHaveBeenCalledOnce();
        expect(comp.isAssessor()).toBe(true);
        expect(comp.complaint()).not.toBeNull();
        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();
        fixture.changeDetectorRef.detectChanges();

        const complaintsForm = debugElement.query(By.css('jhi-complaints-for-tutor-form'));
        expect(complaintsForm).not.toBeNull();
        expect(comp.complaint()).not.toBeNull();
    });

    it('should lock a new submission', () => {
        const activatedRoute: ActivatedRoute = TestBed.inject(ActivatedRoute);
        activatedRoute.params = of({ submissionId: 'new' });
        TestBed.inject(ActivatedRoute);

        getProgrammingSubmissionForExerciseWithoutAssessmentStub.mockReturnValue(of(submission));

        comp.ngOnInit();
        expect(getProgrammingSubmissionForExerciseWithoutAssessmentStub).toHaveBeenCalledOnce();
    });

    it.each([
        { param: '1', expectedRound: 1, description: 'a usable round' },
        { param: undefined, expectedRound: 0, description: 'an absent round' },
        { param: '   ', expectedRound: 0, description: 'a whitespace only round' },
        { param: 'abc', expectedRound: 0, description: 'a round that is not a number' },
        { param: '1.5', expectedRound: 0, description: 'a fractional round' },
        { param: '-1', expectedRound: 0, description: 'a negative round' },
        { param: '1e3', expectedRound: 0, description: 'an exponential round' },
    ])('should lock the submission for $description', ({ param, expectedRound }) => {
        // The round is sent along when the submission is locked, so an unusable value must not travel on as NaN: the
        // request went out as correction-round=NaN and left the tutor on an empty editor (#13396).
        // queryParamMap is declared readonly on ActivatedRoute, so the mock is reached through a writable view.
        const activatedRoute = TestBed.inject(ActivatedRoute) as unknown as { queryParamMap: Observable<ParamMap> };
        activatedRoute.queryParamMap = of(convertToParamMap(param === undefined ? { testRun: 'false' } : { testRun: 'false', 'correction-round': param }));

        comp.ngOnInit();

        expect(comp.correctionRound()).toBe(expectedRound);
        expect(lockAndGetProgrammingSubmissionParticipationStub).toHaveBeenCalledExactlyOnceWith(123, expectedRound);
    });

    it('should keep the round it locked with when only the correction round in the url changes', () => {
        // This component has no resolver, so a `correction-round` that changes on its own — reachable only by
        // hand-editing the address bar — starts no new load. The round it shows must then stay the round the submission
        // was locked with, because the same value indexes the results of that submission.
        const queryParamMap$ = new BehaviorSubject(convertToParamMap({ testRun: 'false', 'correction-round': '1' }));
        const activatedRoute = TestBed.inject(ActivatedRoute) as unknown as { queryParamMap: Observable<ParamMap> };
        activatedRoute.queryParamMap = queryParamMap$.asObservable();

        comp.ngOnInit();
        expect(comp.correctionRound()).toBe(1);

        queryParamMap$.next(convertToParamMap({ testRun: 'false', 'correction-round': '0' }));

        expect(comp.correctionRound()).toBe(1);
        expect(lockAndGetProgrammingSubmissionParticipationStub).toHaveBeenCalledExactlyOnceWith(123, 1);
    });

    it('should not show complaint when participation contains no complaint', async () => {
        findBySubmissionIdForAssessmentStub.mockReturnValue(of({ body: undefined }));
        comp.ngOnInit();
        await flushMicrotasks();

        expect(getIdentityStub).toHaveBeenCalledOnce();
        expect(lockAndGetProgrammingSubmissionParticipationStub).toHaveBeenCalledOnce();
        expect(findBySubmissionIdForAssessmentStub).toHaveBeenCalledOnce();
        expect(comp.complaint()).toBeUndefined();
        fixture.changeDetectorRef.detectChanges();

        const complaintsForm = debugElement.query(By.css('jhi-complaints-for-tutor-form'));
        expect(complaintsForm).toBeNull();
    });

    it('should calculate score correctly for IncludedCompletelyWithBonusPointsExercise', async () => {
        comp.ngOnInit();
        await flushMicrotasks();

        comp.exercise().maxPoints = 10;
        comp.exercise().bonusPoints = 10;
        comp.automaticFeedback.set([]);
        comp.referencedFeedback.set([]);
        comp.unreferencedFeedback.set([]);
        addFeedbackAndValidateScore(comp, 0, 0);
        addFeedbackAndValidateScore(comp, -1, 0);
        addFeedbackAndValidateScore(comp, 1, 0);
        addFeedbackAndValidateScore(comp, 5, 50);
        addFeedbackAndValidateScore(comp, 5, 100);
        addFeedbackAndValidateScore(comp, 5, 150);
        addFeedbackAndValidateScore(comp, 5, 200);
        addFeedbackAndValidateScore(comp, 5, 200);
    });

    it('should calculate score correctly for IncludedCompletelyWithoutBonusPointsExercise', async () => {
        comp.ngOnInit();
        await flushMicrotasks();

        comp.exercise().maxPoints = 10;
        comp.exercise().bonusPoints = 0;
        comp.automaticFeedback.set([]);
        comp.referencedFeedback.set([]);
        comp.unreferencedFeedback.set([]);
        addFeedbackAndValidateScore(comp, 0, 0);
        addFeedbackAndValidateScore(comp, -1, 0);
        addFeedbackAndValidateScore(comp, 1, 0);
        addFeedbackAndValidateScore(comp, 5, 50);
        addFeedbackAndValidateScore(comp, 5, 100);
        addFeedbackAndValidateScore(comp, 5, 100);
    });

    it('should not exceed 100% for max points with three decimal places', async () => {
        comp.ngOnInit();
        await flushMicrotasks();

        comp.exercise().maxPoints = 10.006;
        comp.exercise().bonusPoints = 0;
        comp.automaticFeedback.set([]);
        comp.referencedFeedback.set([]);
        comp.unreferencedFeedback.set([]);
        // full marks are rounded to 10.01 points, which would be sent as 100.04% and rejected by the server
        addFeedbackAndValidateScore(comp, 10.006, 100);
        addFeedbackAndValidateScore(comp, 1, 100);
    });

    it('should calculate score correctly for IncludedAsBonusExercise', async () => {
        comp.ngOnInit();
        await flushMicrotasks();

        comp.exercise().maxPoints = 10;
        comp.exercise().bonusPoints = 0;
        comp.automaticFeedback.set([]);
        comp.referencedFeedback.set([]);
        comp.unreferencedFeedback.set([]);
        addFeedbackAndValidateScore(comp, 0, 0);
        addFeedbackAndValidateScore(comp, -1, 0);
        addFeedbackAndValidateScore(comp, 1, 0);
        addFeedbackAndValidateScore(comp, 5, 50);
        addFeedbackAndValidateScore(comp, 5, 100);
        addFeedbackAndValidateScore(comp, 5, 100);
    });

    it('should calculate score correctly for NotIncludedExercise', async () => {
        comp.ngOnInit();
        await flushMicrotasks();

        comp.exercise().maxPoints = 10;
        comp.exercise().bonusPoints = 0;
        comp.automaticFeedback.set([]);
        comp.referencedFeedback.set([]);
        comp.unreferencedFeedback.set([]);
        addFeedbackAndValidateScore(comp, 0, 0);
        addFeedbackAndValidateScore(comp, -1, 0);
        addFeedbackAndValidateScore(comp, 1, 0);
        addFeedbackAndValidateScore(comp, 5, 50);
        addFeedbackAndValidateScore(comp, 5, 100);
        addFeedbackAndValidateScore(comp, 5, 100);
    });

    it('previews all tutor-visible tests and updates the score when a grading instruction is applied', async () => {
        result.testCaseCount = 1;
        result.passedTestCaseCount = 0;
        result.feedbacks = [
            { type: FeedbackType.AUTOMATIC, testCase: { visibility: Visibility.Always }, positive: false, credits: 0 },
            { type: FeedbackType.AUTOMATIC, testCase: { visibility: Visibility.AfterDueDate }, positive: true, credits: 1 },
            { type: FeedbackType.AUTOMATIC, testCase: { testName: 'zero-point pass' }, positive: true, credits: 0 },
            { type: FeedbackType.AUTOMATIC, testCase: { testName: 'partial credit' }, positive: false, credits: 0.5 },
            { type: FeedbackType.AUTOMATIC, text: 'legacyTest', positive: true, credits: 0 },
            { type: FeedbackType.AUTOMATIC, text: 'SubPolFeedbackIdentifier:No penalty', credits: 0 },
            { type: FeedbackType.AUTOMATIC, text: 'SCAFeedbackIdentifier:Style', detailText: '{"rule":"Indentation","message":"Check indentation"}', credits: 0 },
            { type: FeedbackType.AUTOMATIC, text: 'FeedbackSuggestion:Reviewer note', credits: 0 },
            { type: FeedbackType.AUTOMATIC, text: 'NonGradedFeedbackSuggestion:File detail', credits: 0 },
        ];
        exercise.type = ExerciseType.PROGRAMMING;
        fixture.detectChanges();
        await flushMicrotasks();
        fixture.detectChanges();

        const badge: ResultComponent = debugElement.query(By.directive(ResultComponent)).componentInstance;
        expect(badge.result()).toMatchObject({ score: 1.5, testCaseCount: 5, passedTestCaseCount: 3 });

        const firstPreview = badge.result();
        const instruction = { id: 1, credits: 2, gradingScale: 'Good', instructionDescription: 'Clear structure', feedback: 'Well structured' };
        comp.validateUpdatedFeedback([{ type: FeedbackType.MANUAL_UNREFERENCED, gradingInstruction: instruction, credits: 2 }]);
        fixture.detectChanges();
        expect(badge.result()).not.toBe(firstPreview);
        expect(badge.result()).toMatchObject({ score: expect.closeTo(3.5), testCaseCount: 5, passedTestCaseCount: 3 });
        expect(result.testCaseCount).toBe(1);
    });

    it('should calculate score for result of submission', async () => {
        // When score is undefined
        result.score = undefined;
        comp.ngOnInit();
        await flushMicrotasks();

        // Should calculate the score
        expect(comp.submission()?.results?.[0].score).toBeDefined();
    });

    it('should save and submit manual result', async () => {
        comp.ngOnInit();
        await flushMicrotasks();
        comp.automaticFeedback.set([
            {
                type: FeedbackType.AUTOMATIC,
                testCase: { testName: 'testCase1' },
                detailText: 'testCase1 failed',
                credits: 0,
            },
        ]);
        comp.referencedFeedback.set([
            {
                type: FeedbackType.MANUAL,
                text: 'manual feedback',
                detailText: 'manual feedback for a file:1',
                credits: 2,
                reference: 'file:1_line:1',
            },
        ]);
        comp.unreferencedFeedback.set([
            {
                type: FeedbackType.MANUAL_UNREFERENCED,
                detailText: 'unreferenced feedback',
                credits: 1,
            },
        ]);
        comp.validateFeedback();
        comp.save();
        const alertElement = debugElement.queryAll(By.css('jhi-alert'));

        expect(comp.manualResult()?.feedbacks).toHaveLength(3);
        expect(comp.manualResult()?.feedbacks!.some((feedback) => feedback.type === FeedbackType.AUTOMATIC)).toBe(true);
        expect(comp.manualResult()?.feedbacks!.some((feedback) => feedback.type === FeedbackType.MANUAL)).toBe(true);
        expect(comp.manualResult()?.feedbacks!.some((feedback) => feedback.type === FeedbackType.MANUAL_UNREFERENCED)).toBe(true);
        expect(alertElement).not.toBeNull();

        // Reset feedbacks
        comp.manualResult()!.feedbacks = [];
        comp.validateFeedback();
        await comp.submit();
        const alertElementSubmit = debugElement.queryAll(By.css('jhi-alert'));

        expect(comp.manualResult()?.feedbacks).toHaveLength(3);
        expect(comp.manualResult()?.feedbacks!.some((feedback) => feedback.type === FeedbackType.AUTOMATIC)).toBe(true);
        expect(comp.manualResult()?.feedbacks!.some((feedback) => feedback.type === FeedbackType.MANUAL)).toBe(true);
        expect(comp.manualResult()?.feedbacks!.some((feedback) => feedback.type === FeedbackType.MANUAL_UNREFERENCED)).toBe(true);
        expect(alertElementSubmit).not.toBeNull();
    });

    it('should cancel the assessment and navigate back', async () => {
        comp.ngOnInit();
        await flushMicrotasks();
        const navigateBackStub = vi.spyOn(comp, 'navigateBack');
        const cancelBackStub = vi.spyOn(programmingAssessmentManualResultService, 'cancelAssessment').mockReturnValue(of(undefined));
        global.confirm = () => true;
        const confirmSpy = vi.spyOn(window, 'confirm');
        comp.cancel();

        expect(confirmSpy).toHaveBeenCalledOnce();
        expect(comp.cancelBusy()).toBe(false);
        expect(navigateBackStub).toHaveBeenCalledOnce();
        expect(cancelBackStub).toHaveBeenCalledOnce();
    });

    it('should go to next submission', async () => {
        const routerStub = vi.spyOn(router, 'navigate');

        comp.ngOnInit();
        const courseId = 123;
        comp.courseId = courseId;
        comp.exerciseId = exercise.id!;
        await flushMicrotasks();
        comp.nextSubmission();

        const url = [
            '/course-management',
            courseId!.toString(),
            'programming-exercises',
            exercise.id!.toString(),
            'submissions',
            unassessedSubmission.id!.toString(),
            'assessment',
        ];
        // Merge rather than replace, so that the navigation keeps testRun and every other parameter (#13421).
        const queryParams = { queryParams: { 'correction-round': 0 }, queryParamsHandling: 'merge' };
        expect(getProgrammingSubmissionForExerciseWithoutAssessmentStub).toHaveBeenCalledOnce();
        expect(routerStub).toHaveBeenCalledWith(url, queryParams);
    });

    it('should show a message if no more unassessed submissions are present', () => {
        comp.exercise.set(exercise);
        comp.ngOnInit();
        comp.isAssessor.set(true);
        comp.manualResult.set({ id: 1 } as Result);
        comp.automaticFeedback.set([{ text: 'automatic' }]);
        comp.hasAcceptedFeedbackSuggestions.set(true);

        getProgrammingSubmissionForExerciseWithoutAssessmentStub.mockReturnValue(of(undefined));
        comp.nextSubmission();

        expect(getProgrammingSubmissionForExerciseWithoutAssessmentStub).toHaveBeenCalledOnce();
        expect(comp.submission()).toBeUndefined();
        // Regression: stale assessor/result/feedback state from the previous submission must not keep the opt-in
        // banner alive, and loadFeedbackSuggestions() must no longer be callable with an undefined submission.
        expect(comp.isAssessor()).toBe(false);
        expect(comp.manualResult()).toBeUndefined();
        expect(comp.automaticFeedback()).toEqual([]);
        expect(comp.hasAcceptedFeedbackSuggestions()).toBe(false);
    });

    it.each([undefined, 'genericErrorKey', 'complaintLock'])('should update assessment after complaint, errorKeyFromServer=%s', async (errorKeyFromServer: string | undefined) => {
        comp.ngOnInit();
        await flushMicrotasks();

        let onSuccessCalled = false;
        let onErrorCalled = false;
        const assessmentAfterComplaint: AssessmentAfterComplaint = {
            complaintResponse: new ComplaintResponse(),
            onSuccess: () => (onSuccessCalled = true),
            onError: () => (onErrorCalled = true),
        };

        const errorMessage = 'errMsg';
        const errorParams = ['errParam1', 'errParam2'];
        if (errorKeyFromServer) {
            updateAfterComplaintStub.mockReturnValue(
                throwError(
                    () =>
                        new HttpErrorResponse({
                            status: 400,
                            error: { message: errorMessage, errorKey: errorKeyFromServer, params: errorParams },
                        }),
                ),
            );
        }

        const alertService = TestBed.inject(AlertService);
        const errorSpy = vi.spyOn(alertService, 'error');
        const validateSpy = vi.spyOn(comp, 'validateFeedback').mockImplementation(() => comp.assessmentsAreValid.set(true));

        comp.onUpdateAssessmentAfterComplaint(assessmentAfterComplaint);

        expect(validateSpy).toHaveBeenCalledOnce();
        expect(updateAfterComplaintStub).toHaveBeenCalledOnce();
        expect(comp.manualResult()!.score).toBe(errorKeyFromServer ? 0 : 100);
        expect(onSuccessCalled).toBe(!errorKeyFromServer);
        expect(onErrorCalled).toBe(!!errorKeyFromServer);
        if (!errorKeyFromServer) {
            expect(errorSpy).not.toHaveBeenCalled();
        } else if (errorKeyFromServer === 'complaintLock') {
            expect(errorSpy).toHaveBeenCalledOnce();
            expect(errorSpy).toHaveBeenCalledWith(errorMessage, errorParams);
        } else {
            // Handle all other errors
            expect(errorSpy).toHaveBeenCalledOnce();
            expect(errorSpy).toHaveBeenCalledWith('artemisApp.assessment.messages.updateAfterComplaintFailed');
        }
    });

    it('should refuse to update points outside the bounds after a complaint and name the bounds', async () => {
        comp.ngOnInit();
        await flushMicrotasks();
        const tooManyPoints: Feedback = { detailText: 'too many points', credits: -100.5, type: FeedbackType.MANUAL_UNREFERENCED };
        comp.unreferencedFeedback.set([tooManyPoints]);
        vi.spyOn(comp, 'validateFeedback').mockImplementation(() => comp.assessmentsAreValid.set(true));
        const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
        let onErrorCalled = false;

        comp.onUpdateAssessmentAfterComplaint({ complaintResponse: new ComplaintResponse(), onSuccess: () => {}, onError: () => (onErrorCalled = true) });

        expect(updateAfterComplaintStub).not.toHaveBeenCalled();
        expect(onErrorCalled).toBe(true);
        expect(errorSpy).toHaveBeenCalledExactlyOnceWith('error.feedbackCreditsOutOfBounds');
    });

    it('should name the bounds when the server refuses the points after a complaint', async () => {
        comp.ngOnInit();
        await flushMicrotasks();
        updateAfterComplaintStub.mockReturnValue(
            throwError(() => new HttpErrorResponse({ status: 400, error: { errorKey: 'feedbackCreditsOutOfBounds', entityName: 'Feedback' } })),
        );
        vi.spyOn(comp, 'validateFeedback').mockImplementation(() => comp.assessmentsAreValid.set(true));
        const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');

        comp.onUpdateAssessmentAfterComplaint({ complaintResponse: new ComplaintResponse(), onSuccess: () => {}, onError: () => {} });

        expect(errorSpy).toHaveBeenCalledExactlyOnceWith('error.feedbackCreditsOutOfBounds');
    });

    it('should send the reassembled feedbacks (not a stale snapshot) when resolving a complaint', async () => {
        comp.ngOnInit();
        await flushMicrotasks();

        // The editor state holds the up-to-date feedbacks the tutor just edited...
        comp.referencedFeedback.set([{ detailText: 'REF', credits: 1, reference: 'file:1', type: FeedbackType.MANUAL } as Feedback]);
        comp.unreferencedFeedback.set([{ detailText: 'UNREF', credits: 1, type: FeedbackType.MANUAL_UNREFERENCED } as Feedback]);
        comp.automaticFeedback.set([{ detailText: 'AUTO', credits: 0, type: FeedbackType.AUTOMATIC } as Feedback]);
        // ...while the manual result still carries a stale feedback list that must NOT be the one sent to the server.
        comp.manualResult()!.feedbacks = [{ detailText: 'STALE', credits: 99, type: FeedbackType.MANUAL_UNREFERENCED } as Feedback];

        vi.spyOn(comp, 'validateFeedback').mockImplementation(() => comp.assessmentsAreValid.set(true));
        const assessmentAfterComplaint: AssessmentAfterComplaint = {
            complaintResponse: new ComplaintResponse(),
            onSuccess: () => {},
            onError: () => {},
        };

        comp.onUpdateAssessmentAfterComplaint(assessmentAfterComplaint);

        expect(updateAfterComplaintStub).toHaveBeenCalledOnce();
        const sentFeedbacks: Feedback[] = updateAfterComplaintStub.mock.calls[0][0] as Feedback[];
        expect(sentFeedbacks.map((feedback) => feedback.detailText)).toEqual(['REF', 'UNREF', 'AUTO']);
        expect(sentFeedbacks.some((feedback) => feedback.detailText === 'STALE')).toBe(false);
    });

    it('should not allow saving an inline feedback without a description, even next to a valid general feedback', () => {
        const inlineFeedback: Feedback = { type: FeedbackType.MANUAL, text: 'Positive', credits: 1, reference: 'file:src/Main.java_line:3' };
        // only the validation is under test, not the score of the manual result
        vi.spyOn(comp as any, 'calculateTotalScore').mockImplementation(() => {});
        comp.exercise.set({ maxPoints: 10 } as ProgrammingExercise);
        comp.referencedFeedback.set([inlineFeedback]);
        comp.unreferencedFeedback.set([{ type: FeedbackType.MANUAL_UNREFERENCED, detailText: 'Well structured.', credits: 1 }]);

        comp.validateFeedback();
        expect(comp.assessmentsAreValid()).toBe(false);

        inlineFeedback.detailText = 'The loop never terminates.';
        comp.validateFeedback();
        expect(comp.assessmentsAreValid()).toBe(true);
    });

    it('should accept an inline feedback whose grading instruction provides the description', () => {
        // only the validation is under test, not the score of the manual result
        vi.spyOn(comp as any, 'calculateTotalScore').mockImplementation(() => {});
        comp.exercise.set({ maxPoints: 10 } as ProgrammingExercise);
        comp.referencedFeedback.set([
            { type: FeedbackType.MANUAL, text: 'Positive', credits: 1, reference: 'file:src/Main.java_line:3', gradingInstruction: { feedback: 'Correct loop bounds' } as any },
        ]);
        comp.unreferencedFeedback.set([]);

        comp.validateFeedback();
        expect(comp.assessmentsAreValid()).toBe(true);
    });

    it('reports the edits inline cards still debounce before it updates the assessment after a complaint', async () => {
        comp.ngOnInit();
        await flushMicrotasks();
        const feedback = { detailText: 'Before', credits: 1, reference: 'file:1', type: FeedbackType.MANUAL } as Feedback;
        comp.referencedFeedback.set([feedback]);
        const validateSpy = vi.spyOn(comp, 'validateFeedback').mockImplementation(() => comp.assessmentsAreValid.set(true));
        // A card that was still waiting for its debounce reports its last change on flush.
        const flush = vi.fn(() => {
            feedback.detailText = 'After';
            comp.onUpdateFeedback([feedback]);
            return true;
        });
        vi.spyOn(comp, 'codeEditorContainer').mockReturnValue({ flushInlineFeedback: flush } as unknown as CodeEditorContainerComponent);

        comp.onUpdateAssessmentAfterComplaint({ complaintResponse: new ComplaintResponse(), onSuccess: () => {}, onError: () => {} });

        expect(flush).toHaveBeenCalledOnce();
        expect(flush.mock.invocationCallOrder[0]).toBeLessThan(validateSpy.mock.invocationCallOrder.at(-1)!);
        expect(updateAfterComplaintStub).toHaveBeenCalledOnce();
        const sentFeedbacks: Feedback[] = updateAfterComplaintStub.mock.calls[0][0] as Feedback[];
        expect(sentFeedbacks.map((sent) => sent.detailText)).toContain('After');
    });

    it('should validate assessments after submission is received during component init', async () => {
        // make assessment valid
        submission.results![0].feedbacks = [
            {
                detailText: 'text',
                credits: 1,
                type: FeedbackType.MANUAL_UNREFERENCED,
            },
        ];

        await internals(comp).onSubmissionReceived('123', submission);
        expect(comp.assessmentsAreValid()).toBe(true);
    });

    describe('automatic feedback suggestion loading on submission received', () => {
        const buildNewAssessmentSubmission = (): ProgrammingSubmission => {
            const guardExercise = { id: 55, maxPoints: 100, course: { athenaGradingFeedbackEnabled: true } } as unknown as ProgrammingExercise;
            const guardParticipation = new ProgrammingExerciseStudentParticipation();
            guardParticipation.exercise = guardExercise;
            guardParticipation.id = 555;
            const guardSubmission = new ProgrammingSubmission();
            guardSubmission.id = 557;
            const guardResult: Result = { id: 556, feedbacks: [], submission: guardSubmission } as Result;
            guardSubmission.results = [guardResult];
            guardSubmission.latestResult = guardResult;
            guardSubmission.participation = guardParticipation;
            guardParticipation.submissions = [guardSubmission];
            return guardSubmission;
        };

        it('should not automatically fetch feedback suggestions when the assessor has not accepted AI usage', async () => {
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(false);
            const suggestionsSpy = vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions');

            await internals(comp).onSubmissionReceived('557', buildNewAssessmentSubmission());

            expect(suggestionsSpy).not.toHaveBeenCalled();
        });

        it('should automatically fetch feedback suggestions once Athena is active and the assessor has accepted AI usage', async () => {
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            const suggestionsSpy = vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(of([]));

            await internals(comp).onSubmissionReceived('557', buildNewAssessmentSubmission());

            expect(suggestionsSpy).toHaveBeenCalled();
        });

        it('clears accepted-suggestions and loading state when the next submission does not start a new load', async () => {
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(of([{ id: 1, detailText: 'stale' } as Feedback]));

            await internals(comp).onSubmissionReceived('557', buildNewAssessmentSubmission());
            expect(comp.hasAcceptedFeedbackSuggestions()).toBe(true);

            const nextSubmission = buildNewAssessmentSubmission();
            (nextSubmission.participation!.exercise as ProgrammingExercise).course = { athenaGradingFeedbackEnabled: false } as Course;
            await internals(comp).onSubmissionReceived('557', nextSubmission);

            expect(comp.hasAcceptedFeedbackSuggestions()).toBe(false);
            expect(comp.loadingFeedbackSuggestions()).toBe(false);
        });

        it('discards an in-flight request and clears the loading state when the next submission does not start a new load', async () => {
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            const pendingResponse = new Subject<Feedback[]>();
            const suggestionsSpy = vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(pendingResponse.asObservable());

            const firstLoad = internals(comp).onSubmissionReceived('557', buildNewAssessmentSubmission());
            await Promise.resolve();
            expect(comp.loadingFeedbackSuggestions()).toBe(true);

            // A different id, so the still-pending request above is recognisable as stale once it resolves.
            const nextSubmission = buildNewAssessmentSubmission();
            nextSubmission.id = 558;
            (nextSubmission.participation!.exercise as ProgrammingExercise).course = { athenaGradingFeedbackEnabled: false } as Course;
            await internals(comp).onSubmissionReceived('558', nextSubmission);

            expect(comp.loadingFeedbackSuggestions()).toBe(false);
            expect(comp.hasAcceptedFeedbackSuggestions()).toBe(false);

            pendingResponse.next([{ id: 1, detailText: 'stale' } as Feedback]);
            pendingResponse.complete();
            await firstLoad;

            expect(suggestionsSpy).toHaveBeenCalledOnce();
            expect(comp.hasAcceptedFeedbackSuggestions()).toBe(false);
            expect(comp.loadingFeedbackSuggestions()).toBe(false);
        });

        it('should re-check the AI Experience choice before auto-fetching, so a No AI choice made in another tab is honored', async () => {
            // Regression test: the assessor accepted AI usage earlier, but switched to No AI in another tab since;
            // this tab's cached AiExperienceOptInService state is still stale until refreshed.
            const refreshSpy = vi.spyOn(TestBed.inject(AiExperienceOptInService), 'refreshAiExperience').mockImplementation(() => {
                vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(false);
                return of(LLMSelectionDecision.NO_AI);
            });
            const suggestionsSpy = vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions');

            await internals(comp).onSubmissionReceived('557', buildNewAssessmentSubmission());

            expect(refreshSpy).toHaveBeenCalled();
            expect(suggestionsSpy).not.toHaveBeenCalled();
        });

        it('should not fetch suggestions for a later submission loaded into the reused component while the AI Experience refresh is pending', async () => {
            // Regression test: "Assess next" reuses this component. The pending refresh continuation of the first
            // submission must not fetch on behalf of the second, which ran (and here failed) its own eligibility check.
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            const pendingRefresh = new Subject<LLMSelectionDecision | undefined>();
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'refreshAiExperience').mockReturnValue(pendingRefresh.asObservable());
            const suggestionsSpy = vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(of([]));

            const firstLoad = internals(comp).onSubmissionReceived('557', buildNewAssessmentSubmission());
            await Promise.resolve();

            const nextSubmission = buildNewAssessmentSubmission();
            nextSubmission.id = 558;
            (nextSubmission.participation!.exercise as ProgrammingExercise).course = { athenaGradingFeedbackEnabled: false } as Course;
            await internals(comp).onSubmissionReceived('558', nextSubmission);

            pendingRefresh.next(LLMSelectionDecision.CLOUD_AI);
            pendingRefresh.complete();
            await firstLoad;

            expect(suggestionsSpy).not.toHaveBeenCalled();
            expect(comp.loadingFeedbackSuggestions()).toBe(false);
        });

        it('should refresh the AI Experience choice and skip the generic alert when the server rejects a stale-accepted suggestion request', async () => {
            // Regression test: the server rejects the request with errorKey "llmSelectionRequired" when the assessor's
            // AI Experience turns out (on the server, freshly) to be No AI, even though this tab thought it was enabled.
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            const refreshSpy = vi.spyOn(TestBed.inject(AiExperienceOptInService), 'refreshAiExperience').mockReturnValue(of(LLMSelectionDecision.NO_AI));
            vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(
                throwError(() => ({ error: { errorKey: 'llmSelectionRequired' } }) as HttpErrorResponse),
            );
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');

            await internals(comp).onSubmissionReceived('557', buildNewAssessmentSubmission());

            expect(refreshSpy).toHaveBeenCalled();
            expect(errorSpy).not.toHaveBeenCalled();
            expect(comp.hasAcceptedFeedbackSuggestions()).toBe(false);
            expect(comp.loadingFeedbackSuggestions()).toBe(false);
        });
    });

    it('should keep the exam route and query parameters when replacing new with the loaded submission id', async () => {
        comp.courseId = 2;
        comp.examId = 3;
        comp.exerciseGroupId = 4;
        comp.exerciseId = 14;
        const createUrlTreeSpy = vi.spyOn(router, 'createUrlTree').mockReturnValue({ toString: () => '/rewritten' } as unknown as UrlTree);
        const goSpy = vi.spyOn(TestBed.inject(Location), 'go').mockImplementation(() => {});

        await internals(comp).onSubmissionReceived('new', submission);

        expect(createUrlTreeSpy).toHaveBeenCalledExactlyOnceWith(
            ['/course-management', '2', 'exams', '3', 'exercise-groups', '4', 'programming-exercises', '14', 'submissions', '1234', 'assessment'],
            { queryParams: { 'correction-round': '0', testRun: 'false' } },
        );
        expect(goSpy).toHaveBeenCalledExactlyOnceWith('/rewritten');
    });

    it('should not replace new with the loaded submission id when a later navigation replaced the load', async () => {
        let finishLoad!: () => void;
        const loadCanFinish = new Promise<void>((resolve) => (finishLoad = resolve));
        const handleReceivedSubmission = internals(comp).handleReceivedSubmission.bind(comp);
        vi.spyOn(internals(comp), 'handleReceivedSubmission').mockImplementation(async (received) => {
            await loadCanFinish;
            await handleReceivedSubmission(received);
        });
        const goSpy = vi.spyOn(TestBed.inject(Location), 'go').mockImplementation(() => {});

        const load = internals(comp).onSubmissionReceived('new', submission);
        // what the route subscription does when the assessor navigates to another submission
        internals(comp).assessmentLoadGeneration++;
        finishLoad();
        await load;

        expect(goSpy).not.toHaveBeenCalled();
    });

    it('should not invalidate assessment after saving', async () => {
        vi.spyOn(programmingAssessmentManualResultService, 'saveAssessment');

        submission.results![0].feedbacks = [
            {
                detailText: 'text',
                credits: 1,
                type: FeedbackType.MANUAL_UNREFERENCED,
            },
        ];
        await internals(comp).onSubmissionReceived('123', submission);
        comp.save();
        expect(comp.assessmentsAreValid()).toBe(true);
    });

    it('should display error when complaint resolved but assessment invalid', () => {
        let onSuccessCalled = false;
        let onErrorCalled = false;
        const assessmentAfterComplaint: AssessmentAfterComplaint = {
            complaintResponse: new ComplaintResponse(),
            onSuccess: () => (onSuccessCalled = true),
            onError: () => (onErrorCalled = true),
        };
        const alertService = TestBed.inject(AlertService);
        const errorSpy = vi.spyOn(alertService, 'error');

        const validateSpy = vi.spyOn(comp, 'validateFeedback').mockImplementation(() => comp.assessmentsAreValid.set(false));

        comp.onUpdateAssessmentAfterComplaint(assessmentAfterComplaint);
        expect(validateSpy).toHaveBeenCalledOnce();
        expect(errorSpy).toHaveBeenCalledOnce();
        expect(errorSpy).toHaveBeenCalledWith('artemisApp.programmingAssessment.invalidAssessments');
        expect(onSuccessCalled).toBe(false);
        expect(onErrorCalled).toBe(true);
    });

    it.each([
        [
            0,
            {
                complaintResponse: { complaint: { accepted: false } },
                onSuccess: () => {},
                onError: () => {},
            },
            [],
            false,
        ],
        [
            0,
            {
                complaintResponse: { complaint: { accepted: false } },
                onSuccess: () => {},
                onError: () => {},
            },
            [{ credits: 1 }],
            false,
        ],
        [
            1,
            {
                complaintResponse: { complaint: { accepted: false } },
                onSuccess: () => {},
                onError: () => {},
            },
            [],
            false,
        ],
        [
            1,
            {
                complaintResponse: { complaint: { accepted: false } },
                onSuccess: () => {},
                onError: () => {},
            },
            [{ credits: 1 }],
            false,
        ],
        [
            0,
            {
                complaintResponse: { complaint: { accepted: true } },
                onSuccess: () => {},
                onError: () => {},
            },
            [],
            true,
        ],
        [
            0,
            {
                complaintResponse: { complaint: { accepted: true } },
                onSuccess: () => {},
                onError: () => {},
            },
            [{ credits: 1 }],
            false,
        ],
        [
            1,
            {
                complaintResponse: { complaint: { accepted: true } },
                onSuccess: () => {},
                onError: () => {},
            },
            [],
            true,
        ],
        [
            1,
            {
                complaintResponse: { complaint: { accepted: true } },
                onSuccess: () => {},
                onError: () => {},
            },
            [{ credits: 1 }],
            true,
        ],
    ])(
        'should get confirmation if complaint is accepted without higher score',
        (totalScoreBeforeAssessment: number, assessmentAfterComplaint: AssessmentAfterComplaint, newFeedback: Feedback[], needsConfirmation: boolean) => {
            comp.exercise.set({ maxPoints: 2 } as ProgrammingExercise);
            comp.totalScoreBeforeAssessment = totalScoreBeforeAssessment;
            comp.referencedFeedback.set([]);
            comp.automaticFeedback.set([]);
            comp.unreferencedFeedback.set(newFeedback);
            vi.spyOn(window, 'confirm').mockReturnValue(false);

            comp.checkFeedbackChangeForAcceptedComplaint(assessmentAfterComplaint);

            if (needsConfirmation) {
                expect(window.confirm).toHaveBeenCalledOnce();
            } else {
                expect(window.confirm).not.toHaveBeenCalled();
            }
        },
    );

    it('should update and validate referenced feedback', () => {
        const feedbacks = [
            { reference: 'file:src/Test.java_line:1', type: FeedbackType.MANUAL },
            { reference: 'file:src/Test.java_line:2', type: FeedbackType.MANUAL },
            { reference: undefined, type: FeedbackType.MANUAL },
        ];
        const validateFeedbackStub = vi.spyOn(comp, 'validateFeedback');
        validateFeedbackStub.mockReturnValue(undefined);
        comp.onUpdateFeedback(feedbacks);
        expect(comp.referencedFeedback()).toEqual([
            { reference: 'file:src/Test.java_line:1', type: FeedbackType.MANUAL },
            { reference: 'file:src/Test.java_line:2', type: FeedbackType.MANUAL },
        ]);
        expect(validateFeedbackStub).toHaveBeenCalled();
    });

    it('should drop a feedback from the automatic bucket once it is edited into a manual one, to avoid double-counting it', () => {
        // Editing an inline automatic/static-analysis feedback retags it to MANUAL and emits the whole feedback
        // array again (see CodeEditorTutorAssessmentInlineFeedbackComponent.commitFeedback). automaticFeedback must
        // be re-derived from that same array, or the now-manual feedback would remain counted in both buckets.
        comp.automaticFeedback.set([{ reference: 'file:src/Test.java_line:1', type: FeedbackType.AUTOMATIC, credits: 2 } as Feedback]);
        vi.spyOn(comp, 'validateFeedback').mockReturnValue(undefined);

        const editedFeedback = { reference: 'file:src/Test.java_line:1', type: FeedbackType.MANUAL, credits: 2 } as Feedback;
        comp.onUpdateFeedback([editedFeedback]);

        expect(comp.automaticFeedback()).toEqual([]);
        expect(comp.referencedFeedback()).toEqual([editedFeedback]);
        expect(comp.allAssessmentFeedbacks()).toEqual([editedFeedback]);
    });

    it('should return true for hasAutomaticFeedback when automaticFeedback is non-empty', () => {
        comp.automaticFeedback.set([{ type: FeedbackType.AUTOMATIC, credits: 1 }]);
        expect(comp.hasAutomaticFeedback()).toBe(true);
    });

    it('should return false for hasAutomaticFeedback when automaticFeedback is empty and no suggestions were accepted', () => {
        comp.automaticFeedback.set([]);
        expect(comp.hasAutomaticFeedback()).toBe(false);
    });

    it('should return true for hasAutomaticFeedback when Athena feedback suggestions were accepted', () => {
        comp.automaticFeedback.set([]);
        comp.hasAcceptedFeedbackSuggestions.set(true);
        expect(comp.hasAutomaticFeedback()).toBe(true);
    });

    it('should return true for isFeedbackSuggestionsEnabled when athenaGradingFeedbackEnabled is set on course', () => {
        comp.exercise.set(cloneWith(exercise, { course: { athenaGradingFeedbackEnabled: true } }) as unknown as ProgrammingExercise);
        expect(comp.isFeedbackSuggestionsEnabled()).toBe(true);
    });

    it('should return false for isFeedbackSuggestionsEnabled when athenaGradingFeedbackEnabled is absent', () => {
        comp.exercise.set(cloneWith(exercise, { course: { athenaGradingFeedbackEnabled: false } }) as unknown as ProgrammingExercise);
        expect(comp.isFeedbackSuggestionsEnabled()).toBe(false);
    });

    it('should return false for isFeedbackSuggestionsEnabled when the Athena module is inactive, even if the course flag is set', () => {
        vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [] } as unknown as ProfileInfo);
        comp.exercise.set(cloneWith(exercise, { course: { athenaGradingFeedbackEnabled: true } }) as unknown as ProgrammingExercise);
        expect(comp.isFeedbackSuggestionsEnabled()).toBe(false);
    });

    describe('assessor AI Experience opt-in hint', () => {
        let aiExperienceOptInService: AiExperienceOptInService;

        beforeEach(() => {
            aiExperienceOptInService = TestBed.inject(AiExperienceOptInService);
            comp.exercise.set(cloneWith(exercise, { course: { athenaGradingFeedbackEnabled: true } }) as unknown as ProgrammingExercise);
        });

        it('should require opt-in when the assessor has not accepted AI usage', () => {
            vi.spyOn(aiExperienceOptInService, 'hasAcceptedAiUsage').mockReturnValue(false);
            expect(comp.requiresAiExperienceOptIn()).toBe(true);
        });

        it('should not require opt-in when the assessor has accepted AI usage', () => {
            vi.spyOn(aiExperienceOptInService, 'hasAcceptedAiUsage').mockReturnValue(true);
            expect(comp.requiresAiExperienceOptIn()).toBe(false);
        });

        it('should fetch feedback suggestions once the assessor opts in via the hint', () => {
            const suggestionsSpy = vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(of([]));
            vi.spyOn(aiExperienceOptInService, 'promptForAiUsage').mockImplementation((onAccepted) => onAccepted());
            comp.submission.set({ id: 42 } as ProgrammingSubmission);

            comp.onOptInToAiFeedbackSuggestions();

            expect(aiExperienceOptInService.promptForAiUsage).toHaveBeenCalled();
            expect(suggestionsSpy).toHaveBeenCalled();
        });

        it('should enable submitting once the suggestions loaded via the hint make the empty assessment valid', async () => {
            // Like every suggestion Athena returns, it comes with points and a description
            const suggestion = {
                type: FeedbackType.MANUAL,
                reference: 'file:src/Main.java_line:3',
                credits: 2,
                text: 'Suggested feedback',
                detailText: 'The loop never ends.',
            } as Feedback;
            vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(of([suggestion]));
            vi.spyOn(aiExperienceOptInService, 'promptForAiUsage').mockImplementation((onAccepted) => onAccepted());
            comp.submission.set({ id: 42 } as ProgrammingSubmission);
            comp.manualResult.set({ id: 7, feedbacks: [] } as Result);
            comp.validateFeedback();
            expect(comp.assessmentsAreValid()).toBe(false);

            const loadSpy = vi.spyOn(internals(comp), 'loadFeedbackSuggestions');

            comp.onOptInToAiFeedbackSuggestions();
            // Await the load directly: waiting for a macrotask would let the pending initial change detection reset the result.
            await loadSpy.mock.results[0].value;

            expect(comp.referencedFeedback()).toEqual([suggestion]);
            expect(comp.assessmentsAreValid()).toBe(true);
        });

        it('should not fetch feedback suggestions for another submission loaded while the opt-in prompt was open', () => {
            const suggestionsSpy = vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(of([]));
            let onAccepted: () => void = () => {};
            vi.spyOn(aiExperienceOptInService, 'promptForAiUsage').mockImplementation((callback) => (onAccepted = callback));
            comp.submission.set({ id: 42 } as ProgrammingSubmission);

            comp.onOptInToAiFeedbackSuggestions();
            comp.submission.set({ id: 43 } as ProgrammingSubmission);
            onAccepted();

            expect(suggestionsSpy).not.toHaveBeenCalled();
        });

        it('should not fetch feedback suggestions once the assessor has already added feedback', () => {
            const suggestionsSpy = vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(of([]));
            vi.spyOn(aiExperienceOptInService, 'promptForAiUsage').mockImplementation((onAccepted) => onAccepted());
            comp.submission.set({ id: 42 } as ProgrammingSubmission);
            comp.unreferencedFeedback.set([{ type: FeedbackType.MANUAL_UNREFERENCED, credits: 1, detailText: 'manual' } as Feedback]);

            comp.onOptInToAiFeedbackSuggestions();

            expect(suggestionsSpy).not.toHaveBeenCalled();
        });
    });

    it('should set loadingFeedbackSuggestions to true while fetching and false after', async () => {
        const subject = new Subject<Feedback[]>();
        vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(subject.asObservable());
        comp.submission.set({ id: 42 } as ProgrammingSubmission);

        const loadPromise = comp['loadFeedbackSuggestions']();
        expect(comp.loadingFeedbackSuggestions()).toBe(true);

        subject.next([]);
        subject.complete();
        await loadPromise;

        expect(comp.loadingFeedbackSuggestions()).toBe(false);
    });

    it('should discard a stale feedback-suggestions response once a newer request has started', async () => {
        const staleSubject = new Subject<Feedback[]>();
        const currentSubject = new Subject<Feedback[]>();
        vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValueOnce(staleSubject.asObservable()).mockReturnValueOnce(currentSubject.asObservable());
        comp.submission.set({ id: 42 } as ProgrammingSubmission);

        const stalePromise = comp['loadFeedbackSuggestions']();
        // The container is reused for a newer assessment, which starts its own request before the stale one resolves.
        comp.submission.set({ id: 84 } as ProgrammingSubmission);
        const currentPromise = comp['loadFeedbackSuggestions']();

        staleSubject.next([{ type: FeedbackType.AUTOMATIC, credits: 1 }]);
        staleSubject.complete();
        await stalePromise;

        expect(comp.hasAcceptedFeedbackSuggestions()).toBe(false);
        expect(comp.loadingFeedbackSuggestions()).toBe(true);

        currentSubject.next([]);
        currentSubject.complete();
        await currentPromise;
        expect(comp.loadingFeedbackSuggestions()).toBe(false);
    });

    it('should discard a feedback-suggestions response that arrives after a save or submit replaced the manual result', async () => {
        const suggestionsSubject = new Subject<Feedback[]>();
        vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(suggestionsSubject.asObservable());
        comp.submission.set({ id: 42 } as ProgrammingSubmission);
        const requestedManualResult = { id: 1, feedbacks: [] } as Result;
        comp.manualResult.set(requestedManualResult);

        const loadPromise = comp['loadFeedbackSuggestions']();
        // Save or submit completes while the suggestions are still loading and swaps in the persisted result.
        const persistedManualResult = { id: 1, feedbacks: [] } as Result;
        comp.manualResult.set(persistedManualResult);

        suggestionsSubject.next([{ type: FeedbackType.AUTOMATIC, credits: 1, text: 'late suggestion' }]);
        suggestionsSubject.complete();
        await loadPromise;

        expect(persistedManualResult.feedbacks).toEqual([]);
        expect(requestedManualResult.feedbacks).toEqual([]);
        expect(comp.hasAcceptedFeedbackSuggestions()).toBe(false);
        expect(comp.hasPendingChanges).toBe(false);
        expect(comp.loadingFeedbackSuggestions()).toBe(false);
    });

    it('should not alert for a stale feedback-suggestions failure once a newer request has started', async () => {
        const staleSubject = new Subject<Feedback[]>();
        vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValueOnce(staleSubject.asObservable()).mockReturnValueOnce(NEVER);
        const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
        comp.submission.set({ id: 42 } as ProgrammingSubmission);

        const stalePromise = comp['loadFeedbackSuggestions']();
        comp.submission.set({ id: 84 } as ProgrammingSubmission);
        comp['loadFeedbackSuggestions']();

        staleSubject.error(new Error('network error'));
        await stalePromise;

        expect(errorSpy).not.toHaveBeenCalled();
        expect(comp.loadingFeedbackSuggestions()).toBe(true);
    });

    it('should not alert for a feedback-suggestions failure that arrives after the component was destroyed', async () => {
        const pendingSubject = new Subject<Feedback[]>();
        vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValueOnce(pendingSubject.asObservable());
        const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
        comp.submission.set({ id: 42 } as ProgrammingSubmission);

        const pendingPromise = comp['loadFeedbackSuggestions']();
        comp.ngOnDestroy();

        pendingSubject.error(new Error('network error'));
        await pendingPromise;

        expect(errorSpy).not.toHaveBeenCalled();
    });

    it('should ignore a pending feedback-suggestions request once the lookup of the next submission starts', async () => {
        const suggestions = new Subject<Feedback[]>();
        vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValueOnce(suggestions.asObservable());
        vi.spyOn(comp['programmingSubmissionService'], 'getSubmissionWithoutAssessment').mockReturnValue(NEVER);
        const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
        comp.exercise.set(exercise);
        comp.submission.set({ id: 42 } as ProgrammingSubmission);

        const pendingRequest = comp['loadFeedbackSuggestions']();
        comp.nextSubmission();
        expect(comp.loadingFeedbackSuggestions()).toBe(false);

        suggestions.error(new Error('network error'));
        await pendingRequest;

        expect(errorSpy).not.toHaveBeenCalled();
    });

    it('should discard a feedback-suggestions response that arrives while the next assessment is still loading', async () => {
        const params = new BehaviorSubject<{ submissionId: number }>({ submissionId: 123 });
        TestBed.inject(ActivatedRoute).params = params;
        comp.ngOnInit();
        await flushMicrotasks();

        const suggestionsSubject = new Subject<Feedback[]>();
        vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(suggestionsSubject.asObservable());
        const previousManualResult = comp.manualResult();
        const previousFeedbacks = [...(previousManualResult?.feedbacks ?? [])];
        const loadPromise = comp['loadFeedbackSuggestions']();

        // The tutor navigates to the next submission; the previous one stays loaded until the next one arrives.
        lockAndGetProgrammingSubmissionParticipationStub.mockReturnValue(NEVER);
        params.next({ submissionId: 456 });
        expect(comp.loadingFeedbackSuggestions()).toBe(false);

        suggestionsSubject.next([{ text: 'late suggestion', reference: 'file:src/Test.java_line:1', type: FeedbackType.MANUAL, credits: 1 } as Feedback]);
        suggestionsSubject.complete();
        await loadPromise;

        expect(comp.manualResult()).toBe(previousManualResult);
        expect(previousManualResult?.feedbacks ?? []).toEqual(previousFeedbacks);
        expect(comp.hasAcceptedFeedbackSuggestions()).toBe(false);
        expect(comp.loadingFeedbackSuggestions()).toBe(false);
    });

    it('should keep the save and submit busy state when loading feedback suggestions fails', async () => {
        vi.spyOn(comp['athenaService'], 'getProgrammingFeedbackSuggestions').mockReturnValue(throwError(() => new Error('network error')));
        const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
        comp.submission.set({ id: 42 } as ProgrammingSubmission);
        comp.saveBusy.set(true);
        comp.submitBusy.set(true);

        await comp['loadFeedbackSuggestions']();

        expect(errorSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.programmingAssessment.loadFeedbackSuggestionsFailed');
        expect(comp.saveBusy()).toBe(true);
        expect(comp.submitBusy()).toBe(true);
        expect(comp.loadingFeedbackSuggestions()).toBe(false);
    });

    it('should reset loadingFeedbackSuggestions when a new submission that needs no suggestions arrives while a previous request is still pending', async () => {
        // Simulate submission A's Athena request still being in flight when navigation loads submission B, an
        // already-assessed submission which never starts its own request.
        comp.loadingFeedbackSuggestions.set(true);

        await internals(comp).onSubmissionReceived('123', submission);

        expect(comp.loadingFeedbackSuggestions()).toBe(false);
    });

    it('should render the feedback suggestions banner when submission is set', async () => {
        vi.spyOn(repositoryFileService, 'getFilesWithContent').mockReturnValue(of(templateFileSessionReturn));
        vi.spyOn(repositoryFileService, 'getFile').mockReturnValue(new BehaviorSubject({ fileContent: '' }));

        fixture.detectChanges();
        await flushMicrotasks();
        fixture.changeDetectorRef.detectChanges();

        const banner = fixture.debugElement.query(By.directive(FeedbackSuggestionsBannerComponent));
        expect(banner).not.toBeNull();
    });

    it('should score all feedback for the title bar, capping the automatic tests at the exercise points', () => {
        comp.exercise.set({ maxPoints: 10, bonusPoints: 0 } as ProgrammingExercise);
        comp.automaticFeedback.set([{ type: FeedbackType.AUTOMATIC, credits: 12 } as Feedback]);
        comp.unreferencedFeedback.set([{ type: FeedbackType.MANUAL_UNREFERENCED, credits: -2 } as Feedback]);
        comp.referencedFeedback.set([]);

        expect(comp.assessmentScore()).toEqual({ awarded: 10, deducted: -2, total: 8 });
    });

    it('should keep the private note of the panel beside the build output on the result and mark its tab', () => {
        const result = new Result();
        comp.manualResult.set(result);
        expect(comp.hasTutorNote()).toBe(false);

        comp.onAssessmentNoteChange({ note: 'Check the edge cases again' } as AssessmentNote);

        expect(result.assessmentNote?.note).toBe('Check the edge cases again');
        expect(comp.hasTutorNote()).toBe(true);
    });

    async function renderAssessmentWithRouteParams(params: Record<string, string | number>) {
        TestBed.inject(ActivatedRoute).params = of(params);
        vi.spyOn(repositoryFileService, 'getFilesWithContent').mockReturnValue(of(templateFileSessionReturn));
        vi.spyOn(repositoryFileService, 'getFile').mockReturnValue(new BehaviorSubject({ fileContent: '' }));
        fixture.detectChanges();
        await flushMicrotasks();
        fixture.changeDetectorRef.detectChanges();
    }

    it('should not let a tutor who lost the lock edit the private note', async () => {
        await renderAssessmentWithRouteParams({ courseId: 5, exerciseId: 1, submissionId: 123 });
        const note = () => fixture.debugElement.query(By.directive(AssessmentNoteComponent)).componentInstance as AssessmentNoteComponent;
        expect(note().readOnly()).toBe(false);

        comp.lockLost.set(true);
        fixture.changeDetectorRef.detectChanges();

        expect(note().readOnly()).toBe(true);
    });

    describe('commit history link', () => {
        const commitHistoryButton = () => fixture.debugElement.query(By.css('[data-testid="open-commit-history-button"]'));

        /** A course programming exercise, assessed manually and due in the given number of days, which is what decides whether participants are anonymous. */
        const useProgrammingExerciseDueIn = (days: number, isAtLeastEditor: boolean) => {
            exercise.type = ExerciseType.PROGRAMMING;
            exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
            exercise.dueDate = dayjs().add(days, 'day');
            // the access rights are set by the account service when the participation is loaded, so the role of the user is decided there
            vi.spyOn(accountService, 'setAccessRightsForExercise').mockImplementation((loaded) => {
                loaded.isAtLeastEditor = isAtLeastEditor;
            });
        };

        it('should link a tutor to the commit history of the assessed participation in the course while participants are visible', async () => {
            // a tutor is not an editor, so the "go to repository" button is not available to them
            useProgrammingExerciseDueIn(1, false);
            const createUrlTreeSpy = vi.spyOn(router, 'createUrlTree');

            await renderAssessmentWithRouteParams({ courseId: 5, exerciseId: 1, submissionId: 123 });

            expect(commitHistoryButton()).not.toBeNull();
            expect(commitHistoryButton().nativeElement.getAttribute('target')).toBe('_blank');
            expect(comp.commitHistoryLink()).toEqual(['/course-management', '5', 'programming-exercises', '1', 'repository', 'USER', '1', 'commit-history']);
            expect(createUrlTreeSpy).toHaveBeenCalledWith(
                ['/course-management', '5', 'programming-exercises', '1', 'repository', 'USER', '1', 'commit-history'],
                expect.anything(),
            );
        });

        it('should not offer a tutor the commit history once participants are anonymous, because the server refuses it', async () => {
            useProgrammingExerciseDueIn(-1, false);

            await renderAssessmentWithRouteParams({ courseId: 5, exerciseId: 1, submissionId: 123 });

            expect(comp.commitHistoryLink()).toBeUndefined();
            expect(commitHistoryButton()).toBeNull();
        });

        it('should keep offering an editor the commit history once participants are anonymous', async () => {
            useProgrammingExerciseDueIn(-1, true);

            await renderAssessmentWithRouteParams({ courseId: 5, exerciseId: 1, submissionId: 123 });

            expect(commitHistoryButton()).not.toBeNull();
        });

        it('should link an editor to the commit history of the exam exercise when assessing an exam', async () => {
            // exam participants are always anonymous for a tutor, an editor keeps the access
            useProgrammingExerciseDueIn(-1, true);
            const createUrlTreeSpy = vi.spyOn(router, 'createUrlTree');

            await renderAssessmentWithRouteParams({ courseId: 5, examId: 7, exerciseGroupId: 9, exerciseId: 1, submissionId: 123 });

            expect(commitHistoryButton()).not.toBeNull();
            expect(createUrlTreeSpy).toHaveBeenCalledWith(
                ['/course-management', '5', 'exams', '7', 'exercise-groups', '9', 'programming-exercises', '1', 'repository', 'USER', '1', 'commit-history'],
                expect.anything(),
            );
        });

        it('should not offer the commit history before a participation is loaded', () => {
            expect(comp.commitHistoryLink()).toBeUndefined();
            expect(commitHistoryButton()).toBeNull();
        });
    });

    describe('when assessment is not possible yet', () => {
        // The server rejects opening an assessment while the exam is still running and says when the tutor can come
        // back. The editor is unusable until then, so the container explains that instead of the code editor.
        const notPossibleYetResponse = () =>
            new HttpErrorResponse({
                status: 403,
                error: { errorKey: ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING, params: { date: '2026-08-01T10:00:00Z' } },
            });

        it('should explain when assessment is possible instead of claiming the participation is missing', () => {
            const alertService = TestBed.inject(AlertService);
            const closeAllSpy = vi.spyOn(alertService, 'closeAll');
            const errorSpy = vi.spyOn(alertService, 'error');
            lockAndGetProgrammingSubmissionParticipationStub.mockReturnValue(throwError(() => notPossibleYetResponse()));

            // detectChanges rather than a manual ngOnInit, so that the component initializes exactly once and renders
            fixture.detectChanges();

            expect(comp.assessmentNotPossibleYet()).toEqual({ translationKey: `error.${ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING}`, date: '2026-08-01T10:00:00Z' });
            expect(comp.participationCouldNotBeFetched()).toBe(false);
            expect(debugElement.query(By.css('#assessment-not-possible-yet'))).not.toBeNull();
            // the submission does exist, so the "no unassessed submissions" fallback must not contradict the explanation
            expect(debugElement.query(By.css('[jhiTranslate="artemisApp.programmingAssessment.notFound"]'))).toBeNull();
            expect(debugElement.query(By.css('[jhiTranslate="artemisApp.editor.errors.participationNotFound"]'))).toBeNull();
            // the panel explains this permanently, so the interceptor's toast is closed and no second one is added
            expect(closeAllSpy).toHaveBeenCalledOnce();
            expect(errorSpy).not.toHaveBeenCalled();
        });

        it('should clear the reason when a submission is loaded into the reused component', async () => {
            const params = new BehaviorSubject<{ submissionId: number }>({ submissionId: 123 });
            TestBed.inject(ActivatedRoute).params = params;
            lockAndGetProgrammingSubmissionParticipationStub.mockReturnValue(throwError(() => notPossibleYetResponse()));

            comp.ngOnInit();
            expect(comp.assessmentNotPossibleYet()).toBeDefined();

            // The exam ends and the tutor opens the next submission: Angular reuses this component instance and only
            // re-emits the route params, so the previous reason has to be cleared or it would hide the loaded editor.
            lockAndGetProgrammingSubmissionParticipationStub.mockReturnValue(scheduled([submission], asapScheduler));
            params.next({ submissionId: 456 });
            await flushMicrotasks();

            expect(comp.assessmentNotPossibleYet()).toBeUndefined();
            expect(comp.submission()).toEqual(submission);
        });
    });

    describe('when the locked submission has no result', () => {
        // The server answers with an empty result list when the submission holds no result for the requested correction round.
        // Reading the result used to throw halfway through the initialisation and left the notes box beside an empty page.
        it('should explain it instead of showing a half-initialised page', async () => {
            const findExerciseSpy = vi.spyOn(programmingExerciseService, 'findWithTemplateAndSolutionParticipation');
            const submissionWithoutResult = { ...submission, results: [] } as ProgrammingSubmission;
            lockAndGetProgrammingSubmissionParticipationStub.mockReturnValue(scheduled([submissionWithoutResult], asapScheduler));

            fixture.detectChanges();
            await flushMicrotasks();
            fixture.detectChanges();

            expect(comp.resultNotFound()).toBe(true);
            expect(comp.submission()).toBeUndefined();
            expect(comp.loadingParticipation()).toBe(false);
            expect(debugElement.query(By.css('[data-testid="assessment-result-not-found"]'))).not.toBeNull();
            // nothing can be saved or submitted without a result, so neither the notes nor the header with its buttons are shown
            expect(debugElement.query(By.css('jhi-assessment-layout'))).toBeNull();
            expect(debugElement.query(By.css('jhi-assessment-note'))).toBeNull();
            expect(debugElement.query(By.css('[jhiTranslate="artemisApp.programmingAssessment.notFound"]'))).toBeNull();
            expect(findExerciseSpy).not.toHaveBeenCalled();
        });
    });
    it.each([true, false])('shows the failed participation state with lock limit=%s', (locked) => {
        const alert = vi.spyOn(TestBed.inject(AlertService), 'error');
        lockAndGetProgrammingSubmissionParticipationStub.mockReturnValue(
            throwError(() => new HttpErrorResponse({ status: 403, error: locked ? { errorKey: 'lockedSubmissionsLimitReached' } : { detail: 'Participation unavailable' } })),
        );
        fixture.detectChanges();
        expect(comp.loadingInitialSubmission()).toBe(false);
        expect(comp.participationCouldNotBeFetched()).toBe(true);
        expect(comp.lockLimitReached()).toBe(locked);
        if (locked) expect(alert).not.toHaveBeenCalled();
        else expect(alert).toHaveBeenCalledWith('Participation unavailable');
    });

    it('prompts before unloading a submission with unsaved feedback', () => {
        comp.submission.set(submission);
        comp.hasPendingChanges = true;
        const event = new Event('beforeunload', { cancelable: true });
        comp.handleBeforeUnload(event as BeforeUnloadEvent);
        expect(event.defaultPrevented).toBe(true);
        comp.hasPendingChanges = false;
        const clean = new Event('beforeunload', { cancelable: true });
        comp.handleBeforeUnload(clean as BeforeUnloadEvent);
        expect(clean.defaultPrevented).toBe(false);
    });
});

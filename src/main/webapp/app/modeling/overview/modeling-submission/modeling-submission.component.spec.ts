import { ModelingAssessmentService } from 'app/modeling/manage/assess/modeling-assessment.service';
import { Component, EventEmitter, input, output } from '@angular/core';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ChangeDetectorRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Params, RouterModule } from '@angular/router';
import { type CollaborationUser, UMLModel } from '@tumaet/apollon';
import { UMLDiagramType } from '@tumaet/apollon/model';
import { TranslateService } from '@ngx-translate/core';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { ComplaintService } from 'app/assessment/shared/services/complaint.service';
import { AccountService } from 'app/core/auth/account.service';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { RatingComponent } from 'app/exercise/rating/rating.component';
import { ResultService } from 'app/exercise/result/result.service';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { TeamSubmissionSyncComponent } from 'app/exercise/team-submission-sync/team-submission-sync.component';
import { ModelingAssessmentComponent } from 'app/modeling/manage/assess/modeling-assessment.component';
import { routes } from 'app/modeling/overview/modeling-participation.route';
import { ModelingSubmissionComponent } from 'app/modeling/overview/modeling-submission/modeling-submission.component';
import { ModelingSubmissionService } from 'app/modeling/overview/modeling-submission/modeling-submission.service';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { ModelingEditorComponent } from 'app/modeling/shared/modeling-editor/modeling-editor.component';
import { UnifiedFeedbackComponent } from 'app/shared/components/unified-feedback/unified-feedback.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisTimeAgoPipe } from 'app/foundation/pipes/artemis-time-ago.pipe';
import { ResizeableContainerComponent } from 'app/shared-ui/resizeable-container/resizeable-container.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import dayjs from 'dayjs/esm';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { BehaviorSubject, Subject, filter, of, throwError } from 'rxjs';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { captureException } from 'app/core/error-reporting/capture-exception';
import { User } from 'app/account/user/user.model';
import { MockComplaintService } from 'test/helpers/mocks/service/mock-complaint.service';
import { MockParticipationWebsocketService } from 'test/helpers/mocks/service/mock-participation-websocket.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';

@Component({
    selector: 'jhi-modeling-editor',
    template: '',
})
class StubModelingEditorComponent {
    umlModel = input<UMLModel>();
    diagramType = input<UMLDiagramType>();
    readOnly = input<boolean>(false);
    tile = input(false);
    showHelpButton = input<boolean>(true);
    withExplanation = input<boolean>(false);
    problemStatement = input<string>();
    collaborationEnabled = input(false);
    collaborationUser = input<CollaborationUser | undefined>(undefined);
    savedStatus = input<{ isChanged?: boolean; isSaving?: boolean }>();

    savedStatusOutput = output<boolean>();
    onModelChanged = output<UMLModel>();
    onModelPatch = output<unknown[]>();

    apollonEditor = { nextRender: Promise.resolve() };
    isApollonEditorMounted = false;

    getCurrentModel(): UMLModel {
        return { elements: {}, relationships: {}, version: '3.0.0' } as unknown as UMLModel;
    }

    importPatch = vi.fn();
}

vi.mock('app/core/error-reporting/capture-exception', async (importOriginal) => ({
    ...(await importOriginal<typeof import('app/core/error-reporting/capture-exception')>()),
    captureException: vi.fn(),
}));

describe('ModelingSubmissionComponent', () => {
    let comp: ModelingSubmissionComponent;
    let fixture: ComponentFixture<ModelingSubmissionComponent>;
    let service: ModelingSubmissionService;
    let alertService: AlertService;

    const route = { params: of({ courseId: 5, exerciseId: 22, participationId: 123 }) } as any as ActivatedRoute;
    const participation = new StudentParticipation();
    participation.exercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
    participation.id = 1;
    const submission = <ModelingSubmission>(<unknown>{ id: 20, submitted: true, participation });

    const validMockModel = JSON.stringify({
        version: '3.0.0',
        type: 'ClassDiagram',
        size: { width: 100, height: 100 },
        interactive: { elements: {}, relationships: {} },
        elements: { element1: { id: 'element1', type: 'Class', name: 'TestClass', bounds: { x: 0, y: 0, width: 100, height: 100 } } },
        relationships: {},
        assessments: {},
    });

    const originalConsoleError = console.error;

    let mockModelingEditor: Partial<ModelingEditorComponent>;

    function createModelingSubmissionComponent(routeOverride?: Pick<ActivatedRoute, 'params'>) {
        if (routeOverride) {
            TestBed.overrideProvider(ActivatedRoute, { useValue: routeOverride });
        }

        TestBed.overrideComponent(ModelingSubmissionComponent, {
            remove: {
                imports: [ModelingEditorComponent, RatingComponent],
            },
            add: {
                imports: [StubModelingEditorComponent, MockComponent(RatingComponent)],
            },
        });

        fixture = TestBed.createComponent(ModelingSubmissionComponent);
        comp = fixture.componentInstance;
        service = TestBed.inject(ModelingSubmissionService);
        alertService = TestBed.inject(AlertService);

        mockModelingEditor = {
            getCurrentModel: vi.fn().mockReturnValue({
                elements: { element1: { id: 'element1', type: 'Class' } },
                relationships: {},
                version: '3.0.0',
                type: 'ClassDiagram',
                size: { width: 0, height: 0 },
                interactive: { elements: {}, relationships: {} },
                assessments: {},
            } as unknown as UMLModel),
            isApollonEditorMounted: false,
            onModelPatch: new EventEmitter() as any,
            importPatch: vi.fn(),
        };

        vi.spyOn(comp, 'modelingEditor').mockReturnValue(mockModelingEditor as ModelingEditorComponent);
    }

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [
                RouterModule.forRoot([routes[0]]),
                ModelingSubmissionComponent,
                StubModelingEditorComponent,
                MockDirective(MarkdownDirective),
                MockPipe(ArtemisTranslatePipe),
                MockPipe(ArtemisTimeAgoPipe),
                MockComponent(ResizeableContainerComponent),
                MockComponent(TeamSubmissionSyncComponent),
                MockComponent(ModelingAssessmentComponent),
                MockComponent(UnifiedFeedbackComponent),
                MockComponent(RatingComponent),
            ],
            providers: [
                MockProvider(ChangeDetectorRef),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ComplaintService, useClass: MockComplaintService },
                LocalStorageService,
                SessionStorageService,
                { provide: ActivatedRoute, useValue: route },
                { provide: ParticipationWebsocketService, useClass: MockParticipationWebsocketService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                ResultService,
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: AccountService,
                    useClass: MockAccountService,
                },
            ],
        });
        console.error = vi.fn();
    });

    afterEach(() => {
        vi.restoreAllMocks();
        console.error = originalConsoleError;

        submission.submitted = true;
        submission.model = undefined;
        submission.participation!.initializationDate = undefined;
        (<StudentParticipation>submission.participation).exercise!.dueDate = undefined;
        (<StudentParticipation>submission.participation).exercise!.exerciseGroup = undefined;

        if (comp) {
            comp.ngOnDestroy();
        }
        TestBed.resetTestingModule();
    });

    it('should initialize without submissionId (Standard Mode)', () => {
        createModelingSubmissionComponent();

        const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
        modelingExercise.teamMode = false;
        const participation = new StudentParticipation();
        participation.exercise = modelingExercise;
        participation.id = 1;
        const submission = new ModelingSubmission();
        submission.id = 20;
        submission.submitted = true;
        submission.participation = participation;

        const getLatestSubmissionSpy = vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(submission));
        const getSubmissionsWithResultsSpy = vi.spyOn(service, 'getSubmissionsWithResultsForParticipation');

        comp.ngOnInit();

        expect(comp.isFeedbackView()).toBe(false);
        expect(getLatestSubmissionSpy).toHaveBeenCalledOnce();
        expect(getSubmissionsWithResultsSpy).not.toHaveBeenCalled();
        expect(comp.submission()).toEqual(submission);
        expect(comp.modelingExercise()).toEqual(modelingExercise);
        expect(comp.participation()).toEqual(participation);
    });

    it('should not treat a participation without owner information as owned by the current user', () => {
        createModelingSubmissionComponent();
        const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
        const participation = new StudentParticipation();
        participation.exercise = modelingExercise;
        participation.id = 1;
        const submission = new ModelingSubmission();
        submission.id = 20;
        submission.submitted = true;
        submission.participation = participation;
        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(submission));
        const isOwnerSpy = vi.spyOn(TestBed.inject(AccountService), 'isOwnerOfParticipation');

        comp.ngOnInit();

        expect(isOwnerSpy).not.toHaveBeenCalled();
        expect(comp.isOwnerOfParticipation()).toBe(false);
    });

    it.each([
        { teamMode: false, testRun: false, expected: false },
        { teamMode: false, testRun: true, expected: false },
        { teamMode: true, testRun: false, expected: true },
        { teamMode: true, testRun: true, expected: false },
    ])('should enable team collaboration only for the graded participation of a team exercise (%o)', ({ teamMode, testRun, expected }) => {
        createModelingSubmissionComponent();

        const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
        modelingExercise.teamMode = teamMode;
        const participation = new StudentParticipation();
        participation.testRun = testRun;
        comp.modelingExercise.set(modelingExercise);
        comp.participation.set(participation);

        expect(comp.teamCollaborationEnabled()).toBe(expected);
    });

    describe('team exercise', () => {
        type TeamModeInternals = { setAutoSaveTimer: () => void; setupSubmissionStreamForTeam: () => void };

        /** Opens the editor for a participation of a team exercise, as the route does, with the timers of both modes stubbed out. */
        const openTeamExercise = async (testRun: boolean, dueDate: dayjs.Dayjs) => {
            createModelingSubmissionComponent();
            const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
            modelingExercise.id = 22;
            modelingExercise.teamMode = true;
            modelingExercise.dueDate = dueDate;
            const teamParticipation = new StudentParticipation();
            teamParticipation.id = 1;
            teamParticipation.testRun = testRun;
            teamParticipation.exercise = modelingExercise;
            teamParticipation.initializationDate = dayjs().subtract(2, 'days');
            const teamSubmission = new ModelingSubmission();
            teamSubmission.id = 20;
            teamSubmission.submitted = false;
            teamSubmission.model = validMockModel;
            teamSubmission.participation = teamParticipation;
            vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(teamSubmission));
            const internals = comp as unknown as TeamModeInternals;
            const autoSave = vi.spyOn(internals, 'setAutoSaveTimer').mockImplementation(() => {});
            const teamStream = vi.spyOn(internals, 'setupSubmissionStreamForTeam').mockImplementation(() => {});

            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
            return { autoSave, teamStream };
        };

        const editorOf = () => fixture.debugElement.query(By.directive(StubModelingEditorComponent)).componentInstance as StubModelingEditorComponent;

        it('should synchronize the graded participation with the team', async () => {
            const { autoSave, teamStream } = await openTeamExercise(false, dayjs().add(1, 'day'));

            expect(comp.teamCollaborationEnabled()).toBe(true);
            expect(teamStream).toHaveBeenCalledOnce();
            expect(autoSave).not.toHaveBeenCalled();
            expect(fixture.debugElement.query(By.directive(TeamSubmissionSyncComponent))).not.toBeNull();
            // the team edits one shared diagram, which has no saved status of its own
            expect(editorOf().collaborationEnabled()).toBe(true);
            expect(editorOf().savedStatus()).toBeUndefined();
        });

        it('should edit the practice participation alone and save it by itself', async () => {
            const { autoSave, teamStream } = await openTeamExercise(true, dayjs().subtract(1, 'day'));

            expect(comp.teamCollaborationEnabled()).toBe(false);
            expect(autoSave).toHaveBeenCalledOnce();
            expect(teamStream).not.toHaveBeenCalled();
            expect(fixture.debugElement.query(By.directive(TeamSubmissionSyncComponent))).toBeNull();
            expect(editorOf().collaborationEnabled()).toBe(false);
            expect(editorOf().savedStatus()).toEqual({ isChanged: false, isSaving: false });
        });

        it.each([
            { testRun: false, dueDate: () => dayjs().add(1, 'day'), emits: true },
            { testRun: true, dueDate: () => dayjs().subtract(1, 'day'), emits: false },
        ])('should forward a model patch to the team only for the graded participation (practice: $testRun)', async ({ testRun, dueDate, emits }) => {
            await openTeamExercise(testRun, dueDate());
            const patches: unknown[] = [];
            const patchSubscription = comp['submissionPatchObservable'].subscribe((patch) => patches.push(patch));

            comp.onModelPatch('[{"op":"add"}]');
            patchSubscription.unsubscribe();

            expect(patches).toHaveLength(emits ? 1 : 0);
        });

        it('should refresh the editor from the saved submission only when the diagram is not shared with the team', async () => {
            await openTeamExercise(true, dayjs().subtract(1, 'day'));
            const staleModel = { version: '3.0.0', elements: {}, relationships: {} } as unknown as UMLModel;
            comp.umlModel.set(staleModel);

            comp['refreshNonCollaborativeEditorFromSavedSubmission']();

            // the saved diagram of the practice participation is imported again, replacing what the editor showed
            expect(comp.umlModel()).toBeDefined();
            expect(comp.umlModel()).not.toBe(staleModel);
        });

        it('should keep the live diagram of the team when the saved submission is shown again', async () => {
            await openTeamExercise(false, dayjs().add(1, 'day'));
            const liveModel = { version: '3.0.0', elements: {}, relationships: {} } as unknown as UMLModel;
            comp.umlModel.set(liveModel);

            comp['refreshNonCollaborativeEditorFromSavedSubmission']();

            // importing the saved snapshot of the team could discard newer edits in the shared document
            expect(comp.umlModel()).toBe(liveModel);
        });

        it('should not collaborate before the participation is loaded', () => {
            createModelingSubmissionComponent();

            expect(comp.teamCollaborationEnabled()).toBe(false);
        });
    });

    it('should initialize with submissionId (Feedback View Mode)', () => {
        const route = {
            params: of({ courseId: 5, exerciseId: 22, participationId: 1, submissionId: 20 }),
        } as any as ActivatedRoute;

        createModelingSubmissionComponent(route);

        const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
        modelingExercise.dueDate = dayjs().add(1, 'days');
        modelingExercise.maxPoints = 20;
        modelingExercise.teamMode = false;
        const participation = new StudentParticipation();
        participation.exercise = modelingExercise;
        participation.id = 1;
        const submission = new ModelingSubmission();
        submission.id = 20;
        submission.submitted = true;
        submission.participation = participation;
        const result = {
            id: 1,
            completionDate: dayjs(),
            assessmentType: AssessmentType.AUTOMATIC_ATHENA,
            successful: true,
            score: 10,
        } as Result;
        submission.results = [result];
        submission.latestResult = result;

        const getSubmissionsWithResultsSpy = vi.spyOn(service, 'getSubmissionsWithResultsForParticipation').mockReturnValue(of([submission]));
        const getLatestSubmissionSpy = vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(submission));

        comp.ngOnInit();

        expect(comp.isFeedbackView()).toBe(true);
        expect(comp.submissionId).toBe(20);
        expect(getSubmissionsWithResultsSpy).toHaveBeenCalledOnce();
        expect(getLatestSubmissionSpy).toHaveBeenCalledOnce();
        expect(comp.sortedSubmissionHistory()).toEqual([submission]);
        expect(comp.sortedResultHistory()).toEqual([result]);
        expect(comp.submission()).toEqual(submission);
    });

    it.each([
        { assessmentType: AssessmentType.AUTOMATIC_ATHENA, offered: true },
        { assessmentType: AssessmentType.MANUAL, offered: false },
    ])('should offer the rating of a $assessmentType result in a course next to the feedback: $offered', ({ assessmentType, offered }) => {
        createModelingSubmissionComponent({ params: of({ courseId: 5, exerciseId: 22, participationId: 1, submissionId: 20, resultId: 99 }) } as any as ActivatedRoute);
        const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
        const participation = new StudentParticipation();
        participation.exercise = modelingExercise;
        participation.id = 1;
        const submission = new ModelingSubmission();
        submission.id = 20;
        submission.submitted = true;
        submission.participation = participation;
        const feedback = { id: 1, type: FeedbackType.MANUAL_UNREFERENCED, detailText: 'Add a multiplicity.', credits: 1 } as Feedback;
        submission.results = [{ id: 99, completionDate: dayjs(), assessmentType, successful: true, feedbacks: [feedback] } as Result];
        vi.spyOn(service, 'getSubmissionsWithResultsForParticipation').mockReturnValue(of([submission]));
        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(submission));

        fixture.detectChanges();

        expect(comp.result()?.id).toBe(99);
        expect(fixture.nativeElement.querySelector('jhi-modeling-assessment')).not.toBeNull();
        // Through the component tree, since Apollon moves the visible side panel into its own rail
        const rating = fixture.debugElement.query(By.css('jhi-rating'))?.nativeElement as HTMLElement | undefined;
        expect(!!rating).toBe(offered);
        // The general feedback has its own panel, so the rating alone has to keep the side panel visible
        expect(rating?.closest('[hidden]') ?? null).toBeNull();
    });

    it('should initialize with submissionId and resultId (Feedback View with specific result)', () => {
        const route = {
            params: of({ courseId: 5, exerciseId: 22, participationId: 1, submissionId: 20, resultId: 99 }),
        } as any as ActivatedRoute;

        createModelingSubmissionComponent(route);

        const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
        modelingExercise.dueDate = dayjs().add(1, 'days');
        modelingExercise.maxPoints = 20;
        modelingExercise.teamMode = false;
        const participation = new StudentParticipation();
        participation.exercise = modelingExercise;
        participation.id = 1;
        const submission = new ModelingSubmission();
        submission.id = 20;
        submission.submitted = true;
        submission.participation = participation;

        const manualResult = {
            id: 99,
            completionDate: dayjs().subtract(1, 'hour'),
            assessmentType: AssessmentType.MANUAL,
            successful: true,
            score: 85,
        } as Result;

        const athenaResult = {
            id: 100,
            completionDate: dayjs(),
            assessmentType: AssessmentType.AUTOMATIC_ATHENA,
            successful: true,
            score: 75,
        } as Result;

        submission.results = [manualResult, athenaResult];
        submission.latestResult = athenaResult;

        vi.spyOn(service, 'getSubmissionsWithResultsForParticipation').mockReturnValue(of([submission]));
        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(submission));

        comp.ngOnInit();

        expect(comp.isFeedbackView()).toBe(true);
        expect(comp.submissionId).toBe(20);
        expect(comp.resultId).toBe(99);
        expect(comp.submission()?.results).toHaveLength(2);
        expect(comp.result()?.id).toBe(99);
        expect(comp.result()?.assessmentType).toBe(AssessmentType.MANUAL);
        // The exercise details ask for the rating of this assessment
        expect(comp.displayedResult()?.id).toBe(99);
    });

    it('should show an older result by id after the real service conversion of a newest-first response', () => {
        const route = {
            params: of({ courseId: 5, exerciseId: 22, participationId: 1, submissionId: 20, resultId: 24 }),
        } as any as ActivatedRoute;

        createModelingSubmissionComponent(route);

        const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
        modelingExercise.dueDate = dayjs().subtract(2, 'days');
        modelingExercise.assessmentDueDate = dayjs().subtract(1, 'days');
        modelingExercise.maxPoints = 20;
        modelingExercise.teamMode = false;
        const participation = new StudentParticipation();
        participation.exercise = modelingExercise;
        participation.id = 1;

        // The history endpoint lists results newest first, so the older result is the last element.
        const olderFeedback = { id: 2, text: 'older', credits: 5, type: FeedbackType.MANUAL } as Feedback;
        const newerResult = { id: 25, completionDate: dayjs().subtract(1, 'hour'), assessmentType: AssessmentType.MANUAL, score: 90, feedbacks: [] } as Result;
        const olderResult = { id: 24, completionDate: dayjs().subtract(2, 'hours'), assessmentType: AssessmentType.MANUAL, score: 50, feedbacks: [olderFeedback] } as Result;
        const serverSubmission = { id: 20, submitted: true, participation, results: [newerResult, olderResult] } as ModelingSubmission;

        const liveResults = new BehaviorSubject<Result | undefined>(undefined);
        vi.spyOn(TestBed.inject(ParticipationWebsocketService), 'subscribeForLatestResultOfParticipation').mockReturnValue(liveResults);

        // Answer the HTTP requests, not the service, so the real ModelingSubmissionService conversion runs on the server payload.
        const httpMock = TestBed.inject(HttpTestingController);
        comp.ngOnInit();
        httpMock.expectOne({ method: 'GET', url: 'api/modeling/participations/1/submissions-with-results' }).flush([serverSubmission]);
        httpMock.expectOne({ method: 'GET', url: 'api/modeling/participations/1/latest-modeling-submission' }).flush(serverSubmission);

        expect(comp.submission()?.results?.map((result) => result.id)).toEqual([25, 24]);
        expect(comp.result()?.id).toBe(24);
        expect(comp.assessmentResult()?.feedbacks).toEqual([olderFeedback]);

        liveResults.next(newerResult);
        expect(comp.displayedResult()?.id).toBe(24);
        expect(comp.assessmentResult()?.feedbacks).toEqual([olderFeedback]);
    });

    describe('Athena request state after HTTP reload', () => {
        function serverSubmissionWithAthenaRequest(successful: false | undefined, includeManualResult = true) {
            const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
            modelingExercise.assessmentDueDate = dayjs().subtract(1, 'day');
            modelingExercise.maxPoints = 10;
            modelingExercise.teamMode = false;
            const participation = new StudentParticipation();
            participation.id = 1;
            participation.exercise = modelingExercise;

            const feedback = { id: 1, detailText: 'Released manual feedback', credits: 5, type: FeedbackType.MANUAL_UNREFERENCED } as Feedback;
            const manualResult = {
                id: 99,
                assessmentType: AssessmentType.MANUAL,
                completionDate: dayjs().subtract(1, 'hour'),
                successful: true,
                score: 50,
                feedbacks: [feedback],
            } as Result;
            const athenaRequest = {
                id: 100,
                assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                completionDate: successful === false ? dayjs() : dayjs().add(5, 'minutes'),
                successful,
                feedbacks: [],
            } as Result;
            const serverSubmission = {
                id: 20,
                submitted: true,
                model: validMockModel,
                participation,
                results: includeManualResult ? [athenaRequest, manualResult] : [athenaRequest],
            } as ModelingSubmission;

            // Flush a JSON payload with wire-format dates through the real submission service conversion.
            return JSON.parse(JSON.stringify(serverSubmission));
        }

        it.each([
            { state: 'pending', successful: undefined, mode: 'standard', submissionId: undefined },
            { state: 'failed', successful: false, mode: 'standard', submissionId: undefined },
            { state: 'pending', successful: undefined, mode: 'submission-only feedback', submissionId: 20 },
            { state: 'failed', successful: false, mode: 'submission-only feedback', submissionId: 20 },
        ] as const)('should preserve released manual feedback after HTTP reload with a $state Athena request in $mode mode', ({ successful, submissionId }) => {
            createModelingSubmissionComponent({ params: of({ courseId: 5, exerciseId: 22, participationId: 1, submissionId }) });
            const serverSubmission = serverSubmissionWithAthenaRequest(successful);
            const httpMock = TestBed.inject(HttpTestingController);

            comp.ngOnInit();
            if (submissionId) {
                httpMock.expectOne({ method: 'GET', url: 'api/modeling/participations/1/submissions-with-results' }).flush([serverSubmission]);
            }
            httpMock.expectOne({ method: 'GET', url: 'api/modeling/participations/1/latest-modeling-submission' }).flush(serverSubmission);

            expect(comp.result()?.id).toBe(99);
            expect(comp.result()?.assessmentType).toBe(AssessmentType.MANUAL);
            expect(comp.assessmentResult()?.id).toBe(99);
            expect(comp.assessmentResult()?.score).toBe(50);
            expect(comp.assessmentResult()?.feedbacks).toEqual(serverSubmission.results[1].feedbacks);
            expect(comp.unreferencedFeedback()).toEqual(serverSubmission.results[1].feedbacks);

            // The header and quota guards still need the newest request, including its pending lease.
            for (const loadedSubmission of [comp.submission(), comp.participation().submissions![0]]) {
                expect(loadedSubmission.results?.map((result) => result.id)).toEqual([100, 99]);
                const request = loadedSubmission.results?.find((result) => result.id === 100);
                expect(request?.assessmentType).toBe(AssessmentType.AUTOMATIC_ATHENA);
                expect(request?.successful).toBe(successful);
                expect(request?.score).toBeUndefined();
                expect(request?.feedbacks).toEqual([]);
                expect(dayjs(request?.completionDate).valueOf()).toBe(dayjs(serverSubmission.results[0].completionDate).valueOf());
            }
            if (submissionId) {
                expect(comp.sortedSubmissionHistory()[0].results?.map((result) => result.id)).toEqual([100, 99]);
                expect(comp.sortedResultHistory().map((result) => result.id)).toEqual([99]);
            }
            httpMock.verify();
        });

        it('should leave assessment empty after HTTP reload with only a pending Athena request', () => {
            createModelingSubmissionComponent({ params: of({ courseId: 5, exerciseId: 22, participationId: 1 }) });
            const serverSubmission = serverSubmissionWithAthenaRequest(undefined, false);
            const httpMock = TestBed.inject(HttpTestingController);

            comp.ngOnInit();
            httpMock.expectOne({ method: 'GET', url: 'api/modeling/participations/1/latest-modeling-submission' }).flush(serverSubmission);

            expect(comp.result()).toBeUndefined();
            expect(comp.assessmentResult()).toBeUndefined();
            expect(comp.unreferencedFeedback()).toBeUndefined();
            expect(comp['hasAssessmentToShow']()).toBe(false);
            for (const loadedSubmission of [comp.submission(), comp.participation().submissions![0]]) {
                expect(loadedSubmission.results).toHaveLength(1);
                expect(loadedSubmission.results?.[0].id).toBe(100);
                expect(loadedSubmission.results?.[0].successful).toBeUndefined();
                expect(dayjs(loadedSubmission.results?.[0].completionDate).isAfter(dayjs())).toBe(true);
            }
            httpMock.verify();
        });
    });

    it('should get inactive as soon as the due date passes the current date', async () => {
        createModelingSubmissionComponent();

        (<StudentParticipation>submission.participation).exercise!.dueDate = dayjs().add(1, 'days');
        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(submission));

        fixture.detectChanges();
        await fixture.whenStable();
        comp.participation().initializationDate = dayjs();

        expect(comp.isActive).toBe(true);

        comp.modelingExercise().dueDate = dayjs().subtract(1, 'days');

        fixture.changeDetectorRef.detectChanges();
        expect(comp.isActive).toBe(false);
    });

    it('should catch error on 403 error status', () => {
        createModelingSubmissionComponent();

        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(throwError(() => ({ status: 403 })));
        const alertServiceSpy = vi.spyOn(alertService, 'error');
        fixture.detectChanges();

        expect(alertServiceSpy).toHaveBeenCalledOnce();
    });

    describe('loading state for a page that waits for the content', () => {
        // The exam summary waits for aria-busy to turn false before it prints, so the attribute has to follow the loading of the submission.
        it('is busy until the submission has loaded', () => {
            createModelingSubmissionComponent();
            const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
            const participation = new StudentParticipation();
            participation.exercise = modelingExercise;
            participation.id = 1;
            const submission = new ModelingSubmission();
            submission.id = 20;
            submission.submitted = true;
            submission.participation = participation;
            const response = new BehaviorSubject<ModelingSubmission | undefined>(undefined);
            vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(response.pipe(filter((value): value is ModelingSubmission => !!value)));

            fixture.detectChanges();
            expect(fixture.nativeElement.getAttribute('aria-busy')).toBe('true');

            response.next(submission);
            fixture.detectChanges();

            expect(comp.isLoading()).toBe(false);
            expect(fixture.nativeElement.getAttribute('aria-busy')).toBe('false');
        });

        it('is busy again when the route changes and the component loads the next submission', () => {
            const params = new BehaviorSubject<Params>({ courseId: 5, exerciseId: 22, participationId: 1 });
            createModelingSubmissionComponent({ params });
            const modelingExercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
            const participation = new StudentParticipation();
            participation.exercise = modelingExercise;
            participation.id = 1;
            const firstSubmission = new ModelingSubmission();
            firstSubmission.id = 20;
            firstSubmission.submitted = true;
            firstSubmission.participation = participation;
            const nextResponse = new BehaviorSubject<ModelingSubmission | undefined>(undefined);
            vi.spyOn(service, 'getLatestSubmissionForModelingEditor')
                .mockReturnValueOnce(of(firstSubmission))
                .mockReturnValue(nextResponse.pipe(filter((value): value is ModelingSubmission => !!value)));

            fixture.detectChanges();
            expect(comp.isLoading()).toBe(false);

            // Another participation is opened in the same component, and its submission is still on its way
            params.next({ courseId: 5, exerciseId: 22, participationId: 2 });
            fixture.detectChanges();
            expect(comp.isLoading()).toBe(true);
            expect(fixture.nativeElement.getAttribute('aria-busy')).toBe('true');

            nextResponse.next(firstSubmission);
            fixture.detectChanges();
            expect(comp.isLoading()).toBe(false);
        });

        it('is no longer busy when the submission cannot be loaded', () => {
            createModelingSubmissionComponent();
            vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(throwError(() => ({ status: 500 })));

            fixture.detectChanges();

            expect(comp.isLoading()).toBe(false);
            expect(fixture.nativeElement.getAttribute('aria-busy')).toBe('false');
        });

        it('is no longer busy when the request fails inside the stream', () => {
            createModelingSubmissionComponent({ params: throwError(() => new Error('route failed')) });

            fixture.detectChanges();

            expect(comp.isLoading()).toBe(false);
        });
    });

    it('should set correct properties on modeling exercise update when saving', async () => {
        createModelingSubmissionComponent();

        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(submission));
        fixture.detectChanges();
        await fixture.whenStable();

        const updateStub = vi.spyOn(service, 'update').mockReturnValue(of(new HttpResponse({ body: submission })));
        comp.saveDiagram();
        expect(updateStub).toHaveBeenCalledOnce();
        expect(comp.submission()).toEqual(submission);
    });

    it('should set correct properties on modeling exercise create when saving', () => {
        createModelingSubmissionComponent();

        fixture.detectChanges();

        const createStub = vi.spyOn(service, 'create').mockReturnValue(of(new HttpResponse({ body: submission })));
        comp.modelingExercise.set(new ModelingExercise(UMLDiagramType.DeploymentDiagram, undefined, undefined));
        comp.modelingExercise().id = 1;
        comp.saveDiagram();
        expect(createStub).toHaveBeenCalledOnce();
        expect(comp.submission()).toEqual(submission);
    });

    it('should set correct properties on modeling exercise create when submitting', () => {
        createModelingSubmissionComponent();

        fixture.detectChanges();

        comp.submission.set(<ModelingSubmission>(<unknown>{
            model: validMockModel,
            submitted: true,
            participation,
        }));
        const createStub = vi.spyOn(service, 'create').mockReturnValue(of(new HttpResponse({ body: submission })));
        comp.modelingExercise.set(new ModelingExercise(UMLDiagramType.DeploymentDiagram, undefined, undefined));
        comp.modelingExercise().id = 1;
        comp.submitExercise();
        expect(createStub).toHaveBeenCalledOnce();
        expect(comp.submission()).toEqual(submission);
    });

    it('should catch error on submit', () => {
        createModelingSubmissionComponent();

        const modelSubmission = <ModelingSubmission>(<unknown>{
            model: validMockModel,
            submitted: true,
            participation,
        });
        comp.submission.set(modelSubmission);
        vi.spyOn(service, 'create').mockReturnValue(throwError(() => ({ status: 500 })));
        const alertServiceSpy = vi.spyOn(alertService, 'error');
        comp.modelingExercise.set(new ModelingExercise(UMLDiagramType.DeploymentDiagram, undefined, undefined));
        comp.modelingExercise().id = 1;
        comp.submitExercise();
        expect(alertServiceSpy).toHaveBeenCalledOnce();
        expect(comp.submission()).toBe(modelSubmission);
    });

    it.each([
        { state: 'pending', successful: undefined, completionDate: () => dayjs().add(5, 'minutes') },
        { state: 'failed', successful: false, completionDate: () => dayjs() },
    ])('should preserve displayed feedback for a $state Athena assessment with a completion timestamp', async ({ successful, completionDate }) => {
        createModelingSubmissionComponent();

        const participationWebSocketService = TestBed.inject(ParticipationWebsocketService);
        const errorAlertSpy = vi.spyOn(alertService, 'error');
        const successAlertSpy = vi.spyOn(alertService, 'success');
        const infoAlertSpy = vi.spyOn(alertService, 'info');

        const previousFeedback = new Feedback();
        previousFeedback.id = 1;
        previousFeedback.detailText = 'Keep this assessment visible';
        previousFeedback.credits = 5;
        previousFeedback.type = FeedbackType.MANUAL_UNREFERENCED;

        const manualResult = new Result();
        manualResult.id = 99;
        manualResult.score = 50.0;
        manualResult.assessmentType = AssessmentType.MANUAL;
        manualResult.completionDate = dayjs().subtract(1, 'hour');
        manualResult.feedbacks = [previousFeedback];

        const displayedSubmission = new ModelingSubmission();
        displayedSubmission.id = 20;
        displayedSubmission.submitted = true;
        displayedSubmission.participation = participation;
        displayedSubmission.model = validMockModel;
        displayedSubmission.results = [manualResult];
        displayedSubmission.latestResult = manualResult;
        manualResult.submission = displayedSubmission;

        const athenaResult = new Result();
        athenaResult.id = 100;
        athenaResult.assessmentType = AssessmentType.AUTOMATIC_ATHENA;
        athenaResult.submission = displayedSubmission;
        // Pending requests persist the lease expiry here; failures also have a completion timestamp.
        athenaResult.completionDate = completionDate();
        athenaResult.successful = successful;
        athenaResult.feedbacks = [];

        const resultSubject = new BehaviorSubject<Result | undefined>(manualResult);
        vi.spyOn(participationWebSocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(resultSubject);

        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(displayedSubmission));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(comp.result()).toBe(manualResult);
        expect(comp.assessmentResult()).toBe(manualResult);
        expect(comp.unreferencedFeedback()).toEqual([previousFeedback]);

        errorAlertSpy.mockClear();
        successAlertSpy.mockClear();
        infoAlertSpy.mockClear();

        resultSubject.next(athenaResult);
        fixture.changeDetectorRef.detectChanges();

        if (successful === false) {
            expect(errorAlertSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackFailed');
        } else {
            expect(errorAlertSpy).not.toHaveBeenCalled();
        }
        expect(successAlertSpy).not.toHaveBeenCalled();
        expect(infoAlertSpy).not.toHaveBeenCalled();
        expect(comp.result()).toBe(manualResult);
        expect(comp.assessmentResult()).toBe(manualResult);
        expect(comp.unreferencedFeedback()).toEqual([previousFeedback]);
    });

    it('should display successful feedback when the same pending Athena result completes', async () => {
        createModelingSubmissionComponent();

        const participationWebSocketService = TestBed.inject(ParticipationWebsocketService);
        const alertServiceInfoSpy = vi.spyOn(alertService, 'info');
        const alertServiceSuccessSpy = vi.spyOn(alertService, 'success');
        const alertServiceErrorSpy = vi.spyOn(alertService, 'error');

        const newFeedback = new Feedback();
        newFeedback.id = 2;
        newFeedback.detailText = 'New Athena feedback';
        newFeedback.credits = 7.5;
        newFeedback.type = FeedbackType.AUTOMATIC;

        const athenaResult = new Result();
        athenaResult.id = 100;
        athenaResult.score = 75.0;
        athenaResult.assessmentType = AssessmentType.AUTOMATIC_ATHENA;
        athenaResult.submission = submission;
        athenaResult.completionDate = dayjs();
        athenaResult.successful = true;
        athenaResult.feedbacks = [newFeedback];

        const pendingAthenaResult = new Result();
        pendingAthenaResult.id = athenaResult.id;
        pendingAthenaResult.assessmentType = AssessmentType.AUTOMATIC_ATHENA;
        pendingAthenaResult.submission = submission;
        pendingAthenaResult.completionDate = dayjs().add(5, 'minutes');
        pendingAthenaResult.successful = undefined;
        pendingAthenaResult.feedbacks = [];

        const manualResult = new Result();
        manualResult.score = 50.0;
        manualResult.assessmentType = AssessmentType.MANUAL;
        manualResult.submission = submission;
        manualResult.completionDate = dayjs();
        manualResult.feedbacks = [];

        const resultSubject = new BehaviorSubject<Result | undefined>(manualResult);
        const subscribeForLatestResultOfParticipationStub = vi.spyOn(participationWebSocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(resultSubject);

        submission.model = validMockModel;
        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(submission));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(subscribeForLatestResultOfParticipationStub).toHaveBeenCalledOnce();
        expect(comp.assessmentResult()).toEqual(manualResult);
        expect(alertServiceInfoSpy).toHaveBeenCalledWith('artemisApp.modelingEditor.newAssessment');

        resultSubject.next(pendingAthenaResult);
        resultSubject.next(athenaResult);
        fixture.changeDetectorRef.detectChanges();

        expect(comp.result()).toBe(athenaResult);
        expect(comp.assessmentResult()).toBe(athenaResult);
        expect(comp.assessmentResult()?.feedbacks).toEqual([newFeedback]);
        expect(alertServiceSuccessSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.athenaFeedbackSuccessful', { title: comp.modelingExercise()?.title ?? '' });
        expect(alertServiceErrorSpy).not.toHaveBeenCalled();
    });

    it('should set result when new result comes in from websocket', async () => {
        createModelingSubmissionComponent();

        const participationWebSocketService = TestBed.inject(ParticipationWebsocketService);

        const unreferencedFeedback = new Feedback();
        unreferencedFeedback.id = 1;
        unreferencedFeedback.detailText = 'General Feedback';
        unreferencedFeedback.credits = 5;
        unreferencedFeedback.type = FeedbackType.MANUAL_UNREFERENCED;
        const newResult = new Result();
        newResult.score = 50.0;
        newResult.assessmentType = AssessmentType.MANUAL;
        newResult.submission = submission;
        newResult.completionDate = dayjs();
        newResult.feedbacks = [unreferencedFeedback];
        const subscribeForLatestResultOfParticipationSubject = new BehaviorSubject<Result | undefined>(newResult);
        const subscribeForLatestResultOfParticipationStub = vi
            .spyOn(participationWebSocketService, 'subscribeForLatestResultOfParticipation')
            .mockReturnValue(subscribeForLatestResultOfParticipationSubject);

        submission.model = validMockModel;
        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(submission));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(subscribeForLatestResultOfParticipationStub).toHaveBeenCalledOnce();
        expect(comp.assessmentResult()).toEqual(newResult);
    });

    it('should not process results without completionDate except for failed Athena results', () => {
        createModelingSubmissionComponent();

        submission.model = validMockModel;
        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(submission));
        const participationWebSocketService = TestBed.inject(ParticipationWebsocketService);

        const incompleteResult = new Result();
        incompleteResult.assessmentType = AssessmentType.MANUAL;
        incompleteResult.submission = submission;
        incompleteResult.completionDate = undefined;

        const resultSubject = new BehaviorSubject<Result | undefined>(incompleteResult);
        vi.spyOn(participationWebSocketService, 'subscribeForLatestResultOfParticipation').mockReturnValue(resultSubject);

        fixture.detectChanges();

        expect(comp.assessmentResult()).toBeUndefined();
    });

    it('should set correct properties on modeling exercise update when submitting', () => {
        createModelingSubmissionComponent();

        comp.submission.set(<ModelingSubmission>(<unknown>{
            id: 1,
            model: validMockModel,
            submitted: true,
            participation,
        }));
        const updateStub = vi.spyOn(service, 'update').mockReturnValue(of(new HttpResponse({ body: submission })));
        comp.modelingExercise.set(new ModelingExercise(UMLDiagramType.DeploymentDiagram, undefined, undefined));
        comp.modelingExercise().id = 1;
        fixture.detectChanges();
        comp.submitExercise();
        expect(updateStub).toHaveBeenCalledOnce();
        expect(comp.submission()).toEqual(submission);
    });

    it('should calculate number of elements from model', () => {
        createModelingSubmissionComponent();

        const elements = [{ id: 1 }, { id: 2 }, { id: 3 }];
        const relationships = [{ id: 4 }, { id: 5 }];
        submission.model = JSON.stringify({ elements, relationships });
        comp.submission.set(submission);
        fixture.changeDetectorRef.detectChanges();
        expect(comp.calculateNumberOfModelElements()).toBe(elements.length + relationships.length);
    });

    it('should update selected element IDs', () => {
        createModelingSubmissionComponent();

        const selectedIds = ['element1', 'element2', 'relationship1'];
        comp.onSelectedElementIdsChanged(selectedIds);
        expect(comp.selectedElementIds()).toEqual(selectedIds);
    });

    it('should not mark any feedback while nothing is selected on the diagram', () => {
        createModelingSubmissionComponent();

        const feedback = <Feedback>(<unknown>{ referenceType: 'Activity', referenceId: '5' });
        comp.onSelectedElementIdsChanged([]);
        fixture.changeDetectorRef.detectChanges();
        expect(comp.isFeedbackForSelection(feedback)).toBe(false);
    });

    it('should mark only the feedback belonging to the selected elements', () => {
        createModelingSubmissionComponent();

        const id = 'referenceId';
        const feedback = <Feedback>(<unknown>{ referenceType: 'Activity', referenceId: id });
        comp.onSelectedElementIdsChanged([id]);
        fixture.changeDetectorRef.detectChanges();
        expect(comp.isFeedbackForSelection(feedback)).toBe(true);

        comp.onSelectedElementIdsChanged(['otherId']);
        fixture.changeDetectorRef.detectChanges();
        expect(comp.isFeedbackForSelection(feedback)).toBe(false);
    });

    it("should highlight a feedback entry's element on the diagram while it is previewed", () => {
        createModelingSubmissionComponent();

        const feedback = <Feedback>(<unknown>{ referenceType: 'Activity', referenceId: 'element-7' });
        expect(comp['highlightedFeedbackElements']()).toBeUndefined();

        comp.previewFeedbackTarget(feedback);
        expect(comp['highlightedFeedbackElements']()?.has('element-7')).toBe(true);

        comp.clearFeedbackPreview();
        expect(comp['highlightedFeedbackElements']()).toBeUndefined();
    });

    it("should send the diagram to a feedback entry's element when it is chosen", () => {
        createModelingSubmissionComponent();

        const revealAssessment = vi.fn();
        vi.spyOn(comp, 'modelingAssessment').mockReturnValue({ revealAssessment } as unknown as ModelingAssessmentComponent);

        comp.showFeedbackOnDiagram(<Feedback>(<unknown>{ referenceId: 'element-7' }));
        expect(revealAssessment).toHaveBeenCalledWith('element-7');

        comp.showFeedbackOnDiagram(<Feedback>(<unknown>{ detailText: 'general remark' }));
        expect(revealAssessment).toHaveBeenCalledOnce();
    });

    it('should not highlight anything for feedback that references no element', () => {
        createModelingSubmissionComponent();

        comp.previewFeedbackTarget(<Feedback>(<unknown>{ detailText: 'general remark' }));
        expect(comp['highlightedFeedbackElements']()).toBeUndefined();
    });

    it('should update submission with current values', () => {
        createModelingSubmissionComponent();

        const model = <UMLModel>(<unknown>{
            elements: [
                { owner: 'ownerId1', id: 'elementId1' },
                { owner: 'ownerId2', id: 'elementId2' },
            ],
        });
        (mockModelingEditor.getCurrentModel as ReturnType<typeof vi.fn>).mockReturnValue(model as UMLModel);
        comp.explanation = 'Explanation Test';
        comp.updateSubmissionWithCurrentValues();
        expect(mockModelingEditor.getCurrentModel).toHaveBeenCalledTimes(2);
        expect(comp.hasElements()).toBe(true);
        expect(comp.submission()).toBeDefined();
        expect(comp.submission().model).toBe(JSON.stringify(model));
        expect(comp.submission().explanationText).toBe('Explanation Test');
    });

    it('should display the feedback text properly', () => {
        createModelingSubmissionComponent();

        const gradingInstruction = {
            id: 1,
            credits: 1,
            gradingScale: 'scale',
            instructionDescription: 'description',
            feedback: 'instruction feedback',
            usageCount: 0,
        } as GradingInstruction;
        const feedback = {
            id: 1,
            text: 'feedback1',
            credits: 1.5,
        } as Feedback;

        let textToBeDisplayed = comp.buildFeedbackTextForReview(feedback);
        expect(textToBeDisplayed).toBe(feedback.text);

        feedback.gradingInstruction = gradingInstruction;
        textToBeDisplayed = comp.buildFeedbackTextForReview(feedback);
        expect(textToBeDisplayed).toEqual(gradingInstruction.feedback + '<br>' + feedback.text);
    });

    it('should deactivate return true when there are unsaved changes', () => {
        createModelingSubmissionComponent();

        const currentModel = <UMLModel>(<unknown>{
            elements: [
                { owner: 'ownerId1', id: 'elementId1' },
                { owner: 'ownerId2', id: 'elementId2' },
            ],
            version: 'version',
        });
        const unsavedModel = <UMLModel>(<unknown>{
            elements: [{ owner: 'ownerId1', id: 'elementId1' }],
            version: 'version',
        });

        (mockModelingEditor.getCurrentModel as ReturnType<typeof vi.fn>).mockReturnValue(currentModel as UMLModel);
        (mockModelingEditor as any).isApollonEditorMounted = true;
        comp.submission.set(submission);
        comp.submission().model = JSON.stringify(unsavedModel);

        const canDeactivate = comp.canDeactivate();

        expect(mockModelingEditor.getCurrentModel).toHaveBeenCalledOnce();
        expect(canDeactivate).toBe(false);
    });

    it('should set isChanged property to false after saving', () => {
        createModelingSubmissionComponent();

        comp.submission.set(<ModelingSubmission>(<unknown>{
            id: 1,
            model: validMockModel,
            submitted: true,
            participation,
        }));
        comp.isChanged.set(true);
        vi.spyOn(service, 'update').mockReturnValue(of(new HttpResponse({ body: submission })));
        comp.modelingExercise.set(new ModelingExercise(UMLDiagramType.DeploymentDiagram, undefined, undefined));
        comp.modelingExercise().id = 1;
        fixture.detectChanges();
        comp.saveDiagram();
        expect(comp.isChanged()).toBe(false);
    });

    it('should mark the subsequent feedback', () => {
        createModelingSubmissionComponent();

        comp.assessmentResult.set(new Result());

        const gradingInstruction = {
            id: 1,
            credits: 1,
            gradingScale: 'scale',
            instructionDescription: 'description',
            feedback: 'instruction feedback',
            usageCount: 1,
        } as GradingInstruction;

        comp.assessmentResult()!.feedbacks = [
            {
                id: 1,
                detailText: 'feedback1',
                credits: 1,
                gradingInstruction,
                type: FeedbackType.AUTOMATIC,
            } as Feedback,
            {
                id: 2,
                detailText: 'feedback2',
                credits: 1,
                gradingInstruction,
                type: FeedbackType.MANUAL,
                reference: 'asdf',
            } as Feedback,
        ];

        comp['prepareAssessmentData']();
        const unreferencedFeedback = comp.unreferencedFeedback();
        const referencedFeedback = comp.referencedFeedback();

        expect(unreferencedFeedback).toBeDefined();
        expect(unreferencedFeedback).toHaveLength(1);
        expect(unreferencedFeedback![0].isSubsequent).toBeUndefined();
        expect(referencedFeedback).toBeDefined();
        expect(referencedFeedback).toHaveLength(1);
        expect(referencedFeedback![0].isSubsequent).toBe(true);
    });

    it('should be set up with input values if present instead of loading new values from server', () => {
        createModelingSubmissionComponent();

        const getDataForFileUploadEditorSpy = vi.spyOn(service, 'getLatestSubmissionForModelingEditor');
        const modelingSubmission = submission;
        modelingSubmission.model = JSON.stringify({
            version: '3.0.0',
            type: 'ClassDiagram',
            size: { width: 100, height: 100 },
            interactive: { elements: {}, relationships: {} },
            elements: {
                element1: {
                    id: 'element1',
                    type: 'Class',
                    name: 'SomeClass',
                    bounds: { x: 0, y: 0, width: 100, height: 100 },
                },
            },
            relationships: {},
            assessments: {},
        });

        fixture.componentRef.setInput('inputExercise', participation.exercise);
        fixture.componentRef.setInput('inputSubmission', modelingSubmission);
        fixture.componentRef.setInput('inputParticipation', participation);

        fixture.detectChanges();

        expect(comp.modelingExercise()).toEqual(participation.exercise);
        expect(comp.submission()).toEqual(modelingSubmission);
        expect(comp.participation()).toEqual(participation);
        expect(comp.umlModel()).toBeTruthy();
        expect(comp.hasElements()).toBe(true);
        // nothing is loaded for handed-in values, so a page that waits for the content (the PDF export of the exam summary) does not wait
        expect(comp.isLoading()).toBe(false);
        expect(fixture.nativeElement.getAttribute('aria-busy')).toBe('false');

        expect(getDataForFileUploadEditorSpy).not.toHaveBeenCalled();
    });

    it('should fetch and sort submission history correctly', () => {
        const route = {
            params: of({ courseId: 5, exerciseId: 22, participationId: 123, submissionId: 20 }),
        } as any as ActivatedRoute;
        createModelingSubmissionComponent(route);

        const createResult = (id: number, dateStr: string): Result => {
            const result = new Result();
            result.id = id;
            result.completionDate = dayjs(dateStr);
            return result;
        };

        const createSubmission = (id: number, results: Result[]): ModelingSubmission => {
            const submission = new ModelingSubmission();
            submission.id = id;
            submission.results = results;
            submission.participation = participation;
            return submission;
        };

        const resultData = [
            { id: 1, date: '2024-01-01T10:00:00' }, // Monday 10 AM
            { id: 2, date: '2024-01-03T09:15:00' }, // Wednesday 9:15 AM
            { id: 3, date: '2024-01-04T16:45:00' }, // Thursday 4:45 PM
            { id: 4, date: '2024-01-02T14:30:00' }, // Tuesday 2:30 PM
            { id: 5, date: '2024-01-05T11:20:00' }, // Friday 11:20 AM
        ];

        const results = resultData.reduce(
            (acc, { id, date }) => {
                acc[id] = createResult(id, date);
                return acc;
            },
            {} as Record<number, Result>,
        );

        const submissions = [
            createSubmission(0, [results[1], results[2]]), // Latest is date3 (Wed 9:15 AM)
            createSubmission(1, [results[3], results[4]]), // Latest is date4 (Thu 4:45 PM)
            createSubmission(2, [results[5]]), // Latest is date5 (Fri 11:20 AM)
        ];

        const expectedSortedSubmissions = [submissions[0], submissions[1], submissions[2]];
        const expectedSortedResults = [results[2], results[3], results[5]];

        const submissionsWithResultsSpy = vi.spyOn(service, 'getSubmissionsWithResultsForParticipation').mockReturnValue(of([submissions[2], submissions[1], submissions[0]]));

        comp.ngOnInit();

        expect(submissionsWithResultsSpy).toHaveBeenCalledWith(123, 'owner');
        expect(comp.sortedSubmissionHistory()).toEqual(expectedSortedSubmissions);
        comp.sortedResultHistory().forEach((result, index) => {
            expect(result?.id).toBe(expectedSortedResults[index].id);
            expect(result?.completionDate?.isSame(expectedSortedResults[index].completionDate)).toBe(true);
        });
    });
    describe('general feedback panel', () => {
        const general = { id: 1, type: FeedbackType.MANUAL_UNREFERENCED, detailText: 'Well structured.', credits: 2 } as Feedback;
        const referenced = { id: 2, type: FeedbackType.MANUAL, reference: 'ref1', referenceId: 'ref1', detailText: 'Missing attribute.', credits: -1 } as Feedback;

        const assess = (feedbacks: Feedback[], isExamSummary = false) => {
            createModelingSubmissionComponent();
            comp.assessmentResult.set({ id: 1, feedbacks } as Result);
            fixture.componentRef.setInput('isExamSummary', isExamSummary);
        };

        it('should show the general feedback in a panel under the diagram when a course assessment has some', () => {
            assess([general, referenced]);

            expect(comp.showsGeneralFeedbackPanel()).toBe(true);
            // The side panel keeps the feedback on the diagram
            expect(comp['sidePanelHasContent']()).toBe(true);
        });

        it('should keep the general feedback in the side panel of an exam summary, which is one long page', () => {
            assess([general, referenced], true);

            expect(comp.showsGeneralFeedbackPanel()).toBe(false);
            expect(comp['sidePanelHasContent']()).toBe(true);
        });

        it('should show no panel without general feedback', () => {
            assess([referenced]);

            expect(comp.showsGeneralFeedbackPanel()).toBe(false);
            expect(comp['sidePanelHasContent']()).toBe(true);
        });

        it('should leave the side panel empty-handed when general feedback is all there is, since the panel below holds it', () => {
            assess([general]);

            expect(comp.showsGeneralFeedbackPanel()).toBe(true);
            expect(comp['sidePanelHasContent']()).toBe(false);
        });

        it('should still show the side panel for an assessment without any feedback, which explains that there is none', () => {
            assess([]);

            expect(comp.showsGeneralFeedbackPanel()).toBe(false);
            expect(comp['hasAssessmentToShow']()).toBe(false);
            comp.result.set({ id: 1 } as Result);
            expect(comp['sidePanelHasContent']()).toBe(true);
        });

        it('should collapse and expand the panel', () => {
            createModelingSubmissionComponent();
            expect(comp.generalFeedbackExpanded()).toBe(true);

            comp.toggleGeneralFeedback();
            expect(comp.generalFeedbackExpanded()).toBe(false);

            comp.toggleGeneralFeedback();
            expect(comp.generalFeedbackExpanded()).toBe(true);
        });
    });

    describe('feedback presentation', () => {
        it('uses the translated type and element name as the card reference', () => {
            createModelingSubmissionComponent();
            comp.assessmentsNames.set({ attr: { name: 'Course::+ title: String', type: 'attribute' }, owner: { name: 'Course', type: 'class' } });

            expect(comp['feedbackElementName']({ referenceId: 'attr' } as Feedback)).toBe('Attribute Course › + title: String');
            expect(comp['feedbackElementName']({ referenceId: 'owner' } as Feedback)).toBe('Class Course');
            expect(comp['feedbackElementName']({ referenceId: 'unknown' } as Feedback)).toBeUndefined();
        });

        it('groups members with their class before relationships and keeps the original grading order', () => {
            createModelingSubmissionComponent();
            comp.umlModel.set({
                nodes: [
                    { id: 'course', data: { attributes: [{ id: 'title' }], methods: [{ id: 'start' }] } },
                    { id: 'student', data: {} },
                ],
                edges: [{ id: 'enrolled' }],
            } as unknown as UMLModel);
            const ids = ['enrolled', 'start', 'student', 'title', 'course'];
            const feedbacks = ids.map((referenceId) => ({ reference: 'element:' + referenceId, referenceId }) as Feedback);
            comp.assessmentResult.set({ feedbacks } as Result);

            expect(comp.referencedFeedback()?.map((feedback) => feedback.referenceId)).toEqual(['course', 'title', 'start', 'student', 'enrolled']);
            expect(feedbacks.map((feedback) => feedback.referenceId)).toEqual(ids);
        });
    });

    describe('unsaved changes', () => {
        it('should allow leaving while the editor has not mounted, since there is nothing to lose yet', () => {
            createModelingSubmissionComponent();
            comp.submission.set(submission);
            (mockModelingEditor as any).isApollonEditorMounted = false;

            expect(comp.canDeactivate()).toBe(true);
            expect(mockModelingEditor.getCurrentModel).not.toHaveBeenCalled();
        });

        it('should treat an edited explanation as an unsaved change even when the diagram is untouched', () => {
            createModelingSubmissionComponent();
            const model = { nodes: [], edges: [], version: '3.0.0' } as unknown as UMLModel;
            (mockModelingEditor.getCurrentModel as ReturnType<typeof vi.fn>).mockReturnValue(model);
            (mockModelingEditor as any).isApollonEditorMounted = true;
            comp.submission.set(<ModelingSubmission>(<unknown>{ id: 1, model: JSON.stringify(model), explanationText: 'saved', participation }));

            comp.explanation = 'saved';
            expect(comp.canDeactivate()).toBe(true);

            comp.explanation = 'edited';
            expect(comp.canDeactivate()).toBe(false);
        });

        it('should count a first diagram drawn against an empty submission as unsaved', () => {
            createModelingSubmissionComponent();
            (mockModelingEditor as any).isApollonEditorMounted = true;
            comp.submission.set(<ModelingSubmission>(<unknown>{ id: 1, participation }));
            comp.explanation = '';

            (mockModelingEditor.getCurrentModel as ReturnType<typeof vi.fn>).mockReturnValue({ nodes: [], edges: [], version: '3.0.0' } as unknown as UMLModel);
            expect(comp.canDeactivate()).toBe(true);

            (mockModelingEditor.getCurrentModel as ReturnType<typeof vi.fn>).mockReturnValue({ nodes: [{ id: 'a' }], edges: [], version: '3.0.0' } as unknown as UMLModel);
            expect(comp.canDeactivate()).toBe(false);
        });

        it('should block the browser unload only while changes are unsaved', () => {
            createModelingSubmissionComponent();
            const canDeactivate = vi.spyOn(comp, 'canDeactivate');
            const event = { preventDefault: vi.fn() } as unknown as BeforeUnloadEvent;

            canDeactivate.mockReturnValue(true);
            expect(comp.unloadNotification(event)).toBe(true);
            expect(event.preventDefault).not.toHaveBeenCalled();

            canDeactivate.mockReturnValue(false);
            comp.unloadNotification(event);
            expect(event.preventDefault).toHaveBeenCalledOnce();
        });

        it('should report no model elements for a submission without a model', () => {
            createModelingSubmissionComponent();
            comp.submission.set(<ModelingSubmission>(<unknown>{ id: 1, participation }));

            expect(comp.calculateNumberOfModelElements()).toBe(0);
        });
    });

    describe('collaboration user', () => {
        it('should fall back from name to login when the account has no display name', async () => {
            createModelingSubmissionComponent();
            const accountService = TestBed.inject(AccountService);
            vi.spyOn(accountService, 'identity').mockResolvedValue({ login: 'ab12cde' } as User);

            comp.ngOnInit();
            await vi.waitFor(() => expect(comp['apollonCollaborationUser']()).toBeDefined());

            expect(comp['apollonCollaborationUser']()).toEqual(expect.objectContaining({ id: 'ab12cde', name: 'ab12cde' }));
        });

        it('should report a missing identity instead of mounting collaboration without one', async () => {
            createModelingSubmissionComponent();
            const accountService = TestBed.inject(AccountService);
            vi.spyOn(accountService, 'identity').mockResolvedValue(undefined);

            comp.ngOnInit();
            await vi.waitFor(() => expect(captureException).toHaveBeenCalled());

            expect(comp['apollonCollaborationUser']()).toBeUndefined();
        });
    });

    it('should open the editor when switching from the assessed graded participation to a practice participation', () => {
        const params = new BehaviorSubject<Params>({ courseId: 5, exerciseId: 22, participationId: 5 });
        createModelingSubmissionComponent({ params: params.asObservable() } as any as ActivatedRoute);

        const exercise = new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined);
        exercise.id = 22;
        exercise.dueDate = dayjs().subtract(2, 'days');
        exercise.assessmentDueDate = dayjs().subtract(1, 'day');
        exercise.teamMode = false;

        const gradedParticipation = new StudentParticipation();
        gradedParticipation.id = 5;
        gradedParticipation.exercise = exercise;
        gradedParticipation.initializationDate = dayjs().subtract(5, 'days');

        const gradedResult = new Result();
        gradedResult.id = 30;
        gradedResult.score = 42;
        gradedResult.completionDate = dayjs().subtract(1, 'hour');
        gradedResult.assessmentType = AssessmentType.MANUAL;
        gradedResult.feedbacks = [];

        const gradedSubmission = new ModelingSubmission();
        gradedSubmission.id = 20;
        gradedSubmission.submitted = true;
        gradedSubmission.participation = gradedParticipation;
        gradedSubmission.results = [gradedResult];

        const practiceParticipation = new StudentParticipation();
        practiceParticipation.id = 9;
        practiceParticipation.exercise = exercise;
        practiceParticipation.testRun = true;
        practiceParticipation.initializationDate = dayjs();

        const practiceSubmission = new ModelingSubmission();
        practiceSubmission.id = 99;
        practiceSubmission.submitted = false;
        practiceSubmission.participation = practiceParticipation;

        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockImplementation((participationId: number) =>
            of(participationId === 9 ? practiceSubmission : gradedSubmission),
        );

        comp.ngOnInit();
        expect(comp.result()?.id).toBe(30);

        params.next({ courseId: 5, exerciseId: 22, participationId: 9 });

        expect(comp.participation().id).toBe(9);
        expect(comp.result()).toBeUndefined();
        expect(comp.assessmentResult()).toBeUndefined();
        expect(comp['shouldShowLiveEditor']()).toBe(true);
    });
    it.each(['owner', 'staff-preview'] as const)('dispatches the explicit %s modeling editor purpose', (purpose) => {
        createModelingSubmissionComponent();
        fixture.componentRef.setInput('viewingPurpose', purpose);
        const load = vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(submission));
        comp.ngOnInit();
        expect(load).toHaveBeenCalledWith(123, purpose);
    });

    it('keeps the selected historical assessment when the previous request finishes late', () => {
        const route = new MockActivatedRoute({ participationId: 123, submissionId: 20, resultId: 100 });
        createModelingSubmissionComponent(route);
        const first = { id: 100, completionDate: dayjs(), assessmentType: AssessmentType.MANUAL } as Result;
        const second = { ...first, id: 101 } as Result;
        const history = { id: 20, submitted: true, participation, model: validMockModel, results: [first, second] } as ModelingSubmission;
        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(history));
        vi.spyOn(service, 'getSubmissionsWithResultsForParticipation').mockReturnValue(of([history]));
        const pending = new Subject<Result>();
        vi.spyOn(TestBed.inject(ModelingAssessmentService), 'getAssessment').mockReturnValueOnce(pending).mockReturnValueOnce(of(second));

        comp.ngOnInit();
        expect(comp.displayedResult()?.id).toBe(100);
        route.setParameters({ participationId: 123, submissionId: 20, resultId: 101 });
        pending.next(first);

        expect(comp.displayedResult()?.id).toBe(101);
        expect(comp.assessmentResult()?.id).toBe(101);
    });

    it.each(['owner', 'staff-preview'] as const)('forwards explicit %s purpose through history and specific-result loading', (purpose) => {
        createModelingSubmissionComponent(new MockActivatedRoute({ participationId: 123, submissionId: 20, resultId: 100 }));
        fixture.componentRef.setInput('viewingPurpose', purpose);
        const historicalSubmission = {
            id: 20,
            submitted: true,
            participation,
            model: validMockModel,
            results: [{ id: 100, completionDate: dayjs(), assessmentType: AssessmentType.MANUAL }],
        } as ModelingSubmission;
        vi.spyOn(service, 'getLatestSubmissionForModelingEditor').mockReturnValue(of(historicalSubmission));
        const history = vi.spyOn(service, 'getSubmissionsWithResultsForParticipation').mockReturnValue(of([historicalSubmission]));
        const assessment = vi.spyOn(TestBed.inject(ModelingAssessmentService), 'getAssessment').mockReturnValue(of({ id: 100, feedbacks: [] }));
        comp.ngOnInit();
        expect(history).toHaveBeenCalledWith(123, purpose);
        expect(assessment).toHaveBeenCalledWith(20, 100, purpose);
    });
});

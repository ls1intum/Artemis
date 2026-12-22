/**
 * Tests for TextSubmissionAssessmentComponent.
 * This test suite verifies the functionality of text submission assessment including:
 * - Assessment initialization and navigation
 * - Assessment save and submit operations
 * - Feedback validation and management
 * - Text block selection and overlapping handling
 * - Complaint resolution and assessment after complaints
 * - Integration with Athena for feedback suggestions
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { TextSubmissionAssessmentComponent } from 'app/text/manage/assess/submission-assessment/text-submission-assessment.component';
import { By } from '@angular/platform-browser';
import { ReplaySubject, Subject, of, throwError } from 'rxjs';
import { AssessmentLayoutComponent } from 'app/assessment/manage/assessment-layout/assessment-layout.component';
import { TextAssessmentAreaComponent } from 'app/text/manage/assess/text-assessment-area/text-assessment-area.component';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { TextBlockAssessmentCardComponent } from 'app/text/manage/assess/textblock-assessment-card/text-block-assessment-card.component';
import { TextBlockFeedbackEditorComponent } from 'app/text/manage/assess/textblock-feedback-editor/text-block-feedback-editor.component';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { getLatestSubmissionResult } from 'app/exercise/shared/entities/submission/submission.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { User } from 'app/account/user/user.model';
import dayjs from 'dayjs/esm';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ActivatedRoute, ParamMap, Router, convertToParamMap, provideRouter } from '@angular/router';
import { Location } from '@angular/common';
import { NEW_ASSESSMENT_PATH } from 'app/text/manage/assess/text-submission-assessment.route';
import { ConfirmIconComponent } from 'app/shared-ui/confirm-icon/confirm-icon.component';
import { Course } from 'app/course/shared/entities/course.model';
import { ManualTextblockSelectionComponent } from 'app/text/manage/assess/manual-textblock-selection/manual-textblock-selection.component';
import { TextAssessmentService } from 'app/text/manage/assess/service/text-assessment.service';
import { TextBlock, TextBlockType } from 'app/text/shared/entities/text-block.model';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { MockDialogService } from 'test/helpers/mocks/service/mock-dialog.service';
import { ComplaintResponse } from 'app/assessment/shared/entities/complaint-response.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { SubmissionService } from 'app/exercise/submission/submission.service';
import { GradingInstructionLinkIconComponent } from 'app/shared-ui/grading-instruction-link-icon/grading-instruction-link-icon.component';
import { ExampleSubmissionApi } from 'app/openapi/api/example-submission-api';
import { ScoreDisplayComponent } from 'app/exercise/score-display/score-display.component';
import { AssessmentInstructionsComponent } from 'app/assessment/manage/assessment-instructions/assessment-instructions/assessment-instructions.component';
import { ResizeableContainerComponent } from 'app/shared-ui/resizeable-container/resizeable-container.component';
import { UnreferencedFeedbackComponent } from 'app/exercise/unreferenced-feedback/unreferenced-feedback.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { AssessmentAfterComplaint } from 'app/assessment/manage/complaints-for-tutor/complaints-for-tutor.component';
import { TextAssessmentBaseComponent } from 'app/text/manage/assess/assessment-base/text-assessment-base.component';
import { AthenaService } from 'app/assessment/shared/services/athena.service';
import { MockAthenaService } from 'test/helpers/mocks/service/mock-athena-service';
import { TextBlockRef } from 'app/text/shared/entities/text-block-ref.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { MODULE_FEATURE_ATHENA } from 'app/app.constants';
import { ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING } from 'app/assessment/shared/util/assessment-availability.util';
import { AiExperienceOptInService } from 'app/logos/ai-experience-opt-in.service';
import { LLMSelectionDecision } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';
import { SubmissionType } from 'app/exercise/shared/entities/submission/submission-type.model';

describe('TextSubmissionAssessmentComponent', () => {
    let component: TextSubmissionAssessmentComponent;
    let fixture: ComponentFixture<TextSubmissionAssessmentComponent>;
    let textAssessmentService: TextAssessmentService;
    let submissionService: SubmissionService;
    let exampleSubmissionService: ExampleSubmissionApi;
    let athenaService: AthenaService;
    let router: Router;

    let exercise: TextExercise;
    let participation: StudentParticipation;
    let submission: TextSubmission;
    let mockActivatedRoute: ActivatedRoute;

    function createTextBlockRefWithFeedbackFromTo(startIndex: number, endIndex: number): TextBlockRef {
        const textBlock = new TextBlock();
        textBlock.startIndex = startIndex;
        textBlock.endIndex = endIndex;
        const feedback = new Feedback();
        feedback.type = FeedbackType.AUTOMATIC;
        feedback.detailText = 'detail';
        feedback.credits = 1;
        return new TextBlockRef(textBlock, feedback);
    }

    beforeEach(async () => {
        exercise = {
            id: 1,
            type: ExerciseType.TEXT,
            assessmentType: AssessmentType.MANUAL,
            problemStatement: '',
            course: { id: 123, isAtLeastInstructor: true } as Course,
            maxPoints: 42,
        } as TextExercise;
        participation = {
            type: ParticipationType.STUDENT,
            id: 2,
            exercise,
        } as unknown as StudentParticipation;
        submission = {
            submissionExerciseType: SubmissionExerciseType.TEXT,
            id: 2278,
            submitted: true,
            type: SubmissionType.MANUAL,
            submissionDate: dayjs('2019-07-09T10:47:33.244Z'),
            text: 'First text. Second text.',
            participation,
        } as unknown as TextSubmission;
        submission.results = [
            {
                id: 2374,
                correctionRound: 0,
                completionDate: dayjs('2019-07-09T11:51:23.251Z'),
                successful: false,
                score: 8,
                rated: true,
                hasComplaint: true,
                submission,
                participation,
            } as unknown as Result,
        ];

        getLatestSubmissionResult(submission)!.feedbacks = [
            {
                id: 1,
                detailText: 'First Feedback',
                credits: 1,
                reference: 'First text id',
            } as Feedback,
        ];
        submission.blocks = [
            {
                id: 'First text id',
                text: 'First text.',
                startIndex: 0,
                endIndex: 11,
                submissionId: submission.id,
            } as any as TextBlock,
            {
                id: 'second text id',
                text: 'Second text.',
                startIndex: 12,
                endIndex: 24,
                type: TextBlockType.MANUAL,
                submissionId: submission.id,
            } as any as TextBlock,
        ];
        submission.results = [getLatestSubmissionResult(submission)!];
        submission.participation!.submissions = [submission];

        mockActivatedRoute = {
            paramMap: of(convertToParamMap({ courseId: 123, exerciseId: 1, examId: 2, exerciseGroupId: 3 })),
            queryParamMap: of(convertToParamMap({ testRun: 'false', 'correction-round': '2' })),
            data: of({
                // The resolver reports the round it loaded the participation for; the page takes the round from here.
                textAssessmentData: { participation, correctionRound: 0 },
            }),
        } as unknown as ActivatedRoute;

        await TestBed.configureTestingModule({
            imports: [
                FaIconComponent,
                TextSubmissionAssessmentComponent,
                MockComponent(TextAssessmentAreaComponent),
                MockComponent(TextBlockAssessmentCardComponent),
                MockComponent(TextBlockFeedbackEditorComponent),
                MockComponent(ManualTextblockSelectionComponent),
                MockComponent(GradingInstructionLinkIconComponent),
                MockComponent(ConfirmIconComponent),
                MockComponent(AssessmentLayoutComponent),
                MockComponent(ScoreDisplayComponent),
                MockComponent(AssessmentInstructionsComponent),
                MockComponent(ResizeableContainerComponent),
                MockComponent(UnreferencedFeedbackComponent),
                MockPipe(ArtemisTranslatePipe),
                MockDirective(TranslateDirective),
            ],
            providers: [
                provideRouter([]),
                { provide: ActivatedRoute, useValue: mockActivatedRoute },
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: TumAetUiDialogService, useClass: MockDialogService },
                { provide: AthenaService, useClass: MockAthenaService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: AccountService, useClass: MockAccountService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();
    });

    beforeEach(async () => {
        fixture = TestBed.createComponent(TextSubmissionAssessmentComponent);
        component = fixture.componentInstance;
        submissionService = TestBed.inject(SubmissionService);
        exampleSubmissionService = TestBed.inject(ExampleSubmissionApi);
        textAssessmentService = TestBed.inject(TextAssessmentService);
        athenaService = TestBed.inject(AthenaService);
        router = TestBed.inject(Router);
        vi.spyOn(router, 'navigate').mockReturnValue(Promise.resolve(true));
        vi.spyOn(router, 'navigateByUrl').mockReturnValue(Promise.resolve(true));
        // Athena active by default; the "module inactive" case is covered explicitly below.
        vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATHENA] } as ProfileInfo);

        fixture.changeDetectorRef.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('loads complaint detail through the assessment audience', () => {
        const httpMock = TestBed.inject(HttpTestingController);
        const req = httpMock.expectOne(`/api/assessment/complaints/for-assessment?submissionId=${submission.id}`);
        expect(req.request.method).toBe('GET');
        req.flush(null);
    });

    it('should create and set parameters correctly', async () => {
        expect(component).not.toBeNull();
        await component['initializeTextSubmissionAssessmentComponent']();
        expect(component.isTestRun()).toBe(false);
        expect(component.exerciseId).toBe(1);
        expect(component.examId).toBe(2);
    });

    it('should show jhi-text-assessment-area', async () => {
        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
        fixture.detectChanges();
        await fixture.whenStable();

        const textAssessmentArea = fixture.debugElement.query(By.directive(TextAssessmentAreaComponent));
        expect(textAssessmentArea).not.toBeNull();
    });

    describe('automatic feedback suggestion loading on submission received', () => {
        const buildNewAssessmentParticipation = (): StudentParticipation => {
            const guardExercise = { id: 55, type: ExerciseType.TEXT, course: { athenaGradingFeedbackEnabled: true } } as unknown as TextExercise;
            const guardSubmission = {
                submissionExerciseType: SubmissionExerciseType.TEXT,
                id: 9999,
                submitted: true,
                type: SubmissionType.MANUAL,
                text: 'Some text',
            } as unknown as TextSubmission;
            const guardResult = { id: 9998, correctionRound: 0, feedbacks: [], submission: guardSubmission } as unknown as Result;
            guardSubmission.results = [guardResult];
            const guardParticipation = {
                type: ParticipationType.STUDENT,
                id: 9997,
                exercise: guardExercise,
                submissions: [guardSubmission],
            } as unknown as StudentParticipation;
            guardSubmission.participation = guardParticipation;
            return guardParticipation;
        };

        it('should not automatically load feedback suggestions when the assessor has not accepted AI usage', async () => {
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(false);
            const suggestionsSpy = vi.spyOn(athenaService, 'getTextFeedbackSuggestions');

            component['setPropertiesFromServerResponse']({ participation: buildNewAssessmentParticipation(), correctionRound: 0 });
            await fixture.whenStable();

            expect(suggestionsSpy).not.toHaveBeenCalled();
        });

        it('should automatically load feedback suggestions once Athena is active and the assessor has accepted AI usage', async () => {
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            const suggestionsSpy = vi.spyOn(athenaService, 'getTextFeedbackSuggestions').mockReturnValue(of([]));

            component['setPropertiesFromServerResponse']({ participation: buildNewAssessmentParticipation(), correctionRound: 0 });
            await fixture.whenStable();

            expect(suggestionsSpy).toHaveBeenCalled();
        });

        it('should not load feedback suggestions into the draft of another tutor', async () => {
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'refreshAiExperience').mockReturnValue(of(LLMSelectionDecision.CLOUD_AI));
            const suggestionsSpy = vi.spyOn(athenaService, 'getTextFeedbackSuggestions').mockReturnValue(of([]));
            const participation = buildNewAssessmentParticipation();
            participation.submissions![0].results![0].assessor = { id: 424242 } as User;

            component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
            await fixture.whenStable();

            expect(component.readOnly).toBe(true);
            expect(suggestionsSpy).not.toHaveBeenCalled();
        });

        it('should re-check the AI Experience choice before auto-fetching, so a No AI choice made in another tab is honored', async () => {
            // Regression test: the assessor accepted AI usage earlier, but switched to No AI in another tab since;
            // this tab's cached AiExperienceOptInService state is still stale until refreshed.
            const refreshSpy = vi.spyOn(TestBed.inject(AiExperienceOptInService), 'refreshAiExperience').mockImplementation(() => {
                vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(false);
                return of(LLMSelectionDecision.NO_AI);
            });
            const suggestionsSpy = vi.spyOn(athenaService, 'getTextFeedbackSuggestions');

            component['setPropertiesFromServerResponse']({ participation: buildNewAssessmentParticipation(), correctionRound: 0 });
            await fixture.whenStable();

            expect(refreshSpy).toHaveBeenCalled();
            expect(suggestionsSpy).not.toHaveBeenCalled();
        });

        it('should not start a duplicate fetch for a later submission loaded into the reused component while the AI Experience refresh is pending', async () => {
            // Regression test: "Assess next" reuses this component. The pending refresh continuation of the first
            // submission must not fetch again for the second, which starts its own fetch after its own refresh.
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            const firstRefresh = new Subject<LLMSelectionDecision | undefined>();
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'refreshAiExperience')
                .mockReturnValueOnce(firstRefresh.asObservable())
                .mockReturnValue(of(LLMSelectionDecision.CLOUD_AI));
            const suggestionsSpy = vi.spyOn(athenaService, 'getTextFeedbackSuggestions').mockReturnValue(of([]));

            component['setPropertiesFromServerResponse']({ participation: buildNewAssessmentParticipation(), correctionRound: 0 });
            component['setPropertiesFromServerResponse']({ participation: buildNewAssessmentParticipation(), correctionRound: 0 });
            await fixture.whenStable();
            expect(suggestionsSpy).toHaveBeenCalledOnce();

            firstRefresh.next(LLMSelectionDecision.CLOUD_AI);
            firstRefresh.complete();
            await fixture.whenStable();

            expect(suggestionsSpy).toHaveBeenCalledOnce();
        });

        it('should refresh the AI Experience choice and skip loading when the server rejects a stale-accepted suggestion request', async () => {
            // Regression test: the server rejects the request with errorKey "llmSelectionRequired" when the assessor's
            // AI Experience turns out (on the server, freshly) to be No AI, even though this tab thought it was enabled.
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            const refreshSpy = vi.spyOn(TestBed.inject(AiExperienceOptInService), 'refreshAiExperience').mockReturnValue(of(LLMSelectionDecision.NO_AI));
            vi.spyOn(athenaService, 'getTextFeedbackSuggestions').mockReturnValue(throwError(() => ({ error: { errorKey: 'llmSelectionRequired' } }) as HttpErrorResponse));
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');

            component['setPropertiesFromServerResponse']({ participation: buildNewAssessmentParticipation(), correctionRound: 0 });
            await fixture.whenStable();

            expect(refreshSpy).toHaveBeenCalled();
            expect(errorSpy).not.toHaveBeenCalled();
            expect(component.loadingFeedbackSuggestions()).toBe(false);
        });
    });

    it('should use jhi-assessment-layout', () => {
        const sharedLayout = fixture.debugElement.query(By.directive(AssessmentLayoutComponent));
        expect(sharedLayout).not.toBeNull();
    });

    it('should keep the query parameters when rewriting the new-assessment url', () => {
        // The correction round lives only in the URL. Rebuilding it without the query parameters turned a second-round
        // assessment into a first-round one on the next reload, which is the core of issue #13396.
        const router = TestBed.inject(Router);
        const createUrlTreeSpy = vi.spyOn(router, 'createUrlTree').mockReturnValue({ toString: () => '/rewritten' } as any);
        const goSpy = vi.spyOn(TestBed.inject(Location), 'go').mockImplementation(() => {});
        component['activatedRoute'] = { routeConfig: { path: NEW_ASSESSMENT_PATH } } as any;
        component['route'] = { snapshot: { queryParams: { 'correction-round': '1', testRun: 'false' } } } as any;

        component['updateUrlIfNeeded']();

        expect(createUrlTreeSpy).toHaveBeenCalledExactlyOnceWith(expect.anything(), { queryParams: { 'correction-round': '1', testRun: 'false' } });
        expect(goSpy).toHaveBeenCalledExactlyOnceWith('/rewritten');
    });

    describe('correction round of the loaded submission', () => {
        // The page picks the result to assess by indexing the results of the submission with the correction round, so the
        // round it holds has to be the one the resolver requested the participation for. Reading the parameter here a
        // second time would be a second fallback rule, and this component is reused for the next assessment, so a round
        // left over from the previous submission would index a round that was never loaded (#13396).
        const firstRoundResult = { id: 111, correctionRound: 0, feedbacks: [] } as unknown as Result;
        const secondRoundResult = { id: 222, correctionRound: 1, feedbacks: [] } as unknown as Result;

        beforeEach(() => {
            submission.results = [firstRoundResult, secondRoundResult];
        });

        it.each([
            { correctionRound: 0, expectedResultId: firstRoundResult.id },
            { correctionRound: 1, expectedResultId: secondRoundResult.id },
        ])('should assess the result of round $correctionRound when the resolver loaded that round', ({ correctionRound, expectedResultId }) => {
            // Start from the other round, so that neither row can pass merely because the signal happens to be 0.
            component['setPropertiesFromServerResponse']({ participation, correctionRound: correctionRound === 0 ? 1 : 0 });

            component['setPropertiesFromServerResponse']({ participation, correctionRound });

            expect(component.correctionRound()).toBe(correctionRound);
            expect(component.result()?.id).toBe(expectedResultId);
        });

        it('should keep the round of the loaded data when the query parameters change later', async () => {
            // The one thing that must not come back: reading the round from the url here as well. The resolver decides it,
            // and a url that says something else has to reload rather than move this page to a round it never loaded.
            // A late emission is the only way to see such a re-read, because the resolved data always arrives last.
            const queryParams = new ReplaySubject<ParamMap>(1);
            queryParams.next(convertToParamMap({ testRun: 'false', 'correction-round': '0' }));
            component['route'] = { queryParamMap: queryParams, snapshot: { queryParams: {} } } as unknown as ActivatedRoute;
            component['activatedRoute'] = {
                paramMap: of(convertToParamMap({ courseId: 123, exerciseId: 1 })),
                data: of({ textAssessmentData: { participation, correctionRound: 0 } }),
            } as unknown as ActivatedRoute;

            await component['initializeTextSubmissionAssessmentComponent']();
            expect(component.correctionRound()).toBe(0);

            queryParams.next(convertToParamMap({ testRun: 'false', 'correction-round': '1' }));

            expect(component.correctionRound()).toBe(0);
            expect(component.result()?.id).toBe(firstRoundResult.id);
        });

        it('should follow the round of the newly loaded submission when the component is reused', () => {
            // "Assess next" reuses this instance. Keeping the previous round would assess the second round of a
            // submission that was locked for the first one.
            component['setPropertiesFromServerResponse']({ participation, correctionRound: 1 });
            expect(component.correctionRound()).toBe(1);

            component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });

            expect(component.correctionRound()).toBe(0);
            expect(component.result()?.id).toBe(firstRoundResult.id);
        });
    });

    describe('when assessment is not possible yet', () => {
        // The resolver swallows the load error so that the page renders, so it has to hand over the reason: without it
        // the page cannot tell "nothing to assess" apart from "the exam is still running" and claims the former.
        const assessmentNotPossibleYet = { translationKey: `error.${ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING}`, date: '2026-08-01T10:00:00Z' };

        it('should explain the wait instead of claiming that the submission was not found', async () => {
            component['setPropertiesFromServerResponse']({ assessmentNotPossibleYet, correctionRound: 0 });
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.assessmentNotPossibleYet()).toEqual(assessmentNotPossibleYet);
            expect(fixture.debugElement.query(By.css('#assessment-not-possible-yet'))).not.toBeNull();
            expect(fixture.debugElement.query(By.css('[jhiTranslate="artemisApp.textAssessment.notFound"]'))).toBeNull();
            expect(fixture.nativeElement.textContent).not.toContain('No Submission for specified ID');
        });

        it('should clear the explanation once a submission is loaded', async () => {
            component['setPropertiesFromServerResponse']({ assessmentNotPossibleYet, correctionRound: 0 });
            expect(component.assessmentNotPossibleYet()).toBeDefined();

            component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.assessmentNotPossibleYet()).toBeUndefined();
            expect(fixture.debugElement.query(By.css('#assessment-not-possible-yet'))).toBeNull();
        });
    });

    it('should explain the lock and clear the message when subsequently opening a missing submission', async () => {
        component['setPropertiesFromServerResponse']({ submissionLocked: true, correctionRound: 1 });
        fixture.detectChanges();
        await fixture.whenStable();

        const lockMessage = '[jhiTranslate="artemisApp.textAssessment.lockedByAnotherTutor"]';
        expect(fixture.debugElement.query(By.css(lockMessage))).not.toBeNull();
        expect(fixture.nativeElement.textContent).not.toContain('No Submission for specified ID');

        component['setPropertiesFromServerResponse']({ correctionRound: 1 });
        fixture.detectChanges();
        await fixture.whenStable();

        expect(fixture.debugElement.query(By.css(lockMessage))).toBeNull();
        expect(fixture.nativeElement.textContent).toContain('No Submission for specified ID');
    });

    it('should update score', async () => {
        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
        fixture.detectChanges();
        await fixture.whenStable();

        // Modify the text block ref directly on the component under test
        const textBlockRef = component.textBlockRefs[0];
        textBlockRef.feedback!.credits = 42;
        // Call validateFeedback which updates the total score
        component.validateFeedback();

        expect(component.totalScore()).toBe(42);
    });

    it('should save the assessment with correct parameters', async () => {
        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
        const handleFeedbackStub = vi.spyOn(submissionService, 'handleFeedbackCorrectionRoundTag');

        fixture.detectChanges();
        await fixture.whenStable();

        const result = getLatestSubmissionResult(submission);
        result!.assessmentNote = { id: 1, note: 'Note Text' };
        const textBlockRef = component.textBlockRefs[1];
        textBlockRef.initFeedback();
        textBlockRef.feedback!.detailText = 'my feedback';
        textBlockRef.feedback!.credits = 42;

        const saveStub = vi.spyOn(textAssessmentService, 'save');
        saveStub.mockReturnValue(of(new HttpResponse({ body: result })));

        component.validateFeedback();
        component.save();
        expect(saveStub).toHaveBeenCalledWith(
            result?.submission?.participation?.id,
            result!.id!,
            [component.textBlockRefs[0].feedback!, textBlockRef.feedback!],
            [component.textBlockRefs[0].block!, textBlockRef.block!],
            result?.assessmentNote!.note,
        );
        expect(handleFeedbackStub).toHaveBeenCalledOnce();
    });

    it('should display error when submitting but assessment invalid', async () => {
        const alertService = TestBed.inject(AlertService);
        const errorStub = vi.spyOn(alertService, 'error');

        component.assessmentsAreValid.set(false);
        component.submit();

        expect(errorStub).toHaveBeenCalledOnce();
        expect(errorStub).toHaveBeenCalledWith('artemisApp.textAssessment.error.invalidAssessments');
    });

    it('should display error when complaint resolved but assessment invalid', () => {
        // would be called on receive of event
        let onSuccessCalled = false;
        let onErrorCalled = false;
        const assessmentAfterComplaint: AssessmentAfterComplaint = {
            complaintResponse: new ComplaintResponse(),
            onSuccess: () => (onSuccessCalled = true),
            onError: () => (onErrorCalled = true),
        };

        const alertService = TestBed.inject(AlertService);
        const errorStub = vi.spyOn(alertService, 'error');

        // add an unreferenced feedback to make the assessment invalid
        component.unreferencedFeedback.set([new Feedback()]);

        component.updateAssessmentAfterComplaint(assessmentAfterComplaint);

        expect(errorStub).toHaveBeenCalledOnce();
        expect(errorStub).toHaveBeenCalledWith('artemisApp.textAssessment.error.invalidAssessments');
        expect(onSuccessCalled).toBe(false);
        expect(onErrorCalled).toBe(true);
    });

    it.each([true, false])('should send update when complaint resolved and assessments are valid, serverReturnsError=%s', (serverReturnsError: boolean) => {
        const unreferencedFeedback = new Feedback();
        unreferencedFeedback.credits = 5;
        unreferencedFeedback.detailText = 'gj';
        unreferencedFeedback.type = FeedbackType.MANUAL_UNREFERENCED;
        unreferencedFeedback.id = 1;
        component.unreferencedFeedback.set([unreferencedFeedback]);

        const updateAssessmentAfterComplaintStub = vi.spyOn(textAssessmentService, 'updateAssessmentAfterComplaint');
        const serverResponse = serverReturnsError ? throwError(() => new HttpErrorResponse({ status: 400 })) : of(new HttpResponse({ body: new Result() }));
        updateAssessmentAfterComplaintStub.mockReturnValue(serverResponse);

        // would be called on receive of event
        let onSuccessCalled = false;
        let onErrorCalled = false;
        const assessmentAfterComplaint: AssessmentAfterComplaint = {
            complaintResponse: new ComplaintResponse(),
            onSuccess: () => (onSuccessCalled = true),
            onError: () => (onErrorCalled = true),
        };

        component.updateAssessmentAfterComplaint(assessmentAfterComplaint);
        expect(updateAssessmentAfterComplaintStub).toHaveBeenCalledOnce();
        expect(onSuccessCalled).toBe(!serverReturnsError);
        expect(onErrorCalled).toBe(serverReturnsError);
    });

    it('should refuse to update points outside the bounds after a complaint and name the bounds', () => {
        const unreferencedFeedback = new Feedback();
        unreferencedFeedback.credits = 100.5;
        unreferencedFeedback.detailText = 'too many points';
        unreferencedFeedback.type = FeedbackType.MANUAL_UNREFERENCED;
        component.unreferencedFeedback.set([unreferencedFeedback]);
        const updateAssessmentAfterComplaintStub = vi.spyOn(textAssessmentService, 'updateAssessmentAfterComplaint');
        const errorStub = vi.spyOn(TestBed.inject(AlertService), 'error');
        let onErrorCalled = false;

        component.updateAssessmentAfterComplaint({ complaintResponse: new ComplaintResponse(), onSuccess: () => {}, onError: () => (onErrorCalled = true) });

        expect(updateAssessmentAfterComplaintStub).not.toHaveBeenCalled();
        expect(onErrorCalled).toBe(true);
        expect(errorStub).toHaveBeenCalledExactlyOnceWith('error.feedbackCreditsOutOfBounds');
    });

    it('should name the bounds when the server refuses the points after a complaint', () => {
        const unreferencedFeedback = new Feedback();
        unreferencedFeedback.credits = 5;
        unreferencedFeedback.detailText = 'gj';
        unreferencedFeedback.type = FeedbackType.MANUAL_UNREFERENCED;
        component.unreferencedFeedback.set([unreferencedFeedback]);
        vi.spyOn(textAssessmentService, 'updateAssessmentAfterComplaint').mockReturnValue(
            throwError(() => new HttpErrorResponse({ status: 400, error: { errorKey: 'feedbackCreditsOutOfBounds', entityName: 'Feedback' } })),
        );
        const errorStub = vi.spyOn(TestBed.inject(AlertService), 'error');

        component.updateAssessmentAfterComplaint({ complaintResponse: new ComplaintResponse(), onSuccess: () => {}, onError: () => {} });

        expect(errorStub).toHaveBeenCalledExactlyOnceWith('error.feedbackCreditsOutOfBounds');
    });

    it.each(['save', 'submit'] as const)('should name the bounds once when the server refuses the points on %s', async (action) => {
        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
        fixture.changeDetectorRef.detectChanges();
        await fixture.whenStable();
        const unreferencedFeedback = new Feedback();
        unreferencedFeedback.credits = 5;
        unreferencedFeedback.detailText = 'gj';
        unreferencedFeedback.type = FeedbackType.MANUAL_UNREFERENCED;
        component.unreferencedFeedback.set([unreferencedFeedback]);
        vi.spyOn(component, 'assessmentsAreValid').mockReturnValue(true);
        vi.spyOn(textAssessmentService, action).mockReturnValue(
            throwError(() => new HttpErrorResponse({ status: 400, error: { errorKey: 'feedbackCreditsOutOfBounds', skipAlert: true } })),
        );
        const errorStub = vi.spyOn(TestBed.inject(AlertService), 'error');

        component[action]();

        expect(errorStub).toHaveBeenCalledExactlyOnceWith('error.feedbackCreditsOutOfBounds');
    });

    it('should submit the assessment with correct parameters', async () => {
        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
        fixture.detectChanges();
        await fixture.whenStable();

        const result = getLatestSubmissionResult(submission);
        result!.assessmentNote = { id: 1, note: 'Note Text' };
        const textBlockRef = component.textBlockRefs[1];
        textBlockRef.initFeedback();
        textBlockRef.feedback!.detailText = 'my feedback';
        textBlockRef.feedback!.credits = 42;

        const submitStub = vi.spyOn(textAssessmentService, 'submit');
        submitStub.mockReturnValue(of(new HttpResponse({ body: result })));

        component.validateFeedback();
        component.submit();
        expect(submitStub).toHaveBeenCalledWith(
            participation.id!,
            result!.id!,
            [component.textBlockRefs[0].feedback!, textBlockRef.feedback!],
            [component.textBlockRefs[0].block!, textBlockRef.block!],
            result?.assessmentNote.note,
        );
    });

    it('should not submit if result was not saved', () => {
        const submitSpy = vi.spyOn(textAssessmentService, 'submit');
        component.result()!.id = undefined;
        component.submit();
        expect(submitSpy).not.toHaveBeenCalled();
    });

    it('should handle error if saving fails', async () => {
        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
        component.assessmentsAreValid.set(true);
        fixture.detectChanges();
        await fixture.whenStable();

        const error = new HttpErrorResponse({ status: 404 });
        const errorStub = vi.spyOn(textAssessmentService, 'save').mockReturnValue(throwError(() => error));

        component.save();

        expect(errorStub).toHaveBeenCalledOnce();
        expect(component.saveBusy()).toBe(false);
    });

    it('should invoke import example submission', () => {
        component.submission = submission;
        component.exercise = exercise;

        const importStub = vi.spyOn(exampleSubmissionService, 'importExampleSubmission');
        importStub.mockReturnValue(of({}));

        component.useStudentSubmissionAsExampleSubmission();

        expect(importStub).toHaveBeenCalledOnce();
        expect(importStub).toHaveBeenCalledWith(exercise.id, submission.id);
    });

    it('should cancel assessment', async () => {
        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
        fixture.detectChanges();
        await fixture.whenStable();

        const navigateBackSpy = vi.spyOn(component, 'navigateBack');
        const cancelAssessmentStub = vi.spyOn(textAssessmentService, 'cancelAssessment').mockReturnValue(of(undefined));
        const windowConfirmStub = vi.spyOn(window, 'confirm').mockReturnValue(true);

        component.cancel();

        expect(windowConfirmStub).toHaveBeenCalledOnce();
        expect(navigateBackSpy).toHaveBeenCalledOnce();
        expect(cancelAssessmentStub).toHaveBeenCalledOnce();
        expect(cancelAssessmentStub).toHaveBeenCalledWith(participation?.id, submission.id, component.result()?.id);
    });

    it('keeps the assessment usable when cancellation is declined', async () => {
        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
        fixture.detectChanges();
        await fixture.whenStable();
        vi.spyOn(window, 'confirm').mockReturnValue(false);
        const cancelSpy = vi.spyOn(textAssessmentService, 'cancelAssessment');
        const navigateBackSpy = vi.spyOn(component, 'navigateBack');

        component.cancel();

        expect(component.cancelBusy()).toBe(false);
        expect(cancelSpy).not.toHaveBeenCalled();
        expect(navigateBackSpy).not.toHaveBeenCalled();
    });

    it('should go to next submission', async () => {
        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
        const routerSpy = vi.spyOn(router, 'navigate');

        await component['initializeTextSubmissionAssessmentComponent']();
        fixture.detectChanges();
        await fixture.whenStable();

        const url = [
            '/course-management',
            component.courseId.toString(),
            'exams',
            component.examId.toString(),
            'exercise-groups',
            component.exerciseGroupId.toString(),
            'text-exercises',
            exercise.id!.toString(),
            'submissions',
            'new',
            'assessment',
        ];
        const queryParams = { queryParams: { 'correction-round': 0 }, queryParamsHandling: 'merge' };

        component.nextSubmission();
        expect(routerSpy).toHaveBeenCalledOnce();
        expect(routerSpy).toHaveBeenCalledWith(url, queryParams);
    });

    it('should always let instructors override', () => {
        component.exercise!.isAtLeastInstructor = true;
        expect(component.canOverride).toBe(true);
    });

    it('should not allow tutors to override after the assessment due date', () => {
        component.exercise!.isAtLeastInstructor = false;
        component.exercise!.assessmentDueDate = dayjs().subtract(1, 'day');
        component.complaint.set(undefined);
        expect(component.canOverride).toBe(false);
    });

    it('should recalculate text block refs correctly', async () => {
        vi.useFakeTimers();
        component.recalculateTextBlockRefs();
        fixture.detectChanges();
        vi.advanceTimersByTime(300);
        vi.useRealTimers();

        expect(component.textBlockRefs).toHaveLength(2);
        expect(component.unusedTextBlockRefs).toHaveLength(0);
    });

    it('should handle overlapping manual text blocks correctly', async () => {
        const sortAndSetTextBlockRefsSpy = vi.spyOn(TextAssessmentBaseComponent.prototype as any, 'sortAndSetTextBlockRefs');

        // BEGIN: Adding a new block (with feedback) that overlaps with an existing block
        submission.blocks?.push({
            id: 'third text id',
            text: 'text.',
            startIndex: 19,
            endIndex: 24,
            type: TextBlockType.MANUAL,
            submissionId: submission.id,
        } as any as TextBlock);

        getLatestSubmissionResult(submission)?.feedbacks?.push({
            id: 3,
            detailText: 'Third Feedback',
            credits: 0,
            reference: 'third text id',
        } as Feedback);
        // END: Adding a new block (with feedback) that overlaps with an existing block

        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });
        fixture.detectChanges();
        await fixture.whenStable();

        expect(sortAndSetTextBlockRefsSpy).toHaveBeenCalled();

        expect(component.textBlockRefs).toEqual(
            // Checking if sortAndSetTextBlockRefs selected the right TextBlockRef (the one having a feedback)
            // Performing partial match for { block: { text: ...}, feedback: { id: ... } }
            expect.arrayContaining([
                expect.objectContaining({
                    block: expect.objectContaining({ text: 'text.' }),
                    feedback: expect.objectContaining({ id: 3 }),
                }),
            ]),
        );

        // Checking if a new block was added to compensate for the loss of submitted text due to the overlap between blocks
        // Performing partial match for { block: { text: ...} }
        expect(component.textBlockRefs).toEqual(expect.arrayContaining([expect.objectContaining({ block: expect.objectContaining({ text: 'Second ' }) })]));
    });

    it('should retain the full submission when automatic blocks contain other automatic and manual blocks', () => {
        submission.text = 'Strategy explanation.\n\nThe bridge pattern is not behavioral but structural. There are two elements. Only at startup time, they are bound.';
        const bridgeStart = submission.text.indexOf('The bridge');
        const elementsStart = submission.text.indexOf('There are');
        const elementsEnd = submission.text.indexOf(' Only');
        const startupStart = submission.text.indexOf('startup time,');
        const ranges: [number, number, TextBlockType][] = [
            [0, bridgeStart - 2, TextBlockType.AUTOMATIC],
            [bridgeStart, submission.text.length, TextBlockType.AUTOMATIC],
            [elementsStart, elementsEnd, TextBlockType.AUTOMATIC],
            [startupStart, startupStart + 'startup time,'.length, TextBlockType.MANUAL],
        ];
        submission.blocks = ranges.map(([startIndex, endIndex, type]) => {
            const block = new TextBlock();
            block.startIndex = startIndex;
            block.endIndex = endIndex;
            block.type = type;
            block.setTextFromSubmission(submission);
            return block;
        });
        getLatestSubmissionResult(submission)!.feedbacks = [{ reference: submission.blocks[3].id, credits: 1, type: FeedbackType.MANUAL }];

        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });

        expect(component.textBlockRefs.map(({ block }) => block!.text).join('')).toBe(submission.text);
    });

    it('should display and save feedback with missing text blocks without losing points', () => {
        exercise.maxPoints = 4;
        const feedbacks: Feedback[] = [
            { id: 1, reference: 'missing-strategy-block', credits: 1, detailText: 'Correct strategy explanation', type: FeedbackType.MANUAL },
            { id: 2, reference: 'missing-bridge-block', credits: 1, detailText: 'Correct bridge explanation', type: FeedbackType.MANUAL },
            { id: 3, reference: submission.blocks![0].id, credits: 1, type: FeedbackType.MANUAL },
            { id: 4, credits: 0, detailText: 'General feedback', type: FeedbackType.MANUAL_UNREFERENCED },
        ];
        getLatestSubmissionResult(submission)!.feedbacks = feedbacks;
        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });

        expect(component.totalScore()).toBe(3);
        expect(component.allAssessmentFeedbacks()).toHaveLength(4);
        expect(component.unreferencedFeedback()).toEqual([
            { ...feedbacks[0], reference: undefined, type: FeedbackType.MANUAL_UNREFERENCED },
            { ...feedbacks[1], reference: undefined, type: FeedbackType.MANUAL_UNREFERENCED },
            feedbacks[3],
        ]);
        // Loading the editor must not rewrite the original result (also used for complaint comparisons).
        expect(feedbacks[0].reference).toBe('missing-strategy-block');
        const saveSpy = vi.spyOn(textAssessmentService, 'save').mockReturnValue(of(new HttpResponse({ body: component.result()! })));

        component.validateFeedback();
        expect(component.assessmentsAreValid()).toBe(true);
        expect(component.totalScore()).toBe(3);
        component.save();

        expect(saveSpy.mock.calls[0][2]).toEqual(expect.arrayContaining(component.allAssessmentFeedbacks()));
        expect(saveSpy.mock.calls[0][2]).toHaveLength(4);
    });

    it.each([
        { automaticRanges: [[12, 24]], suggestionRanges: [[0, 24]] },
        {
            automaticRanges: [],
            suggestionRanges: [
                [0, 20],
                [10, 24],
            ],
        },
        {
            automaticRanges: [],
            suggestionRanges: [
                [10, 24],
                [0, 24],
            ],
        },
        {
            automaticRanges: [],
            suggestionRanges: [
                [10, 24],
                [5, 15],
            ],
        },
    ])('should preserve inline references through suggestion resizing, saving and reloading ($suggestionRanges)', ({ automaticRanges, suggestionRanges }) => {
        component.textBlockRefs = automaticRanges.map(([start, end]) => {
            const block = new TextBlock();
            block.startIndex = start;
            block.endIndex = end;
            block.type = TextBlockType.AUTOMATIC;
            block.setTextFromSubmission(submission);
            return new TextBlockRef(block);
        });
        component.unusedTextBlockRefs = [];
        component.unreferencedFeedback.set([]);
        const suggestions = suggestionRanges.map(([start, end]) => {
            const ref = createTextBlockRefWithFeedbackFromTo(start, end);
            ref.block!.setTextFromSubmission(submission);
            ref.feedback!.reference = ref.block!.id;
            ref.feedback!.type = FeedbackType.MANUAL;
            ref.feedback!.text = 'FeedbackSuggestion:accepted:Explanation';
            return ref;
        });
        const originalReferences = suggestions.map(({ feedback }) => feedback!.reference);
        vi.spyOn(athenaService, 'getTextFeedbackSuggestions').mockReturnValue(of(suggestions));

        component.loadFeedbackSuggestions();

        // Each scenario resizes an incoming or existing suggestion, which changes its block ID.
        expect(suggestions.some(({ block }, index) => block!.id !== originalReferences[index])).toBe(true);
        for (const { block, feedback } of component.textBlockRefs) {
            if (feedback) {
                expect(feedback.reference).toBe(block!.id);
            }
        }
        component.save();
        const request = TestBed.inject(HttpTestingController).expectOne({
            method: 'PUT',
            url: `api/text/participations/${participation.id}/results/${component.result()!.id}/text-assessment`,
        });
        const body = request.request.body as { textBlocks: TextBlock[]; feedbacks: Feedback[] };
        expect(body.feedbacks).toHaveLength(suggestions.length);
        expect(body.feedbacks.every(({ reference }) => body.textBlocks.some(({ id }) => id === reference))).toBe(true);
        request.flush({ id: component.result()!.id, correctionRound: 0, feedbacks: body.feedbacks });
        // The server defaults custom blocks without an explicit type to MANUAL.
        body.textBlocks.forEach((block) => (block.type ??= TextBlockType.MANUAL));
        submission.blocks = body.textBlocks;
        component.textBlockRefs = [];
        component.unusedTextBlockRefs = [];

        component['setPropertiesFromServerResponse']({ participation, correctionRound: 0 });

        expect(component.unreferencedFeedback()).toEqual([]);
        expect(component.textBlockRefs.filter(({ feedback }) => !!feedback)).toHaveLength(suggestions.length);
        expect(component.totalScore()).toBe(suggestions.length);
        expect(component.textBlockRefs.map(({ block }) => block!.text).join('')).toBe(submission.text);
    });

    it('should load feedback suggestions', async () => {
        // preparation already added an assessment, but we need to remove it to test the loading
        component.textBlockRefs = [];
        component.unreferencedFeedback.set([]);
        const feedbackSuggestionTextBlockRef = createTextBlockRefWithFeedbackFromTo(0, 10);
        feedbackSuggestionTextBlockRef.feedback!.text = "I'm a feedback suggestion";
        const athenaServiceFeedbackSuggestionsStub = vi.spyOn(athenaService, 'getTextFeedbackSuggestions').mockReturnValue(of([feedbackSuggestionTextBlockRef]));
        component.loadFeedbackSuggestions();
        fixture.detectChanges();
        await fixture.whenStable();
        expect(athenaServiceFeedbackSuggestionsStub).toHaveBeenCalled();
        expect(component.textBlockRefs[0].feedback?.text).toEqual(feedbackSuggestionTextBlockRef.feedback!.text);
    });

    it('should cancel a pending feedback-suggestions request when the component is reused for a new submission', async () => {
        component.textBlockRefs = [];
        component.unreferencedFeedback.set([]);
        const subject = new Subject<(TextBlockRef | Feedback)[]>();
        vi.spyOn(athenaService, 'getTextFeedbackSuggestions').mockReturnValue(subject.asObservable());

        component.loadFeedbackSuggestions();
        // The component is reused for a new assessment before the stale request resolves.
        component['resetComponent']();

        const feedbackSuggestionTextBlockRef = createTextBlockRefWithFeedbackFromTo(0, 10);
        subject.next([feedbackSuggestionTextBlockRef]);
        subject.complete();
        await fixture.whenStable();

        // The stale response must not leak into the reused component's state.
        expect(component.textBlockRefs).toHaveLength(0);
    });

    it.each([
        // No existing blocks
        { input: [], output: [] },
        // Only one block, no possibility for overlap
        { input: [[0, 10]], output: [[0, 10]] },
        // Two blocks, no overlap
        {
            input: [
                [0, 10],
                [10, 20],
            ],
            output: [
                [0, 10],
                [10, 20],
            ],
        },
        // Two blocks, no overlap
        {
            input: [
                [0, 10],
                [11, 20],
            ],
            output: [
                [0, 10],
                [11, 20],
            ],
        },
        // Two blocks, overlap
        {
            input: [
                [0, 10],
                [5, 15],
            ],
            output: [
                [0, 5],
                [5, 15],
            ],
        },
        // Two blocks, full overlap
        {
            input: [
                [0, 10],
                [5, 7],
            ],
            output: [
                [0, 5],
                [5, 7],
                [7, 10],
            ],
        },
        // Two blocks, wrong order
        {
            input: [
                [10, 20],
                [0, 5],
            ],
            output: [
                [0, 5],
                [10, 20],
            ],
        },
        // Two blocks, same start index
        {
            input: [
                [5, 15],
                [5, 10],
            ],
            output: [
                [5, 10],
                [10, 15],
            ],
        },
        // Two blocks, same end index
        {
            input: [
                [377, 719],
                [453, 719],
            ],
            output: [
                [377, 453],
                [453, 719],
            ],
        },
        // Two blocks, same end index, wrong order
        {
            input: [
                [453, 719],
                [377, 719],
            ],
            output: [
                [377, 453],
                [453, 719],
            ],
        },
        // Two blocks, shifted
        {
            input: [
                [6, 11],
                [5, 10],
            ],
            output: [
                [5, 10],
                [10, 11],
            ],
        },
        // Three blocks, overlap
        {
            input: [
                [0, 10],
                [5, 15],
                [15, 20],
            ],
            output: [
                [0, 5],
                [5, 15],
                [15, 20],
            ],
        },
        // Two blocks with exact overlap
        {
            input: [
                [3, 10],
                [3, 10],
            ],
            output: [[3, 10]],
        },
    ])('should never create overlapping blocks even with overlapping feedback suggestions', ({ input, output }: { input: number[][]; output: number[][] }) => {
        // preparation already added an assessment, but we need to remove it to test the loading
        component.textBlockRefs = [];
        component.unreferencedFeedback.set([]);

        // Set up initial state with an existing text block that doesn't overlap
        const feedbackSuggestions = input.map(([start, end]) => createTextBlockRefWithFeedbackFromTo(start, end));

        vi.spyOn(athenaService, 'getTextFeedbackSuggestions').mockReturnValue(of(feedbackSuggestions));

        component.loadFeedbackSuggestions();

        // No block should overlap with any other block
        const blocks = component.textBlockRefs.map((ref) => ref.block);
        let lastEndIndex = 0;
        for (const block of blocks) {
            expect(block!.startIndex).toBeGreaterThanOrEqual(lastEndIndex);
            lastEndIndex = block!.endIndex!;
        }

        // All blocks should be in the output
        expect(blocks).toHaveLength(output.length);
        for (const [index, block] of blocks.entries()) {
            expect(block!.startIndex).toEqual(output[index][0]);
            expect(block!.endIndex).toEqual(output[index][1]);
        }
    });

    it('should not load feedback suggestions if there already are assessments', async () => {
        // preparation already added an assessment
        const athenaServiceFeedbackSuggestionsSpy = vi.spyOn(athenaService, 'getTextFeedbackSuggestions');
        component.loadFeedbackSuggestions();
        fixture.detectChanges();
        await fixture.whenStable();
        expect(athenaServiceFeedbackSuggestionsSpy).not.toHaveBeenCalled();
    });

    it('should validate assessments on component init', async () => {
        component.assessmentsAreValid.set(false);
        await component['initializeTextSubmissionAssessmentComponent']();
        expect(component.assessmentsAreValid()).toBe(true);
    });

    it('should allow overriding directly after submitting', async () => {
        component.isAssessor.set(true);
        component.submit();
        expect(component.canOverride).toBe(true);
    });

    it('should not invalidate assessment after saving', async () => {
        component.save();
        expect(component.assessmentsAreValid()).toBe(true);
    });

    describe('assessor AI Experience opt-in hint', () => {
        let aiExperienceOptInService: AiExperienceOptInService;

        beforeEach(() => {
            aiExperienceOptInService = TestBed.inject(AiExperienceOptInService);
            component.exercise = cloneWith(exercise, { course: { ...exercise.course, athenaGradingFeedbackEnabled: true } as Course }) as TextExercise;
        });

        it('should require opt-in when the assessor has not accepted AI usage', () => {
            vi.spyOn(aiExperienceOptInService, 'hasAcceptedAiUsage').mockReturnValue(false);
            expect(component.requiresAiExperienceOptIn()).toBe(true);
        });

        it('should not require opt-in when the assessor has accepted AI usage', () => {
            vi.spyOn(aiExperienceOptInService, 'hasAcceptedAiUsage').mockReturnValue(true);
            expect(component.requiresAiExperienceOptIn()).toBe(false);
        });

        it('should not require opt-in when feedback suggestions are not enabled for the course', () => {
            component.exercise = cloneWith(exercise, { course: { ...exercise.course, athenaGradingFeedbackEnabled: false } as Course }) as TextExercise;
            vi.spyOn(aiExperienceOptInService, 'hasAcceptedAiUsage').mockReturnValue(false);
            expect(component.requiresAiExperienceOptIn()).toBe(false);
        });

        it('should report feedback suggestions not enabled when the Athena module is inactive, even if the course flag is set', () => {
            vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [] } as unknown as ProfileInfo);
            expect(component.isFeedbackSuggestionsEnabled()).toBe(false);
        });

        it('should reflect a new exercise assigned after the predicates were already read, as happens when "Assess Next" reuses the component', () => {
            vi.spyOn(aiExperienceOptInService, 'hasAcceptedAiUsage').mockReturnValue(false);
            expect(component.requiresAiExperienceOptIn()).toBe(true);

            component.exercise = cloneWith(exercise, { course: { ...exercise.course, athenaGradingFeedbackEnabled: false } as Course }) as TextExercise;

            expect(component.isFeedbackSuggestionsEnabled()).toBe(false);
            expect(component.requiresAiExperienceOptIn()).toBe(false);
        });

        it('should reload feedback suggestions once the assessor opts in via the hint', () => {
            const loadFeedbackSuggestionsSpy = vi.spyOn(component, 'loadFeedbackSuggestions');
            vi.spyOn(aiExperienceOptInService, 'promptForAiUsage').mockImplementation((onAccepted) => onAccepted());

            component.onOptInToAiFeedbackSuggestions();

            expect(aiExperienceOptInService.promptForAiUsage).toHaveBeenCalled();
            expect(loadFeedbackSuggestionsSpy).toHaveBeenCalled();
        });

        it('should not load feedback suggestions for another submission loaded while the opt-in prompt was open', () => {
            const loadFeedbackSuggestionsSpy = vi.spyOn(component, 'loadFeedbackSuggestions');
            let onAccepted: () => void = () => {};
            vi.spyOn(aiExperienceOptInService, 'promptForAiUsage').mockImplementation((callback) => (onAccepted = callback));

            component.onOptInToAiFeedbackSuggestions();
            component.submission = { id: (component.submission?.id ?? 0) + 1 } as TextSubmission;
            onAccepted();

            expect(loadFeedbackSuggestionsSpy).not.toHaveBeenCalled();
        });
    });
});

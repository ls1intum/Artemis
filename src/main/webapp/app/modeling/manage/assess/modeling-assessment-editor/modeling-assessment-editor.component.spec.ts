import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, ParamMap, Router, RouterModule, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { AssessmentLayoutComponent } from 'app/assessment/manage/assessment-layout/assessment-layout.component';
import { ComplaintService, EntityResponseType } from 'app/assessment/shared/services/complaint.service';
import { AccountService } from 'app/core/auth/account.service';
import { JhiLanguageHelper } from 'app/core/language/shared/language.helper';
import { ComplaintResponse } from 'app/assessment/shared/entities/complaint-response.model';
import { Complaint } from 'app/assessment/shared/entities/complaint.model';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER, Feedback, FeedbackHighlightColor, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { Participation, ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { getLatestSubmissionResult } from 'app/exercise/shared/entities/submission/submission.model';
import { ModelingAssessmentEditorComponent } from 'app/modeling/manage/assess/modeling-assessment-editor/modeling-assessment-editor.component';
import { ModelingAssessmentService } from 'app/modeling/manage/assess/modeling-assessment.service';
import { ModelingSubmissionService } from 'app/modeling/overview/modeling-submission/modeling-submission.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { SubmissionService } from 'app/exercise/submission/submission.service';
import { MockComponent, MockProvider } from 'ng-mocks';
import { ModelingAssessmentComponent } from 'app/modeling/manage/assess/modeling-assessment.component';
import { UnreferencedFeedbackComponent } from 'app/exercise/unreferenced-feedback/unreferenced-feedback.component';
import { ExampleSubmissionApi } from 'app/openapi/api/example-submission-api';
import dayjs from 'dayjs/esm';
import { AssessmentAfterComplaint, ComplaintsForTutorComponent } from 'app/assessment/manage/complaints-for-tutor/complaints-for-tutor.component';
import { AssessmentComplaintAlertComponent } from 'app/assessment/manage/assessment-complaint-alert/assessment-complaint-alert.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING } from 'app/assessment/shared/util/assessment-availability.util';
import { ApollonEditor } from '@tumaet/apollon';
import { UMLDiagramType } from '@tumaet/apollon/model';
import { By } from '@angular/platform-browser';
import { Location } from '@angular/common';
import { AthenaService } from 'app/assessment/shared/services/athena.service';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { TextAssessmentAnalytics } from 'app/text/manage/assess/analytics/text-assessment-analytics.service';
import { ComplaintDTO } from 'app/assessment/shared/entities/complaint-dto.model';
import { AiExperienceOptInService } from 'app/logos/ai-experience-opt-in.service';
import { LLMSelectionDecision } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { MODULE_FEATURE_ATHENA } from 'app/app.constants';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { deepClone } from 'app/foundation/util/deep-clone.util';

describe('ModelingAssessmentEditorComponent', () => {
    let component: ModelingAssessmentEditorComponent;
    let fixture: ComponentFixture<ModelingAssessmentEditorComponent>;
    let service: ModelingAssessmentService;
    let mockAuth: MockAccountService;
    let modelingSubmissionService: ModelingSubmissionService;
    let athenaService: AthenaService;
    let complaintService: ComplaintService;
    let modelingSubmissionSpy: ReturnType<typeof vi.spyOn>;
    let complaintSpy: ReturnType<typeof vi.spyOn>;
    let router: Router;
    let submissionService: SubmissionService;
    let exampleSubmissionService: ExampleSubmissionApi;
    let paramMapSubject: BehaviorSubject<ParamMap>;
    let queryParamMapSubject: BehaviorSubject<ParamMap>;

    beforeEach(() => {
        vi.spyOn(ApollonEditor.prototype, 'subscribeToModelChange').mockReturnValue(undefined as any);
        paramMapSubject = new BehaviorSubject(convertToParamMap({}));
        queryParamMapSubject = new BehaviorSubject(convertToParamMap({}));
        TestBed.configureTestingModule({
            imports: [
                RouterModule.forRoot([]),
                ModelingAssessmentEditorComponent,
                MockComponent(AssessmentLayoutComponent),
                MockComponent(ModelingAssessmentComponent),
                MockComponent(UnreferencedFeedbackComponent),
            ],
            providers: [
                JhiLanguageHelper,
                {
                    provide: ActivatedRoute,
                    useValue: {
                        paramMap: paramMapSubject.asObservable(),
                        queryParamMap: queryParamMapSubject.asObservable(),
                        params: of({}),
                        queryParams: of({}),
                        snapshot: {
                            paramMap: convertToParamMap({}),
                            queryParamMap: convertToParamMap({}),
                            queryParams: { 'correction-round': '0', testRun: 'false' },
                        },
                        parent: {
                            paramMap: of(convertToParamMap({})),
                        },
                    },
                },
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: ProfileService, useClass: MockProfileService },
                MockProvider(TextAssessmentAnalytics),
                MockProvider(DeleteDialogService),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });
        // The editor imports the modeling assessment itself, so the mock above does not replace it there. Rendering the real
        // Apollon editor in jsdom makes every change of the submission take minutes inside the nested workspace panels.
        TestBed.overrideComponent(ModelingAssessmentEditorComponent, {
            remove: { imports: [ModelingAssessmentComponent] },
            add: { imports: [MockComponent(ModelingAssessmentComponent)] },
        });

        fixture = TestBed.createComponent(ModelingAssessmentEditorComponent);
        component = fixture.componentInstance;
        service = TestBed.inject(ModelingAssessmentService);
        modelingSubmissionService = TestBed.inject(ModelingSubmissionService);
        athenaService = TestBed.inject(AthenaService);
        complaintService = TestBed.inject(ComplaintService);
        submissionService = TestBed.inject(SubmissionService);
        mockAuth = TestBed.inject(AccountService) as any as MockAccountService;
        exampleSubmissionService = TestBed.inject(ExampleSubmissionApi);
        mockAuth.hasAnyAuthorityDirect([]);
        mockAuth.identity();
        // Athena active by default; the "module inactive" case is covered explicitly below.
        vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATHENA] } as ProfileInfo);
        fixture.detectChanges();

        router = TestBed.inject(Router);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    const getSubmissionWithData = (): ModelingSubmission => {
        return {
            id: 1,
            submitted: true,
            type: 'MANUAL',
            text: 'Test\n\nTest\n\nTest',
            participation: {
                type: ParticipationType.SOLUTION,
                exercise: {
                    id: 1,
                    problemStatement: 'problem',
                    gradingInstructions: 'grading',
                    title: 'title',
                    shortName: 'name',
                    exerciseGroup: {
                        exam: {
                            course: new Course(),
                        } as unknown as Exam,
                    } as unknown as ExerciseGroup,
                } as unknown as Exercise,
            } as unknown as Participation,
            results: [
                {
                    id: 2374,
                    correctionRound: 0,
                    score: 8,
                    rated: true,
                    hasComplaint: true,
                    feedbacks: [
                        {
                            id: 2,
                            detailText: 'Feedback',
                            credits: 1,
                            reference: 'path',
                        } as Feedback,
                    ],
                } as unknown as Result,
            ],
        } as unknown as ModelingSubmission;
    };

    it('should show the complaint as a tab of the details panel, not beside the diagram or as an alert', async () => {
        vi.spyOn(modelingSubmissionService, 'getSubmission').mockReturnValue(of(getSubmissionWithData()));
        vi.spyOn(complaintService, 'findBySubmissionIdForAssessment').mockReturnValue(
            of({ body: { id: 1, complaintText: 'Why only 80%?' } as ComplaintDTO } as HttpResponse<ComplaintDTO>),
        );

        component.ngOnInit();
        await fixture.whenStable();
        fixture.detectChanges();

        const layout = fixture.debugElement.query(By.directive(AssessmentLayoutComponent)).componentInstance as AssessmentLayoutComponent;
        expect(layout.showComplaintSection()).toBe(false);

        const canvas = fixture.debugElement.query(By.css('[assessmentWorkspaceCanvas]'));
        expect(canvas.query(By.directive(ComplaintsForTutorComponent))).toBeNull();

        const pane = fixture.debugElement.query(By.css('[assessmentWorkspaceDetails]'));
        expect(pane).not.toBeNull();
        expect(pane.query(By.css('jhi-complaints-for-tutor-form'))).not.toBeNull();
        expect(fixture.debugElement.query(By.directive(AssessmentComplaintAlertComponent))).toBeNull();
    });

    it('should rewrite only the new segment of the assessment path once a random submission is locked', async () => {
        const location = TestBed.inject(Location);
        const go = vi.spyOn(location, 'go').mockImplementation(() => {});
        component.courseId = 1;
        component.exerciseId = 7;
        vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(getSubmissionWithData()));

        component['loadRandomSubmission'](7);
        await fixture.whenStable();

        expect(go).toHaveBeenCalledExactlyOnceWith('/course-management/1/modeling-exercises/7/submissions/1/assessment?correction-round=0&testRun=false');
    });

    describe('ngOnInit tests', () => {
        it('ngOnInit', async () => {
            modelingSubmissionSpy = vi.spyOn(modelingSubmissionService, 'getSubmission');
            complaintSpy = vi.spyOn(complaintService, 'findBySubmissionIdForAssessment');
            const submission = getSubmissionWithData();

            modelingSubmissionSpy.mockReturnValue(of(submission));
            const complaintDTO = <ComplaintDTO>{ id: 1, complaintText: 'Why only 80%?' };
            complaintSpy.mockReturnValue(of({ body: complaintDTO } as HttpResponse<ComplaintDTO>));

            const handleFeedbackSpy = vi.spyOn(submissionService, 'handleFeedbackCorrectionRoundTag');
            const verifyFeedbackSpy = vi.spyOn(component, 'validateFeedback');

            component.ngOnInit();
            await fixture.whenStable();
            expect(modelingSubmissionSpy).toHaveBeenCalledOnce();
            expect(component.isLoading()).toBe(false);
            expect(component.complaint()).toMatchObject({
                id: complaintDTO.id,
                complaintText: complaintDTO.complaintText,
                result: component.result(),
            });
            modelingSubmissionSpy.mockRestore();
            expect(handleFeedbackSpy).toHaveBeenCalledTimes(2);
            expect(verifyFeedbackSpy).toHaveBeenCalledOnce();
            expect(component.assessmentsAreValid()).toBe(true);
        });

        it.each([
            { param: '1', expectedRound: 1, description: 'a usable round' },
            { param: undefined, expectedRound: 0, description: 'an absent round' },
            { param: '   ', expectedRound: 0, description: 'a whitespace only round' },
            { param: 'abc', expectedRound: 0, description: 'a round that is not a number' },
            { param: '1.5', expectedRound: 0, description: 'a fractional round' },
            { param: '-1', expectedRound: 0, description: 'a negative round' },
            { param: '1e3', expectedRound: 0, description: 'an exponential round' },
        ])('should request the submission for $description', async ({ param, expectedRound }) => {
            // The round is requested from the server and then used to index the loaded results, so an unusable value must
            // not travel on as NaN, a fraction or a negative number. The URL decides, and no usable value means the
            // first round, so the same URL always opens the same round (#13396).
            // The component is already initialized by the fixture, so the route is driven instead of calling ngOnInit
            // again, which would subscribe a second time and load twice.
            const getSubmissionSpy = vi.spyOn(modelingSubmissionService, 'getSubmission').mockReturnValue(of(getSubmissionWithData()));
            queryParamMapSubject.next(convertToParamMap(param === undefined ? {} : { 'correction-round': param }));
            paramMapSubject.next(convertToParamMap({ submissionId: '2', courseId: '1', exerciseId: '1' }));
            await fixture.whenStable();

            expect(component.correctionRound()).toBe(expectedRound);
            expect(getSubmissionSpy).toHaveBeenCalledExactlyOnceWith(2, expectedRound, 0);
        });

        it('should keep the round it loaded when only the correction round in the url changes', async () => {
            // This component has no resolver, so a `correction-round` that changes on its own — reachable only by
            // hand-editing the address bar — starts no new load. The round it shows must then stay the round the
            // submission was requested with, because the same value indexes the results of that submission.
            const getSubmissionSpy = vi.spyOn(modelingSubmissionService, 'getSubmission').mockReturnValue(of(getSubmissionWithData()));
            queryParamMapSubject.next(convertToParamMap({ 'correction-round': '1' }));
            paramMapSubject.next(convertToParamMap({ submissionId: '2', courseId: '1', exerciseId: '1' }));
            await fixture.whenStable();
            expect(component.correctionRound()).toBe(1);

            queryParamMapSubject.next(convertToParamMap({ 'correction-round': '0' }));
            await fixture.whenStable();

            expect(component.correctionRound()).toBe(1);
            expect(getSubmissionSpy).toHaveBeenCalledExactlyOnceWith(2, 1, 0);
        });

        it('should leave the loading state when there is no submission to assess', async () => {
            // Both loading flags start out set, and the empty state only renders once they are cleared, so returning
            // without clearing them left the page blank instead of saying that there is nothing to assess.
            vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(undefined));
            component.modelingExercise.set({ id: 1, feedbackSuggestionModule: 'module' } as unknown as ModelingExercise);
            component.isAssessor.set(true);
            component.hasAutomaticFeedback.set(true);

            paramMapSubject.next(convertToParamMap({ submissionId: 'new', courseId: '1', exerciseId: '1' }));
            await fixture.whenStable();

            expect(component.submission()).toBeUndefined();
            expect(component.loadingInitialSubmission()).toBe(false);
            expect(component.isLoading()).toBe(false);
            // Regression: stale exercise/assessor/feedback state from a previous submission must not keep the
            // opt-in banner alive, and fetchAndApplyFeedbackSuggestions() must no longer be callable without a submission.
            expect(component.modelingExercise()).toBeUndefined();
            expect(component.isAssessor()).toBe(false);
            expect(component.hasAutomaticFeedback()).toBe(false);
            expect(component.requiresAiExperienceOptIn()).toBe(false);
        });

        it('wrongly call ngOnInit and throw exception', async () => {
            modelingSubmissionSpy = vi.spyOn(modelingSubmissionService, 'getSubmission');
            const response = new HttpErrorResponse({ status: 403 });
            modelingSubmissionSpy.mockReturnValue(throwError(() => response));

            component.ngOnInit();
            await fixture.whenStable();
            expect(modelingSubmissionSpy).toHaveBeenCalledOnce();
            modelingSubmissionSpy.mockRestore();
        });

        it('should explain the wait on the page when the exam is not over yet, instead of claiming the submission was not found', async () => {
            const alertService = TestBed.inject(AlertService);
            const errorSpy = vi.spyOn(alertService, 'error');
            const response = new HttpErrorResponse({
                status: 403,
                error: { errorKey: ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING, params: { date: '2026-08-01T10:00:00Z' } },
            });
            vi.spyOn(modelingSubmissionService, 'getSubmission').mockReturnValue(throwError(() => response));

            component.ngOnInit();
            await fixture.whenStable();

            expect(component.assessmentNotPossibleYet()).toEqual({ translationKey: `error.${ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING}`, date: '2026-08-01T10:00:00Z' });
            expect(component.submission()).toBeUndefined();
            expect(errorSpy).not.toHaveBeenCalled();
        });

        it('should clear the explanation when the next submission is loaded into the reused component', async () => {
            const response = new HttpErrorResponse({
                status: 403,
                error: { errorKey: ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING, params: { date: '2026-08-01T10:00:00Z' } },
            });
            vi.spyOn(modelingSubmissionService, 'getSubmission')
                .mockReturnValueOnce(throwError(() => response))
                .mockReturnValue(of(getSubmissionWithData()));

            component.ngOnInit();
            await fixture.whenStable();
            expect(component.assessmentNotPossibleYet()).toBeDefined();

            paramMapSubject.next(convertToParamMap({ submissionId: '2', courseId: '1', exerciseId: '1' }));
            await fixture.whenStable();

            expect(component.assessmentNotPossibleYet()).toBeUndefined();
            expect(component.submission()).toBeDefined();
        });

        it('should clear feedback when the next submission has no feedback', async () => {
            const firstSubmission = getSubmissionWithData();
            const secondSubmission = deepClone(firstSubmission);
            secondSubmission.id = 2;
            secondSubmission.results = [{ id: 2375, correctionRound: 0, feedbacks: [] } as unknown as Result];
            vi.spyOn(modelingSubmissionService, 'getSubmission').mockReturnValueOnce(of(firstSubmission)).mockReturnValueOnce(of(secondSubmission));

            component.ngOnInit();
            await fixture.whenStable();
            expect(component.referencedFeedback).toHaveLength(1);
            component.loadingFeedbackSuggestions.set(true);
            component.highlightedElements.set(new Map([['element', 'red']]));
            component.hasAutomaticFeedback.set(true);

            paramMapSubject.next(convertToParamMap({ submissionId: '2', courseId: '1', exerciseId: '1' }));
            await fixture.whenStable();

            expect(component.referencedFeedback).toHaveLength(0);
            expect(component.unreferencedFeedback()).toHaveLength(0);
            expect(component.loadingFeedbackSuggestions()).toBe(false);
            expect(component.highlightedElements()).toBeUndefined();
            expect(component.hasAutomaticFeedback()).toBe(false);
        });

        it('should fetch feedback suggestions when Athena grading feedback is enabled and only automatic feedback exists', async () => {
            // Every other test here uses a course with athenaGradingFeedbackEnabled left unset, so the suggestion
            // fetch this component triggers after loading a submission (only for assessments that are still new) was
            // never exercised.
            const submission = getSubmissionWithData();
            (submission.participation!.exercise as Exercise).exerciseGroup!.exam!.course!.athenaGradingFeedbackEnabled = true;
            submission.results![0].feedbacks = [];
            vi.spyOn(modelingSubmissionService, 'getSubmission').mockReturnValue(of(submission));
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            const suggestion = { ...new Feedback(), reference: 'element:1', type: FeedbackType.MANUAL };
            const suggestionsSpy = vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([suggestion]));

            component.ngOnInit();
            await fixture.whenStable();

            expect(suggestionsSpy).toHaveBeenCalledOnce();
            expect(component.referencedFeedback).toContainEqual(suggestion);
            expect(component.loadingFeedbackSuggestions()).toBe(false);
        });

        it('should make the assessment valid as soon as the suggestions are applied, without editing a feedback first', async () => {
            const submission = getSubmissionWithData();
            (submission.participation!.exercise as Exercise).exerciseGroup!.exam!.course!.athenaGradingFeedbackEnabled = true;
            submission.results![0].feedbacks = [];
            vi.spyOn(modelingSubmissionService, 'getSubmission').mockReturnValue(of(submission));
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            // Like every suggestion Athena returns, it comes with points and a description
            const suggestion = { ...new Feedback(), reference: 'element:1', credits: 2, detailText: 'The association is missing.', type: FeedbackType.MANUAL };
            vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([suggestion]));

            component.ngOnInit();
            await fixture.whenStable();

            // The suggestion is part of the assessment ...
            expect(component.referencedFeedback).toContainEqual(suggestion);
            // ... and so is the validity that enables the Submit button, which used to stay false until a feedback was edited.
            expect(component.assessmentsAreValid()).toBe(true);
        });

        it('should keep the assessment invalid when a suggestion has no credits yet', async () => {
            const submission = getSubmissionWithData();
            (submission.participation!.exercise as Exercise).exerciseGroup!.exam!.course!.athenaGradingFeedbackEnabled = true;
            submission.results![0].feedbacks = [];
            vi.spyOn(modelingSubmissionService, 'getSubmission').mockReturnValue(of(submission));
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            const suggestion = { ...new Feedback(), reference: 'element:1', credits: undefined, type: FeedbackType.MANUAL };
            vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([suggestion]));

            component.ngOnInit();
            await fixture.whenStable();

            expect(component.assessmentsAreValid()).toBe(false);
        });

        it('should not re-fetch feedback suggestions when the submission already has a persisted adapted suggestion', async () => {
            // Referenced modeling suggestions are typed AUTOMATIC, so a saved adapted suggestion alone still looked
            // like "only automatic feedback" (a fresh assessment) to the old gate, causing it to refetch and
            // duplicate the suggestion - and its credits - on every reload.
            const submission = getSubmissionWithData();
            (submission.participation!.exercise as Exercise).exerciseGroup!.exam!.course!.athenaGradingFeedbackEnabled = true;
            submission.results![0].feedbacks = [
                { id: 3, reference: 'element:1', type: FeedbackType.AUTOMATIC, credits: 2, text: `${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Adapted suggestion` } as Feedback,
            ];
            vi.spyOn(modelingSubmissionService, 'getSubmission').mockReturnValue(of(submission));
            const suggestionsSpy = vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([new Feedback()]));

            component.ngOnInit();
            await fixture.whenStable();

            expect(suggestionsSpy).not.toHaveBeenCalled();
            expect(component.result()?.feedbacks).toHaveLength(1);
        });

        it('should not fetch feedback suggestions when Athena grading feedback is disabled', async () => {
            const submission = getSubmissionWithData();
            submission.results![0].feedbacks = [];
            vi.spyOn(modelingSubmissionService, 'getSubmission').mockReturnValue(of(submission));
            const suggestionsSpy = vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([new Feedback()]));

            component.ngOnInit();
            await fixture.whenStable();

            expect(suggestionsSpy).not.toHaveBeenCalled();
        });

        it('call ngOnInit with submissionId set to new', async () => {
            paramMapSubject.next(
                convertToParamMap({
                    submissionId: 'new',
                    courseId: '1',
                    exerciseId: '1',
                }),
            );

            const mockSubmission: ModelingSubmission = {
                id: 123,
                submitted: true,
                participation: {
                    exercise: {
                        id: 1,
                        type: 'modeling',
                    } as unknown as Exercise,
                },
            } as ModelingSubmission;

            const modelingSubmissionSpy = vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(mockSubmission));
            vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([new Feedback(), new Feedback()]));

            component.ngOnInit();
            await fixture.whenStable();

            expect(modelingSubmissionSpy).toHaveBeenCalledOnce();
            expect(component.submission()).toBe(mockSubmission);
            expect(component.assessmentsAreValid()).toBe(false);
        });

        it('should not automatically fetch feedback suggestions when the assessor has not accepted AI usage', async () => {
            vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATHENA] } as ProfileInfo);
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(false);
            paramMapSubject.next(convertToParamMap({ submissionId: 'new', courseId: '1', exerciseId: '1' }));

            const mockSubmission: ModelingSubmission = {
                id: 123,
                submitted: true,
                participation: {
                    exercise: { id: 1, type: 'modeling', feedbackSuggestionModule: 'modeling' } as unknown as Exercise,
                },
            } as ModelingSubmission;
            vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(mockSubmission));
            const suggestionsSpy = vi.spyOn(athenaService, 'getModelingFeedbackSuggestions');

            component.ngOnInit();
            await fixture.whenStable();

            expect(suggestionsSpy).not.toHaveBeenCalled();
        });

        it('should automatically fetch feedback suggestions once Athena is active and the assessor has accepted AI usage', async () => {
            vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATHENA] } as ProfileInfo);
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            paramMapSubject.next(convertToParamMap({ submissionId: 'new', courseId: '1', exerciseId: '1' }));

            const mockSubmission: ModelingSubmission = {
                id: 123,
                submitted: true,
                participation: {
                    exercise: { id: 1, type: 'modeling', feedbackSuggestionModule: 'modeling', course: { athenaGradingFeedbackEnabled: true } } as unknown as Exercise,
                },
            } as ModelingSubmission;
            vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(mockSubmission));
            const suggestionsSpy = vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([]));

            component.ngOnInit();
            await fixture.whenStable();

            expect(suggestionsSpy).toHaveBeenCalled();
        });

        it('should merge unreferenced Athena feedback suggestions directly into the editable unreferenced feedback list', async () => {
            vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATHENA] } as ProfileInfo);
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            paramMapSubject.next(
                convertToParamMap({
                    submissionId: 'new',
                    courseId: '1',
                    exerciseId: '1',
                }),
            );

            const mockSubmission: ModelingSubmission = {
                id: 123,
                submitted: true,
                participation: {
                    exercise: {
                        id: 1,
                        type: 'modeling',
                        course: { athenaGradingFeedbackEnabled: true },
                    } as unknown as Exercise,
                },
                results: [{ id: 55, feedbacks: [], correctionRound: 0 } as unknown as Result],
            } as ModelingSubmission;

            const unreferencedSuggestion = { id: 42, credits: 1, text: 'FeedbackSuggestion:accepted:Suggestion', type: FeedbackType.MANUAL_UNREFERENCED } as Feedback;

            vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(mockSubmission));
            vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([unreferencedSuggestion]));

            component.ngOnInit();
            await fixture.whenStable();

            // The suggestion must land directly in the editable feedback list (auto-accepted), not in a separate pending list.
            expect(component.unreferencedFeedback()).toHaveLength(1);
            expect(component.unreferencedFeedback()[0]?.id).toBe(unreferencedSuggestion.id);
            expect(component.result()?.feedbacks).toContainEqual(unreferencedSuggestion);
        });

        it('should re-check the AI Experience choice before auto-fetching, so a No AI choice made in another tab is honored', async () => {
            // Regression test: the assessor accepted AI usage earlier, but switched to No AI in another tab since;
            // this tab's cached AiExperienceOptInService state is still stale until refreshed.
            vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATHENA] } as ProfileInfo);
            const refreshSpy = vi.spyOn(TestBed.inject(AiExperienceOptInService), 'refreshAiExperience').mockImplementation(() => {
                vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(false);
                return of(LLMSelectionDecision.NO_AI);
            });
            paramMapSubject.next(convertToParamMap({ submissionId: 'new', courseId: '1', exerciseId: '1' }));

            const mockSubmission: ModelingSubmission = {
                id: 123,
                submitted: true,
                participation: {
                    exercise: { id: 1, type: 'modeling', feedbackSuggestionModule: 'modeling', course: { athenaGradingFeedbackEnabled: true } } as unknown as Exercise,
                },
            } as ModelingSubmission;
            vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(mockSubmission));
            const suggestionsSpy = vi.spyOn(athenaService, 'getModelingFeedbackSuggestions');

            component.ngOnInit();
            await fixture.whenStable();

            expect(refreshSpy).toHaveBeenCalled();
            expect(suggestionsSpy).not.toHaveBeenCalled();
        });

        it('should not fetch suggestions for a later submission loaded into the reused component while the AI Experience refresh is pending', async () => {
            // Regression test: "Assess next" reuses this component. The pending refresh continuation of the first
            // submission must not fetch on behalf of the second, which ran (and here failed) its own eligibility check.
            vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATHENA] } as ProfileInfo);
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            const pendingRefresh = new Subject<LLMSelectionDecision | undefined>();
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'refreshAiExperience').mockReturnValue(pendingRefresh.asObservable());
            paramMapSubject.next(convertToParamMap({ submissionId: 'new', courseId: '1', exerciseId: '1' }));

            const firstSubmission: ModelingSubmission = {
                id: 123,
                submitted: true,
                participation: {
                    exercise: { id: 1, type: 'modeling', feedbackSuggestionModule: 'modeling', course: { athenaGradingFeedbackEnabled: true } } as unknown as Exercise,
                },
            } as ModelingSubmission;
            vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(firstSubmission));
            const suggestionsSpy = vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([]));

            component.ngOnInit();
            await fixture.whenStable();

            const secondSubmission: ModelingSubmission = {
                id: 124,
                submitted: true,
                participation: {
                    exercise: { id: 1, type: 'modeling', feedbackSuggestionModule: 'modeling', course: { athenaGradingFeedbackEnabled: false } } as unknown as Exercise,
                },
            } as ModelingSubmission;
            component['handleReceivedSubmission'](secondSubmission);

            pendingRefresh.next(LLMSelectionDecision.CLOUD_AI);
            pendingRefresh.complete();
            await fixture.whenStable();

            expect(suggestionsSpy).not.toHaveBeenCalled();
            expect(component.submission()).toBe(secondSubmission);
        });

        it('should show the AI Experience opt-in hint instead of a generic error when the server rejects a stale-accepted suggestion request', async () => {
            // Regression test: the server rejects the request with errorKey "llmSelectionRequired" when the assessor's
            // AI Experience turns out (on the server, freshly) to be No AI, even though this tab thought it was enabled.
            vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [MODULE_FEATURE_ATHENA] } as ProfileInfo);
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
            const refreshSpy = vi.spyOn(TestBed.inject(AiExperienceOptInService), 'refreshAiExperience').mockReturnValue(of(LLMSelectionDecision.NO_AI));
            paramMapSubject.next(convertToParamMap({ submissionId: 'new', courseId: '1', exerciseId: '1' }));

            const mockSubmission: ModelingSubmission = {
                id: 123,
                submitted: true,
                participation: {
                    exercise: { id: 1, type: 'modeling', feedbackSuggestionModule: 'modeling', course: { athenaGradingFeedbackEnabled: true } } as unknown as Exercise,
                },
            } as ModelingSubmission;
            vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(mockSubmission));
            vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(throwError(() => ({ error: { errorKey: 'llmSelectionRequired' } }) as HttpErrorResponse));
            const alertSpy = vi.spyOn(TestBed.inject(AlertService), 'error');

            component.ngOnInit();
            await fixture.whenStable();

            expect(refreshSpy).toHaveBeenCalled();
            expect(alertSpy).not.toHaveBeenCalledWith('artemisApp.modelingAssessmentEditor.messages.loadFeedbackSuggestionsFailed');
        });

        it('should keep the exam route and query parameters when replacing new with the loaded submission id', async () => {
            const mockSubmission = {
                id: 123,
                submitted: true,
                participation: {
                    exercise: {
                        id: 1,
                        type: 'modeling',
                    } as Exercise,
                },
            } as ModelingSubmission;
            vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(mockSubmission));
            vi.spyOn(complaintService, 'findBySubmissionIdForAssessment').mockReturnValue(of(new HttpResponse<ComplaintDTO>({ body: undefined })));
            const createUrlTreeSpy = vi.spyOn(router, 'createUrlTree');
            const goSpy = vi.spyOn(TestBed.inject(Location), 'go').mockImplementation(() => {});

            paramMapSubject.next(
                convertToParamMap({
                    submissionId: 'new',
                    courseId: '2',
                    examId: '3',
                    exerciseGroupId: '4',
                    exerciseId: '14',
                }),
            );
            await fixture.whenStable();

            expect(createUrlTreeSpy).toHaveBeenCalledWith(
                ['/course-management', '2', 'exams', '3', 'exercise-groups', '4', 'modeling-exercises', '14', 'submissions', '123', 'assessment'],
                { queryParams: { 'correction-round': '0', testRun: 'false' } },
            );
            expect(goSpy).toHaveBeenCalledExactlyOnceWith(
                '/course-management/2/exams/3/exercise-groups/4/modeling-exercises/14/submissions/123/assessment?correction-round=0&testRun=false',
            );
        });
    });

    describe('should test the overwrite access rights and return true', () => {
        it('tests the method with instructor rights', async () => {
            const course = new Course();
            component.ngOnInit();
            await fixture.whenStable();
            component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined));
            component.modelingExercise()!.isAtLeastInstructor = true;
            expect(component.canOverride).toBe(true);
        });

        it('tests the method with tutor rights and as assessor', async () => {
            const course = new Course();
            component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined));
            component.modelingExercise()!.isAtLeastInstructor = false;
            component.isAssessor.set(true);
            component.complaint.set(new Complaint());
            component.complaint().id = 0;
            component.complaint().complaintText = 'complaint';
            component.ngOnInit();
            await fixture.whenStable();
            mockAuth.isAtLeastInstructorInCourse(course);
            component['checkPermissions']();
            fixture.changeDetectorRef.detectChanges();
            expect(component.modelingExercise()!.isAtLeastInstructor).toBe(false);
            expect(component.canOverride).toBe(false);
        });
    });

    describe('save and submit', () => {
        beforeEach(() => {
            const course = new Course();
            component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined));
            component.modelingExercise()!.assessmentDueDate = dayjs().subtract(2, 'days');
            component.modelingExercise()!.maxPoints = 10;

            const feedback = createTestFeedback();
            component.unreferencedFeedback.set([feedback]);

            component.result.set({
                id: 2374,
                correctionRound: 0,
                score: 8,
                rated: true,
                hasComplaint: false,
            } as unknown as Result);

            component.submission.set({
                id: 1,
                submitted: true,
                type: 'MANUAL',
                text: 'Test\n\nTest\n\nTest',
            } as unknown as ModelingSubmission);
            component.submission()!.results = [component.result()!];
            getLatestSubmissionResult(component.submission())!.feedbacks = [
                {
                    id: 2,
                    detailText: 'Feedback',
                    credits: 1,
                } as Feedback,
            ];
        });

        it('should save assessment', async () => {
            const saveAssessmentSpy = vi.spyOn(service, 'saveAssessment').mockReturnValue(of(getLatestSubmissionResult(component.submission())!));

            component.ngOnInit();
            await fixture.whenStable();
            component.onSaveAssessment();
            expect(saveAssessmentSpy).toHaveBeenCalledOnce();
        });

        it('should try to submit assessment', async () => {
            vi.spyOn(service, 'saveAssessment').mockReturnValue(of(getLatestSubmissionResult(component.submission())!));
            vi.spyOn(window, 'confirm').mockReturnValue(false);

            component.ngOnInit();
            await fixture.whenStable();

            component.onSubmitAssessment();

            expect(window.confirm).toHaveBeenCalledOnce();
            expect(component.highlightMissingFeedback()).toBe(true);

            component.modelingExercise()!.isAtLeastInstructor = true;
            expect(component.canOverride).toBe(true);
        });

        it('should allow overriding directly after submitting', async () => {
            vi.spyOn(window, 'confirm').mockReturnValue(false);

            component.modelingExercise()!.isAtLeastInstructor = true;
            component.ngOnInit();
            await fixture.whenStable();

            component.onSubmitAssessment();
            expect(component.canOverride).toBe(true);
        });

        it('should not invalidate assessment after saving', async () => {
            component.submission.set(getSubmissionWithData());
            vi.spyOn(modelingSubmissionService, 'getSubmission').mockReturnValue(of(component.submission()!));

            component.ngOnInit();
            await fixture.whenStable();
            component.onSaveAssessment();
            expect(component.assessmentsAreValid()).toBe(true);
        });

        it('should submit the assessment', async () => {
            const submitMock = vi.spyOn(service, 'saveAssessment').mockReturnValue(of(component.result()!));
            vi.spyOn(window, 'confirm').mockReturnValue(true);

            component.validateFeedback();
            expect(component.assessmentsAreValid()).toBe(true);

            component.onSubmitAssessment();
            await fixture.whenStable();

            expect(submitMock).toHaveBeenCalledOnce();
        });

        it('should refuse to save points outside the bounds and name the bounds', async () => {
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            const saveSpy = vi.spyOn(service, 'saveAssessment');
            component.ngOnInit();
            await fixture.whenStable();
            component.unreferencedFeedback.set([{ credits: 100.5, type: FeedbackType.MANUAL_UNREFERENCED, detailText: 'too many points' } as Feedback]);

            component.onSaveAssessment();

            expect(saveSpy).not.toHaveBeenCalled();
            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('error.feedbackCreditsOutOfBounds');
        });

        it('should name the bounds when the server refuses the points', async () => {
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            vi.spyOn(service, 'saveAssessment').mockReturnValue(
                throwError(() => new HttpErrorResponse({ status: 400, error: { errorKey: 'feedbackCreditsOutOfBounds', entityName: 'Feedback' } })),
            );
            component.ngOnInit();
            await fixture.whenStable();

            component.onSaveAssessment();

            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('error.feedbackCreditsOutOfBounds');
        });

        it('should refuse to submit points outside the bounds and name the bounds', async () => {
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            const saveSpy = vi.spyOn(service, 'saveAssessment');
            vi.spyOn(window, 'confirm').mockReturnValue(true);
            component.ngOnInit();
            await fixture.whenStable();
            component.unreferencedFeedback.set([{ credits: -100.5, type: FeedbackType.MANUAL_UNREFERENCED, detailText: 'too many points' } as Feedback]);

            component.onSubmitAssessment();

            expect(saveSpy).not.toHaveBeenCalled();
            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('error.feedbackCreditsOutOfBounds');
        });

        it('should name the bounds when the server refuses the submitted points', async () => {
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            vi.spyOn(service, 'saveAssessment').mockReturnValue(
                throwError(() => new HttpErrorResponse({ status: 400, error: { errorKey: 'feedbackCreditsOutOfBounds', entityName: 'Feedback' } })),
            );
            vi.spyOn(window, 'confirm').mockReturnValue(true);
            component.ngOnInit();
            await fixture.whenStable();

            component.onSubmitAssessment();

            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('error.feedbackCreditsOutOfBounds');
        });

        it('should refuse to update points outside the bounds after a complaint and name the bounds', async () => {
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            const updateSpy = vi.spyOn(service, 'updateAssessmentAfterComplaint');
            component.ngOnInit();
            await fixture.whenStable();
            component.unreferencedFeedback.set([{ credits: 100.5, type: FeedbackType.MANUAL_UNREFERENCED, detailText: 'too many points' } as Feedback]);
            vi.spyOn(component, 'validateFeedback').mockImplementation(() => component.assessmentsAreValid.set(true));
            let onErrorCalled = false;

            component.onUpdateAssessmentAfterComplaint({ complaintResponse: new ComplaintResponse(), onSuccess: () => {}, onError: () => (onErrorCalled = true) });

            expect(updateSpy).not.toHaveBeenCalled();
            expect(onErrorCalled).toBe(true);
            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('error.feedbackCreditsOutOfBounds');
        });

        it('should name the bounds when the server refuses the points after a complaint', async () => {
            const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
            vi.spyOn(service, 'updateAssessmentAfterComplaint').mockReturnValue(
                throwError(() => new HttpErrorResponse({ status: 400, error: { errorKey: 'feedbackCreditsOutOfBounds', entityName: 'Feedback' } })),
            );
            component.ngOnInit();
            await fixture.whenStable();
            vi.spyOn(component, 'validateFeedback').mockImplementation(() => component.assessmentsAreValid.set(true));

            component.onUpdateAssessmentAfterComplaint({ complaintResponse: new ComplaintResponse(), onSuccess: () => {}, onError: () => {} });

            expect(errorSpy).toHaveBeenCalledExactlyOnceWith('error.feedbackCreditsOutOfBounds');
        });

        describe('when the exam is not over yet', () => {
            const notPossibleYetResponse = () =>
                new HttpErrorResponse({
                    status: 403,
                    error: { errorKey: ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING, params: { date: '2026-08-01T10:00:00Z' } },
                });

            it('should explain when assessment is possible instead of reporting a failed save', async () => {
                const alertService = TestBed.inject(AlertService);
                const errorSpy = vi.spyOn(alertService, 'error');
                vi.spyOn(service, 'saveAssessment').mockReturnValue(throwError(() => notPossibleYetResponse()));

                component.ngOnInit();
                await fixture.whenStable();
                component.onSaveAssessment();

                expect(errorSpy).toHaveBeenCalledExactlyOnceWith(`error.${ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING}`, expect.anything());
                expect(errorSpy).not.toHaveBeenCalledWith('artemisApp.modelingAssessmentEditor.messages.saveFailed');
            });

            it('should explain when assessment is possible instead of reporting a failed submit', async () => {
                const alertService = TestBed.inject(AlertService);
                const errorSpy = vi.spyOn(alertService, 'error');
                vi.spyOn(service, 'saveAssessment').mockReturnValue(throwError(() => notPossibleYetResponse()));
                vi.spyOn(window, 'confirm').mockReturnValue(true);

                component.validateFeedback();
                component.onSubmitAssessment();
                await fixture.whenStable();

                expect(errorSpy).toHaveBeenCalledExactlyOnceWith(`error.${ASSESSMENT_NOT_POSSIBLE_EXAM_RUNNING}`, expect.anything());
                expect(errorSpy).not.toHaveBeenCalledWith('artemisApp.modelingAssessmentEditor.messages.submitFailed');
            });
        });
    });

    const createTestFeedback = (): Feedback => {
        const feedback = new Feedback();
        feedback.id = 2;
        feedback.text = 'This is a test feedback';
        feedback.detailText = 'Feedback';
        feedback.credits = 1;
        feedback.type = FeedbackType.MANUAL_UNREFERENCED;
        return feedback;
    };

    it.each([undefined, 'genericErrorKey', 'complaintLock'])('should update assessment after complaint, errorKeyFromServer=%s', async (errorKeyFromServer: string | undefined) => {
        const complaintResponse = new ComplaintResponse();
        complaintResponse.id = 1;
        complaintResponse.responseText = 'response';

        component.submission.set({
            id: 1,
            submitted: true,
            type: 'MANUAL',
            text: 'Test\n\nTest\n\nTest',
        } as unknown as ModelingSubmission);

        const changedResult = {
            id: 2374,
            correctionRound: 0,
            score: 8,
            rated: true,
            hasComplaint: false,
        } as unknown as Result;

        const errorMessage = 'errMsg';
        const errorParams = ['errParam1', 'errParam2'];

        const serviceSpy = vi.spyOn(service, 'updateAssessmentAfterComplaint');

        if (errorKeyFromServer) {
            serviceSpy.mockReturnValue(
                throwError(
                    () =>
                        new HttpErrorResponse({
                            status: 400,
                            error: { message: errorMessage, errorKey: errorKeyFromServer, params: errorParams },
                        }),
                ),
            );
        } else {
            serviceSpy.mockReturnValue(of({ body: changedResult } as EntityResponseType));
        }

        component.ngOnInit();
        await fixture.whenStable();

        let onSuccessCalled = false;
        let onErrorCalled = false;
        const assessmentAfterComplaint: AssessmentAfterComplaint = {
            complaintResponse,
            onSuccess: () => (onSuccessCalled = true),
            onError: () => (onErrorCalled = true),
        };

        const alertService = TestBed.inject(AlertService);
        const errorSpy = vi.spyOn(alertService, 'error');
        const validateSpy = vi.spyOn(component, 'validateFeedback').mockImplementation(() => component.assessmentsAreValid.set(true));

        component.onUpdateAssessmentAfterComplaint(assessmentAfterComplaint);

        expect(validateSpy).toHaveBeenCalledOnce();
        expect(serviceSpy).toHaveBeenCalledOnce();
        if (!errorKeyFromServer) {
            expect(errorSpy).not.toHaveBeenCalled();
            expect(component.result()).toEqual(changedResult);
        } else if (errorKeyFromServer === 'complaintLock') {
            expect(errorSpy).toHaveBeenCalledOnce();
            expect(errorSpy).toHaveBeenCalledWith(errorMessage, errorParams);
        } else {
            expect(errorSpy).toHaveBeenCalledOnce();
            expect(errorSpy).toHaveBeenCalledWith('artemisApp.modelingAssessmentEditor.messages.updateAfterComplaintFailed');
        }
        expect(onSuccessCalled).toBe(!errorKeyFromServer);
        expect(onErrorCalled).toBe(!!errorKeyFromServer);
    });

    it('should cancel the current assessment', async () => {
        const windowSpy = vi.spyOn(window, 'confirm').mockReturnValue(true);

        component.submission.set({
            id: 2,
            submitted: true,
            type: 'MANUAL',
            text: 'Test\n\nTest\n\nTest',
        } as unknown as ModelingSubmission);

        const serviceSpy = vi.spyOn(service, 'cancelAssessment').mockReturnValue(of());

        component.ngOnInit();
        await fixture.whenStable();

        component.onCancelAssessment();
        expect(windowSpy).toHaveBeenCalledOnce();
        expect(serviceSpy).toHaveBeenCalledOnce();
    });

    it('should handle changed feedback', async () => {
        const feedbacks = [
            {
                id: 0,
                credits: 3,
                reference: 'reference',
            } as Feedback,
            {
                id: 1,
                credits: 1,
            } as Feedback,
        ];

        component.ngOnInit();
        await fixture.whenStable();

        const course = new Course();
        component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined));
        component.modelingExercise()!.maxPoints = 5;
        component.modelingExercise()!.bonusPoints = 5;
        const handleFeedbackSpy = vi.spyOn(submissionService, 'handleFeedbackCorrectionRoundTag');
        component.onFeedbackChanged(feedbacks);
        expect(component.referencedFeedback).toHaveLength(1);
        expect(component.scoreSummary().total).toBe(3);
        expect(handleFeedbackSpy).toHaveBeenCalled();
    });

    it('should accept a diagram comment without a title, but not a title without a comment', () => {
        // An untitled comment of an Apollon box is kept in `text`; a titled box without a comment keeps an empty `detailText`
        component.referencedFeedback = [{ reference: 'Class:a', credits: 1, text: 'Wrong', type: FeedbackType.MANUAL } as Feedback];
        component.validateFeedback();
        expect(component.assessmentsAreValid()).toBe(true);

        component.referencedFeedback = [{ reference: 'Class:a', credits: 1, text: 'Title', detailText: '', type: FeedbackType.MANUAL } as Feedback];
        component.validateFeedback();
        expect(component.assessmentsAreValid()).toBe(false);

        component.referencedFeedback = [];
        component.unreferencedFeedback.set([{ credits: 1, text: 'Title', type: FeedbackType.MANUAL_UNREFERENCED } as Feedback]);
        component.validateFeedback();
        expect(component.assessmentsAreValid()).toBe(false);
    });

    describe('test assessNext', () => {
        it('should navigate to the next submission', async () => {
            const course = new Course();
            component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined));
            component.modelingExercise()!.id = 1;

            const routerSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
            const modelingSubmission: ModelingSubmission = { id: 1 };
            const serviceSpy = vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(modelingSubmission));

            component.ngOnInit();

            const correctionRound = 1;
            const courseId = 1;
            const exerciseId = 1;
            component.correctionRound.set(correctionRound);
            component.courseId = courseId;
            component.modelingExercise.set({ id: exerciseId } as Exercise);
            component.exerciseId = exerciseId;
            const url = ['/course-management', courseId.toString(), 'modeling-exercises', exerciseId.toString(), 'submissions', modelingSubmission.id!.toString(), 'assessment'];
            const queryParams = { queryParams: { 'correction-round': correctionRound }, queryParamsHandling: 'merge' };

            await fixture.whenStable();
            component.assessNext();
            await fixture.whenStable();

            expect(serviceSpy).toHaveBeenCalledOnce();
            expect(routerSpy).toHaveBeenCalledWith(url, queryParams);
        });

        it('no submission left', () => {
            const course = new Course();
            component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined));
            component.modelingExercise()!.id = 1;
            const routerSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
            vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(of(undefined));
            component.ngOnInit();

            component.assessNext();

            expect(component.submission()).toBeUndefined();
            expect(routerSpy).toHaveBeenCalledTimes(0);
        });

        it('throw error while assessNext', async () => {
            const course = new Course();
            component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined));
            component.modelingExercise()!.id = 1;

            const response = new HttpErrorResponse({ status: 403 });
            const serviceSpy = vi.spyOn(modelingSubmissionService, 'getSubmissionWithoutAssessment').mockReturnValue(throwError(() => response));

            component.ngOnInit();
            await fixture.whenStable();
            component.assessNext();
            expect(serviceSpy).toHaveBeenCalledOnce();
        });
    });

    it('should invoke import example submission', () => {
        const course = new Course();
        component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined));
        component.modelingExercise()!.id = 1;
        component.submission.set({
            id: 2,
            submitted: true,
            type: 'MANUAL',
            text: 'Test\n\nTest\n\nTest',
        } as ModelingSubmission);

        const importSpy = vi.spyOn(exampleSubmissionService, 'importExampleSubmission').mockReturnValue(of({}));

        component.useStudentSubmissionAsExampleSubmission();

        expect(importSpy).toHaveBeenCalledOnce();
        expect(importSpy).toHaveBeenCalledWith(component.modelingExercise()!.id, component.submission()!.id);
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

        const validateSpy = vi.spyOn(component, 'validateFeedback').mockImplementation(() => component.assessmentsAreValid.set(false));

        component.onUpdateAssessmentAfterComplaint(assessmentAfterComplaint);
        expect(validateSpy).toHaveBeenCalledOnce();
        expect(errorSpy).toHaveBeenCalledOnce();
        expect(errorSpy).toHaveBeenCalledWith('artemisApp.modelingAssessment.invalidAssessments');
        expect(onSuccessCalled).toBe(false);
        expect(onErrorCalled).toBe(true);
    });

    it('should report feedback suggestions not enabled', () => {
        component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, undefined, undefined));
        component.ngOnInit();
        expect(component.isFeedbackSuggestionsEnabled()).toBe(false);
    });

    it('should report feedback suggestions enabled', () => {
        const courseWithAthena = new Course();
        courseWithAthena.athenaGradingFeedbackEnabled = true;
        component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, courseWithAthena, undefined));
        component.ngOnInit();
        expect(component.isFeedbackSuggestionsEnabled()).toBe(true);
    });

    it('should report feedback suggestions not enabled when the Athena module is inactive, even if the course flag is set', () => {
        vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue({ activeModuleFeatures: [] } as unknown as ProfileInfo);
        const courseWithAthena = new Course();
        courseWithAthena.athenaGradingFeedbackEnabled = true;
        component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, courseWithAthena, undefined));
        component.ngOnInit();
        expect(component.isFeedbackSuggestionsEnabled()).toBe(false);
    });

    describe('feedback suggestions notice', () => {
        beforeEach(() => {
            // These tests cover notice resolution once the assessor has already opted into AI usage; the opt-in gating itself is covered separately below.
            vi.spyOn(TestBed.inject(AiExperienceOptInService), 'hasAcceptedAiUsage').mockReturnValue(true);
        });

        const setNoticeInputs = (overrides: Partial<{ loading: boolean; automatic: boolean; assessor: boolean; enabled: boolean }> = {}) => {
            const course = new Course();
            course.athenaGradingFeedbackEnabled = overrides.enabled ?? false;
            const exercise = new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined);
            component.modelingExercise.set(exercise);
            component.loadingFeedbackSuggestions.set(overrides.loading ?? false);
            component.hasAutomaticFeedback.set(overrides.automatic ?? false);
            component.isAssessor.set(overrides.assessor ?? false);
        };

        it('should let the legend say that suggestions are available', async () => {
            const submission = getSubmissionWithData();
            component.submission.set(submission);
            setNoticeInputs({ automatic: true, assessor: true, enabled: true });
            component.result.set({ id: 7 } as Result);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.legendHighlights()).toEqual([
                {
                    color: FeedbackHighlightColor.CYAN,
                    text: 'artemisApp.modelingAssessment.legend.aiFeedbackSuggestions',
                    info: 'artemisApp.assessment.feedbackSuggestions.generativeAIAssessmentInfo',
                },
            ]);
        });

        it('should hand a referenced suggestion to the canvas, so Apollon can draw and highlight it', async () => {
            const submission = getSubmissionWithData();
            component.submission.set(submission);
            component.modelingExercise.set({ id: 1 } as ModelingExercise);
            component.result.set({ id: 7, feedbacks: [] } as unknown as Result);

            const referencedSuggestion = new Feedback();
            referencedSuggestion.type = FeedbackType.AUTOMATIC;
            referencedSuggestion.reference = 'Class:node-1';
            referencedSuggestion.referenceId = 'node-1';
            referencedSuggestion.referenceType = 'Class';
            vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([referencedSuggestion]));

            await (component as any).fetchAndApplyFeedbackSuggestions();
            fixture.detectChanges();
            await fixture.whenStable();

            const canvas = fixture.debugElement.query(By.directive(ModelingAssessmentComponent));
            expect(canvas.componentInstance.resultFeedbacks()).toContain(referencedSuggestion);
            expect(component.highlightedElements().get('node-1')).toBeDefined();
        });
    });

    describe('assessor AI Experience opt-in hint', () => {
        let aiExperienceOptInService: AiExperienceOptInService;

        beforeEach(() => {
            aiExperienceOptInService = TestBed.inject(AiExperienceOptInService);
            const courseWithAthena = new Course();
            courseWithAthena.athenaGradingFeedbackEnabled = true;
            component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, courseWithAthena, undefined));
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
            const courseWithoutAthena = new Course();
            courseWithoutAthena.athenaGradingFeedbackEnabled = false;
            component.modelingExercise.set(new ModelingExercise(UMLDiagramType.ClassDiagram, courseWithoutAthena, undefined));
            vi.spyOn(aiExperienceOptInService, 'hasAcceptedAiUsage').mockReturnValue(false);
            expect(component.requiresAiExperienceOptIn()).toBe(false);
        });

        it('should fetch feedback suggestions once the assessor opts in via the hint', () => {
            const suggestionsSpy = vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([]));
            vi.spyOn(aiExperienceOptInService, 'promptForAiUsage').mockImplementation((onAccepted) => onAccepted());
            component.submission.set(getSubmissionWithData());
            component.result.set(getSubmissionWithData().results![0] as unknown as Result);

            component.onOptInToAiFeedbackSuggestions();

            expect(aiExperienceOptInService.promptForAiUsage).toHaveBeenCalled();
            expect(suggestionsSpy).toHaveBeenCalled();
        });

        it('should not fetch feedback suggestions for another submission loaded while the opt-in prompt was open', () => {
            const suggestionsSpy = vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([]));
            let onAccepted: () => void = () => {};
            vi.spyOn(aiExperienceOptInService, 'promptForAiUsage').mockImplementation((callback) => (onAccepted = callback));
            component.submission.set(getSubmissionWithData());
            component.result.set(getSubmissionWithData().results![0] as unknown as Result);

            component.onOptInToAiFeedbackSuggestions();
            component.submission.set(getSubmissionWithData());
            component.result.set(getSubmissionWithData().results![0] as unknown as Result);
            onAccepted();

            expect(suggestionsSpy).not.toHaveBeenCalled();
        });

        it('should not fetch feedback suggestions once the assessor has already added feedback', () => {
            const suggestionsSpy = vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(of([]));
            vi.spyOn(aiExperienceOptInService, 'promptForAiUsage').mockImplementation((onAccepted) => onAccepted());
            component.submission.set(getSubmissionWithData());
            component.result.set(getSubmissionWithData().results![0] as unknown as Result);
            component.unreferencedFeedback.set([{ type: FeedbackType.MANUAL_UNREFERENCED, credits: 1, detailText: 'manual' } as Feedback]);

            component.onOptInToAiFeedbackSuggestions();

            expect(suggestionsSpy).not.toHaveBeenCalled();
        });
    });
    it('rejects overlong feedback before saving or submitting an assessment', () => {
        component.result.set({ id: 7 });
        component.submission.set({ id: 8 });
        component.unreferencedFeedback.set([{ text: 'x'.repeat(501), credits: 1 }]);
        const save = vi.spyOn(service, 'saveAssessment');
        const alert = vi.spyOn(TestBed.inject(AlertService), 'error');
        component.onSaveAssessment();
        component['submitAssessment']();
        expect(save).not.toHaveBeenCalled();
        expect(alert).toHaveBeenCalledTimes(2);
        expect(alert).toHaveBeenLastCalledWith('artemisApp.modelingAssessmentEditor.messages.feedbackTextTooLong');
    });

    it('retains the assessment after an ordinary save error or a detailed submit error', () => {
        const result = { id: 7, feedbacks: [] };
        component.result.set(result);
        component.submission.set({ id: 8 });
        vi.spyOn(service, 'saveAssessment')
            .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400 })))
            .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 400, error: { entityName: 'modelingExercise', message: 'invalidScore' } })));
        const alert = vi.spyOn(TestBed.inject(AlertService), 'error');
        component.onSaveAssessment();
        expect(alert).toHaveBeenLastCalledWith('artemisApp.modelingAssessmentEditor.messages.saveFailed');
        component['submitAssessment']();
        expect(alert).toHaveBeenLastCalledWith('artemisApp.modelingExercise.invalidScore');
        expect(component.result()).toBe(result);
        expect(component.submission()?.id).toBe(8);
    });

    it('returns empty feedback suggestions and reports a rejected suggestions request', async () => {
        vi.spyOn(athenaService, 'getModelingFeedbackSuggestions').mockReturnValue(throwError(() => new Error('Unavailable')));
        const alert = vi.spyOn(TestBed.inject(AlertService), 'error');
        expect(await component['loadFeedbackSuggestions']({ id: 7 } as ModelingExercise, { id: 8 })).toEqual([]);
        expect(alert).toHaveBeenCalledExactlyOnceWith('artemisApp.modelingAssessmentEditor.messages.loadFeedbackSuggestionsFailed');
    });

    it('keeps an incomplete assessment open when submission confirmation is declined', () => {
        component.assessmentsAreValid.set(false);
        vi.spyOn(window, 'confirm').mockReturnValue(false);
        const save = vi.spyOn(service, 'saveAssessment');
        component.onSubmitAssessment();
        expect(window.confirm).toHaveBeenCalledOnce();
        expect(save).not.toHaveBeenCalled();
        expect(component.highlightMissingFeedback()).toBe(true);
        expect(component.legendHighlights()).toContainEqual({ color: FeedbackHighlightColor.RED, text: 'artemisApp.modelingAssessment.legend.missingAssessment' });
    });
});

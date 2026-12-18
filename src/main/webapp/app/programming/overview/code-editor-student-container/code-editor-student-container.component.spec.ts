import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CodeEditorStudentContainerComponent } from 'app/programming/overview/code-editor-student-container/code-editor-student-container.component';
import { ResultService } from 'app/exercise/result/result.service';
import { MockResultService } from 'test/helpers/mocks/service/mock-result.service';
import { DomainService } from 'app/programming/shared/code-editor/services/code-editor-domain.service';
import { MockProvider } from 'ng-mocks';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { MockProgrammingExerciseParticipationService } from 'test/helpers/mocks/service/mock-programming-exercise-participation.service';
import { SubmissionPolicyService } from 'app/programming/manage/services/submission-policy.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import dayjs from 'dayjs/esm';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { ActivatedRoute, Params } from '@angular/router';
import { SubmissionPolicy } from 'app/exercise/shared/entities/submission/submission-policy.model';
import { ResultApi } from 'app/openapi/api/result-api';
import type { Feedback as FeedbackResponse } from 'app/openapi/model/feedback';
import { Feedback, FeedbackType, NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER } from 'app/assessment/shared/entities/feedback.model';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { MockParticipationWebsocketService } from 'test/helpers/mocks/service/mock-participation-websocket.service';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';

describe('CodeEditorStudentContainerComponent', () => {
    let comp: CodeEditorStudentContainerComponent;
    let fixture: ComponentFixture<CodeEditorStudentContainerComponent>;

    let programmingExerciseParticipationService: ProgrammingExerciseParticipationService;
    let submissionPolicyService: SubmissionPolicyService;
    let routeData: Record<string, unknown>;

    const studentParticipation: ProgrammingExerciseStudentParticipation = {
        id: 21,
        exercise: { id: 42, numberOfAssessmentsOfCorrectionRounds: [], secondCorrectionEnabled: false, studentAssignedTeamIdComputed: false },
    };

    beforeEach(() => {
        routeData = {};
        TestBed.configureTestingModule({
            providers: [
                { provide: ResultService, useClass: MockResultService },
                { provide: ProgrammingExerciseParticipationService, useClass: MockProgrammingExerciseParticipationService },
                { provide: ParticipationWebsocketService, useClass: MockParticipationWebsocketService },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        params: of({ participationId: studentParticipation.id }),
                        snapshot: {
                            get data() {
                                return routeData;
                            },
                        },
                    },
                },
                MockProvider(ResultApi),
                MockProvider(DomainService),
                MockProvider(SubmissionPolicyService),
                MockProvider(AlertService),
            ],
        });
        fixture = TestBed.createComponent(CodeEditorStudentContainerComponent);
        comp = fixture.componentInstance;
        programmingExerciseParticipationService = TestBed.inject(ProgrammingExerciseParticipationService);
        submissionPolicyService = TestBed.inject(SubmissionPolicyService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    describe('layout', () => {
        beforeEach(() => {
            vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(of(studentParticipation));
            vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(undefined));
        });

        it('should leave out the instructions and the navbar when the exercise page shows them next to the editor', () => {
            comp.ngOnInit();

            expect(comp.fullPage()).toBe(false);
            expect(comp.lightweight()).toBe(true);
        });

        it('should show the instructions and the navbar when the editor is the whole page', () => {
            routeData = { fullPageEditor: true };

            comp.ngOnInit();

            expect(comp.fullPage()).toBe(true);
            expect(comp.lightweight()).toBe(false);
        });
    });

    it('should correctly initialize the number of submissions for submission policy', () => {
        vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(of(studentParticipation));
        vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of({ active: true }));
        const getParticipationSubmissionCountSpy = vi.spyOn(submissionPolicyService, 'getParticipationSubmissionCount').mockReturnValue(of(5));

        comp.ngOnInit();

        expect(getParticipationSubmissionCountSpy).toHaveBeenCalledOnce();
        expect(comp.numberOfSubmissionsForSubmissionPolicy()).toBe(5);
    });

    it.each([true, false])('opens the practice editor read-only when the course has ended: %s', (ended) => {
        const exercise = { ...studentParticipation.exercise!, course: { endDate: dayjs().add(ended ? -1 : 1, 'day') }, dueDate: dayjs().subtract(2, 'days') };
        vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(of({ ...studentParticipation, exercise, testRun: true }));
        vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(undefined));

        comp.ngOnInit();

        expect(comp.repositoryIsLocked()).toBe(ended);
        expect(comp.canSubmitExercise()).toBe(!ended);
    });

    it.each([undefined, { active: false } as SubmissionPolicy])(
        'should not calculate the number of submissions for no or inactive submission policy',
        (submissionPolicy: SubmissionPolicy | undefined) => {
            vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(of(studentParticipation));
            vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(submissionPolicy));
            const getParticipationSubmissionCountSpy = vi.spyOn(submissionPolicyService, 'getParticipationSubmissionCount');

            comp.ngOnInit();

            expect(getParticipationSubmissionCountSpy).not.toHaveBeenCalled();
        },
    );

    it('should show the result of a newer push instead of the AI feedback of the earlier submission', () => {
        const aiFeedback: Feedback = { id: 1, reference: 'file:BubbleSort.java_line:3', text: 'Use a for loop' };
        const earlierSubmission = {
            id: 7,
            results: [{ id: 71, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true, feedbacks: [aiFeedback] }],
        } as ProgrammingSubmission;
        vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(
            of({ ...studentParticipation, submissions: [earlierSubmission] } as ProgrammingExerciseStudentParticipation),
        );
        vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(undefined));
        const newResults = new BehaviorSubject<Result | undefined>(undefined);
        const subscribeSpy = vi.spyOn(TestBed.inject(ParticipationWebsocketService), 'subscribeForLatestResultOfParticipation').mockReturnValue(newResults);

        comp.ngOnInit();
        // the AI feedback of the newer push is still being generated, so the editor keeps what it shows
        newResults.next({ id: 82, assessmentType: AssessmentType.AUTOMATIC_ATHENA, submission: { id: 8 } });
        expect(comp.participation().submissions![0].id).toBe(7);

        newResults.next({ id: 81, assessmentType: AssessmentType.AUTOMATIC, feedbacks: [], submission: { id: 8 } });

        expect(subscribeSpy).toHaveBeenCalledWith(studentParticipation.id, true);
        expect(comp.participation().submissions).toEqual([expect.objectContaining({ id: 8, results: [expect.objectContaining({ id: 81, feedbacks: [] })] })]);
        expect(comp.latestResult()?.id).toBe(81);
    });

    it('should keep the result of a newer push when the AI feedback of an earlier submission arrives later', () => {
        vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(
            of({
                ...studentParticipation,
                submissions: [{ id: 7, results: [{ id: 71, assessmentType: AssessmentType.AUTOMATIC, feedbacks: [] }] }],
            } as ProgrammingExerciseStudentParticipation),
        );
        vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(undefined));
        const newResults = new BehaviorSubject<Result | undefined>(undefined);
        vi.spyOn(TestBed.inject(ParticipationWebsocketService), 'subscribeForLatestResultOfParticipation').mockReturnValue(newResults);

        comp.ngOnInit();
        newResults.next({ id: 81, assessmentType: AssessmentType.AUTOMATIC, feedbacks: [], submission: { id: 8 } });
        newResults.next({ id: 72, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true, feedbacks: [], submission: { id: 7 } });

        expect(comp.participation().submissions).toEqual([expect.objectContaining({ id: 8 })]);
        expect(comp.latestResult()?.id).toBe(81);

        // the AI feedback of the shown submission still replaces its test result
        newResults.next({ id: 82, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true, feedbacks: [], submission: { id: 8 } });
        expect(comp.latestResult()?.id).toBe(82);
    });

    it('should keep the finished AI feedback when the first build result of the same submission arrives afterwards', () => {
        vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(
            of({ ...studentParticipation, submissions: [{ id: 7, results: [] }] } as ProgrammingExerciseStudentParticipation),
        );
        vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(undefined));
        const newResults = new BehaviorSubject<Result | undefined>(undefined);
        vi.spyOn(TestBed.inject(ParticipationWebsocketService), 'subscribeForLatestResultOfParticipation').mockReturnValue(newResults);

        comp.ngOnInit();
        newResults.next({ id: 72, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true, feedbacks: [], submission: { id: 7 } });
        newResults.next({ id: 71, assessmentType: AssessmentType.AUTOMATIC, feedbacks: [], submission: { id: 7 } });

        expect(comp.participation().submissions).toEqual([expect.objectContaining({ id: 7, results: [expect.objectContaining({ id: 71 }), expect.objectContaining({ id: 72 })] })]);
        expect(comp.latestResult()?.id).toBe(71);

        // a result of a newer submission replaces the results of the earlier one
        newResults.next({ id: 81, assessmentType: AssessmentType.AUTOMATIC, feedbacks: [], submission: { id: 8 } });
        expect(comp.participation().submissions).toEqual([expect.objectContaining({ id: 8, results: [expect.objectContaining({ id: 81 })] })]);
    });

    it('should keep showing newer results after the feedback of a result could not be loaded', () => {
        vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(
            of({
                ...studentParticipation,
                submissions: [{ id: 7, results: [{ id: 71, assessmentType: AssessmentType.AUTOMATIC, feedbacks: [] }] }],
            } as ProgrammingExerciseStudentParticipation),
        );
        vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(undefined));
        const newResults = new BehaviorSubject<Result | undefined>(undefined);
        vi.spyOn(TestBed.inject(ParticipationWebsocketService), 'subscribeForLatestResultOfParticipation').mockReturnValue(newResults);
        vi.spyOn(TestBed.inject(ResultApi), 'getResultDetails')
            .mockReturnValueOnce(throwError(() => new Error('lookup failed')))
            .mockReturnValueOnce(of([{ id: 3, text: 'Use a for loop' } as FeedbackResponse]));

        comp.ngOnInit();
        // a result without feedback whose feedback cannot be loaded leaves the shown result as it is
        newResults.next({ id: 81, assessmentType: AssessmentType.AUTOMATIC, submission: { id: 8 } });
        expect(comp.latestResult()?.id).toBe(71);

        newResults.next({ id: 91, assessmentType: AssessmentType.AUTOMATIC, submission: { id: 9 } });
        expect(comp.participation().submissions).toEqual([expect.objectContaining({ id: 9 })]);
        expect(comp.latestResult()?.id).toBe(91);
        expect(comp.latestResult()?.feedbacks).toEqual([expect.objectContaining({ id: 3 })]);
    });
    describe('an earlier submission from the result history', () => {
        const commitHash = 'a'.repeat(40);
        let resultApi: ResultApi;

        const participationWithAllResults = (): ProgrammingExerciseStudentParticipation =>
            ({
                ...studentParticipation,
                submissions: [
                    { id: 8, commitHash: 'b'.repeat(40), results: [{ id: 81 }] } as ProgrammingSubmission,
                    { id: 7, commitHash, results: [{ id: 71 }, { id: 72 }] } as ProgrammingSubmission,
                ],
            }) as ProgrammingExerciseStudentParticipation;

        beforeEach(() => {
            resultApi = TestBed.inject(ResultApi);
            TestBed.inject(ActivatedRoute).params = of({ participationId: studentParticipation.id, submissionId: '7', resultId: '72' });
            vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(undefined));
        });

        it('should load only the routed submission and result, with the feedback of that result', () => {
            const latestSpy = vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult');
            vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithAllResults').mockReturnValue(of(participationWithAllResults()));
            const feedbacks: FeedbackResponse[] = [{ id: 5, detailText: 'Check the loop' }];
            const detailsSpy = vi.spyOn(resultApi, 'getResultDetails').mockReturnValue(of(feedbacks));

            comp.ngOnInit();

            expect(latestSpy).not.toHaveBeenCalled();
            expect(detailsSpy).toHaveBeenCalledExactlyOnceWith(studentParticipation.id, 72);
            expect(comp.viewedSubmission()?.commitHash).toBe(commitHash);
            expect(comp.participation().submissions).toHaveLength(1);
            expect(comp.participation().submissions![0].results).toEqual([expect.objectContaining({ id: 72, feedbacks: [expect.objectContaining(feedbacks[0])] })]);
            expect(comp.latestResult()?.id).toBe(72);
            // the problem statement beside the editor shows the tasks of this result
            expect(comp.earlierSubmissionParticipation()).toBe(comp.participation());
            expect(comp.loadingParticipation()).toBe(false);
            expect(comp.participationCouldNotBeFetched()).toBe(false);
        });

        it('should still load the next navigation after a submission could not be found', () => {
            const params = new Subject<Params>();
            TestBed.inject(ActivatedRoute).params = params;
            vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithAllResults').mockImplementation(() => of(participationWithAllResults()));
            vi.spyOn(resultApi, 'getResultDetails').mockReturnValue(of([]));

            comp.ngOnInit();
            params.next({ participationId: studentParticipation.id, submissionId: '9', resultId: '72' });
            expect(comp.participationCouldNotBeFetched()).toBe(true);

            params.next({ participationId: studentParticipation.id, submissionId: '7', resultId: '72' });
            expect(comp.participationCouldNotBeFetched()).toBe(false);
            expect(comp.loadingParticipation()).toBe(false);
            expect(comp.viewedSubmission()?.id).toBe(7);
        });

        it('should list the AI feedback about a whole file of an earlier result, but not its feedback on a line or of the tests', () => {
            vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithAllResults').mockReturnValue(of(participationWithAllResults()));
            const fileWide: FeedbackResponse = { id: 1, type: 'AUTOMATIC', text: `${NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER}File Main.java`, detailText: 'Split the class' };
            const onLine: FeedbackResponse = {
                id: 2,
                type: 'AUTOMATIC',
                text: `${NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER}Rename the loop variable`,
                reference: 'file:Main.java_line:3',
            };
            const testFeedback: FeedbackResponse = { id: 3, type: 'AUTOMATIC', text: 'testAdd', positive: false };
            vi.spyOn(resultApi, 'getResultDetails').mockReturnValue(of([fileWide, onLine, testFeedback]));

            comp.ngOnInit();

            expect(comp.unreferencedFeedback).toEqual([expect.objectContaining(fileWide)]);
        });

        it('should not list AI feedback about a whole file for the latest result, whose result control opens it', () => {
            const fileWide: Feedback = { id: 1, type: FeedbackType.AUTOMATIC, text: `${NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER}File Main.java` };
            comp.latestResult.set({ id: 1, feedbacks: [fileWide] });

            expect(comp.unreferencedFeedback).toEqual([]);
        });

        it.each([
            { submissionId: '9', resultId: '72' },
            { submissionId: '7', resultId: '81' },
        ])('should report a submission or result the participation does not have as not found: $submissionId/$resultId', ({ submissionId, resultId }) => {
            TestBed.inject(ActivatedRoute).params = of({ participationId: studentParticipation.id, submissionId, resultId });
            vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithAllResults').mockReturnValue(of(participationWithAllResults()));

            comp.ngOnInit();

            expect(comp.participationCouldNotBeFetched()).toBe(true);
            expect(comp.viewedSubmission()).toBeUndefined();
            expect(comp.earlierSubmissionParticipation()).toBeUndefined();
        });
    });
});

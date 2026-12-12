import { afterEach, beforeEach, expect, vi } from 'vitest';
import {
    AthenaResultNotificationTracker,
    MissingResultInformation,
    ResultTemplateStatus,
    breakCircularResultBackReferences,
    evaluateTemplateStatus,
    getManualUnreferencedFeedback,
    getResultIconClass,
    getTextColorClass,
    getUnreferencedFeedback,
    isBuildFailedAndResultIsAutomatic,
    isOnlyCompilationTested,
    isPreliminaryProgrammingAIFeedback,
    isStudentParticipation,
    resultIsPreliminary,
} from 'app/exercise/result/result.utils';
import { Feedback, FeedbackType, STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER } from 'app/assessment/shared/entities/feedback.model';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { Participation, ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { MIN_SCORE_GREEN, MIN_SCORE_ORANGE } from 'app/app.constants';
import { faCheckCircle } from '@fortawesome/free-regular-svg-icons/faCheckCircle';
import { faQuestionCircle } from '@fortawesome/free-regular-svg-icons/faQuestionCircle';
import { faTimesCircle } from '@fortawesome/free-regular-svg-icons/faTimesCircle';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import dayjs from 'dayjs/esm';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';

describe('ResultUtils', () => {
    const fixedNow = new Date('2026-07-29T12:00:00.000Z');
    const fixedDay = () => dayjs(fixedNow);

    describe('evaluateTemplateStatus exercise-type discrimination', () => {
        const ratedProgrammingResult: Result = { id: 1, score: 100, rated: true, completionDate: dayjs().subtract(1, 'minute') };
        const programmingExercise = { id: 6, type: ExerciseType.PROGRAMMING } as Exercise;

        it('returns HAS_RESULT for a programming participation whose embedded exercise was stripped server-side', () => {
            // The course-overview sidebar receives participations from the for-dashboard endpoint, which nulls
            // participation.exercise. The status must be derived from the explicit `exercise` argument; otherwise it
            // wrongly falls through to NO_RESULT even though a valid rated result is present (regression guard).
            const participationWithoutExercise = { id: 18, type: ParticipationType.PROGRAMMING } as Participation;
            const status = evaluateTemplateStatus(programmingExercise, participationWithoutExercise, ratedProgrammingResult, false);
            expect(status).toBe(ResultTemplateStatus.HAS_RESULT);
        });

        it('returns HAS_RESULT for a programming participation that also carries its exercise', () => {
            const participationWithExercise = { id: 18, type: ParticipationType.PROGRAMMING, exercise: programmingExercise } as Participation;
            const status = evaluateTemplateStatus(programmingExercise, participationWithExercise, ratedProgrammingResult, false);
            expect(status).toBe(ResultTemplateStatus.HAS_RESULT);
        });
    });

    describe('evaluateTemplateStatus computes each status', () => {
        beforeEach(() => {
            vi.useFakeTimers();
            vi.setSystemTime(fixedNow);
        });

        afterEach(() => {
            vi.useRealTimers();
        });

        const programmingExercise = { id: 6, type: ExerciseType.PROGRAMMING } as Exercise;
        const programmingParticipation = { type: ParticipationType.PROGRAMMING } as Participation;
        const textExerciseWith = (dueDate: dayjs.Dayjs, assessmentDueDate?: dayjs.Dayjs) => ({ id: 5, type: ExerciseType.TEXT, dueDate, assessmentDueDate }) as Exercise;
        const textParticipationWith = (submissionDate: dayjs.Dayjs, results?: Result[]) =>
            ({ type: ParticipationType.STUDENT, submissions: [{ id: 1, submissionDate, results }] }) as Participation;

        it('IS_BUILDING when a build is running', () => {
            expect(evaluateTemplateStatus(programmingExercise, programmingParticipation, undefined, true)).toBe(ResultTemplateStatus.IS_BUILDING);
        });

        it('IS_QUEUED when a build is queued', () => {
            expect(evaluateTemplateStatus(programmingExercise, programmingParticipation, undefined, false, MissingResultInformation.NONE, true)).toBe(
                ResultTemplateStatus.IS_QUEUED,
            );
        });

        it('MISSING when missing-result information is present', () => {
            expect(evaluateTemplateStatus(programmingExercise, programmingParticipation, undefined, false, MissingResultInformation.FAILED_PROGRAMMING_SUBMISSION_ONLINE_IDE)).toBe(
                ResultTemplateStatus.MISSING,
            );
        });

        it('IS_GENERATING_FEEDBACK for an Athena result still being processed', () => {
            const result = { id: 1, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: undefined, completionDate: fixedDay().add(1, 'hour') } as Result;
            expect(evaluateTemplateStatus(programmingExercise, programmingParticipation, result, false)).toBe(ResultTemplateStatus.IS_GENERATING_FEEDBACK);
        });

        it('FEEDBACK_GENERATION_FAILED for a failed Athena result', () => {
            const result = { id: 1, score: 50, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: false } as Result;
            expect(evaluateTemplateStatus(programmingExercise, programmingParticipation, result, false)).toBe(ResultTemplateStatus.FEEDBACK_GENERATION_FAILED);
        });

        it('FEEDBACK_GENERATION_TIMED_OUT for a timed-out Athena result', () => {
            const result = {
                id: 1,
                score: 50,
                assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                successful: undefined,
                completionDate: fixedDay().subtract(1, 'hour'),
            } as Result;
            expect(evaluateTemplateStatus(programmingExercise, programmingParticipation, result, false)).toBe(ResultTemplateStatus.FEEDBACK_GENERATION_TIMED_OUT);
        });

        it('FEEDBACK_GENERATION_TIMED_OUT for a timed-out text Athena result submitted in due time', () => {
            const exercise = textExerciseWith(fixedDay().add(1, 'day'));
            const result = {
                id: 1,
                score: 0,
                assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                successful: undefined,
                completionDate: fixedDay().subtract(1, 'hour'),
            } as Result;
            const participation = textParticipationWith(fixedDay().subtract(1, 'hour'), [result]);
            expect(evaluateTemplateStatus(exercise, participation, result, false)).toBe(ResultTemplateStatus.FEEDBACK_GENERATION_TIMED_OUT);
        });

        it('NO_RESULT for a programming exercise without a result', () => {
            expect(evaluateTemplateStatus(programmingExercise, programmingParticipation, undefined, false)).toBe(ResultTemplateStatus.NO_RESULT);
        });

        it('SUBMITTED for a text exercise submitted in due time without a result', () => {
            const exercise = textExerciseWith(fixedDay().add(1, 'day'));
            const participation = textParticipationWith(fixedDay().subtract(1, 'hour'));
            expect(evaluateTemplateStatus(exercise, participation, undefined, false)).toBe(ResultTemplateStatus.SUBMITTED);
        });

        it('SUBMITTED_WAITING_FOR_GRADING for a manual result while the assessment period is still active', () => {
            const exercise = textExerciseWith(fixedDay().add(1, 'day'), fixedDay().add(2, 'day'));
            const result = { id: 1, score: 80, assessmentType: AssessmentType.MANUAL } as Result;
            const participation = textParticipationWith(fixedDay().subtract(1, 'hour'), [result]);
            expect(evaluateTemplateStatus(exercise, participation, result, false)).toBe(ResultTemplateStatus.SUBMITTED_WAITING_FOR_GRADING);
        });

        it('LATE for a result submitted after the due date with no assessment due date', () => {
            const exercise = textExerciseWith(fixedDay().subtract(1, 'day'));
            const result = { id: 1, score: 80, assessmentType: AssessmentType.MANUAL } as Result;
            const participation = textParticipationWith(fixedDay().subtract(2, 'hour'), [result]);
            expect(evaluateTemplateStatus(exercise, participation, result, false)).toBe(ResultTemplateStatus.LATE);
        });

        it('LATE_NO_FEEDBACK for a late submission with no result', () => {
            const exercise = textExerciseWith(fixedDay().subtract(1, 'day'));
            const participation = textParticipationWith(fixedDay().subtract(2, 'hour'));
            expect(evaluateTemplateStatus(exercise, participation, undefined, false)).toBe(ResultTemplateStatus.LATE_NO_FEEDBACK);
        });
    });

    it('should filter out all non unreferenced feedbacks that do not have type MANUAL_UNREFERENCED', () => {
        const feedbacks = [
            { reference: 'foo' },
            { reference: 'foo', type: FeedbackType.MANUAL_UNREFERENCED },
            { type: FeedbackType.AUTOMATIC },
            { type: FeedbackType.MANUAL_UNREFERENCED },
            {},
        ];
        const unreferencedFeedbacks = getManualUnreferencedFeedback(feedbacks);
        expect(unreferencedFeedbacks).toEqual([{ type: FeedbackType.MANUAL_UNREFERENCED }]);
    });

    it('should filter out all non unreferenced feedbacks', () => {
        const feedbacks = [
            { reference: 'foo' },
            { reference: 'foo', type: FeedbackType.AUTOMATIC },
            { type: FeedbackType.AUTOMATIC },
            { type: FeedbackType.MANUAL_UNREFERENCED },
            { reference: 'foo', type: FeedbackType.AUTOMATIC_ADAPTED },
            {},
        ];
        const unreferencedFeedbacks = getUnreferencedFeedback(feedbacks);
        expect(unreferencedFeedbacks).toEqual([{ type: FeedbackType.AUTOMATIC }, { type: FeedbackType.MANUAL_UNREFERENCED }]);
    });

    it.each([
        {
            result: {
                feedbacks: [{ type: FeedbackType.AUTOMATIC, text: STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER }, { type: FeedbackType.MANUAL }],
                testCaseCount: 0,
            } as Result,
            participation: { exercise: { type: ExerciseType.PROGRAMMING } } as Participation,
            templateStatus: ResultTemplateStatus.HAS_RESULT,
            expected: true,
        },
        {
            result: { feedbacks: [{ type: FeedbackType.AUTOMATIC, text: 'This is a test case' }, { type: FeedbackType.MANUAL }], testCaseCount: 1 },
            participation: { exercise: { type: ExerciseType.PROGRAMMING } } as Participation,
            templateStatus: ResultTemplateStatus.HAS_RESULT,
            expected: false,
        },
        {
            result: { feedbacks: [{ type: FeedbackType.AUTOMATIC, text: STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER }, { type: FeedbackType.MANUAL }], testCaseCount: 0 },
            participation: { exercise: { type: ExerciseType.PROGRAMMING } } as Participation,
            templateStatus: ResultTemplateStatus.NO_RESULT,
            expected: false,
        },
        {
            result: { feedbacks: [{ type: FeedbackType.AUTOMATIC, text: STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER }, { type: FeedbackType.MANUAL }], testCaseCount: 0 },
            participation: { exercise: { type: ExerciseType.PROGRAMMING } } as Participation,
            templateStatus: ResultTemplateStatus.IS_BUILDING,
            expected: false,
        },
    ])('should correctly determine if compilation is tested', ({ result, participation, templateStatus, expected }) => {
        expect(isOnlyCompilationTested(result, participation, templateStatus!)).toBe(expected);
    });

    it.each([
        { result: undefined, participation: {} as Participation, templateStatus: ResultTemplateStatus.HAS_RESULT, expected: 'text-muted-color' },
        { result: {}, participation: {}, templateStatus: ResultTemplateStatus.LATE, expected: 'result-late' },
        {
            result: { submission: { submissionExerciseType: SubmissionExerciseType.PROGRAMMING, buildFailed: true }, assessmentType: AssessmentType.AUTOMATIC },
            participation: {} as Participation,
            templateStatus: ResultTemplateStatus.HAS_RESULT,
            expected: 'text-state-danger',
        },
        {
            result: {
                assessmentType: AssessmentType.AUTOMATIC,
            },
            participation: { type: ParticipationType.PROGRAMMING, exercise: { type: ExerciseType.PROGRAMMING } } as Participation,
            templateStatus: ResultTemplateStatus.HAS_RESULT,
            expected: 'text-muted-color',
        },
        {
            result: { score: undefined, successful: true },
            participation: {} as Participation,
            templateStatus: ResultTemplateStatus.HAS_RESULT,
            expected: 'text-state-success',
        },
        {
            result: { score: 0, successful: undefined, assessmentType: AssessmentType.AUTOMATIC_ATHENA },
            participation: {} as Participation,
            templateStatus: ResultTemplateStatus.IS_GENERATING_FEEDBACK,
            expected: 'text-muted-color',
        },
        {
            result: { score: 0, successful: true, assessmentType: AssessmentType.AUTOMATIC_ATHENA },
            participation: {} as Participation,
            templateStatus: ResultTemplateStatus.HAS_RESULT,
            expected: 'text-muted-color',
        },
        { result: { score: undefined, successful: false }, participation: {} as Participation, templateStatus: ResultTemplateStatus.HAS_RESULT, expected: 'text-state-danger' },
        {
            result: { score: MIN_SCORE_GREEN, testCaseCount: 1 },
            participation: {} as Participation,
            templateStatus: ResultTemplateStatus.HAS_RESULT,
            expected: 'text-state-success',
        },
        { result: { score: MIN_SCORE_ORANGE, testCaseCount: 1 }, participation: {} as Participation, templateStatus: ResultTemplateStatus.HAS_RESULT, expected: 'result-orange' },
        { result: {}, participation: {} as Participation, templateStatus: ResultTemplateStatus.HAS_RESULT, expected: 'text-state-danger' },
        {
            result: { score: 1 } as Result,
            participation: { exercise: { type: ExerciseType.PROGRAMMING } as Exercise, submissions: [{ id: 1 }] } as Participation,
            templateStatus: ResultTemplateStatus.HAS_RESULT,
            expected: 'text-state-success',
        },
    ])('should correctly determine text color class', ({ result, participation, templateStatus, expected }) => {
        expect(getTextColorClass(result, participation, templateStatus!)).toBe(expected);
    });

    describe('getResultIconClass', () => {
        beforeEach(() => {
            vi.useFakeTimers();
            vi.setSystemTime(fixedNow);
        });

        afterEach(() => {
            vi.useRealTimers();
        });

        it.each([
            {
                result: {} as Result,
                participation: { exercise: { type: ExerciseType.PROGRAMMING } as Exercise } as Participation,
                templateStatus: ResultTemplateStatus.HAS_RESULT,
                expected: faCheckCircle,
            },
            { result: undefined, participation: {} as Participation, templateStatus: ResultTemplateStatus.HAS_RESULT, expected: faQuestionCircle },
            {
                result: { submission: { submissionExerciseType: SubmissionExerciseType.PROGRAMMING, buildFailed: true }, assessmentType: AssessmentType.AUTOMATIC },
                participation: {} as Participation,
                templateStatus: ResultTemplateStatus.HAS_RESULT,
                expected: faTimesCircle,
            },
            {
                result: {} as Result,
                participation: { type: ParticipationType.PROGRAMMING, exercise: { type: ExerciseType.PROGRAMMING } as Exercise } as Participation,
                templateStatus: ResultTemplateStatus.HAS_RESULT,
                expected: faQuestionCircle,
            },
            {
                result: { score: undefined, successful: true, feedbacks: [{ type: FeedbackType.AUTOMATIC, text: 'This is a test case' }], testCaseCount: 1 },
                participation: {} as Participation,
                templateStatus: ResultTemplateStatus.HAS_RESULT,
                expected: faCheckCircle,
            },
            {
                result: { score: undefined, successful: false, feedbacks: [{ type: FeedbackType.AUTOMATIC, text: 'This is a test case' }], testCaseCount: 1 },
                participation: {} as Participation,
                templateStatus: ResultTemplateStatus.HAS_RESULT,
                expected: faTimesCircle,
            },
            {
                result: { score: MIN_SCORE_GREEN, feedbacks: [{ type: FeedbackType.AUTOMATIC, text: 'This is a test case' }], testCaseCount: 1 },
                participation: {} as Participation,
                templateStatus: ResultTemplateStatus.HAS_RESULT,
                expected: faCheckCircle,
            },
            {
                result: { score: MIN_SCORE_ORANGE, feedbacks: [{ type: FeedbackType.AUTOMATIC, text: 'This is a test case' }], testCaseCount: 1 },
                participation: {} as Participation,
                templateStatus: ResultTemplateStatus.HAS_RESULT,
                expected: faTimesCircle,
            },
            {
                result: { feedbacks: [{ type: FeedbackType.AUTOMATIC, text: 'This is a test case' }], testCaseCount: 1 },
                participation: {} as Participation,
                templateStatus: ResultTemplateStatus.HAS_RESULT,
                expected: faTimesCircle,
            },
            {
                result: {
                    feedbacks: [{ type: FeedbackType.AUTOMATIC, text: 'AI result being generated test case' }],
                    assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                    successful: undefined,
                    completionDate: fixedDay().add(5, 'minutes'),
                },
                participation: {} as Participation,
                templateStatus: ResultTemplateStatus.IS_GENERATING_FEEDBACK,
                expected: faCircleNotch,
            },
            {
                result: {
                    feedbacks: [{ type: FeedbackType.AUTOMATIC, text: 'AI result timed out' }],
                    assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                    successful: undefined,
                    completionDate: fixedDay().subtract(5, 'minutes'),
                },
                participation: {} as Participation,
                templateStatus: ResultTemplateStatus.FEEDBACK_GENERATION_TIMED_OUT,
                expected: faQuestionCircle,
            },
            {
                result: {
                    feedbacks: [{ type: FeedbackType.AUTOMATIC, text: 'AI result >= 100' }],
                    participation: { type: ParticipationType.STUDENT, exercise: { type: ExerciseType.TEXT } },
                    successful: true,
                    assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                    completionDate: fixedDay().subtract(5, 'minutes'),
                } as Result,
                participation: {} as Participation,
                templateStatus: ResultTemplateStatus.HAS_RESULT,
                expected: faCheckCircle,
            },
            {
                result: {
                    feedbacks: [{ type: FeedbackType.AUTOMATIC, text: 'AI result failed to generate' }],
                },
                participation: {
                    type: ParticipationType.STUDENT,
                    exercise: { type: ExerciseType.TEXT } as Exercise,
                    successful: false,
                    assessmentType: AssessmentType.AUTOMATIC_ATHENA,
                    completionDate: fixedDay().subtract(5, 'minutes'),
                } as Participation,
                templateStatus: ResultTemplateStatus.HAS_RESULT,
                expected: faTimesCircle,
            },
        ])('should correctly determine result icon', ({ result, participation, templateStatus, expected }) => {
            expect(getResultIconClass(result, participation, templateStatus!)).toBe(expected);
        });
    });

    describe('styling for participations that carry no exercise', () => {
        // The team-assignment websocket payload sends participations without their exercise, so the badge helpers must
        // use the exercise the caller passes in (regression guard).
        const participationWithoutExercise = { id: 42, type: ParticipationType.PROGRAMMING } as Participation;
        const automaticResult = { id: 7, score: 50, assessmentType: AssessmentType.AUTOMATIC, completionDate: dayjs().subtract(1, 'minute') } as Result;
        const manuallyAssessedExercise = { id: 3, type: ExerciseType.PROGRAMMING, assessmentType: AssessmentType.SEMI_AUTOMATIC } as Exercise;

        it('resultIsPreliminary uses the explicit exercise', () => {
            expect(resultIsPreliminary(automaticResult, participationWithoutExercise)).toBe(false);
            expect(resultIsPreliminary(automaticResult, participationWithoutExercise, manuallyAssessedExercise)).toBe(true);
        });

        it('getResultIconClass marks a preliminary result with the explicit exercise', () => {
            expect(getResultIconClass(automaticResult, participationWithoutExercise, ResultTemplateStatus.HAS_RESULT, manuallyAssessedExercise)).toBe(faQuestionCircle);
        });

        it('isOnlyCompilationTested uses the explicit exercise', () => {
            expect(isOnlyCompilationTested(automaticResult, participationWithoutExercise, ResultTemplateStatus.HAS_RESULT)).toBe(false);
            expect(isOnlyCompilationTested(automaticResult, participationWithoutExercise, ResultTemplateStatus.HAS_RESULT, manuallyAssessedExercise)).toBe(true);
        });
    });

    describe('results without a participation', () => {
        const automaticResult = { id: 1, score: 80, assessmentType: AssessmentType.AUTOMATIC } as Result;

        it('isBuildFailedAndResultIsAutomatic does not throw and reports no build failure', () => {
            expect(isBuildFailedAndResultIsAutomatic(automaticResult, undefined)).toBe(false);
            expect(isBuildFailedAndResultIsAutomatic(undefined, undefined)).toBe(false);
        });

        it('isBuildFailedAndResultIsAutomatic still uses the result’s own submission when there is no participation', () => {
            const failedBuild = {
                assessmentType: AssessmentType.AUTOMATIC,
                submission: { submissionExerciseType: SubmissionExerciseType.PROGRAMMING, buildFailed: true },
            } as Result;
            expect(isBuildFailedAndResultIsAutomatic(failedBuild, undefined)).toBe(true);
        });

        it('isStudentParticipation reports false for an absent participation', () => {
            expect(isStudentParticipation(undefined)).toBe(false);
        });

        it('isOnlyCompilationTested reports false for an absent participation', () => {
            expect(isOnlyCompilationTested(automaticResult, undefined, ResultTemplateStatus.HAS_RESULT)).toBe(false);
        });

        it('resultIsPreliminary reports false for an absent participation', () => {
            expect(resultIsPreliminary(automaticResult, undefined)).toBe(false);
        });

        it('getTextColorClass grades the result without a participation', () => {
            expect(getTextColorClass(automaticResult, undefined, ResultTemplateStatus.HAS_RESULT)).toBe('text-state-success');
            expect(getTextColorClass(undefined, undefined, ResultTemplateStatus.HAS_RESULT)).toBe('text-muted-color');
        });

        it('getResultIconClass grades the result without a participation', () => {
            expect(getResultIconClass(automaticResult, undefined, ResultTemplateStatus.HAS_RESULT)).toBe(faCheckCircle);
            expect(getResultIconClass(undefined, undefined, ResultTemplateStatus.HAS_RESULT)).toBe(faQuestionCircle);
        });
    });

    describe('circular reference breaker', () => {
        const baseParticipation = {} as Participation;
        const baseSubmission = {
            participation: baseParticipation,
        } as Submission;
        const baseResult = {
            submission: baseSubmission,
            participation: baseParticipation,
        } as Result;

        it('should break a reference from feedbacks back to the result', () => {
            const feedback = {
                result: baseResult,
            } as Feedback;
            baseResult.feedbacks = [feedback];

            breakCircularResultBackReferences(baseResult);

            expect(baseResult.feedbacks[0].result).toBeUndefined();
        });
    });

    describe('isPreliminaryProgrammingAIFeedback', () => {
        const aiFeedback = { id: 1, assessmentType: AssessmentType.AUTOMATIC_ATHENA } as Result;

        it('should recognise AI feedback on a programming exercise', () => {
            expect(isPreliminaryProgrammingAIFeedback(aiFeedback, ExerciseType.PROGRAMMING)).toBe(true);
        });

        it('should not count AI feedback on other exercise types, whose AI feedback is scored', () => {
            expect(isPreliminaryProgrammingAIFeedback(aiFeedback, ExerciseType.TEXT)).toBe(false);
            expect(isPreliminaryProgrammingAIFeedback(aiFeedback, ExerciseType.MODELING)).toBe(false);
            expect(isPreliminaryProgrammingAIFeedback(aiFeedback, undefined)).toBe(false);
        });

        it('should not count test results of a programming exercise', () => {
            expect(isPreliminaryProgrammingAIFeedback({ id: 2, assessmentType: AssessmentType.AUTOMATIC } as Result, ExerciseType.PROGRAMMING)).toBe(false);
        });
    });

    describe('AthenaResultNotificationTracker', () => {
        const athenaResult = (overrides: Partial<Result>): Result => ({ assessmentType: AssessmentType.AUTOMATIC_ATHENA, ...overrides }) as Result;

        it('does not notify for a non-Athena result', () => {
            const tracker = new AthenaResultNotificationTracker();
            expect(tracker.shouldNotify({ assessmentType: AssessmentType.MANUAL, successful: true } as Result)).toBe(false);
        });

        it('does not notify for an undefined result', () => {
            const tracker = new AthenaResultNotificationTracker();
            expect(tracker.shouldNotify(undefined)).toBe(false);
        });

        it('does not notify for a pending Athena request (successful is undefined)', () => {
            const tracker = new AthenaResultNotificationTracker();
            expect(tracker.shouldNotify(athenaResult({ submission: { id: 1 } as Submission, successful: undefined }))).toBe(false);
        });

        it('notifies once for a persisted (id-bearing) result and suppresses a repeated notification for the same id', () => {
            const tracker = new AthenaResultNotificationTracker();
            const result = athenaResult({ id: 42, successful: true });

            expect(tracker.shouldNotify(result)).toBe(true);
            expect(tracker.shouldNotify(result)).toBe(false);
        });

        it('notifies once for an unsaved (id-less) failure and suppresses a stale replay of the same submission', () => {
            const tracker = new AthenaResultNotificationTracker();
            const failedResult = athenaResult({ submission: { id: 7 } as Submission, successful: false });

            expect(tracker.shouldNotify(failedResult)).toBe(true);
            // A later, unrelated event still carrying the cached placeholder for the same submission must not re-notify.
            expect(tracker.shouldNotify(failedResult)).toBe(false);
        });

        it('notifies again for a genuine retry after a fresh pending request for the same submission', () => {
            const tracker = new AthenaResultNotificationTracker();
            const submission = { id: 7 } as Submission;

            expect(tracker.shouldNotify(athenaResult({ submission, successful: false }))).toBe(true);
            // A fresh request for the same submission resets the dedup, so its own failure is shown too.
            expect(tracker.shouldNotify(athenaResult({ submission, successful: undefined }))).toBe(false);
            expect(tracker.shouldNotify(athenaResult({ submission, successful: false }))).toBe(true);
        });

        it('does not notify for completed results marked as notified, but keeps pending results eligible', () => {
            const tracker = new AthenaResultNotificationTracker();

            tracker.markAsNotified([
                {
                    id: 7,
                    results: [athenaResult({ id: 1, successful: true }), athenaResult({ id: 2, successful: false }), athenaResult({ id: 3, successful: undefined })],
                } as Submission,
                { id: 8, results: [athenaResult({ successful: false })] } as Submission,
                { id: 9, results: [athenaResult({ successful: undefined })] } as Submission,
            ]);

            expect(tracker.shouldNotify(athenaResult({ id: 1, successful: true }))).toBe(false);
            expect(tracker.shouldNotify(athenaResult({ id: 2, successful: false }))).toBe(false);
            expect(tracker.shouldNotify(athenaResult({ id: 3, successful: true }))).toBe(true);
            // A loaded unsaved failure is already shown, so a replay from the cache must not notify.
            expect(tracker.shouldNotify(athenaResult({ successful: false }), 8)).toBe(false);
            // A loaded pending request stays eligible for its outcome.
            expect(tracker.shouldNotify(athenaResult({ successful: false }), 9)).toBe(true);
        });

        it('evaluates the newest Athena result of each submission', () => {
            const tracker = new AthenaResultNotificationTracker();
            const staleFailure = athenaResult({ successful: false });
            const manualResult = { id: 20, assessmentType: AssessmentType.MANUAL, successful: true } as Result;
            tracker.markAsNotified([{ id: 2, results: [staleFailure] } as Submission]);

            // The retried submission comes first and another submission holds an unsaved failure: the retry must still be observed.
            expect(
                tracker.resultsToNotify([{ id: 1, results: [athenaResult({ successful: undefined })] } as Submission, { id: 2, results: [staleFailure] } as Submission]),
            ).toEqual([]);
            const retryFailure = athenaResult({ successful: false });
            expect(tracker.resultsToNotify([{ id: 1, results: [retryFailure] } as Submission, { id: 2, results: [staleFailure] } as Submission])).toEqual([retryFailure]);

            // A newer result of another kind does not hide the Athena result of the same submission.
            const completed = athenaResult({ id: 10, successful: true });
            expect(tracker.resultsToNotify([{ id: 3, results: [completed, manualResult] } as Submission])).toEqual([completed]);
        });

        it('notifies independently for unsaved failures of different submissions', () => {
            const tracker = new AthenaResultNotificationTracker();

            expect(tracker.shouldNotify(athenaResult({ submission: { id: 1 } as Submission, successful: false }))).toBe(true);
            expect(tracker.shouldNotify(athenaResult({ submission: { id: 2 } as Submission, successful: false }))).toBe(true);
        });

        it('uses the explicit submissionId argument when the result has no populated submission back-reference', () => {
            const tracker = new AthenaResultNotificationTracker();
            const failedResult = athenaResult({ successful: false });

            expect(tracker.shouldNotify(failedResult, 7)).toBe(true);
            // Same submission id passed explicitly again: still a stale replay, must not re-notify.
            expect(tracker.shouldNotify(failedResult, 7)).toBe(false);
            // A fresh pending request for that submission id resets the dedup.
            expect(tracker.shouldNotify(athenaResult({ successful: undefined }), 7)).toBe(false);
            expect(tracker.shouldNotify(failedResult, 7)).toBe(true);
        });

        it('prefers the explicit submissionId argument over the result.submission back-reference', () => {
            const tracker = new AthenaResultNotificationTracker();

            expect(tracker.shouldNotify(athenaResult({ submission: { id: 1 } as Submission, successful: false }), 2)).toBe(true);
            // Same explicit id 2 again, despite a different result.submission.id: still deduped.
            expect(tracker.shouldNotify(athenaResult({ submission: { id: 1 } as Submission, successful: false }), 2)).toBe(false);
        });
    });
});

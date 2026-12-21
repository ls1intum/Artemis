import { describe, expect, it } from 'vitest';
import { isAllowedToModifyFeedback, isAllowedToRespondToComplaintAction, isAssessorOfResult } from 'app/assessment/manage/services/assessment.service';
import { Complaint, ComplaintType } from 'app/assessment/shared/entities/complaint.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import dayjs from 'dayjs/esm';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { User } from 'app/account/user/user.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';

describe('Assessment Service', () => {
    const user = {} as User;
    const resultLock = { assessor: user } as Result;
    const result = { completionDate: dayjs().subtract(5, 'day'), assessor: user } as Result;
    const automaticResult = { completionDate: dayjs().subtract(5, 'day') } as Result;
    const complaint = { complaintType: ComplaintType.COMPLAINT, result } as Complaint;
    const feedbackRequest = { complaintType: ComplaintType.MORE_FEEDBACK, result } as Complaint;
    const complaintOnAutomaticResult = { ...complaint, result: automaticResult };
    const feedbackRequestOnAutomaticResult = { ...feedbackRequest, result: automaticResult };
    const exercise = { teamMode: false, assessmentType: AssessmentType.MANUAL } as Exercise;
    const exerciseAutomatic = { teamMode: false, assessmentType: AssessmentType.AUTOMATIC } as Exercise;
    const teamExercise = { teamMode: true, assessmentType: AssessmentType.MANUAL } as Exercise;

    describe('isAllowedToModifyFeedback', () => {
        it.each([[exercise], [exerciseAutomatic]])('should show during assessment', (exercise: Exercise) => {
            const isAllowedBeforeDueDate = isAllowedToModifyFeedback(false, true, false, resultLock, undefined, exercise);
            const isAllowedAfterDueDate = isAllowedToModifyFeedback(false, true, true, resultLock, undefined, exercise);
            expect(isAllowedBeforeDueDate).toBe(true);
            expect(isAllowedAfterDueDate).toBe(true);
        });

        it.each([[exercise], [exerciseAutomatic]])('should hide after assessment without complaint', (exercise: Exercise) => {
            const isAllowed = isAllowedToModifyFeedback(false, true, true, result, undefined, exercise);
            expect(isAllowed).toBe(false);
        });

        it.each([[exercise], [exerciseAutomatic]])('should show correctly after assessment with complaint', (exercise: Exercise) => {
            const isAllowedAssessor = isAllowedToModifyFeedback(false, true, true, result, complaint, exercise);
            const isAllowedNotAssessor = isAllowedToModifyFeedback(false, false, true, result, complaint, exercise);
            expect(isAllowedAssessor).toBe(false);
            expect(isAllowedNotAssessor).toBe(true);
        });

        it.each([[exercise], [exerciseAutomatic]])('should hide for feedback requests', (exercise: Exercise) => {
            complaint.result = result;
            const isAllowed = isAllowedToModifyFeedback(false, true, true, result, feedbackRequest, exercise);
            expect(isAllowed).toBe(false);
        });

        it.each([[exercise], [exerciseAutomatic]])('should hide if no complaint is set', (exercise: Exercise) => {
            const isAllowed = isAllowedToModifyFeedback(false, true, true, result, undefined, exercise);
            expect(isAllowed).toBe(false);
        });

        it.each([[exercise], [exerciseAutomatic]])('should show if no complaint is set and the assessment is still running', (exercise: Exercise) => {
            const isAllowedSubmitted = isAllowedToModifyFeedback(false, true, false, resultLock, undefined, exercise);
            const isAllowedNotSubmitted = isAllowedToModifyFeedback(false, true, false, result, undefined, exercise);
            expect(isAllowedSubmitted).toBe(true);
            expect(isAllowedNotSubmitted).toBe(true);
        });
    });

    describe('isAllowedToModifyFeedback for the draft of another tutor', () => {
        const instructorExercise = { isAtLeastInstructor: true, assessmentType: AssessmentType.MANUAL } as Exercise;
        const draftOfAnotherTutor = { assessor: { id: 2 } as User } as Result;

        it('should hide for a tutor who does not hold the draft', () => {
            expect(isAllowedToModifyFeedback(false, false, false, draftOfAnotherTutor, undefined, exercise)).toBe(false);
        });

        it('should show for the tutor who holds the draft', () => {
            expect(isAllowedToModifyFeedback(false, true, false, draftOfAnotherTutor, undefined, exercise)).toBe(true);
        });

        it('should show for instructors', () => {
            expect(isAllowedToModifyFeedback(false, false, false, draftOfAnotherTutor, undefined, instructorExercise)).toBe(true);
        });

        it('should show for the team tutor of a team participation, whoever is recorded as assessor', () => {
            expect(isAllowedToModifyFeedback(false, false, false, draftOfAnotherTutor, undefined, teamExercise, { testRun: false } as StudentParticipation)).toBe(true);
        });

        it('should not show for a teamless practice participation of a team exercise, which has no team tutor', () => {
            expect(isAllowedToModifyFeedback(false, false, false, draftOfAnotherTutor, undefined, teamExercise, { testRun: true } as StudentParticipation)).toBe(false);
            expect(isAllowedToModifyFeedback(false, false, false, draftOfAnotherTutor, undefined, teamExercise)).toBe(false);
        });

        it('should show for a draft that has no assessor yet', () => {
            expect(isAllowedToModifyFeedback(false, false, false, {} as Result, undefined, exercise)).toBe(true);
        });
    });

    describe('isAllowedToRespondToComplaintAction', () => {
        it('should allow if is assessor in teammode', () => {
            const isAllowedComplaint = isAllowedToRespondToComplaintAction(false, true, complaint, teamExercise);
            const isAllowedFeedbackRequest = isAllowedToRespondToComplaintAction(false, true, feedbackRequest, teamExercise);
            expect(isAllowedComplaint).toBe(true);
            expect(isAllowedFeedbackRequest).toBe(true);
        });

        it('should not allow if is not assessor in teammode', () => {
            const isAllowedComplaint = isAllowedToRespondToComplaintAction(false, false, complaint, teamExercise);
            const isAllowedFeedbackRequest = isAllowedToRespondToComplaintAction(false, false, feedbackRequest, teamExercise);
            expect(isAllowedComplaint).toBe(false);
            expect(isAllowedFeedbackRequest).toBe(false);
        });

        it('should allow for assessor if on a test run', () => {
            const isAllowedAssessor = isAllowedToRespondToComplaintAction(true, true, complaint, exercise);
            const isAllowedNotAssessor = isAllowedToRespondToComplaintAction(true, false, complaint, exercise);
            expect(isAllowedAssessor).toBe(true);
            expect(isAllowedNotAssessor).toBe(false);
        });

        it('should allow if assessor is not defined on individual exercises', () => {
            const isAllowedComplaint = isAllowedToRespondToComplaintAction(false, true, complaintOnAutomaticResult, exerciseAutomatic);
            const isAllowedFeedbackRequest = isAllowedToRespondToComplaintAction(false, true, feedbackRequestOnAutomaticResult, exerciseAutomatic);
            expect(isAllowedComplaint).toBe(true);
            expect(isAllowedFeedbackRequest).toBe(true);
        });

        it('should allow correctly for complaint', () => {
            const isAllowedAssessor = isAllowedToRespondToComplaintAction(false, true, complaint, exercise);
            const isAllowedNotAssessor = isAllowedToRespondToComplaintAction(false, false, complaint, exercise);
            expect(isAllowedAssessor).toBe(false);
            expect(isAllowedNotAssessor).toBe(true);
        });

        it('should allow correctly for feedback request', () => {
            const isAllowedAssessor = isAllowedToRespondToComplaintAction(false, true, feedbackRequest, exercise);
            const isAllowedNotAssessor = isAllowedToRespondToComplaintAction(false, false, feedbackRequest, exercise);
            expect(isAllowedAssessor).toBe(true);
            expect(isAllowedNotAssessor).toBe(false);
        });
    });

    describe('isAssessorOfResult', () => {
        const instructorResult = (completed: boolean) => ({ assessor: { id: 2 } as User, completionDate: completed ? dayjs() : undefined }) as Result;
        const teamParticipation = { testRun: false } as StudentParticipation;

        it('treats the user who holds the result as its assessor', () => {
            expect(isAssessorOfResult({ assessor: { id: 1 } as User } as Result, 1, exercise, teamParticipation)).toBe(true);
            expect(isAssessorOfResult(instructorResult(true), 1, exercise, teamParticipation)).toBe(false);
        });

        it.each([
            [true, false, true],
            [false, false, false],
            [true, true, false],
        ])('lets the team tutor override a completed team assessment of another user: completed=%s, practice=%s', (completed, practice, expected) => {
            expect(isAssessorOfResult(instructorResult(completed), 1, teamExercise, { testRun: practice } as StudentParticipation)).toBe(expected);
        });
    });
});

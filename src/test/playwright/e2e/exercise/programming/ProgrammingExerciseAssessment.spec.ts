import dayjs from 'dayjs';

import { Course } from 'app/course/shared/entities/course.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';

import { ProgrammingExerciseAssessmentType, ProgrammingLanguage } from '../../../support/constants';
import { admin, instructor, studentOne, tutor } from '../../../support/users';
import { test } from '../../../support/fixtures';
import { expect } from '@playwright/test';
import javaPartiallySuccessfulSubmission from '../../../fixtures/exercise/programming/java/partially_successful/submission.json';

// Common primitives
const tutorFeedback = 'You are missing some classes! The classes, which you implemented look good though.';
const tutorFeedbackPoints = 5;
const tutorCodeFeedback = 'The input parameter should be mentioned in javadoc!';
const tutorCodeFeedbackPoints = -2;
const complaint = "That feedback wasn't very useful!";

test.describe('Programming exercise assessment', { tag: '@slow' }, () => {
    let course: Course;
    let exercise: ProgrammingExercise;

    test.beforeEach(
        'Creates a programming exercise and makes a student submission',
        async ({ login, courseManagementAPIRequests, exerciseAPIRequests, waitForParticipationBuildToFinish }) => {
            await login(admin);
            course = await courseManagementAPIRequests.createCourse();
            await courseManagementAPIRequests.addStudentToCourse(course, studentOne);
            await courseManagementAPIRequests.addTutorToCourse(course, tutor);
            await courseManagementAPIRequests.addInstructorToCourse(course, instructor);
            exercise = await exerciseAPIRequests.createProgrammingExercise({
                course,
                programmingLanguage: ProgrammingLanguage.JAVA,
                useTemplateBuildPlan: true,
                releaseDate: dayjs(),
                dueDate: dayjs().add(1, 'day'),
                assessmentDate: dayjs().add(2, 'days'),
                assessmentType: ProgrammingExerciseAssessmentType.SEMI_AUTOMATIC,
            });
            await login(studentOne);
            const participation = await exerciseAPIRequests.startExerciseParticipation(exercise.id!);
            await exerciseAPIRequests.makeProgrammingExerciseSubmission(participation.id!, javaPartiallySuccessfulSubmission);
            // A tutor can only assess a submission that has an automatic result.
            await waitForParticipationBuildToFinish(participation.id!, undefined, undefined, null);
            await login(admin);
            // This is the only Java exercise that is built with the build plan of the server, so check that the plan reports the passed tests.
            expect(await exerciseAPIRequests.waitForSolutionScore(exercise.id!)).toBe(100);
            exercise = await exerciseAPIRequests.updateProgrammingExerciseDates(exercise, { dueDate: dayjs() });
        },
    );

    test('Assesses the programming exercise submission and verifies it', async ({
        login,
        courseManagement,
        courseAssessment,
        exerciseAssessment,
        programmingExerciseEditor,
        programmingExerciseAssessment,
        programmingExerciseFeedback,
        exerciseResult,
        exerciseAPIRequests,
    }) => {
        // Asses submission
        await login(tutor, '/courses');
        await courseManagement.openAssessmentDashboardOfCourse(course.id!);
        await courseAssessment.clickExerciseDashboardButton();
        await exerciseAssessment.clickHaveReadInstructionsButton();
        await exerciseAssessment.clickStartNewAssessment();
        await programmingExerciseEditor.openFileWithName(exercise.id!, 'BubbleSort.java');
        await programmingExerciseAssessment.provideFeedbackOnCodeLine(9, tutorCodeFeedbackPoints, tutorCodeFeedback);
        await programmingExerciseAssessment.addNewFeedback(tutorFeedbackPoints, tutorFeedback);
        const assessmentResponse = await programmingExerciseAssessment.submit();
        expect(assessmentResponse.status()).toBe(200);
        // The student sees the assessment once the assessment due date is over
        await login(admin);
        await exerciseAPIRequests.updateProgrammingExerciseDates(exercise, { assessmentDueDate: dayjs() });

        // Verify assessment as student
        await login(studentOne, `/courses/${course.id!}/exercises/${exercise.id!}`);
        const totalPoints = tutorFeedbackPoints + tutorCodeFeedbackPoints;
        const percentage = totalPoints * 10;
        await exerciseResult.shouldShowExerciseTitle(exercise.title!);
        await programmingExerciseFeedback.complain(complaint);
        await programmingExerciseFeedback.shouldShowAdditionalFeedback(tutorFeedbackPoints, tutorFeedback);
        await programmingExerciseFeedback.shouldShowScore(percentage);
        await programmingExerciseFeedback.shouldShowCodeFeedback(exercise.id!, 'BubbleSort.java', tutorCodeFeedback, '-2', programmingExerciseEditor);

        // TODO: Enable after fixing accept/reject complaint
        // Accept complaint
        // await login(instructor, `/course-management/${course.id}/complaints`);
        // const acceptComplaintResponse = await programmingExerciseAssessment.acceptComplaint('Makes sense', false);
        // expect(acceptComplaintResponse.status()).toBe(200);
    });

    test.afterEach('Delete course', ({ cleanup }) => cleanup.deleteCourse(course));
});

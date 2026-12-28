import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import dayjs from 'dayjs';

import { admin, instructor, studentOne, tutor } from '../../../support/users';
import { test } from '../../../support/fixtures';
import { Fixtures } from '../../../fixtures/fixtures';
import { expect } from '@playwright/test';
import { Commands } from '../../../support/commands';
import { ExerciseType } from '../../../support/constants';
import { ExerciseAPIRequests } from '../../../support/requests/ExerciseAPIRequests';
import { newBrowserPage, readResponseJson } from '../../../support/utils';
import { SEED_COURSES } from '../../../support/seedData';
import { expectToStay } from '../../../support/polling';

// Common primitives
const tutorFeedback = 'Try to use some newlines next time!';
const tutorFeedbackPoints = 4;
const tutorTextFeedback = 'Nice ending of the sentence!';
const tutorTextFeedbackPoints = 2;
const complaint = "That feedback wasn't very useful!";

const course = SEED_COURSES.textAssessment;

test.describe('Text exercise assessment', { tag: '@slow' }, () => {
    let exercise: TextExercise;
    let participationId: number;
    test.beforeAll('Create exercise and make a submission', async ({ browser }) => {
        const page = await newBrowserPage(browser);
        const exerciseAPIRequests = new ExerciseAPIRequests(page);
        await Commands.login(page, admin);
        exercise = await exerciseAPIRequests.createTextExerciseWithDates({ course }, dayjs(), dayjs().add(1, 'day'), dayjs().add(2, 'days'));
        await Commands.login(page, studentOne);
        const participation = await exerciseAPIRequests.startExerciseParticipation(exercise.id!);
        participationId = participation.id;
        const submission = await Fixtures.get('loremIpsum-short.txt');
        await exerciseAPIRequests.makeTextExerciseSubmission(exercise.id!, submission!);
        await Commands.login(page, admin);
        exercise = await exerciseAPIRequests.updateTextExerciseDates(exercise, { dueDate: dayjs() });
        await page.close();
    });

    test('Tutor sees anonymous participation and score lists without identity search', async ({ login, page }) => {
        await login(tutor);
        for (const view of [
            { route: 'participations', endpoint: 'page', component: 'jhi-participation' },
            // The former scores page redirects to the participation page
            { route: 'scores', endpoint: 'page', component: 'jhi-participation' },
        ]) {
            const [response] = await Promise.all([
                page.waitForResponse(
                    (candidate) =>
                        new URL(candidate.url()).pathname === `/api/exercise/exercises/${exercise.id}/participations/${view.endpoint}` && candidate.request().method() === 'GET',
                ),
                page.goto(`/course-management/${course.id}/text-exercises/${exercise.id}/${view.route}`),
            ]);
            expect(response.status()).toBe(200);
            const participations: Record<string, unknown>[] = await readResponseJson(response);
            expect(participations.map((participation) => participation.participationId)).toContain(participationId);
            for (const participation of participations) {
                for (const field of ['participantName', 'participantIdentifier', 'studentId', 'studentLogin', 'teamId', 'teamStudents', 'repositoryUri', 'buildPlanId']) {
                    expect(participation, `${view.route} must not reveal ${field}`).not.toHaveProperty(field);
                }
            }

            const component = page.locator(view.component);
            const table = component.getByRole('table');
            await expect(table.getByRole('columnheader', { name: /Participation ID/ })).toBeVisible();
            await expect(table.getByRole('cell').first()).toHaveText(String(participationId));
            await expect(table).not.toContainText(studentOne.username);
            await expect(table).not.toContainText(studentOne.displayName!);
            await expect(component.getByTestId('search-filter')).toHaveCount(0);
        }
    });

    /**
     * Cancelling releases the lock on the assessment the tutor has open. Kept self contained with its own exercise and
     * submission so it cannot race the serial Feedback block over the single shared submission.
     *
     * Issue #13396: cancelling resolved the result on the server instead of using the one the caller named, so it
     * released the newest correction round rather than the one the button belonged to.
     */
    test.describe('Cancelling an assessment', () => {
        let cancelExercise: TextExercise;

        test.beforeAll('Create a second exercise and submission', async ({ browser }) => {
            const page = await newBrowserPage(browser);
            const exerciseAPIRequests = new ExerciseAPIRequests(page);
            await Commands.login(page, admin);
            cancelExercise = await exerciseAPIRequests.createTextExerciseWithDates({ course }, dayjs(), dayjs().add(1, 'day'), dayjs().add(2, 'days'));
            await Commands.login(page, studentOne);
            await exerciseAPIRequests.startExerciseParticipation(cancelExercise.id!);
            const submission = await Fixtures.get('loremIpsum-short.txt');
            await exerciseAPIRequests.makeTextExerciseSubmission(cancelExercise.id!, submission!);
            await Commands.login(page, admin);
            cancelExercise = await exerciseAPIRequests.updateTextExerciseDates(cancelExercise, { dueDate: dayjs() });
            await page.close();
        });

        // The test ends with an open assessment, and a tutor can only have ten of them in a course.
        test.afterAll('Delete the second exercise', ({ cleanup }) => cleanup.deleteExercise(ExerciseType.TEXT, cancelExercise?.id));

        test('releases the lock so the submission can be assessed again', async ({ login, exerciseAssessment, textExerciseAssessment }) => {
            await login(tutor, `/course-management/${course.id}/assessment-dashboard/${cancelExercise.id!}`);
            await exerciseAssessment.clickHaveReadInstructionsButton();
            await exerciseAssessment.clickStartNewAssessment();
            await expect(textExerciseAssessment.getInstructionsRootElement().filter({ hasText: cancelExercise.title })).toBeVisible();

            const cancelResponse = await textExerciseAssessment.cancelAssessment();
            expect(cancelResponse.status()).toBe(200);

            // The lock is gone only if the very same submission can be picked up for assessment again.
            await login(tutor, `/course-management/${course.id}/assessment-dashboard/${cancelExercise.id!}`);
            await exerciseAssessment.clickStartNewAssessment();
            await expect(textExerciseAssessment.getInstructionsRootElement().filter({ hasText: cancelExercise.title })).toBeVisible();
        });
    });

    test.describe.serial('Feedback', () => {
        test('Assesses the text exercise submission', async ({ login, exerciseAssessment, textExerciseAssessment, exerciseAPIRequests }) => {
            await login(tutor, `/course-management/${course.id}/assessment-dashboard/${exercise.id!}`);
            await exerciseAssessment.clickHaveReadInstructionsButton();
            await exerciseAssessment.clickStartNewAssessment();
            await expect(textExerciseAssessment.getInstructionsRootElement().filter({ hasText: exercise.title })).toBeVisible();
            await expect(textExerciseAssessment.getInstructionsRootElement().filter({ hasText: exercise.problemStatement! })).toBeVisible();
            await expect(textExerciseAssessment.getInstructionsRootElement().filter({ hasText: exercise.exampleSolution! })).toBeVisible();
            await expect(textExerciseAssessment.getInstructionsRootElement().filter({ hasText: exercise.gradingInstructions! })).toBeVisible();
            // Assert the correct word and character count without relying on translations
            await expect(textExerciseAssessment.getWordCountElement().filter({ hasText: '16' })).toBeVisible();
            await expect(textExerciseAssessment.getCharacterCountElement().filter({ hasText: '83' })).toBeVisible();
            await textExerciseAssessment.provideFeedbackOnTextSection(1, tutorTextFeedbackPoints, tutorTextFeedback);
            await textExerciseAssessment.addNewFeedback(tutorFeedbackPoints, tutorFeedback);
            const response = await textExerciseAssessment.submit();
            expect(response.status()).toBe(200);

            // The tests below need the graded score to be released: before the assessment due date it renders as "waiting for grading".
            await login(admin);
            exercise = await exerciseAPIRequests.updateTextExerciseDates(exercise, { assessmentDueDate: dayjs() });
        });

        test('Instructor sees the assessed result in the example-submission import modal', async ({ login, page }) => {
            // The student submission was just assessed and its score is released. Open the example-submission import
            // modal as an instructor and verify the score renders through jhi-result — the only caller that resolves
            // its own result via getLatestResult. Guards the instructor/assessment-view rendering of result.component
            // end-to-end.
            const totalPoints = tutorFeedbackPoints + tutorTextFeedbackPoints;
            const percentage = totalPoints * 10;
            await login(instructor, `/course-management/${course.id}/text-exercises/${exercise.id}/example-submissions`);
            await page.getByTestId('import-example-submission').click();
            const modal = page.locator('jhi-example-submission-import');
            await modal.getByRole('searchbox').waitFor({ state: 'visible' });
            // The student-name search is exercise-scoped, so the only participant ("Student One") yields one row.
            await modal.getByRole('searchbox').fill('Student');
            // Assert on the jhi-result component as a whole: depending on whether the submission landed just before or
            // after the due date, result.component renders the score either as HAS_RESULT or LATE — both show
            // the graded percentage, which is what we are verifying here.
            await expect(modal.locator('jhi-result').first()).toContainText(`${percentage}%`, { timeout: 15000 });
        });

        test('Instructor sees the assessed result in the participation table', async ({ login, page }) => {
            // The participation table renders one jhi-result per participation: verify that the graded percentage renders for the (only) participant.
            const percentage = (tutorFeedbackPoints + tutorTextFeedbackPoints) * 10;
            await login(instructor, `/course-management/${course.id}/text-exercises/${exercise.id}/participations`);
            // Only studentOne participated, so the single data row's jhi-result must show the graded score.
            await expect(page.locator('jhi-participation jhi-result').first()).toContainText(`${percentage}%`, { timeout: 20000 });
        });

        test('Instructor sees the assessed result in the participation submissions view', async ({ login, page }) => {
            test.slow();
            const percentage = (tutorFeedbackPoints + tutorTextFeedbackPoints) * 10;
            // Reach the per-participation submissions view via the participation table's submissions-count link, then
            // verify the result renders through jhi-result there.
            await login(instructor, `/course-management/${course.id}/text-exercises/${exercise.id}/participations`);
            await page.locator('a[href*="/participations/"][href*="/submissions"]').first().click();
            await page.waitForURL('**/participations/*/submissions');
            await expect(page.locator('jhi-participation-submission jhi-result').first()).toContainText(`${percentage}%`, { timeout: 20000 });
        });

        test('Result badge on the assessment dashboard does not leave for the student exercise page', async ({ login, page }) => {
            test.slow();
            // #13921: the badge used to deep-link into `courses/…/text-exercises/…/participate/:participationId/…`,
            // the student exercise page. For an exam exercise that page 403s, and in a course it swaps in the viewer's
            // own participation — so a tutor never saw the student's result. The assessment button beside it does.
            const dashboard = `/course-management/${course.id}/assessment-dashboard/${exercise.id}`;
            await login(tutor, dashboard);
            // Assert on the jhi-result host rather than on #result-score: depending on whether the submission landed
            // just before or after the due date the component renders HAS_RESULT or LATE, and only the former
            // has that id. Neither may carry the clickable affordance.
            const badge = page.locator('jhi-result').first();
            await expect(badge).toBeVisible({ timeout: 20000 });
            await expect(badge.locator('.clickable-result')).toHaveCount(0);

            const navigations: string[] = [];
            page.on('framenavigated', (frame) => {
                if (frame === page.mainFrame()) {
                    navigations.push(frame.url());
                }
            });
            await badge.click();
            await expectToStay(page, 'the click on the badge does not navigate', () => navigations.length, 0, 1000);
            await expect(page).toHaveURL(new RegExp(`${dashboard}$`));
        });

        test('Student sees feedback after assessment due date and complains', async ({ login, courseManagementAPIRequests, exerciseResult, textExerciseFeedback }) => {
            // Reset complaint limit to avoid "complaint limit reached" on shared seed courses
            await login(admin);
            await courseManagementAPIRequests.updateCourseMaxComplaints(course.id, 999);
            await login(studentOne, `/courses/${course.id}/exercises/${exercise.id}`);
            const totalPoints = tutorFeedbackPoints + tutorTextFeedbackPoints;
            const percentage = totalPoints * 10;
            await exerciseResult.shouldShowExerciseTitle(exercise.title!);
            await exerciseResult.shouldShowProblemStatement(exercise.problemStatement!);
            await exerciseResult.shouldShowScore(percentage);
            await textExerciseFeedback.shouldShowTextFeedback(1, tutorTextFeedback);
            await textExerciseFeedback.shouldShowAdditionalFeedback(tutorFeedbackPoints, tutorFeedback);
            await textExerciseFeedback.shouldShowScore(percentage);
            await textExerciseFeedback.complain(complaint);
        });

        test('Instructor can see complaint and reject it', async ({ login, textExerciseAssessment }) => {
            await login(instructor, `/course-management/${course.id}/complaints`);
            const response = await textExerciseAssessment.acceptComplaint('Makes sense', false, exercise.title!);
            expect(response.status()).toBe(200);
        });
    });

    // Seed courses are persistent — no cleanup needed
});

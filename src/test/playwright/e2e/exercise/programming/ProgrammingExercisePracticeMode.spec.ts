import dayjs from 'dayjs';

import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';

import { Locator, Page, expect } from '@playwright/test';
import cAllSuccessfulSubmission from '../../../fixtures/exercise/programming/c/all_successful/submission.json';
import { Commands } from '../../../support/commands';
import { ExerciseType } from '../../../support/constants';
import { OnlineEditorPage } from '../../../support/pageobjects/exercises/programming/OnlineEditorPage';
import { ExerciseAPIRequests } from '../../../support/requests/ExerciseAPIRequests';
import { admin, studentOne, studentThree, studentTwo } from '../../../support/users';
import { test } from '../../../support/fixtures';
import { SEED_COURSES } from '../../../support/seedData';
import { getExercise, newBrowserPage } from '../../../support/utils';
import { BUILD_RESULT_TIMEOUT } from '../../../support/timeouts';

const course = { id: SEED_COURSES.programmingParticipation.id } as any;

function modeButton(page: Page, mode: 'practice' | 'graded') {
    return page.getByTestId(`${mode}-mode-button`);
}

function exerciseStatus(page: Page) {
    return page.getByTestId('exercise-status');
}

/** Asserts that the given mode is the one the toggle currently reports as selected. */
async function expectModeSelected(button: Locator) {
    await expect(button).toHaveAttribute('data-selected', 'true');
}

/**
 * Regression tests for the practice mode of programming exercises (issue #12780): after the due date,
 * starting practice must keep the practice mode reachable — both while switching between graded and
 * practice and across a full page reload — even though the fresh practice participation has no
 * submission yet (a programming practice participation only receives a submission on the first push).
 */
test.describe('Programming exercise practice mode', { tag: '@slow' }, () => {
    // The tests share the exercise and use different students. One worker runs them, so that it is created only once.
    test.describe.configure({ mode: 'default' });

    let exercise: ProgrammingExercise;
    let gradedParticipationId: number;

    test.beforeAll('Create an exercise with a graded submission of the first student and let its due date pass', async ({ browser }) => {
        const page = await newBrowserPage(browser);
        const exerciseAPIRequests = new ExerciseAPIRequests(page);
        await Commands.login(page, admin);
        exercise = await exerciseAPIRequests.createProgrammingExercise({ course });
        await Commands.login(page, studentOne);
        gradedParticipationId = (await exerciseAPIRequests.startExerciseParticipation(exercise.id!)).id;
        await exerciseAPIRequests.makeProgrammingExerciseSubmission(gradedParticipationId, cAllSuccessfulSubmission);
        // The due date passes only now, so it cannot overtake the creation of the exercise or the graded submission.
        await Commands.login(page, admin);
        exercise = await exerciseAPIRequests.updateProgrammingExerciseDates(exercise, { dueDate: dayjs() });
        // A practice submission gets a score only when the test cases of the exercise exist.
        await exerciseAPIRequests.waitForSolutionBuild(exercise.id!);
        await page.context().close();
    });

    test.afterAll('Delete the exercise', ({ cleanup }) => cleanup.deleteExercise(ExerciseType.PROGRAMMING, exercise?.id));

    test('Keeps the practice mode selectable when switching back to graded', async ({ login, page, programmingExerciseEditor }) => {
        test.slow();
        await login(studentOne, `/courses/${course.id}/exercises/programming-exercises/${exercise.id}/code-editor/${gradedParticipationId}`);
        await startPractice(page, exercise.id!, 'Practice with template repository');

        const practiceButton = modeButton(page, 'practice');
        const gradedButton = modeButton(page, 'graded');
        await expect(practiceButton).toBeVisible();
        await expect(gradedButton).toBeVisible();
        await expectModeSelected(practiceButton);

        // Switching back to graded must not remove the practice option
        await gradedButton.click();
        await expectModeSelected(gradedButton);
        await expect(practiceButton).toBeVisible();

        // ... and practice can be selected again
        await practiceButton.click();
        await expectModeSelected(practiceButton);

        await reloadAndExpectBothModes(page, exercise.id!);

        await practiceButton.click();
        // Selecting a mode re-routes the embedded editor to that mode's participation, and the file tree must not be
        // touched before that swap: the graded repository is read-only after the due date, so a file action aimed at
        // it is dropped and the editor never sends the request the submission helper waits for. The enabled button for
        // a new file is what says the writable practice repository is the one on screen.
        await expect(getExercise(page, exercise.id!).locator('#create_file_root')).toBeEnabled({ timeout: 30000 });
        await submitInPracticeMode(page, programmingExerciseEditor, exercise.id!);
    });

    test('Starts the practice mode without a graded participation and allows switching to the missed graded mode', async ({ login, page }) => {
        await login(studentTwo, `/courses/${course.id}/exercises/${exercise.id}`);
        // Starting the first participation moves the student to the page with the editor, which loads the exercise again and selects the
        // mode from the answer. A mode chosen before that answer would be replaced by it.
        let editorPageOpen = false;
        page.on('framenavigated', (frame) => (editorPageOpen ||= frame.url().includes('/code-editor/')));
        const editorPageLoaded = page.waitForResponse((response) => editorPageOpen && response.url().endsWith(`/exercises/${exercise.id}/details`));
        await startPractice(page, exercise.id!, 'Practice');
        await (await editorPageLoaded).finished();

        const practiceButton = modeButton(page, 'practice');
        const gradedButton = modeButton(page, 'graded');
        await expect(practiceButton).toBeVisible();
        await expectModeSelected(practiceButton);
        await expect(page.getByTestId('code-button')).toBeVisible();

        // The graded mode stays reachable, so the student can recognize that they missed the due date
        await gradedButton.click();
        await expectModeSelected(gradedButton);
        await expect(exerciseStatus(page)).toContainText('Missed due date');

        // ... and practice can be selected again
        await practiceButton.click();
        await expectModeSelected(practiceButton);

        await reloadAndExpectBothModes(page, exercise.id!);
        await expect(page.getByTestId('code-button')).toBeVisible();
    });

    test('Shows the submission state when submitting in the practice mode code editor', async ({ login, page, programmingExerciseEditor }) => {
        test.slow();
        await login(studentThree, `/courses/${course.id}/exercises/${exercise.id}`);
        await startPractice(page, exercise.id!, 'Practice');
        await expectModeSelected(modeButton(page, 'practice'));

        // The live submission state is shown in practice mode even though the due date has passed
        // (instead of a static "currently participating" text that never updates)
        await expect(exerciseStatus(page)).toContainText('No result');

        await submitInPracticeMode(page, programmingExerciseEditor, exercise.id!);
    });
});

/** Starts the practice mode with the given option of the popover, and waits for the page with the editor of the new participation. */
async function startPractice(page: Page, exerciseId: number, optionLabel: string) {
    const practiceStarted = page.waitForResponse((response) => response.url().includes(`/exercises/${exerciseId}/participations/practice`));
    await page.locator(`#start-practice-${exerciseId}`).getByRole('button').click();
    await page.getByRole('dialog', { name: 'Practice Mode' }).getByRole('button', { name: optionLabel, exact: true }).click();
    const response = await practiceStarted;
    expect(response.status()).toBe(201);
    await page.waitForURL(`**/code-editor/${(await response.json()).id}`);
}

/** Checks that the practice mode survives a fresh page load, although it has no submission yet. */
async function reloadAndExpectBothModes(page: Page, exerciseId: number) {
    await page.goto(`/courses/${course.id}/exercises/${exerciseId}`);
    await expect(modeButton(page, 'practice')).toBeVisible({ timeout: 15000 });
    await expect(modeButton(page, 'graded')).toBeVisible();
}

/** Submits in the practice mode, which must process the submission and update the shown result. */
async function submitInPracticeMode(page: Page, programmingExerciseEditor: OnlineEditorPage, exerciseId: number) {
    await programmingExerciseEditor.makeSubmissionAndVerifyResults(exerciseId, cAllSuccessfulSubmission, async () => {
        await expect(exerciseStatus(page)).toContainText(cAllSuccessfulSubmission.expectedResult, { timeout: BUILD_RESULT_TIMEOUT });
    });
}

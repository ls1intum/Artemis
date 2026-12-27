import { Exam } from 'app/exam/shared/entities/exam.model';

import cBuildErrorSubmission from '../../../fixtures/exercise/programming/c/build_error/submission.json';
import { ExamMode, Exercise } from '../../../support/constants';
import { instructor } from '../../../support/users';
import { addExercisesToSubmit, asAdmin, generateUUID, readResponseJson } from '../../../support/utils';
import { test } from '../../../support/fixtures';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { expect } from '@playwright/test';
import { SEED_COURSES } from '../../../support/seedData';

// Common primitives
const examTitle = 'exam' + generateUUID();

const course = { id: SEED_COURSES.practiceExam.id } as any;

test.describe('Test exam test run', { tag: '@slow' }, () => {
    // The tests share the exam, because each of them works on a test run of its own. One worker runs them, so that it is created only once.
    test.describe.configure({ mode: 'default' });

    let exam: Exam;
    let exercises: Exercise[];

    test.beforeAll('Create exam', async ({ browser }) => {
        await asAdmin(browser, async (examAPIRequests, page) => {
            exam = await examAPIRequests.createExam({ course, title: examTitle, examMode: ExamMode.PRACTICE, examMaxPoints: 40, numberOfExercisesInExam: 4 });
            exercises = await addExercisesToSubmit(page, exam, { textFixture: 'loremIpsum.txt', programming: { submission: cBuildErrorSubmission, waitForBuildResult: true } });
        });
    });

    test.afterAll('Delete exam', ({ cleanup }) => cleanup.deleteExam(exam));

    test('Creates a test run', async ({ login, page, examManagement, examTestRun }) => {
        await login(instructor);

        const minutes = 40;
        const seconds = 30;

        await page.goto(`/course-management/${course.id}/exams/${exam.id}`);
        await examManagement.openTestRun();
        await examTestRun.createTestRun();
        await examTestRun.setWorkingTimeMinutes(minutes);
        await examTestRun.setWorkingTimeSeconds(seconds);
        const testRunResponse = await examTestRun.confirmTestRun();
        const testRun: StudentExam = await readResponseJson(testRunResponse);

        expect(testRunResponse.status()).toBe(200);
        expect(testRun.testRun).toBe(true);
        expect(testRun.submitted).toBe(false);
        expect(testRun.workingTime).toBe(minutes * 60 + seconds);

        await expect(examTestRun.getWorkingTime(testRun.id!).filter({ hasText: `${minutes}min ${seconds}s` })).toBeVisible();
        await expect(examTestRun.getStarted(testRun.id!).filter({ hasText: 'No' })).toBeVisible();
        await expect(examTestRun.getSubmitted(testRun.id!).filter({ hasText: 'No' })).toBeVisible();
    });

    test.describe('Manage a test run', () => {
        test('Conducts a test run', async ({ login, courseManagementAPIRequests, examTestRun, examNavigation, examParticipation }) => {
            await login(instructor);
            const testRun = await courseManagementAPIRequests.createExamTestRun(exam, exercises);
            await examTestRun.startParticipation(instructor, course, exam, testRun.id!);
            await expect(examTestRun.getTestRunRibbon().getByText('Test Run')).toBeVisible();

            for (const exercise of exercises) {
                await examNavigation.openOrSaveExerciseByTitle(exercise.exerciseGroup!.title!);
                await examParticipation.makeSubmission(exercise.id!, exercise.type!, exercise.additionalData);
            }
            await examParticipation.handInEarly();

            await examParticipation.checkExamTitle(examTitle);
            await examTestRun.openTestRunPage(course, exam);
            await examTestRun.getTestRun(testRun.id!).waitFor({ state: 'visible' });
            await expect(examTestRun.getStarted(testRun.id!).filter({ hasText: 'Yes' })).toBeVisible();
            await expect(examTestRun.getSubmitted(testRun.id!).filter({ hasText: 'Yes' })).toBeVisible();
        });
    });

    test.describe('Delete a test run', () => {
        let testRun: StudentExam;

        test.beforeEach('Create test run instance', async ({ login, courseManagementAPIRequests }) => {
            await login(instructor);
            testRun = await courseManagementAPIRequests.createExamTestRun(exam, exercises);
        });

        test('Deletes a test run', async ({ login, page, examTestRun }) => {
            await login(instructor);
            await examTestRun.openTestRunPage(course, exam);
            await examTestRun.getTestRun(testRun.id!).waitFor({ state: 'visible' });
            await expect(examTestRun.getTestRunIdElement(testRun.id!)).toBeVisible();
            const response = await examTestRun.deleteTestRun(testRun.id!);
            expect(response.status()).toBe(200);
            await expect(examTestRun.getTestRun(testRun.id!)).not.toBeVisible();
            // The server no longer lists it either, while the test exam itself is untouched.
            const remaining = await page.request.get(`api/exam/courses/${course.id}/exams/${exam.id}/test-runs`);
            expect(((await remaining.json()) as { id: number }[]).map((run) => run.id)).not.toContain(testRun.id);
            expect((await page.request.get(`api/exam/courses/${course.id}/exams/${exam.id}`)).status()).toBe(200);
        });
    });
});

import fs from 'fs';
import path from 'path';
import { expect } from '@playwright/test';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { test } from '../../support/fixtures';
import { admin, instructor, studentOne, studentTwo } from '../../support/users';
import { ExerciseType } from '../../support/constants';
import { SEED_COURSES } from '../../support/seedData';
import { downloadArchive, readArchiveEntries, readArchiveEntry } from '../../support/ArchiveInspector';

const course = { id: SEED_COURSES.examParticipation.id } as any;
const textFixture = 'loremIpsum.txt';

/**
 * The PDF of the exam summary as the renderer service prints it. The Compose stacks and the local runners start the renderer; a server without one does not offer the export.
 */
test.describe('Exam summary PDF', { tag: '@slow' }, () => {
    let exam: Exam;
    let archiveDirectory: string | undefined;

    test.beforeEach(
        'Create an exam that the student hands in',
        async ({ page, login, examAPIRequests, examExerciseGroupCreation, examParticipation, examNavigation, examStartEnd }) => {
            await login(admin);
            const info = await (await page.request.get('management/info')).json();
            expect(info.activeModuleFeatures, 'the test environment runs the exam PDF renderer').toContain('examPdf');

            exam = await examAPIRequests.createRunningExam({ course, examMaxPoints: 10, numberOfExercisesInExam: 1 });
            const exercise = await examExerciseGroupCreation.addGroupWithExercise(exam, ExerciseType.TEXT, { textFixture });
            await examAPIRequests.registerStudentForExam(exam, studentOne);
            await examAPIRequests.generateMissingIndividualExams(exam);
            await examAPIRequests.prepareExerciseStartForExam(exam);

            await examParticipation.startParticipation(studentOne, course, exam);
            await examNavigation.openOrSaveExerciseByTitle(exercise.exerciseGroup!.title!);
            await examParticipation.makeSubmission(exercise.id!, exercise.type!, exercise.additionalData);
            await examParticipation.handInEarly();
            await examStartEnd.pressShowSummary();
        },
    );

    test.afterEach('Delete exam', async ({ login, examAPIRequests }) => {
        if (archiveDirectory) {
            fs.rmSync(archiveDirectory, { recursive: true, force: true });
            archiveDirectory = undefined;
        }
        await login(admin);
        await examAPIRequests.deleteExam(exam);
    });

    test('The student downloads the summary, an instructor gets a copy, and another student gets nothing', async ({ page, login, examAPIRequests }) => {
        const exportButton = page.getByTestId('exam-summary-export-button');
        await expect(exportButton).toBeEnabled();
        const [download] = await Promise.all([page.waitForEvent('download'), exportButton.click()]);

        expect(download.suggestedFilename()).toMatch(new RegExp(`^exam-summary-.*${studentOne.username.toLowerCase().replace(/[^a-z0-9]+/g, '-')}\\.pdf$`));
        const document = fs.readFileSync(await download.path());
        expect(document.subarray(0, 5).toString()).toBe('%PDF-');
        expect(document.length, 'the document has embedded fonts and content').toBeGreaterThan(10_000);
        await expect(exportButton, 'the export can be repeated').toBeEnabled();

        const studentExam = await examAPIRequests.getOwnStudentExamSummary(exam);
        const address = `api/exam/courses/${course.id}/exams/${exam.id}/student-exams/${studentExam.id}/summary/pdf`;

        await login(instructor);
        const instructorCopy = await page.request.get(address);
        expect(instructorCopy.status()).toBe(200);
        expect(instructorCopy.headers()['content-type']).toBe('application/pdf');

        await login(studentTwo);
        expect((await page.request.get(address)).status()).toBe(403);
    });

    test('The archive of the exam holds the summary of the student and a manifest', async ({ page, login, examAPIRequests }) => {
        // the exam has to end and the archive is created in the background
        test.setTimeout(300_000);
        const studentExam = await examAPIRequests.getOwnStudentExamSummary(exam);
        await login(admin);
        await examAPIRequests.finishExam(exam);

        await login(instructor, `/course-management/${course.id}/exams/${exam.id}`);
        await page.locator('[data-testid="archiveButton"][data-mode="Exam"]').click();
        await page.getByTestId('archive-confirm-button').click();
        const downloadButton = page.locator('[data-testid="archive-download-button"][data-mode="Exam"]');
        await expect(async () => {
            await page.reload();
            await expect(downloadButton).toBeVisible({ timeout: 5000 });
        }).toPass({ timeout: 120_000 });
        const { filePath } = await downloadArchive(page, () => downloadButton.click());
        archiveDirectory = path.dirname(filePath);

        const names = (await readArchiveEntries(filePath)).map((entry) => entry.name).filter((name) => name.includes('/student-exams/') && !name.endsWith('/'));
        const summary = names.find((name) => name.endsWith('.pdf'));
        const manifest = names.find((name) => name.endsWith('/manifest.csv'));
        expect(names, 'one summary and the manifest').toHaveLength(2);
        expect(summary).toContain(`${exam.id}-${studentExam.id}-`);
        expect((await readArchiveEntry(filePath, summary!))!.subarray(0, 5).toString()).toBe('%PDF-');
        const rows = (await readArchiveEntry(filePath, manifest!))!.toString('utf8').trim().split(/\r?\n/);
        expect(rows, 'a header and one student').toHaveLength(2);
        expect(rows[1]).toContain(`${studentExam.id},${studentOne.username}`);
        expect(rows[1]).toContain(path.posix.basename(summary!));
    });
});

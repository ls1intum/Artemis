import { test } from '../../support/fixtures';
import { dayjsToString, generateUUID, readResponseJson, trimDate } from '../../support/utils';
import dayjs from 'dayjs';
import { expect } from '@playwright/test';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExamMode } from '../../support/constants';
import { SEED_COURSES } from '../../support/seedData';
import { admin } from '../../support/users';

/*
 * Common primitives
 */
const dateFormat = 'MMM D, YYYY HH:mm';

const course = SEED_COURSES.examManagement;

test.describe('Exam creation/deletion', { tag: '@fast' }, () => {
    test('Creates an exam', async ({ cleanup, login, page, examManagement, examCreation }) => {
        await login(admin);
        const examData = {
            title: 'exam' + generateUUID(),
            visibleDate: dayjs(),
            startDate: dayjs().add(1, 'hour'),
            endDate: dayjs().add(2, 'hour'),
            numberOfExercisesInExam: 4,
            examMaxPoints: 40,
            startText: 'Exam start text',
            endText: 'Exam end text',
            confirmationStartText: 'Exam confirmation start text',
            confirmationEndText: 'Exam confirmation end text',
        };

        await page.goto(`/course-management/${course.id}/exams/new`);
        await examCreation.setTitle(examData.title);
        await examCreation.setVisibleDate(examData.visibleDate);
        await examCreation.setStartDate(examData.startDate);
        await examCreation.setEndDate(examData.endDate);
        await examCreation.setNumberOfExercises(examData.numberOfExercisesInExam);
        await examCreation.setExamMaxPoints(examData.examMaxPoints);

        await examCreation.setStartText(examData.startText);
        await examCreation.setEndText(examData.endText);
        await examCreation.setConfirmationStartText(examData.confirmationStartText);
        await examCreation.setConfirmationEndText(examData.confirmationEndText);

        const response = await examCreation.submit();
        expect(response.status()).toBe(201);
        const createdExam: Exam = await readResponseJson(response);

        await expect(examManagement.getExamTitle()).toContainText(examData.title);
        await expect(examManagement.getExamVisibleDate()).toContainText(examData.visibleDate.format(dateFormat));
        await expect(examManagement.getExamStartDate()).toContainText(examData.startDate.format(dateFormat));
        await expect(examManagement.getExamEndDate()).toContainText(examData.endDate.format(dateFormat));
        await expect(examManagement.getExamNumberOfExercises()).toHaveText(examData.numberOfExercisesInExam.toString());
        await expect(examManagement.getExamMaxPoints()).toHaveText(examData.examMaxPoints.toString());
        await expect(examManagement.getExamStartText()).toContainText(examData.startText);
        await expect(examManagement.getExamEndText()).toContainText(examData.endText);
        await expect(examManagement.getExamConfirmationStartText()).toContainText(examData.confirmationStartText);
        await expect(examManagement.getExamConfirmationEndText()).toContainText(examData.confirmationEndText);
        await expect(examManagement.getExamWorkingTime()).toHaveText('1h 0min');

        // Clean up the created exam to prevent accumulation
        cleanup.deleteExam(createdExam);
    });

    test.describe('Exam deletion', () => {
        let exam: Exam;

        test.beforeEach(async ({ login, examAPIRequests }) => {
            await login(admin);
            const examConfig = {
                course,
                title: 'exam' + generateUUID(),
            };
            exam = await examAPIRequests.createExam(examConfig);
        });

        test('Deletes an existing exam', async ({ page, examDetails, examManagement }) => {
            await page.goto(`/course-management/${course.id}/exams/${exam.id!}`);
            const response = await examDetails.deleteExam(exam.title!);
            expect(response.status()).toBe(202);

            // The user is taken back to the exam list, which no longer offers the exam ...
            await page.waitForURL(`**/course-management/${course.id}/exams`);
            await expect(examManagement.getExamSelector(exam.title!)).toHaveCount(0);
            // ... and the server no longer knows it.
            const lookup = await page.request.get(`api/exam/courses/${course.id}/exams/${exam.id}`);
            expect(lookup.status()).toBe(404);
        });
    });

    test.describe('Edits an exam', () => {
        let exam: Exam;

        test.beforeEach(async ({ login, examAPIRequests }) => {
            await login(admin);
            const examConfig = {
                course,
                title: 'exam' + generateUUID(),
                visibleDate: dayjs(),
            };
            exam = await examAPIRequests.createExam(examConfig);
        });

        test.afterEach('Delete exam', ({ cleanup }) => cleanup.deleteExam(exam));

        test('Edits an existing exam', async ({ page, examManagement, examCreation }) => {
            const visibleDate = dayjs();
            const startDate = visibleDate.add(1, 'hour');
            const endDate = startDate.add(4, 'hour');

            const editedExamData = {
                title: 'exam' + generateUUID(),
                visibleDate: visibleDate,
                startDate: startDate,
                endDate: endDate,
                numberOfExercisesInExam: 3,
                examMaxPoints: 30,
                startText: 'Edited exam start text',
                endText: 'Edited exam end text',
                confirmationStartText: 'Edited exam confirmation start text',
                confirmationEndText: 'Edited exam confirmation end text',
            };

            await page.goto(`/course-management/${course.id}/exams/${exam.id!}`);

            await expect(examManagement.getExamTitle()).toContainText(exam.title!);
            await examManagement.clickEdit();
            await expect(page.locator('#field_title'), 'the form has loaded the exam').toHaveValue(exam.title!);

            await examCreation.setTitle(editedExamData.title);
            await examCreation.setVisibleDate(editedExamData.visibleDate);
            await examCreation.setStartDate(editedExamData.startDate);
            await examCreation.setEndDate(editedExamData.endDate);
            await examCreation.setNumberOfExercises(editedExamData.numberOfExercisesInExam);
            await examCreation.setExamMaxPoints(editedExamData.examMaxPoints);

            await examCreation.setStartText(editedExamData.startText);
            await examCreation.setEndText(editedExamData.endText);
            await examCreation.setConfirmationStartText(editedExamData.confirmationStartText);
            await examCreation.setConfirmationEndText(editedExamData.confirmationEndText);

            const response = await examCreation.update();
            expect(response.status()).toBe(200);
            const editedExam = await readResponseJson(response);

            expect(editedExam.examMode).toBe(ExamMode.REAL);
            expect(trimDate(editedExam.visibleDate)).toBe(trimDate(dayjsToString(editedExamData.visibleDate)));
            expect(trimDate(editedExam.startDate)).toBe(trimDate(dayjsToString(editedExamData.startDate)));
            expect(trimDate(editedExam.endDate)).toBe(trimDate(dayjsToString(editedExamData.endDate)));
            expect(editedExam.numberOfExercisesInExam).toBe(editedExamData.numberOfExercisesInExam);
            expect(editedExam.examMaxPoints).toBe(editedExamData.examMaxPoints);
            expect(editedExam.startText).toBe(editedExamData.startText);
            expect(editedExam.endText).toBe(editedExamData.endText);
            expect(editedExam.confirmationStartText).toBe(editedExamData.confirmationStartText);
            expect(editedExam.confirmationEndText).toBe(editedExamData.confirmationEndText);

            await expect(examManagement.getExamTitle()).toContainText(editedExamData.title);
            await expect(examManagement.getExamVisibleDate()).toContainText(dayjs(editedExamData.visibleDate).format(dateFormat));
            await expect(examManagement.getExamStartDate()).toContainText(dayjs(editedExamData.startDate).format(dateFormat));
            await expect(examManagement.getExamEndDate()).toContainText(dayjs(editedExamData.endDate).format(dateFormat));
            await expect(examManagement.getExamNumberOfExercises()).toHaveText(editedExamData.numberOfExercisesInExam.toString());
            await expect(examManagement.getExamMaxPoints()).toHaveText(editedExamData.examMaxPoints.toString());
            await expect(examManagement.getExamStartText()).toContainText(editedExamData.startText);
            await expect(examManagement.getExamEndText()).toContainText(editedExamData.endText);
            await expect(examManagement.getExamConfirmationStartText()).toContainText(editedExamData.confirmationStartText);
            await expect(examManagement.getExamConfirmationEndText()).toContainText(editedExamData.confirmationEndText);
            await expect(examManagement.getExamWorkingTime()).toHaveText('4h 0min');
        });
    });
});

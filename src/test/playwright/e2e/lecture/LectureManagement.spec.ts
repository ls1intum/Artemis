import dayjs from 'dayjs';

import { Lecture } from 'app/lecture/shared/entities/lecture.model';

import { instructor } from '../../support/users';
import { generateUUID, readResponseJson } from '../../support/utils';

import { expect } from '@playwright/test';
import { test } from '../../support/fixtures';
import { Fixtures } from '../../fixtures/fixtures';
import { SEED_COURSES } from '../../support/seedData';
import { Commands } from '../../support/commands';

// Common primitives
const dateFormat = 'MMM D, YYYY HH:mm';
const lectureData = {
    title: 'Lecture ' + generateUUID(),
    visibleDate: dayjs(),
    startDate: dayjs(),
    endDate: dayjs().add(1, 'hour'),
};

const course = { id: SEED_COURSES.lectureManagement.id, title: SEED_COURSES.lectureManagement.title } as any;

test.describe('Lecture management', { tag: '@fast' }, () => {
    let lastCreatedLecture: Lecture | undefined;

    test('Creates a lecture', async ({ login, page, lectureManagement, lectureCreation }) => {
        await login(instructor, `/course-management/${course.id}`);
        await lectureManagement.getLectures().click();
        await lectureManagement.clickCreateLecture();
        await lectureCreation.setTitle(lectureData.title);
        const description = await Fixtures.get('loremIpsum-short.txt');
        await lectureCreation.typeDescription(description!);
        await lectureCreation.setStartDate(lectureData.startDate);
        await lectureCreation.setEndDate(lectureData.endDate);
        const lectureResponse = await lectureCreation.save();
        const lecture = await readResponseJson<Lecture>(lectureResponse);
        lastCreatedLecture = lecture;
        expect(lectureResponse.status()).toBe(201);
        await expect(page).toHaveURL(`/course-management/${course.id}/lectures/${lecture.id}/edit`);
        // Wait for the form to hydrate from the server before typing again.
        // Asserting on the visible title input is a deterministic UI signal
        // that the lecture has been loaded — more robust than `networkidle`,
        // which can hang on SPAs with long-polling / SSE / background work.
        // Monaco's own value would be an even closer signal, but title is
        // both sufficient and trivial to observe.
        await expect(page.locator('#field_title')).toHaveValue(lectureData.title);

        const adjustedDescription = description! + 'change to enable save button again';
        await lectureCreation.typeDescription(adjustedDescription);
        // The footer names what is unsaved, so the saved confirmation below comes from this second save.
        await expect(lectureCreation.getSaveStatus()).toContainText('Unsaved changes');
        const lectureResponseFromEdit = await lectureCreation.save();
        const lectureFromEdit: Lecture = await readResponseJson(lectureResponseFromEdit);
        expect(lectureResponseFromEdit.status()).toBe(200);
        // Saving keeps the editor open and confirms the save in its footer; nothing is left to cancel, so the footer offers Close.
        await expect(page).toHaveURL(`/course-management/${course.id}/lectures/${lectureFromEdit.id}/edit`);
        await expect(lectureCreation.getSaveStatus()).toContainText('Lecture details saved at');
        await expect(lectureCreation.getLeaveButton()).toHaveText('Close');

        await Commands.gotoAndEnsureRendered(page, `/course-management/${course.id}/lectures/${lectureFromEdit.id}`);

        await expect(lectureManagement.getLectureTitle()).toContainText(lectureData.title);
        await expect(lectureManagement.getLectureDescription()).toContainText(adjustedDescription!);
        await expect(lectureManagement.getLectureStartDate()).toContainText(lectureData.startDate!.format(dateFormat));
        await expect(lectureManagement.getLectureEndDate()).toContainText(lectureData.endDate!.format(dateFormat));
        await expect(lectureManagement.getLectureCourse()).toContainText(course.title!);
    });

    test('Deletes a lecture', async ({ page, login, courseManagementAPIRequests, lectureManagement }) => {
        await login(instructor, '/');
        const lecture = await courseManagementAPIRequests.createLecture(course);
        await Commands.gotoAndEnsureRendered(page, '/course-management/' + course.id + '/lectures');
        const resp = await lectureManagement.deleteLecture(lecture);
        expect(resp.status()).toBe(200);
        await expect(lectureManagement.getLecture(lecture.id!)).not.toBeVisible();
    });

    test.describe('Handle existing lecture', () => {
        let lecture: Lecture;

        test.beforeEach(async ({ login, page, courseManagementAPIRequests }) => {
            await login(instructor);
            lecture = lastCreatedLecture = await courseManagementAPIRequests.createLecture(course);
            await Commands.gotoAndEnsureRendered(page, `/course-management/${course.id}/lectures`);
        });

        test('Deletes an existing lecture', async ({ lectureManagement }) => {
            const resp = await lectureManagement.deleteLecture(lecture);
            expect(resp.status()).toBe(200);
            await expect(lectureManagement.getLecture(lecture.id!)).not.toBeVisible();
        });

        test('Adds a text unit to the lecture', async ({ lectureManagement, page }) => {
            const text = await Fixtures.get('loremIpsum-short.txt');
            await lectureManagement.openUnitsPage(lecture.id!);
            await lectureManagement.addTextUnit('Text unit', text!);
            await expect(page.getByTestId('lecture-unit-name').filter({ hasText: /^Text unit$/ })).toBeVisible();
        });

        test('Adds an exercise unit to the lecture', async ({ exerciseAPIRequests, lectureManagement, page }) => {
            const exercise = await exerciseAPIRequests.createModelingExercise({ course });
            await lectureManagement.openUnitsPage(lecture.id!);
            await lectureManagement.addExerciseUnit(exercise.id!);
            await expect(page.getByTestId('lecture-unit-name').filter({ hasText: new RegExp(`^${exercise.title!}$`) })).toBeVisible();
        });

        test('Can open page to add attachment unit to the lecture', async ({ lectureManagement, page }) => {
            await lectureManagement.openAttachmentUnitCreationPage(lecture.id!);
            await expect(page.getByText('Create File/Video Content')).toBeVisible();
        });

        test('Shows the current file of a file unit and replaces it', async ({ lectureManagement, page }) => {
            await lectureManagement.openUnitsPage(lecture.id!);
            const unit = await lectureManagement.addAttachmentVideoUnit(lecture.id!, 'Slides', Fixtures.getAbsoluteFilePath('pdf-test-file.pdf'));
            expect(unit.attachment?.version).toBe(1);

            await lectureManagement.openAttachmentVideoUnitEditPage(course.id, lecture.id!, unit.id!);
            await expect(page.getByTestId('current-file-name')).toHaveText('pdf-test-file.pdf');
            await expect(page.getByTestId('current-file-version')).toHaveText('(Version 1)');
            await expect(page.getByTestId('choose-file-button')).toHaveCount(0);

            const response = await lectureManagement.replaceAttachmentVideoUnitFile(Fixtures.getAbsoluteFilePath('course/icon.png'));
            expect(response.status()).toBe(200);

            await lectureManagement.openAttachmentVideoUnitEditPage(course.id, lecture.id!, unit.id!);
            await expect(page.getByTestId('current-file-name')).toHaveText('icon.png');
            await expect(page.getByTestId('current-file-version')).toHaveText('(Version 2)');
        });
    });

    test.afterEach('Delete lecture', async ({ courseManagementAPIRequests }) => {
        if (lastCreatedLecture?.id) {
            try {
                await courseManagementAPIRequests.deleteLecture(lastCreatedLecture.id);
            } catch {
                // Lecture may already be deleted by the test
            }
            lastCreatedLecture = undefined;
        }
    });
});

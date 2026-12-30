import fs from 'fs';
import path from 'path';
import { expect, Page } from '@playwright/test';
import { test } from '../../support/fixtures';
import { admin, instructor, studentOne } from '../../support/users';
import { SEED_COURSES } from '../../support/seedData';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { readResponseJson } from '../../support/utils';

const course = SEED_COURSES.examParticipation;
const roomZip = path.resolve(__dirname, '../../../../test/resources/test-data/exam-room/single-room.zip');
const roomNumber = '5602.EG.001';

/**
 * Seating the students of an exam: an instructor distributes the registered students over a room, every student gets a seat of their own,
 * a single student can be moved to another seat, and the dialog says when a room does not have enough seats for everybody.
 */
test.describe('Exam room distribution', { tag: '@slow' }, () => {
    // Every test uploads the same room, and no other test touches rooms: one test at a time keeps the upload of one from replacing the room under another.
    test.describe.configure({ mode: 'default' });

    let exam: Exam;

    test.beforeEach('Provide the room and an exam with registered students', async ({ login, page, examAPIRequests }) => {
        // Only an administrator uploads rooms.
        await login(admin);
        const upload = await page.request.post('api/exam/rooms/admin/upload', {
            multipart: { files: { name: 'single-room.zip', mimeType: 'application/zip', buffer: fs.readFileSync(roomZip) } },
        });
        expect(upload.status()).toBe(200);
        expect((await upload.json()).uploadedRoomNames).toEqual(['Friedrich L. Bauer Hörsaal']);

        exam = await examAPIRequests.createRunningExam({ course });
        await examAPIRequests.registerAllCourseStudentsForExam(exam);
        // The rooms that can be offered are loaded once, when the student list opens.
        const roomsLoaded = page.waitForResponse((response) => response.url().includes('rooms/distribution-data'));
        await login(instructor, `/course-management/${course.id}/exams/${exam.id}/students`);
        expect((await roomsLoaded).status()).toBe(200);
    });

    test.afterEach('Delete exam', ({ cleanup }) => cleanup.deleteExam(exam));

    /** Opens the distribution dialog and selects the uploaded room. */
    async function openDistributionWithRoom(page: Page) {
        await expect(
            page
                .getByTestId('exam-students-table')
                .locator('tbody tr')
                .filter({ has: page.getByTestId('table-cell') })
                .first(),
        ).toBeVisible();
        await page.getByRole('button', { name: 'Logistics' }).click();
        // Opening the dialog loads the rooms the exam already uses and preselects them; picking a room before that answer is there would be overwritten by it.
        const roomsUsedLoaded = page.waitForResponse((response) => response.url().includes('/rooms-used'));
        await page.getByTestId('exam-students-menu-item').filter({ hasText: 'Distribute students' }).last().click();
        expect((await roomsUsedLoaded).status()).toBe(200);
        // The dialog takes the focus once it is open; typing into the room search before that would lose the focus again.
        await expect(page.locator('cdk-dialog-container:focus-within')).toHaveCount(1);
        const search = page.getByPlaceholder('Search by room number, name, and/or building');
        await search.click();
        await search.pressSequentially('Bauer');
        await page.getByRole('option', { name: /Bauer/ }).first().click();
        return page.getByRole('dialog');
    }

    /** The seat and room of every student in the table, keyed by login. */
    async function seating(page: Page) {
        const rows = page
            .getByTestId('exam-students-table')
            .locator('tbody tr')
            .filter({ has: page.getByTestId('table-cell') });
        const result: Record<string, { room: string; seat: string }> = {};
        for (const row of await rows.all()) {
            const cells = (await row.innerText())
                .split(/[\n\t]+/)
                .map((line) => line.trim())
                .filter(Boolean);
            const login = cells.find((cell) => cell.startsWith('artemis_test_user_'))!;
            const room = cells.find((cell) => cell === roomNumber) ?? '';
            const seat = cells.find((cell) => /^\d+, \d+/.test(cell)) ?? '';
            result[login] = { room, seat };
        }
        return result;
    }

    test('Distributing the students gives every student a seat of their own', async ({ page }) => {
        await expect(
            page
                .getByTestId('exam-students-table')
                .locator('tbody tr')
                .filter({ has: page.getByTestId('table-cell') })
                .first(),
        ).toBeVisible();
        const numberOfStudents = await page
            .getByTestId('exam-students-table')
            .locator('tbody tr')
            .filter({ has: page.getByTestId('table-cell') })
            .count();
        expect(numberOfStudents).toBeGreaterThanOrEqual(4);

        const dialog = await openDistributionWithRoom(page);
        const distributed = page.waitForResponse((response) => response.url().includes('distribute-registered-students'));
        await dialog.getByRole('button', { name: 'Distribute' }).click();
        expect((await distributed).status()).toBe(200);

        // Everybody sits in the room, and no two students share a seat.
        await expect(
            page
                .getByTestId('exam-students-table')
                .locator('tbody tr')
                .filter({ has: page.getByTestId('table-cell') })
                .filter({ hasText: roomNumber }),
        ).toHaveCount(numberOfStudents);
        const seats = await seating(page);
        expect(Object.keys(seats)).toHaveLength(numberOfStudents);
        for (const { room, seat } of Object.values(seats)) {
            expect(room).toBe(roomNumber);
            expect(seat).toMatch(/^\d+, \d+$/);
        }
        expect(new Set(Object.values(seats).map(({ seat }) => seat)).size, 'every student has a seat of their own').toBe(numberOfStudents);

        // The server knows the room as used by the exam.
        const roomsUsed = await page.request.get(`api/exam/courses/${course.id}/exams/${exam.id}/rooms-used`);
        expect(roomsUsed.status()).toBe(200);
        expect(JSON.stringify(await roomsUsed.json())).toContain(roomNumber);
    });

    test('A single student can be moved to another seat', async ({ page }) => {
        const dialog = await openDistributionWithRoom(page);
        await dialog.getByRole('button', { name: 'Distribute' }).click();
        await expect(
            page
                .getByTestId('exam-students-table')
                .locator('tbody tr')
                .filter({ has: page.getByTestId('table-cell') })
                .filter({ hasText: roomNumber })
                .first(),
        ).toBeVisible();
        const before = await seating(page);

        // Student One moves to the seat in row 5, seat 5.
        const studentRow = page.getByTestId('exam-students-table').locator('tbody tr', { hasText: new RegExp(`${studentOne.username}(?!\\d)`) });
        await studentRow.getByTestId('reseat-student-button').click();
        const reseating = page.getByRole('dialog');
        await expect(reseating).toContainText(studentOne.username);
        const seatSearch = reseating.getByPlaceholder('Leave empty to automatically find a seat');
        await seatSearch.click();
        await seatSearch.fill('5, 5');
        // The list is filtered while typing; choosing before it has been filtered would pick another seat.
        await page.getByRole('option', { name: /5, 5/ }).first().click();
        const reseated = page.waitForResponse((response) => response.url().includes('reseat-student'));
        await reseating.locator('#finish-button').click();
        expect((await reseated).status()).toBe(200);

        // Only that student moved.
        await expect(studentRow).toContainText('5, 5');
        const after = await seating(page);
        expect(after[studentOne.username].seat).toBe('5, 5');
        for (const login of Object.keys(before).filter((candidate) => candidate !== studentOne.username)) {
            expect(after[login], `${login} keeps the seat`).toEqual(before[login]);
        }
    });

    test('The room management page uploads room data and lists the rooms with their capacity', async ({ page, login }) => {
        await login(admin, '/admin/exam-rooms');
        // The room of the set-up is listed already; importing the file again replaces it. The dialog checks the file before it can be saved.
        await page.getByTestId('exam-rooms-import').click();
        await page.getByTestId('exam-room-file-input').setInputFiles(roomZip);
        const previewRow = page.getByTestId('exam-room-import-preview').locator('tbody tr', { hasText: roomNumber });
        await expect(previewRow).toContainText('Replaces existing');
        const seats = Number((await previewRow.locator('td').nth(3).innerText()).trim());
        expect(seats, 'the file holds seats').toBeGreaterThan(0);
        const uploaded = page.waitForResponse((response) => response.url().endsWith('rooms/admin/upload') && response.request().method() === 'POST');
        await page.getByTestId('exam-room-import-save').click();
        expect((await uploaded).status()).toBe(200);
        await expect(page.getByTestId('exam-room-import-save')).toBeHidden();

        // The overview lists the room with its number, name, short name, building and capacities.
        const row = page.getByTestId(`exam-room-row-${roomNumber}`);
        await expect(row).toHaveCount(1);
        await expect(row).toContainText('Friedrich L. Bauer Hörsaal');
        const capacities = (await row.locator('td').allInnerTexts()).slice(4, 6).map((text) => Number(text.trim()));
        expect(capacities[0], 'the default capacity is a number above zero').toBeGreaterThan(0);
        expect(capacities[1], 'the maximum capacity is not below the default capacity').toBeGreaterThanOrEqual(capacities[0]);
    });

    test('Cleaning up the rooms deletes an outdated version of a room once no exam uses it', async ({ cleanup, page, login, examAPIRequests }) => {
        // The room of the set-up is the current version, and the exam seats its students in it.
        await login(instructor);
        const roomsOfExam = `api/exam/courses/${course.id}/exams/${exam.id}/rooms`;
        const distributionData = await page.request.get(`${roomsOfExam}/distribution-data`);
        const version1 = ((await distributionData.json()) as { id: number; roomNumber: string }[]).find((candidate) => candidate.roomNumber === roomNumber)!;
        expect(version1, 'the room is offered for the distribution').toBeDefined();
        const distributed = await page.request.post(`api/exam/courses/${course.id}/exams/${exam.id}/distribute-registered-students?useOnlyDefaultLayouts=true&reserveFactor=0`, {
            data: [version1.id],
        });
        expect(distributed.status()).toBe(200);
        // Uploading the same room again makes that version outdated.
        await login(admin);
        const upload = await page.request.post('api/exam/rooms/admin/upload', {
            multipart: { files: { name: 'single-room.zip', mimeType: 'application/zip', buffer: fs.readFileSync(roomZip) } },
        });
        expect(upload.status()).toBe(200);
        // The seats are read in the context of an exam of the course, which is another one than the exam that is deleted below.
        const probeExam = await examAPIRequests.createRunningExam({ course });
        const roomsOfProbeExam = `api/exam/courses/${course.id}/exams/${probeExam.id}/rooms`;
        expect((await page.request.get(`${roomsOfProbeExam}/${version1.id}/seats`)).status(), 'the outdated version still exists').toBe(200);

        // Only an administrator may clean up. Versions that earlier tests left behind go first; the outdated version is used by the exam, so it stays.
        await login(admin);
        expect((await page.request.delete('api/exam/rooms/admin/outdated-and-unused')).status()).toBe(200);
        await page.goto('/admin/exam-rooms');
        const row = page.getByTestId(`exam-room-row-${roomNumber}`);
        const deleteOldVersions = page.getByTestId('exam-rooms-delete-old-versions');
        // The button is disabled until the rooms are loaded, so wait for the row before checking that there is nothing to delete.
        await expect(row).toBeVisible();
        await expect(deleteOldVersions, 'nothing else is outdated and unused').toBeDisabled();
        expect((await page.request.get(`${roomsOfProbeExam}/${version1.id}/seats`)).status(), 'the outdated version is kept while the exam uses it').toBe(200);

        // Without the exam nothing uses the outdated version any more, and the cleanup deletes exactly that one. The current version stays.
        await examAPIRequests.deleteExam(exam);
        await page.reload();
        const cleaned = page.waitForResponse((response) => response.url().includes('outdated-and-unused') && response.request().method() === 'DELETE');
        await deleteOldVersions.click();
        await page.getByRole('alertdialog').getByRole('button', { name: 'Delete', exact: true }).click();
        const response = await cleaned;
        expect(response.status()).toBe(200);
        const { numberOfDeletedExamRooms } = (await readResponseJson(response)) as { numberOfDeletedExamRooms: number };
        expect(numberOfDeletedExamRooms, 'only the outdated version is deleted').toBe(1);
        expect((await page.request.get(`${roomsOfProbeExam}/${version1.id}/seats`)).ok(), 'the outdated version is gone').toBe(false);
        await page.reload();
        await expect(row, 'the current version of the room is listed').toHaveCount(1);
        cleanup.deleteExam(probeExam);
    });

    test('The dialog reports how many of the registered students the room can seat', async ({ page }) => {
        await expect(
            page
                .getByTestId('exam-students-table')
                .locator('tbody tr')
                .filter({ has: page.getByTestId('table-cell') })
                .first(),
        ).toBeVisible();
        const numberOfStudents = await page
            .getByTestId('exam-students-table')
            .locator('tbody tr')
            .filter({ has: page.getByTestId('table-cell') })
            .count();
        const dialog = await openDistributionWithRoom(page);
        await expect(dialog).toContainText(`You can seat all ${numberOfStudents} students.`);
        // Reserving nearly all seats leaves fewer seats than students.
        const reserved = dialog.locator('#reserveFactor');
        await reserved.click();
        await reserved.fill('99');
        await reserved.blur();
        await expect(dialog).toContainText(new RegExp(`You can only seat \\d+ of the ${numberOfStudents} students`));
    });
});

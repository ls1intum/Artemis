import fs from 'fs';
import path from 'path';
import { expect, Page } from '@playwright/test';
import { test } from '../../support/fixtures';
import { admin, instructor, studentFour, studentOne, studentThree, studentTwo, tutor } from '../../support/users';
import { SEED_COURSES } from '../../support/seedData';
import { Exam } from 'app/exam/shared/entities/exam.model';
import type { ExamSupervisionSeatingPlan } from 'app/openapi/model/exam-supervision-seating-plan';

const course = { id: SEED_COURSES.examParticipation.id } as any;
const roomZip = path.resolve(__dirname, '../../../../test/resources/test-data/exam-room/four-rooms.zip');
const seatedRoomNumber = '5602.EG.001';
const seatedRoomName = 'Friedrich L. Bauer Hörsaal';
const students = [studentOne, studentTwo, studentThree, studentFour];

/**
 * The proportions of the mockup layout (1920×1080). The display is fluid, so it keeps these shares of the window at
 * every aspect ratio instead of being scaled onto a fixed stage. The numbers are stated here instead of imported on
 * purpose: a display change that breaks the layout budget has to show up here even though jsdom cannot measure it.
 */
const HEADER_HEIGHT = 112 / 1080;
const FOOTER_HEIGHT = 72 / 1080;
const SIDE_PADDING = 48 / 1920;
const SEAT_COLUMN = 72 / 1920;
const SEATING_PLAN_COLUMNS = 5;
const MAX_ROWS_PER_COLUMN = 23;
const MAX_STUDENTS_PER_PAGE = SEATING_PLAN_COLUMNS * MAX_ROWS_PER_COLUMN;

// The projector window has no navbar, so the generic post-navigation shell check of the page fixture would reload it
// without reason. Every navigation of this spec is asserted on its own target element.
test.use({ recoverNavigation: false });

/**
 * Reads the projector layout at the given viewport and checks the contract that jsdom cannot verify: the display fills
 * the window, so the header and the footer span the full width and a 4:3 or ultrawide projector gets no letterbox
 * bars; the five columns use the full width and keep at most 23 rows; the seat column keeps its share; a full page
 * keeps its last row above the footer; and neither the page nor the frame shows a scrollbar.
 */
async function expectProjectorLayout(page: Page, viewport: { width: number; height: number }): Promise<void> {
    await expect(page.getByTestId('projector-viewport')).toHaveCSS('overflow', 'hidden');

    const geometry = await page.evaluate(() => {
        const box = (selector: string) => {
            const rect = document.querySelector<HTMLElement>(selector)!.getBoundingClientRect();
            return { x: rect.x, y: rect.y, width: rect.width, height: rect.height };
        };
        const columns = [...document.querySelectorAll<HTMLElement>('[data-testid="seating-plan-column"]')];
        const rows = [...document.querySelectorAll<HTMLElement>('[data-testid="seating-plan-row"]')];
        const seats = [...document.querySelectorAll<HTMLElement>('[data-testid="seating-plan-seat"]')];
        const footer = document.querySelector<HTMLElement>('[data-testid="seating-plan-footer"]')!.getBoundingClientRect();
        return {
            viewport: box('[data-testid="projector-viewport"]'),
            header: box('[data-testid="seating-plan-header"]'),
            footer: box('[data-testid="seating-plan-footer"]'),
            columns: columns.map((column) => ({
                left: column.getBoundingClientRect().left,
                right: column.getBoundingClientRect().right,
                rows: column.querySelectorAll('[data-testid="seating-plan-row"]').length,
                seats: column.querySelectorAll('[data-testid="seating-plan-seat"]').length,
            })),
            seatWidth: seats[0]?.getBoundingClientRect().width ?? 0,
            clippedSeats: seats.filter((seat) => {
                const rect = seat.getBoundingClientRect();
                return rect.left < -0.5 || rect.right > window.innerWidth + 0.5 || rect.top < -0.5 || rect.bottom > window.innerHeight + 0.5;
            }).length,
            lastRowBottom: Math.max(...rows.map((row) => row.getBoundingClientRect().bottom)),
            footerTop: footer.top,
        };
    });

    expect(geometry.viewport, 'the projector fills the window').toEqual({ x: 0, y: 0, width: viewport.width, height: viewport.height });

    expect(geometry.header.x, 'the header starts at the left edge').toBe(0);
    expect(geometry.header.y, 'the header starts at the top').toBe(0);
    expect(Math.abs(geometry.header.width - viewport.width), 'the header spans the full width').toBeLessThanOrEqual(1);
    expect(Math.abs(geometry.header.height - viewport.height * HEADER_HEIGHT), 'the header keeps its share of the height').toBeLessThanOrEqual(1);

    expect(geometry.footer.x, 'the footer starts at the left edge').toBe(0);
    expect(Math.abs(geometry.footer.width - viewport.width), 'the footer spans the full width').toBeLessThanOrEqual(1);
    expect(Math.abs(geometry.footer.y + geometry.footer.height - viewport.height), 'the footer sits at the bottom').toBeLessThanOrEqual(1);
    expect(Math.abs(geometry.footer.height - viewport.height * FOOTER_HEIGHT), 'the footer keeps its share of the height').toBeLessThanOrEqual(1);

    const scrollbars = await page.evaluate(() => ({
        horizontal: window.innerWidth - document.documentElement.clientWidth,
        vertical: window.innerHeight - document.documentElement.clientHeight,
        overflows: document.documentElement.scrollWidth > document.documentElement.clientWidth || document.documentElement.scrollHeight > document.documentElement.clientHeight,
    }));
    expect(scrollbars, 'a projector must not show a scrollbar').toEqual({ horizontal: 0, vertical: 0, overflows: false });

    await expect(page.getByTestId('seating-plan-column')).toHaveCount(SEATING_PLAN_COLUMNS);
    const columnLeft = Math.min(...geometry.columns.map((column) => column.left));
    const columnRight = Math.max(...geometry.columns.map((column) => column.right));
    expect(Math.abs(columnLeft - viewport.width * SIDE_PADDING), 'the plan starts at the side padding').toBeLessThanOrEqual(1);
    expect(Math.abs(columnRight - viewport.width * (1 - SIDE_PADDING)), 'the plan ends at the side padding').toBeLessThanOrEqual(1);
    expect(Math.max(...geometry.columns.map((column) => column.rows)), `no column holds more than ${MAX_ROWS_PER_COLUMN} rows`).toBeLessThanOrEqual(MAX_ROWS_PER_COLUMN);
    expect(
        geometry.columns.reduce((sum, column) => sum + column.rows, 0),
        'a full page holds every entry',
    ).toBe(MAX_STUDENTS_PER_PAGE);
    expect(geometry.columns.reduce((sum, column) => sum + column.seats, 0)).toBe(MAX_STUDENTS_PER_PAGE);

    expect(geometry.clippedSeats, 'the seat column stays inside the window').toBe(0);
    expect(Math.abs(geometry.seatWidth - viewport.width * SEAT_COLUMN), 'the seat column keeps its share of the width').toBeLessThanOrEqual(1);
    expect(geometry.lastRowBottom, 'a full page keeps its last row above the footer').toBeLessThanOrEqual(geometry.footerTop + 0.5);
}

/**
 * The projector views of an exam: an editor chooses a room and opens its seating plan in a named window, the plan shows only
 * the chosen identifier, and a classroom projector can show a full page without cutting off a seat. A tutor has no entry
 * and may not open the page directly, and a switched-off feature toggle hides the entry for everybody.
 */
test.describe('Exam supervision projector views', { tag: '@slow' }, () => {
    // Every test uploads the same rooms and changes the deployment-wide feature toggle, so one test at a time keeps the
    // upload from replacing a room under another test and the toggle from leaking into it. The toggle is left on after
    // a test, because the toilet-sign suite can run at the same time in another project and needs it on.
    test.describe.configure({ mode: 'serial' });

    let exam: Exam;
    let seatedRoomId: number;
    let emptyRoomId: number;
    let emptyRoomNumber: string;

    test.beforeEach('Provide a room, an exam with seated students and a second room', async ({ login, page, examAPIRequests }) => {
        // Only an administrator uploads rooms.
        await login(admin);
        const upload = await page.request.post('api/exam/rooms/admin/upload', {
            multipart: { file: { name: 'four-rooms.zip', mimeType: 'application/zip', buffer: fs.readFileSync(roomZip) } },
        });
        expect(upload.status()).toBe(200);

        await login(instructor);
        exam = await examAPIRequests.createRunningExam({ course });
        await examAPIRequests.registerAllCourseStudentsForExam(exam);

        const distributionData = await page.request.get(`api/exam/courses/${course.id}/exams/${exam.id}/rooms/distribution-data`);
        expect(distributionData.status()).toBe(200);
        const rooms = (await distributionData.json()) as { id: number; roomNumber: string }[];
        const seatedRoom = rooms.find((room) => room.roomNumber === seatedRoomNumber);
        const otherRoom = rooms.find((room) => room.roomNumber !== seatedRoomNumber);
        expect(seatedRoom, 'the uploaded room is offered for the distribution').toBeDefined();
        expect(otherRoom, 'a second uploaded room is offered for the distribution').toBeDefined();
        seatedRoomId = seatedRoom!.id;
        emptyRoomId = otherRoom!.id;
        emptyRoomNumber = otherRoom!.roomNumber;

        // The first room of the list seats everybody, so the second one is assigned to the exam without a student. That
        // gives the page a room that has nobody in it, without seating the too many students a second room would need.
        const distributed = await page.request.post(`api/exam/courses/${course.id}/exams/${exam.id}/distribute-registered-students?useOnlyDefaultLayouts=true&reserveFactor=0`, {
            data: [seatedRoomId, emptyRoomId],
        });
        expect(distributed.status()).toBe(200);
    });

    test.afterEach('Delete the exam', async ({ login, examAPIRequests }) => {
        await login(admin);
        await examAPIRequests.deleteExam(exam);
    });

    /** Toggles the deployment-wide feature that controls both the sidebar entry and the projector routes. */
    async function setExamSupervision(page: Page, enabled: boolean): Promise<void> {
        const response = await page.request.put('api/admin/feature-toggle', { data: { ExamSupervision: enabled } });
        expect(response.status()).toBe(200);
    }

    /** Selects the room with the given number in the title-bar select of the projector views page. */
    async function selectRoom(page: Page, roomNumber: string): Promise<void> {
        await page.locator('#supervisionRoom').click();
        await page.getByRole('option').filter({ hasText: roomNumber }).first().click();
    }

    test('An editor opens the seating plan of a room and shows one identifier', async ({ page, login }) => {
        await test.step('Enable exam supervision and open the exam', async () => {
            await login(admin);
            await setExamSupervision(page, true);
            await login(instructor);
            await page.goto(`/course-management/${course.id}/exams/${exam.id}`);
            await page.locator(`#exam-${exam.id}`).getByTestId('sidebar-subpage-supervision').click();
            await expect(page).toHaveURL(new RegExp(`/exams/${exam.id}/supervision$`));
            await expect(page.getByTestId('seating-plan-card')).toBeVisible();
        });

        await test.step('Select the room with the seated students', async () => {
            const card = page.getByTestId('seating-plan-card');
            const open = page.getByTestId('seating-plan-open');
            // The name identifier and the default page length are the card's opening state.
            await expect(page.locator('#seatingPlanIdentifier-NAME')).toBeChecked();
            await expect(page.locator('#seatingPlanSeconds')).toHaveValue('20');

            // A room without students cannot open a plan.
            await selectRoom(page, emptyRoomNumber);
            await expect(card).toContainText('0 students · 0 pages');
            await expect(open).toBeDisabled();

            await selectRoom(page, seatedRoomNumber);
            const pages = Math.ceil(students.length / MAX_STUDENTS_PER_PAGE);
            await expect(card).toContainText(`${students.length} students · ${pages} ${pages === 1 ? 'page' : 'pages'}`);
            await expect(open).toBeEnabled();
        });

        // The projector opens in its own named window, so the second open reuses this page instead of creating another.
        let planPage: Page;

        await test.step('Open the plan by matriculation number', async () => {
            await page.locator('label[for="seatingPlanIdentifier-REGISTRATION_NUMBER"]').click();
            await page.locator('#seatingPlanSeconds').fill('5');
            const [opened] = await Promise.all([page.context().waitForEvent('page'), page.getByTestId('seating-plan-open').click()]);
            planPage = opened;
            try {
                // The window is built from exactly the chosen room, identifier and seconds.
                await expect.poll(() => new URL(opened.url()).searchParams.get('roomId')).toBe(String(seatedRoomId));
                await expect.poll(() => new URL(opened.url()).searchParams.get('identifier')).toBe('REGISTRATION_NUMBER');
                await expect.poll(() => new URL(opened.url()).searchParams.get('seconds')).toBe('5');

                await expect(opened.getByTestId('projector-viewport')).toBeVisible();
                await expect(opened.getByTestId('projector-stage')).toBeVisible();
                await expect(opened.getByTestId('seating-plan-page')).toHaveText('Page 1 / 1');
                await expect(opened.getByTestId('seating-plan-column')).toHaveCount(SEATING_PLAN_COLUMNS);
                await expect(opened.getByTestId('seating-plan-row')).toHaveCount(students.length);
                const seats = opened.getByTestId('seating-plan-seat');
                await expect(seats).toHaveCount(students.length);
                for (const seat of await seats.all()) {
                    await expect(seat, 'every seated student has a seat of their own').toHaveText(/^\d+, \d+$/);
                }
                // A fresh projector connection is not an outage: the banner waits for a connection that existed before.
                await expect(opened.getByTestId('seating-plan-offline')).toHaveCount(0);
                await expect(opened.getByTestId('seating-plan-controls')).toBeVisible();
                await expect(opened.getByTestId('seating-plan-previous')).toBeEnabled();
                await expect(opened.getByTestId('seating-plan-pause')).toBeEnabled();
                await expect(opened.getByTestId('seating-plan-next')).toBeEnabled();
                // A single page has nothing to count down to, so it shows no progress bar and no next-page hint.
                await expect(opened.getByTestId('seating-plan-progress')).toHaveCount(0);
                await expect(opened.getByTestId('seating-plan-next-hint')).toHaveCount(0);
                // The plan names only the identifier that was chosen, never the other two.
                await expect(opened.getByText('Matriculation number').first()).toBeVisible();
                await expect(opened.getByText('TUM ID')).toHaveCount(0);
                for (const student of students) {
                    await expect(opened.getByText(student.username, { exact: true }), `${student.username} is not shown by this identifier`).toHaveCount(0);
                }
            } catch (error) {
                await opened.close();
                throw error;
            }
        });

        await test.step('Changing the identifier opens a plan with only that identifier', async () => {
            await page.locator('label[for="seatingPlanIdentifier-LOGIN"]').click();
            // The named window is reused: clicking the button navigates the open projector instead of opening a new page.
            await page.getByTestId('seating-plan-open').click();
            try {
                await expect.poll(() => new URL(planPage.url()).searchParams.getAll('identifier').join(',')).toBe('LOGIN');
                await expect(planPage.getByTestId('seating-plan-page')).toHaveText('Page 1 / 1');
                await expect(planPage.getByText('TUM ID').first()).toBeVisible();
                const shownLogins = await planPage.getByTestId('seating-plan-row').evaluateAll((rows) => rows.map((row) => row.querySelector('span')?.textContent?.trim()));
                expect(new Set(shownLogins), 'the plan shows exactly the logins of the seated students').toEqual(new Set(students.map((student) => student.username)));
            } finally {
                await planPage.close();
            }
        });
    });

    test('A tutor has no entry and a switched-off toggle hides it from an editor too', async ({ page, login }) => {
        await test.step('A tutor has no projector views entry and is rejected at the direct url', async () => {
            await login(admin);
            await setExamSupervision(page, true);
            await login(tutor);
            await page.goto(`/course-management/${course.id}/exams/${exam.id}/assessment-dashboard`);
            await expect(page.locator(`#exam-${exam.id}`)).toBeVisible();
            await expect(page.locator(`#exam-${exam.id}`).getByTestId('sidebar-subpage-supervision')).toHaveCount(0);

            await page.goto(`/course-management/${course.id}/exams/${exam.id}/supervision`);
            await expect(page).toHaveURL(/\/accessdenied$/);
            await expect(page.getByTestId('seating-plan-card')).toHaveCount(0);
        });

        await test.step('Switching the toggle off hides the entry and rejects the direct url', async () => {
            await login(admin);
            await setExamSupervision(page, false);
            try {
                await login(instructor);
                await page.goto(`/course-management/${course.id}/exams/${exam.id}/exercise-groups`);
                await expect(page.locator(`#exam-${exam.id}`)).toBeVisible();
                await expect(page.locator(`#exam-${exam.id}`).getByTestId('sidebar-subpage-supervision')).toBeHidden();
                await expect(page.locator(`#exam-${exam.id}`).getByTestId('sidebar-subpage-exercise-groups')).toBeVisible();

                await page.goto(`/course-management/${course.id}/exams/${exam.id}/supervision`);
                await expect(page).toHaveURL(/\/courses$/);
                await expect(page.getByTestId('seating-plan-card')).toHaveCount(0);
            } finally {
                // The toggle is off only for this step, so a suite running at the same time finds it on again.
                await login(admin);
                await setExamSupervision(page, true);
            }
        });
    });

    test('The plan shows the empty room without a back link and a broken link with a way back', async ({ page, login }) => {
        await login(admin);
        await setExamSupervision(page, true);
        await login(instructor);

        await page.goto(`/course-management/${course.id}/exams/${exam.id}/supervision/seating-plan?roomId=${emptyRoomId}&identifier=NAME&seconds=60`);
        await expect(page.getByTestId('seating-plan-empty')).toBeVisible();
        await expect(page.getByTestId('seating-plan-back')).toHaveCount(0);
        await expect(page.getByTestId('seating-plan-page')).toHaveCount(0);
        await expect(page.getByTestId('seating-plan-controls')).toHaveCount(0);

        // Without a room the link cannot name a plan; the window never falls back to another room.
        await page.goto(`/course-management/${course.id}/exams/${exam.id}/supervision/seating-plan?identifier=NAME&seconds=60`);
        await expect(page.getByTestId('seating-plan-error')).toBeVisible();
        await expect(page.getByTestId('seating-plan-back')).toBeVisible();
    });

    test('A full page fills the projector window at every aspect ratio', async ({ page, login }) => {
        await login(admin);
        await setExamSupervision(page, true);
        await login(instructor);

        const seatingPlanRequests = /\/api\/exam\/courses\/\d+\/exams\/\d+\/supervision\/rooms\/\d+\/seating-plan/;
        // 115 entries are a full page; stubbing them keeps the layout contract independent of the number of seeded
        // students and never seeds a thousand students into the shared database.
        const plan: ExamSupervisionSeatingPlan = {
            roomId: seatedRoomId,
            roomNumber: seatedRoomNumber,
            roomName: seatedRoomName,
            identifier: 'NAME',
            entries: Array.from({ length: MAX_STUDENTS_PER_PAGE }, (_, index) => ({
                label: `Student ${String(index + 1).padStart(3, '0')}`,
                seat: String(index + 1),
            })),
        };
        await page.route(seatingPlanRequests, (route) => route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(plan) }));
        try {
            await page.goto(`/course-management/${course.id}/exams/${exam.id}/supervision/seating-plan?roomId=${seatedRoomId}&identifier=NAME&seconds=600`);
            await expect(page.getByTestId('seating-plan-row')).toHaveCount(MAX_STUDENTS_PER_PAGE);
            await expect(page.getByTestId('seating-plan-column')).toHaveCount(SEATING_PLAN_COLUMNS);

            for (const viewport of [
                { width: 1920, height: 1080 },
                { width: 1024, height: 768 },
                { width: 1920, height: 1200 },
                { width: 2560, height: 1080 },
            ]) {
                await test.step(`${viewport.width}x${viewport.height}`, async () => {
                    await page.setViewportSize(viewport);
                    await expect.poll(() => page.evaluate(() => window.innerWidth)).toBe(viewport.width);
                    await expectProjectorLayout(page, viewport);
                });
            }
        } finally {
            // The stub belongs to this test only.
            await page.unroute(seatingPlanRequests);
        }
    });
});

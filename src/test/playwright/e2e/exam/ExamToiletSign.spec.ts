import fs from 'fs';
import path from 'path';
import { expect, Page } from '@playwright/test';
import { test } from '../../support/fixtures';
import { admin, instructor, tutor } from '../../support/users';
import { SEED_COURSES } from '../../support/seedData';
import { Commands } from '../../support/commands';
import { addE2EInitScript } from '../../support/utils';
import { trackWebsocketSubscriptions } from '../../support/websocketSubscriptions';
import type { Exam } from 'app/exam/shared/entities/exam.model';

const course = { id: SEED_COURSES.examParticipation.id } as any;
const roomZip = path.resolve(__dirname, '../../../../test/resources/test-data/exam-room/four-rooms.zip');
const roomANumber = '5602.EG.001';
const roomBNumber = '0101.02.179';
const roomCNumber = '0101.01.135';

/**
 * The proportions of the sign layout (1920×1080). The display is fluid, so it keeps these shares of the window at every
 * aspect ratio instead of being scaled onto a fixed stage. The numbers are stated here instead of imported on purpose:
 * a display change that breaks the layout budget has to show up here even though jsdom cannot measure it.
 */
const HEADER_HEIGHT = 10.37 / 100;
const FOOTER_HEIGHT = 11.85 / 100;

// The projector window has no navbar, so the generic post-navigation shell check of the page fixture would reload it
// without reason. Every navigation of this spec is asserted on its own target element.
test.use({ recoverNavigation: false });

/** One room of the exam, as the distribution data reports it. */
interface SupervisionRoom {
    id: number;
    roomNumber: string;
}

/**
 * Waits for the state word of a sign to show the given status.
 *
 * The word is the only observable a supervisor reads, and it arrives over the websocket after the change was made in
 * another window, so it is polled instead of asserting on the click that caused it.
 */
async function expectSignWord(page: Page, expected: 'Free' | 'Occupied' | 'Closed'): Promise<void> {
    await expect
        .poll(async () => (await page.getByTestId('toilet-sign-word').textContent())?.trim(), {
            message: `the sign should show ${expected}`,
            timeout: 20_000,
            intervals: [250, 500, 1_000],
        })
        .toBe(expected);
}

/**
 * Reads the sign layout at the given viewport and checks the contract jsdom cannot verify: the display fills the window,
 * so the header and the footer span the full width; no scrollbar appears; the state word fits its line beside its icon;
 * and the room chips fit the header.
 */
async function expectToiletSignLayout(page: Page, viewport: { width: number; height: number }): Promise<void> {
    await expect(page.getByTestId('projector-viewport')).toHaveCSS('overflow', 'hidden');

    const geometry = await page.evaluate(() => {
        const box = (element: Element) => {
            const rect = element.getBoundingClientRect();
            return { x: rect.x, y: rect.y, width: rect.width, height: rect.height, left: rect.left, right: rect.right, top: rect.top, bottom: rect.bottom };
        };
        const byTestId = (testId: string) => document.querySelector<HTMLElement>(`[data-testid="${testId}"]`)!;
        const word = byTestId('toilet-sign-word');
        const header = byTestId('toilet-sign-header');
        return {
            viewport: box(byTestId('projector-viewport')),
            header: box(header),
            // The footer carries no contractual test id of its own, so it is found by its landmark role.
            footer: box(document.querySelector<HTMLElement>('footer')!),
            word: { ...box(word), scrollWidth: word.scrollWidth, clientWidth: word.clientWidth },
            icon: box(byTestId('toilet-sign-icon')),
            chips: [...document.querySelectorAll<HTMLElement>('[data-testid="toilet-sign-room-chip"]')].map(box),
            headerOverflow: header.scrollWidth - header.clientWidth,
        };
    });

    expect(geometry.viewport.x, 'the sign starts at the left edge').toBe(0);
    expect(geometry.viewport.y, 'the sign starts at the top').toBe(0);
    expect(Math.abs(geometry.viewport.width - viewport.width), 'the sign fills the window width').toBeLessThanOrEqual(1);
    expect(Math.abs(geometry.viewport.height - viewport.height), 'the sign fills the window height').toBeLessThanOrEqual(1);

    expect(geometry.header.x, 'the header starts at the left edge').toBe(0);
    expect(geometry.header.y, 'the header starts at the top').toBe(0);
    expect(Math.abs(geometry.header.width - viewport.width), 'the header spans the full width').toBeLessThanOrEqual(1);
    expect(Math.abs(geometry.header.height - viewport.height * HEADER_HEIGHT), 'the header keeps its share of the height').toBeLessThanOrEqual(1.5);

    expect(geometry.footer.x, 'the footer starts at the left edge').toBe(0);
    expect(Math.abs(geometry.footer.width - viewport.width), 'the footer spans the full width').toBeLessThanOrEqual(1);
    expect(Math.abs(geometry.footer.y + geometry.footer.height - viewport.height), 'the footer sits at the bottom').toBeLessThanOrEqual(1);
    expect(Math.abs(geometry.footer.height - viewport.height * FOOTER_HEIGHT), 'the footer keeps its share of the height').toBeLessThanOrEqual(1.5);

    const scrollbars = await page.evaluate(() => ({
        horizontal: window.innerWidth - document.documentElement.clientWidth,
        vertical: window.innerHeight - document.documentElement.clientHeight,
        overflows: document.documentElement.scrollWidth > document.documentElement.clientWidth || document.documentElement.scrollHeight > document.documentElement.clientHeight,
    }));
    expect(scrollbars, 'a projector must not show a scrollbar').toEqual({ horizontal: 0, vertical: 0, overflows: false });

    // The word shrinks instead of running under the icon or out of the window, and it is not clipped by its own line.
    expect(geometry.word.left, 'the word starts inside the window').toBeGreaterThanOrEqual(0);
    expect(geometry.word.right, 'the word fits beside the icon').toBeLessThanOrEqual(geometry.icon.left + 1);
    expect(geometry.word.scrollWidth, 'the word is not clipped by its line').toBeLessThanOrEqual(geometry.word.clientWidth + 1);
    expect(geometry.icon.right, 'the icon stays inside the window').toBeLessThanOrEqual(viewport.width + 0.5);
    expect(geometry.icon.top, 'the icon sits below the header').toBeGreaterThanOrEqual(geometry.header.bottom - 0.5);
    expect(geometry.icon.bottom, 'the icon sits above the footer').toBeLessThanOrEqual(geometry.footer.top + 0.5);

    // Both rooms of the synced group keep a chip, and the chips never spill out of the header.
    expect(geometry.chips, 'every room of the synced group has a chip').toHaveLength(2);
    expect(geometry.headerOverflow, 'the chips stay inside the header').toBeLessThanOrEqual(1);
    for (const chip of geometry.chips) {
        expect(chip.left, 'a chip starts inside the header').toBeGreaterThanOrEqual(geometry.header.left - 0.5);
        expect(chip.right, 'a chip ends inside the header').toBeLessThanOrEqual(geometry.header.right + 0.5);
        expect(chip.top, 'a chip sits inside the header').toBeGreaterThanOrEqual(geometry.header.top - 0.5);
        expect(chip.bottom, 'a chip sits inside the header').toBeLessThanOrEqual(geometry.header.bottom + 0.5);
    }
}

/**
 * The toilet signs of an exam: an editor selects a room on the Projector Views page, syncs it with a second room, opens
 * both signs in their own windows and changes the shared group from the sign and from the page. The assertions are on
 * the state word an already-open window shows after a change made elsewhere, which only the multi-node stack can carry
 * live over the topic — that is why the spec is tagged `@multi-node`.
 *
 * The German word-fit pass is not part of this spec: the harness does not switch the application language cheaply, so it
 * is recorded as a manual check in the plan's verification section.
 */
test.describe('Exam toilet signs', { tag: '@multi-node' }, () => {
    // Every test uploads the same rooms and changes the deployment-wide feature toggle, so one test at a time keeps the
    // upload from replacing a room under another test and the toggle from leaking into it.
    test.describe.configure({ mode: 'serial', timeout: 180_000 });

    let exam: Exam;
    let roomA: SupervisionRoom;
    let roomB: SupervisionRoom;
    let roomC: SupervisionRoom;

    test.beforeEach('Provide three rooms, an exam with seated students and the enabled feature', async ({ login, page, examAPIRequests }) => {
        // Only an administrator uploads rooms.
        await login(admin);
        const upload = await page.request.post('api/exam/rooms/admin/upload', {
            multipart: { file: { name: 'four-rooms.zip', mimeType: 'application/zip', buffer: fs.readFileSync(roomZip) } },
        });
        expect(upload.status()).toBe(200);
        await setExamSupervision(page, true);

        await login(instructor);
        exam = await examAPIRequests.createRunningExam({ course });
        await examAPIRequests.registerAllCourseStudentsForExam(exam);

        const distributionData = await page.request.get(`api/exam/courses/${course.id}/exams/${exam.id}/rooms/distribution-data`);
        expect(distributionData.status()).toBe(200);
        const rooms = (await distributionData.json()) as SupervisionRoom[];
        const roomOf = (roomNumber: string): SupervisionRoom => {
            const room = rooms.find((candidate) => candidate.roomNumber === roomNumber);
            expect(room, `the uploaded room ${roomNumber} is offered for the distribution`).toBeDefined();
            return room!;
        };
        roomA = roomOf(roomANumber);
        roomB = roomOf(roomBNumber);
        roomC = roomOf(roomCNumber);

        // The first room of the list seats everybody, so the two further rooms are assigned to the exam without a
        // student. That gives the sign two rooms that have nobody in them, without seating the too many students a
        // second occupied room would need.
        const distributed = await page.request.post(`api/exam/courses/${course.id}/exams/${exam.id}/distribute-registered-students?useOnlyDefaultLayouts=true&reserveFactor=0`, {
            data: [roomA.id, roomB.id, roomC.id],
        });
        expect(distributed.status()).toBe(200);
    });

    test.afterEach('Switch exam supervision off and delete the exam', async ({ login, page, examAPIRequests }) => {
        await login(admin);
        await setExamSupervision(page, false);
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

    test('An editor syncs two rooms and drives their signs across windows', async ({ browser, page, login }) => {
        // Two open signs, a sync, two status changes of the group and the layout contract at two viewports do not fit
        // the default slow-test budget on the multi-node stack.
        test.setTimeout(240_000);

        const secondContext = await browser.newContext({ baseURL: test.info().project.use.baseURL, ignoreHTTPSErrors: true, serviceWorkers: 'block' });
        const secondPage = await secondContext.newPage();
        await addE2EInitScript(secondPage);
        await Commands.login(secondPage, instructor);
        // A topic message is not replayed for a late subscriber, so the page's own subscription has to be live before
        // another window changes the board; the tracker records the SUBSCRIBE frame of the next page load.
        const pageSubscriptions = trackWebsocketSubscriptions(page);
        let signA: Page | undefined;
        let signB: Page | undefined;
        try {
            await test.step('The card shows the chosen room as free and offers only the other rooms', async () => {
                await login(instructor);
                await page.goto(`/course-management/${course.id}/exams/${exam.id}`);
                await page.getByTestId('sidebar-subpage-supervision').click();
                await expect(page).toHaveURL(new RegExp(`/exams/${exam.id}/supervision$`));

                await expect(page.getByTestId('toilet-sign-card')).toBeVisible();
                await selectRoom(page, roomANumber);
                await expect(page.getByTestId('toilet-sign-status')).toHaveText('Free');
                await expect(page.getByTestId('toilet-sign-sync-option')).toHaveCount(2);
                await expect(page.getByTestId('toilet-sign-sync-option').filter({ hasText: roomANumber })).toHaveCount(0);
                await expect(page.getByTestId('toilet-sign-release-lock')).toBeDisabled();
                await expect(page.getByTestId('toilet-sign-open')).toBeEnabled();
                await pageSubscriptions.waitFor('/supervision/toilet-signs');
            });

            await test.step('Syncing room B with room A reaches the second editor session', async () => {
                const search = page.getByTestId('toilet-sign-sync-search').locator('input');
                await search.fill(roomBNumber);
                await expect(page.getByTestId('toilet-sign-sync-option')).toHaveCount(1);
                const option = page.getByTestId('toilet-sign-sync-option').filter({ hasText: roomBNumber });
                await option.getByRole('checkbox').click();

                await expect(page.getByTestId('toilet-sign-sync-chip')).toHaveCount(1);
                await expect(page.getByTestId('toilet-sign-sync-chip')).toContainText(roomBNumber);
                await expect(option.getByRole('checkbox')).toBeChecked();

                // The board lives on the server, so a second session of the same editor sees the sync as well.
                await secondPage.goto(`/course-management/${course.id}/exams/${exam.id}/supervision`);
                await expect(secondPage.getByTestId('toilet-sign-card')).toBeVisible();
                await selectRoom(secondPage, roomANumber);
                await expect(secondPage.getByTestId('toilet-sign-status')).toHaveText('Free');
                await expect(secondPage.getByTestId('toilet-sign-sync-chip')).toHaveCount(1);
                await expect(secondPage.getByTestId('toilet-sign-sync-chip')).toContainText(roomBNumber);
                await expect(secondPage.getByTestId('toilet-sign-sync-option').filter({ hasText: roomBNumber }).getByRole('checkbox')).toBeChecked();
            });

            await test.step('The sign of room A shows FREE and both room chips', async () => {
                const [opened] = await Promise.all([page.context().waitForEvent('page'), page.getByTestId('toilet-sign-open').click()]);
                signA = opened;
                const signASubscriptions = trackWebsocketSubscriptions(opened);
                await expect.poll(() => new URL(opened.url()).searchParams.get('roomId')).toBe(String(roomA.id));
                await expectSignWord(opened, 'Free');
                await signASubscriptions.waitFor('/supervision/toilet-signs');
                await expect(opened.getByTestId('toilet-sign-header')).toBeVisible();
                await expect(opened.getByTestId('toilet-sign-icon')).toBeVisible();
                await expect(opened.getByTestId('toilet-sign-room-chip')).toHaveCount(2);
                expect(new Set(await opened.getByTestId('toilet-sign-room-chip').allInnerTexts())).toEqual(new Set([roomANumber, roomBNumber]));
                // A fresh projector connection is not an outage: the banner waits for a connection that existed before.
                await expect(opened.getByTestId('toilet-sign-offline')).toHaveCount(0);
                await expect(opened.getByTestId('toilet-sign-action-error')).toHaveCount(0);
            });

            await test.step('Occupying from room A locks the group and reaches the open sign of room B', async () => {
                // Room B is selected from the same second session; its sign window coexists with room A's because the
                // two sessions are separate browser contexts, while a second open within one session would focus the
                // existing window of the exam instead.
                await selectRoom(secondPage, roomBNumber);
                await expect(secondPage.getByTestId('toilet-sign-sync-chip')).toContainText(roomANumber);
                const [opened] = await Promise.all([secondContext.waitForEvent('page'), secondPage.getByTestId('toilet-sign-open').click()]);
                signB = opened;
                const signBSubscriptions = trackWebsocketSubscriptions(opened);
                await expect.poll(() => new URL(opened.url()).searchParams.get('roomId')).toBe(String(roomB.id));
                await expectSignWord(opened, 'Free');
                // Only now may room A occupy: a change pushed before the subscription is live would never arrive here.
                await signBSubscriptions.waitFor('/supervision/toilet-signs');

                const originA = await signA!.evaluate(() => performance.timeOrigin);
                const originB = await signB.evaluate(() => performance.timeOrigin);

                await signA!.getByTestId('toilet-sign-occupied').click();

                await expectSignWord(signA!, 'Occupied');
                await expectSignWord(signB, 'Occupied');
                // A reload would reset the document's time origin; the push keeps the open documents alive.
                expect(await signA!.evaluate(() => performance.timeOrigin), 'the acting sign flips without a reload').toBe(originA);
                expect(await signB.evaluate(() => performance.timeOrigin), 'the other window flips without a reload').toBe(originB);

                // The holder may still free the group, but the switch of every other room is dead (FR-05) and says why.
                await expect(signA!.getByTestId('toilet-sign-free')).toBeEnabled();
                await expect(signB.getByTestId('toilet-sign-free')).toBeDisabled();
                await expect(signB.getByTestId('toilet-sign-occupied')).toBeDisabled();
                await expect(signB.getByTestId('toilet-sign-lock-note')).toContainText(roomANumber);
                await expect(signA!.getByTestId('toilet-sign-room-chip').filter({ hasText: roomANumber })).toHaveAttribute('aria-label', `${roomANumber} holds the lock`);
                await expect(signB.getByTestId('toilet-sign-room-chip').filter({ hasText: roomANumber })).toHaveAttribute('aria-label', `${roomANumber} holds the lock`);
            });

            await test.step('Releasing the lock on the page frees both open signs without a reload', async () => {
                await expect(page.getByTestId('toilet-sign-status')).toHaveText('Occupied');
                const release = page.getByTestId('toilet-sign-release-lock');
                await expect(release).toBeEnabled();
                const originA = await signA!.evaluate(() => performance.timeOrigin);
                const originB = await signB!.evaluate(() => performance.timeOrigin);

                await release.click();

                await expectSignWord(signA!, 'Free');
                await expectSignWord(signB!, 'Free');
                expect(await signA!.evaluate(() => performance.timeOrigin), 'the release reaches the open sign without a reload').toBe(originA);
                expect(await signB!.evaluate(() => performance.timeOrigin), 'the release reaches the second sign without a reload').toBe(originB);
                await expect(signA!.getByTestId('toilet-sign-free')).toBeEnabled();
                await expect(signB!.getByTestId('toilet-sign-free')).toBeEnabled();
            });

            await test.step('Closing on one sign leaves only Reopen there and closes the other sign', async () => {
                await signA!.getByTestId('toilet-sign-close').click();
                await expectSignWord(signA!, 'Closed');
                await expectSignWord(signB!, 'Closed');

                // Closed shows exactly one control: the way back.
                await expect(signA!.getByTestId('toilet-sign-free')).toHaveCount(0);
                await expect(signA!.getByTestId('toilet-sign-occupied')).toHaveCount(0);
                await expect(signA!.getByTestId('toilet-sign-close')).toHaveCount(0);
                await expect(signA!.getByTestId('toilet-sign-controls').getByRole('button')).toHaveCount(1);

                await signA!.getByTestId('toilet-sign-reopen').click();
                await expectSignWord(signA!, 'Free');
                await expectSignWord(signB!, 'Free');
                await expect(signA!.getByTestId('toilet-sign-reopen')).toHaveCount(0);
            });

            await test.step('The layout contract holds at 1920×1080 and 1024×768 in every state', async () => {
                const viewports = [
                    { width: 1920, height: 1080 },
                    { width: 1024, height: 768 },
                ];
                const expectLayoutInEveryViewport = async (word: 'Free' | 'Occupied' | 'Closed') => {
                    for (const viewport of viewports) {
                        await test.step(`${viewport.width}x${viewport.height}: ${word}`, async () => {
                            await signA!.setViewportSize(viewport);
                            await expect.poll(() => signA!.evaluate(() => window.innerWidth)).toBe(viewport.width);
                            await expect(signA!.getByTestId('toilet-sign-word')).toHaveText(word);
                            await expectToiletSignLayout(signA!, viewport);
                        });
                    }
                };

                // Every status word is measured, because the per-status size is what keeps the longest word on its line.
                await expectLayoutInEveryViewport('Free');
                await signA!.getByTestId('toilet-sign-occupied').click();
                await expectSignWord(signA!, 'Occupied');
                await expectLayoutInEveryViewport('Occupied');
                await signA!.getByTestId('toilet-sign-close').click();
                await expectSignWord(signA!, 'Closed');
                await expectLayoutInEveryViewport('Closed');
                await signA!.getByTestId('toilet-sign-reopen').click();
                await expectSignWord(signA!, 'Free');
            });
        } finally {
            await signB?.close().catch(() => undefined);
            await secondContext.close();
            await signA?.close().catch(() => undefined);
        }
    });

    test('A tutor has no entry and may not open the page or a sign', async ({ page, login }) => {
        await login(tutor);
        await page.goto(`/course-management/${course.id}/exams/${exam.id}/assessment-dashboard`);
        await expect(page.locator(`#exam-${exam.id}`)).toBeVisible();
        await expect(page.getByTestId('sidebar-subpage-supervision')).toHaveCount(0);

        await page.goto(`/course-management/${course.id}/exams/${exam.id}/supervision`);
        await expect(page).toHaveURL(/\/accessdenied$/);
        await expect(page.getByTestId('toilet-sign-card')).toHaveCount(0);

        // The sign route is guarded like the page: a tutor is rejected instead of seeing a projector that answers 403.
        await page.goto(`/course-management/${course.id}/exams/${exam.id}/supervision/toilet-sign?roomId=${roomA.id}`);
        await expect(page).toHaveURL(/\/accessdenied$/);
        await expect(page.getByTestId('toilet-sign-word')).toHaveCount(0);
    });
});

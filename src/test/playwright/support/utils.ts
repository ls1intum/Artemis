import dayjs from 'dayjs';
import { test as baseTest } from '@playwright/test';
import type { Dayjs as ModelDayjs } from 'dayjs/esm';
import utc from 'dayjs/plugin/utc';
import { v4 as uuidv4 } from 'uuid';
import { DATE_TIME_PICKER_FORMAT, Exercise, ExerciseType, ProgrammingExerciseAssessmentType, ProgrammingLanguage, TIME_FORMAT } from './constants';
import * as fs from 'fs';
import { dirname } from 'path';
import { Browser, BrowserContext, Locator, Page, Response, expect } from '@playwright/test';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExamAPIRequests } from './requests/ExamAPIRequests';
import { ExerciseAPIRequests } from './requests/ExerciseAPIRequests';
import { ExamExerciseGroupCreationPage } from './pageobjects/exam/ExamExerciseGroupCreationPage';
import { ModelingEditor } from './pageobjects/exercises/modeling/ModelingEditor';
import { OnlineEditorPage } from './pageobjects/exercises/programming/OnlineEditorPage';
import { MultipleChoiceQuiz } from './pageobjects/exercises/quiz/MultipleChoiceQuiz';
import { TextEditorPage } from './pageobjects/exercises/text/TextEditorPage';
import { ExamNavigationBar } from './pageobjects/exam/ExamNavigationBar';
import { ExamStartEndPage } from './pageobjects/exam/ExamStartEndPage';
import { ExamParticipationPage } from './pageobjects/exam/ExamParticipationPage';
import { Commands } from './commands';
import { admin, studentOne, UserCredentials } from './users';
import cPartiallySuccessful from '../fixtures/exercise/programming/c/partially_successful/submission.json';
import { ExamManagementPage } from './pageobjects/exam/ExamManagementPage';
import { CourseAssessmentDashboardPage } from './pageobjects/assessment/CourseAssessmentDashboardPage';
import { ExerciseAssessmentDashboardPage } from './pageobjects/assessment/ExerciseAssessmentDashboardPage';

// Add utc plugin to use the utc timezone
dayjs.extend(utc);

/*
 * This file contains all the global utility functions.
 */

/**
 * Hands a date from the suite over to one of the Angular app's models.
 *
 * The app is built against dayjs' ESM entry point and this suite against its CommonJS one. Both describe the very
 * same object at run time, but the compiler sees two unrelated `Dayjs` types, and resolving the suite to the ESM
 * build is not an option: Playwright loads these files through Node, which cannot read that build. Naming the
 * crossing once here keeps it out of every call site.
 *
 * @param date a date created by the suite
 * @returns the same date, typed the way the app's models expect it
 */
export function asModelDate(date: dayjs.Dayjs): ModelDayjs {
    return date as unknown as ModelDayjs;
}

/**
 * True for the Chrome DevTools Protocol body-eviction error, i.e.
 * `response.json: Protocol error (Network.getResponseBody): No data found for resource ...`.
 */
function isResponseBodyEvicted(error: unknown): boolean {
    const message = error instanceof Error ? error.message : String(error);
    return message.includes('getResponseBody') || message.includes('No data found for resource');
}

/** Response header that names the copy of a body in {@link apiResponseBodies}. Only the test sees a use for it, the app ignores it. */
const CAPTURED_BODY_HEADER = 'x-e2e-captured-body';

/** Bodies of the non-GET /api responses of a browser context, held in Node and released together with the context. */
const apiResponseBodies = new WeakMap<BrowserContext, Map<string, Buffer>>();

/**
 * Keeps a copy of every JSON answer to a non-GET /api request in Node, for {@link readResponseJson}.
 *
 * Chromium holds response bodies in a bounded buffer per renderer and drops them under parallel load or when the page navigates. A lost
 * answer to a create or update cannot be requested again without repeating the side effect. The copy is therefore taken while the browser
 * still holds the response back from the page: a test that sees the response always finds its body.
 *
 * This listens on the DevTools protocol instead of using `context.route()` for two reasons:
 *  - Playwright disables the HTTP cache of a context as soon as one route is registered on it. Every page load then fetched the whole
 *    client bundle again, which was the largest single cost of the suite. Do not register a route for all tests.
 *  - The browser sends the request itself. A route has to send it again from Node, which loses the content of files attached from disk.
 */
export async function installApiResponseCapture(context: BrowserContext): Promise<void> {
    apiResponseBodies.set(context, new Map());
    // A page can close while it is being attached. Its responses are gone then as well, so there is nothing left to capture.
    context.on('page', (page) => void captureApiResponses(page).catch(() => {}));
    await Promise.all(context.pages().map(captureApiResponses));
}

async function captureApiResponses(page: Page): Promise<void> {
    const bodies = apiResponseBodies.get(page.context())!;
    const session = await page.context().newCDPSession(page);
    session.on('Fetch.requestPaused', async ({ requestId, request, responseStatusCode, responseHeaders = [] }) => {
        const contentType = responseHeaders.find(({ name }) => name.toLowerCase() === 'content-type')?.value ?? '';
        try {
            // Everything else continues unread. This matters for event streams, whose body does not end while the page needs it.
            if (request.method === 'GET' || !contentType.includes('json')) {
                await session.send('Fetch.continueRequest', { requestId });
                return;
            }
            const { body, base64Encoded } = await session.send('Fetch.getResponseBody', { requestId });
            const id = String(bodies.size + 1);
            bodies.set(id, Buffer.from(body, base64Encoded ? 'base64' : 'utf-8'));
            await session.send('Fetch.continueResponse', {
                requestId,
                responseCode: responseStatusCode,
                responseHeaders: [...responseHeaders, { name: CAPTURED_BODY_HEADER, value: id }],
            });
        } catch {
            // The page was closed or has navigated away, so nobody waits for this response. If it still exists, let it pass unchanged.
            await session.send('Fetch.continueRequest', { requestId }).catch(() => {});
        }
    });
    await session.send('Fetch.enable', {
        patterns: (['XHR', 'Fetch'] as const).map((resourceType) => ({ urlPattern: '*/api/*', resourceType, requestStage: 'Response' as const })),
    });
}

/**
 * Reads the body of a Playwright {@link Response} as JSON, even when Chromium has dropped it ("Network.getResponseBody: No data found").
 *
 * Use this for every response of a page instead of `response.json()`:
 *   1. a non-GET /api response is read from the copy that {@link installApiResponseCapture} holds in Node;
 *   2. any other response is read from Chromium, which usually has been done already by the `response` listener in baseFixtures;
 *   3. a GET whose body was dropped is requested again, which has no side effect.
 *
 * Do not enlarge the network buffer of Chromium and do not keep bodies for a whole run: both crashed the browser under parallel load.
 */
export async function readResponseJson<T = any>(response: Response): Promise<T> {
    const request = response.request();
    const capturedBody = apiResponseBodies.get(response.frame().page().context())?.get(response.headers()[CAPTURED_BODY_HEADER]);
    if (capturedBody) {
        return JSON.parse(capturedBody.toString('utf-8')) as T;
    }
    try {
        return (await response.json()) as T;
    } catch (error) {
        if (!isResponseBodyEvicted(error)) {
            throw error;
        }
        if (request.method() === 'GET') {
            const replay = await response.frame().page().request.fetch(request);
            return (await replay.json()) as T;
        }
        throw new Error(`Chromium dropped the body of ${request.method()} ${request.url()}, and no copy was captured. The request must not be repeated.`, { cause: error });
    }
}

/**
 * Records that a test had to recover from a page that did not settle (typically a lazy chunk that failed to load under heavy load and
 * left the router on the wrong route). The recovery is bounded to one attempt and shows up as an annotation in the report, so a test
 * that only passes thanks to it stays visible instead of turning into a silent flake.
 */
export function annotateRecovery(what: string) {
    console.warn(`[recovery] ${what}`);
    try {
        baseTest.info().annotations.push({ type: 'recovered-navigation', description: what });
    } catch {
        // Not running inside a test (e.g. a plain script): the console warning above is all there is to record.
    }
}

/**
 * Creates a running exam (see {@link ExamAPIRequests.createRunningExam}) with one text exercise in one group, registers the given students
 * (student one by default) and prepares their exams, so that they can start right away.
 */
export async function prepareRunningTextExam(
    examAPIRequests: ExamAPIRequests,
    exerciseAPIRequests: ExerciseAPIRequests,
    options: { course: Course; students?: UserCredentials[]; examOptions?: Omit<Parameters<ExamAPIRequests['createRunningExam']>[0], 'course'> },
) {
    const exam = await examAPIRequests.createRunningExam({ ...options.examOptions, course: options.course });
    // The caller only learns of the exam when this returns, so a failed setup deletes it again instead of leaving it in the shared course.
    try {
        const exerciseGroup = await examAPIRequests.addExerciseGroupForExam(exam);
        const exercise = await exerciseAPIRequests.createTextExercise({ exerciseGroup });
        for (const student of options.students ?? [studentOne]) {
            await examAPIRequests.registerStudentForExam(exam, student);
        }
        await examAPIRequests.generateMissingIndividualExams(exam);
        await examAPIRequests.prepareExerciseStartForExam(exam);
        return { exam, exerciseGroup, exercise };
    } catch (error) {
        await deleteQuietly(examAPIRequests.page, examAPIRequests, exam);
        throw error;
    }
}

/**
 * Runs a callback with exam API requests of the given user in a browser context of its own, so that a test can change an exam
 * (for example shorten it) while a student is logged in on the test's own page.
 */
export async function asUser<T>(browser: Browser, user: UserCredentials, callback: (examAPIRequests: ExamAPIRequests) => Promise<T>): Promise<T> {
    const userPage = await newBrowserPage(browser);
    try {
        await Commands.login(userPage, user);
        return await callback(new ExamAPIRequests(userPage));
    } finally {
        await userPage.context().close();
    }
}

/** {@link asUser} for the admin. */
export async function asAdmin<T>(browser: Browser, callback: (examAPIRequests: ExamAPIRequests) => Promise<T>): Promise<T> {
    return await asUser(browser, admin, callback);
}

/**
 * Generates a unique identifier.
 */
export function generateUUID() {
    const uuid = uuidv4().replace(/-/g, '');
    return uuid.substr(0, 9);
}

/**
 * Allows to enter date into the UI
 */
export async function enterDate(page: Page, selector: string, date: dayjs.Dayjs) {
    await fillDateTimePicker(page.locator(selector).getByRole('combobox'), date);
}

/**
 * Types a date into the text input of a TUM AET UI date picker.
 *
 * The picker parses what is typed and commits the value as soon as the text is a complete date in its display format
 * (DD.MM.YYYY HH:mm, or DD.MM.YYYY for a date-only picker). We clear the field, type the value key by key as a user does,
 * and tab out so the form takes the committed value over. The whole sequence is retried until the field holds the
 * expected text, because a click that lands while the page is still settling can lose the first keystrokes.
 */
export async function fillDateTimePicker(dateInputField: Locator, date: dayjs.Dayjs, format: string = DATE_TIME_PICKER_FORMAT) {
    const expectedValue = date.format(format);
    await expect(dateInputField).toBeEnabled();
    await expect(async () => {
        await dateInputField.click();
        // Wait until the input is actually focused before typing; clear via keyboard so focus is kept.
        await expect(dateInputField).toBeFocused();
        await dateInputField.press('ControlOrMeta+a');
        await dateInputField.press('Delete');
        await expect(dateInputField).toHaveValue('');
        await dateInputField.pressSequentially(expectedValue, { delay: 30 });
        expect(await dateInputField.inputValue()).toBe(expectedValue);
    }).toPass({ timeout: 15000 });
    await dateInputField.press('Tab');
}

/**
 * Formats the day object with the time format which the server uses. Also makes sure that day uses the utc timezone.
 * @param day the day object
 * @returns a formatted string representing the date with utc timezone
 */
export function dayjsToString(day: dayjs.Dayjs) {
    // We need to add the Z at the end. Otherwise, the server can't parse it.
    return day.utc().format(TIME_FORMAT) + 'Z';
}

export const BUILD_AND_TEST_AFTER_DUE_DATE_BUFFER_SECONDS = 10;

/** The grace period `prepareExam` configures: none, because its student hands in early and every test would only wait it out. */
const EXAM_GRACE_PERIOD_IN_SECONDS = 0;

export function getExamBuildAndTestAfterDueDate(exam: Exam) {
    return getExamEndDateWithGrace(exam).add(BUILD_AND_TEST_AFTER_DUE_DATE_BUFFER_SECONDS, 'seconds');
}

export function getExamEndDateWithGrace(exam: Exam) {
    const gracePeriodSeconds = exam.gracePeriod ?? 0;
    return dayjs(exam.endDate as any).add(gracePeriodSeconds, 'seconds');
}

export async function waitForExamBuildAndTestAfterDueDate(exam: Exam, page: Page) {
    // For exam programming exercises the score-producing build "test" phase runs only AFTER_DUE_DATE, which
    // the server schedules at dueDate + 15 min (the intended default; see
    // AutomaticAfterDueDateService.BUILD_AND_TEST_OFFSET_MINUTES). Instead of waiting that long, trigger the
    // instructor build-and-test for the exam's programming exercise on demand: by the time this is called the
    // student's individual working period is already over, so the AFTER_DUE_DATE-gated phase runs and produces
    // the score immediately. This is a no-op when the exam has no programming exercise. We authenticate as
    // admin first so the helper works regardless of the caller's current auth state (some callers, e.g. the
    // ExamResults "Assess all submissions" beforeAll, invoke it on a fresh page before logging in).
    await Commands.login(page, admin);
    const examAPIRequests = new ExamAPIRequests(page);
    const exerciseAPIRequests = new ExerciseAPIRequests(page);
    const exerciseGroups = await examAPIRequests.getExerciseGroups(exam);
    const programmingExercise = exerciseGroups.flatMap((group) => group.exercises ?? []).find((exercise) => (exercise.type as string) === ExerciseType.PROGRAMMING);
    if (!programmingExercise?.id) {
        return;
    }
    // A build is scored with the test cases that the solution build registers, so a build that finishes earlier ends with 0%.
    await exerciseAPIRequests.waitForSolutionBuild(programmingExercise.id);
    // The build of the last commit started before the exam ended and leaves out the tests that run after the due date. While it is in the
    // queue, the server ignores the trigger below, and this build would be the only one.
    await exerciseAPIRequests.waitForPendingSubmissions(programmingExercise.id);
    // Counted before the trigger: a build that finishes right away must not be mistaken for one that was there already.
    const resultsBefore = Commands.countBuildResults(await exerciseAPIRequests.getProgrammingExerciseParticipation(programmingExercise.id, 'exam'));
    await exerciseAPIRequests.triggerInstructorBuildForAll(programmingExercise.id);
    await Commands.waitForExerciseBuildToFinish(page, exerciseAPIRequests, programmingExercise.id, undefined, undefined, resultsBefore + 1, 'exam');
    // Two builds are in flight here: the after-due-date one the server scheduled for ten seconds after the exam
    // ended, and the instructor trigger above. The wait returns after whichever lands first, so without settling
    // the second result is still being written while the caller starts assessing - and the manual submit is then
    // rejected with a 404 or 409 that surfaces much later as a wrong-score assertion.
    await Commands.waitForExerciseResultsToSettle(page, exerciseAPIRequests, programmingExercise.id, undefined, undefined, undefined, 'exam');
    // The "Run Tests after Due Date" date does not have to be moved here: the exercise is created with it set to
    // `getExamBuildAndTestAfterDueDate(exam)`, which is ten seconds after the exam ends with its grace period, and
    // this helper only runs once the exam is over. Writing it again through the timeline endpoint used to be part of
    // this helper and is what made every exam programming assessment fail outside UTC: that endpoint stores the date
    // shifted by the server's UTC offset, so on a UTC+2 machine the date landed two hours in the future, the
    // assessment dashboard reported that the tests were still pending, and no submission was ever offered to assess.
}

/**
 * This function is necessary to make the server and the client date comparable.
 * Dates are entered through the date picker, which is minute-precision (it has no seconds
 * field), so the persisted value is always truncated to the minute. We therefore compare only down
 * to the minute (YYYY-MM-DDTHH:mm) and ignore seconds/milliseconds, which also avoids the server's
 * varying millisecond digit count.
 * @param date the date as a string
 * @returns a date string trimmed to minute precision
 */
export function trimDate(date: string) {
    return date.slice(0, 16);
}

/**
 * Converts a snake_case word to Title Case (each word's first letter capitalized and spaces in between).
 * @param str - The snake_case word to be converted to Title Case.
 * @returns The word in Title Case.
 */
export function titleCaseWord(str: string) {
    str = str.replace('_', ' ');
    const sentence = str.toLowerCase().split(' ');
    for (let i = 0; i < sentence.length; i++) {
        sentence[i] = sentence[i][0].toUpperCase() + sentence[i].slice(1);
    }
    return sentence.join(' ');
}

/**
 * Retrieves the DOM element representing the exercise with the specified ID.
 * @param page - Playwright Page instance used during the test.
 * @param exerciseId - The ID of the exercise for which to retrieve the DOM element.
 * @returns Locator that yields the DOM element representing the exercise.
 */
export function getExercise(page: Page, exerciseId: number) {
    return page.locator(`#exercise-${exerciseId}`);
}

/**
 * Converts a title to lowercase and replaces spaces with hyphens.
 * Truncated to 20 chars so callers can prepend a prefix and still fit the server's 31-char channel name cap.
 * @param title - The title to be converted to lowercase with hyphens.
 * @returns The converted title in lowercase with hyphens.
 */
export function titleLowercase(title: string) {
    return title.replace(/\s+/g, '-').toLowerCase().slice(0, 20).replace(/-+$/g, '');
}

/**
 * Converts a boolean value to its related icon class.
 * @param boolean - The boolean value to be converted.
 * @returns The corresponding icon class
 */
export function convertBooleanToCheckIconClass(boolean: boolean) {
    const sectionInvalidIcon = '.fa-xmark';
    const sectionValidIcon = '.fa-circle-check';
    return boolean ? sectionValidIcon : sectionInvalidIcon;
}

/**
 * Convert a base64-encoded string to a `Blob`.
 *
 * This is an adaptation of the `base64StringToBlob` function from `blob-util` library.
 * Since Playwright has no access to DOM APIs, we cannot use the one in `blob-util` library as it uses `window` object.
 *
 * Example:
 *
 * ```js
 * var blob = blobUtil.base64StringToBlob(base64String);
 * ```
 * @param base64 - base64-encoded string
 * @param type - the content type (optional)
 * @returns Blob
 */
export function base64StringToBlob(base64: string, type?: string): Blob {
    const buffer = Buffer.from(base64!, 'base64');
    return new Blob([buffer], { type });
}

export async function clearTextField(textField: Locator, page?: Page) {
    // Check if this is a Monaco editor
    const isMonaco = (await textField.locator('.monaco-editor').count()) > 0 || (await textField.evaluate((el) => el.classList.contains('monaco-editor')));

    if (isMonaco) {
        // Wait for editor to be visible
        await textField.waitFor({ state: 'visible' });
        // Click directly on the Monaco editor to focus it
        await textField.click();
    } else {
        await textField.click({ force: true });
    }

    // Small delay to ensure focus
    if (page) {
        await page.waitForTimeout(300);
    }

    // Use platform-appropriate select all shortcut
    const isMac = process.platform === 'darwin';
    const selectAllKey = isMac ? 'Meta+a' : 'Control+a';
    if (page) {
        // Use page.keyboard for consistency
        await page.keyboard.press(selectAllKey);
        await page.waitForTimeout(100);
        await page.keyboard.press('Backspace');
    } else {
        await textField.press(selectAllKey);
        await textField.press('Backspace');
    }
}

/**
 * Sets the content of a Monaco editor directly using Monaco's API.
 * This approach identifies the editor by its DOM element position to reliably find the correct editor
 * when multiple editors exist on the page.
 * @param page - Playwright Page instance
 * @param containerSelector - CSS selector for the container element that contains the Monaco editor
 * @param text - The text to set in the editor
 */
export async function setMonacoEditorContent(page: Page, containerSelector: string, text: string) {
    await setMonacoEditorContentByLocator(page, page.locator(containerSelector), text);
}

/**
 * Sets the content of a Monaco editor directly using Monaco's API.
 * This variant works with a Locator that contains the Monaco editor.
 * It identifies the editor by its DOM element position to reliably find the correct editor
 * when multiple editors exist on the page.
 * @param page - Playwright Page instance
 * @param containerLocator - Locator for the container element that contains the Monaco editor
 * @param text - The text to set in the editor
 * @param formMayStillLoad - Whether the editor belongs to a form that may still be filled from the server and would then replace the text. The
 *     text is watched for two seconds in this case. Pass false for an editor whose content does not come from the server, or has already arrived.
 */
// `.monaco-editor` is Monaco's own root element. Monaco renders it itself, so there is no hook to add;
// scope it through a test id on the surrounding component rather than through further Monaco classes.
export async function setMonacoEditorContentByLocator(page: Page, containerLocator: Locator, text: string, { formMayStillLoad = true } = {}) {
    // Wait for the Monaco editor to be visible
    await containerLocator.waitFor({ state: 'visible' });
    const monacoEditor = containerLocator.locator('.monaco-editor').first();
    await monacoEditor.waitFor({ state: 'visible' });

    // Wait for Monaco to be available on window (exposed by MonacoEditorService)
    await page.waitForFunction(() => (window as any).monaco?.editor, { timeout: 10000 });

    // Identify the target Monaco instance via its DOM node reference rather than
    // screen coordinates. Bounding-box matching was fragile when hydration
    // caused layout shifts — coordinates could change mid-observation and
    // silently fall through to "last editor", which is not necessarily the
    // right one when multiple editors coexist.
    const editorHandle = await monacoEditor.elementHandle();
    if (!editorHandle) {
        throw new Error('Could not resolve Monaco editor element handle');
    }

    // When called on an /edit page, the Angular component may still be hydrating the
    // form from the server response. A setValue() that races ahead of hydration gets
    // overwritten when the API response arrives (including late arrivals after our
    // debounce wait). Retry setValue until Monaco holds our text *and keeps holding
    // it* across a sustained observation window — i.e., no late hydration will
    // clobber it after we return.
    const MAX_ATTEMPTS = 8;
    for (let attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
        // Click on the editor to ensure it's initialized + focused
        await monacoEditor.click();
        await page.waitForTimeout(100);

        const result = await page.evaluate(
            ({ newText, editorNode }) => {
                const monaco = (window as any).monaco;
                if (!monaco || !monaco.editor) {
                    return { success: false, error: 'Monaco not available' };
                }
                const editors = monaco.editor.getEditors();
                if (editors.length === 0) {
                    return { success: false, error: 'No Monaco editors registered' };
                }
                // Deterministic match: identical or contained DOM node reference.
                // No coordinate comparisons — layout shifts don't affect this.
                const findByNode = () =>
                    editors.find((e: any) => {
                        const dom = e.getDomNode();
                        return dom && (dom === editorNode || dom.contains(editorNode) || editorNode.contains(dom));
                    });
                const targetEditor = findByNode() || editors.find((e: any) => e.hasTextFocus() || e.hasWidgetFocus()) || editors[editors.length - 1];
                if (!targetEditor) {
                    return { success: false, error: `No matching Monaco editor found (${editors.length} editors registered)` };
                }
                targetEditor.setValue(newText);
                return { success: true };
            },
            { newText: text, editorNode: editorHandle },
        );

        if (!result.success) {
            throw new Error(`Failed to set Monaco editor content: ${result.error}`);
        }

        // Sustained-value check: read Monaco's value every 300ms for 2.1s. We need
        // the value to both (a) match `text` and (b) stay that way — that catches
        // late hydration that would otherwise overwrite after we return. The first
        // 1s covers the textChanged debounce (200ms, with buffer), the rest guards
        // against deferred form population. `readValue` uses the same fallback
        // chain as `setValue` above so they can never pick different editors.
        const readValue = async () =>
            page.evaluate(
                ({ editorNode }) => {
                    const monaco = (window as any).monaco;
                    const editors = monaco?.editor?.getEditors() || [];
                    const findByNode = () =>
                        editors.find((e: any) => {
                            const dom = e.getDomNode();
                            return dom && (dom === editorNode || dom.contains(editorNode) || editorNode.contains(dom));
                        });
                    const targetEditor = findByNode() || editors.find((e: any) => e.hasTextFocus() || e.hasWidgetFocus()) || editors[editors.length - 1];
                    return targetEditor?.getValue() ?? null;
                },
                { editorNode: editorHandle },
            );

        let stable = (await readValue()) === text;
        for (let i = 0; formMayStillLoad && stable && i < 7; i++) {
            await page.waitForTimeout(300);
            stable = (await readValue()) === text;
        }
        if (stable) {
            return;
        }
    }

    throw new Error(`Monaco editor did not retain the expected text after ${MAX_ATTEMPTS} attempts (likely clobbered by Angular form hydration)`);
}

export async function hasAttributeWithValue(page: Page, selector: string, value: string): Promise<boolean> {
    return page.evaluate(
        ({ selector, value }) => {
            const element = document.querySelector(selector);
            if (!element) return false;
            for (const attr of element.attributes) {
                if (attr.value === value) {
                    return true;
                }
            }
            return false;
        },
        { selector, value },
    );
}

export function parseNumber(text?: string): number | undefined {
    return text ? parseInt(text) : undefined;
}

export async function createFileWithContent(filePath: string, content: string) {
    const directory = dirname(filePath);

    if (!fs.existsSync(directory)) {
        fs.mkdirSync(directory, { recursive: true });
    }
    fs.writeFileSync(filePath, content);
}

export async function newBrowserPage(browser: Browser) {
    // serviceWorkers: 'block' mirrors the global `use` option in playwright.config.ts — manually created
    // contexts do not inherit it, and an SW-controlled page would reintroduce the getResponseBody flake.
    const context = await browser.newContext({ ignoreHTTPSErrors: true, serviceWorkers: 'block' });
    await installApiResponseCapture(context);
    const page = await context.newPage();
    await addE2EInitScript(page);
    return page;
}

/**
 * Adds init scripts that must run on every E2E page to prevent overlays from blocking
 * test interactions. This is called automatically for the main `page` fixture via
 * `baseFixtures.ts` and must also be applied to pages created by `newBrowserPage`.
 */
export async function addE2EInitScript(page: Page) {
    // Register on the context so the suppression also applies to pages created later.
    await page.context().addInitScript(() => {
        // Hide the notification popup overlay
        const injectStyle = () => {
            const style = document.createElement('style');
            // The passkey setup modal is not hidden here. It used to have a CSS backup, but that rule
            // named PrimeNG classes and stopped matching anything when the modal moved to tumaet-ui-dialog,
            // so it sat here as dead code while reading like a safety net. It cannot be reinstated as
            // written either: the replacement renders through the CDK, whose backdrop carries the same
            // cdk-overlay-dark-backdrop class as every other dialog, so hiding it would also hide the
            // dialogs tests legitimately drive. The localStorage suppression below is the mechanism.
            // An alert stays for 15 seconds on top of the page and covers the buttons below it, for example the code button of an exercise.
            // A click on such a button would wait until the alert is gone, so alerts stay visible but let clicks through. Their own buttons still work.
            style.textContent = [
                'jhi-course-notification-popup-overlay { display: none !important; }',
                'jhi-alert-overlay [data-testid="alert"] { pointer-events: none !important; }',
                'jhi-alert-overlay :is(button, jhi-close-circle) { pointer-events: auto !important; }',
            ].join('\n');
            document.head.appendChild(style);
        };
        if (document.head) {
            injectStyle();
        } else {
            document.addEventListener('DOMContentLoaded', injectStyle);
        }

        // Suppress the passkey setup modal by setting a far-future reminder date.
        try {
            const futureDate = new Date();
            futureDate.setFullYear(futureDate.getFullYear() + 10);
            localStorage.setItem('earliestSetupPasskeyReminderDate', JSON.stringify(futureDate));
        } catch {
            // localStorage may not be available on about:blank — safe to ignore
        }
    });
}

/**
 * Drags an element to a droppable element.
 * @param page - Playwright Page instance used during the test.
 * @param draggable - Locator of the element to be dragged.
 * @param droppable - Locator of the element to be dropped on.
 */
export async function drag(page: Page, draggable: Locator, droppable: Locator) {
    // The droppable of a drag-and-drop quiz is sized relative to its background image, which loads
    // asynchronously. Until that image has loaded the droppable is zero-sized, which Playwright
    // treats as not visible, so boundingBox() returns null and the drag coordinates below would be
    // computed from `null`. Wait for the element to be visible (a non-empty box) before reading it.
    await droppable.waitFor({ state: 'visible', timeout: 15_000 });
    const box = (await droppable.boundingBox())!;
    // By hovering over the droppable element, we ensure it's not hidden by any other element.
    await droppable.hover();
    await draggable.hover();

    await page.mouse.down();
    await droppable.scrollIntoViewIfNeeded();
    // we have to move to the left instead of the right, because otherwise the element is outside the box as the x coordinate of the bounding box seems a bit off
    await page.mouse.move(box.x - box.width / 2, box.y + box.height / 2, {
        steps: 5,
    });

    await page.mouse.up();
}

/*
 * Exam utility functions
 */

/**
 * Creates an exam with one exercise of the given type, lets student one take it and hand in early, and then ends the exam so that it
 * can be assessed: the exam is over including its grace period and its results are published when this returns.
 * <p>
 * The participation runs in a generous window and the deadline is only set afterwards (see {@link ExamAPIRequests.concludeExam}),
 * so a slow or loaded run cannot cut the participation short and a fast one does not wait for a guessed end date. With
 * `publishResults: false` the results stay unpublished until the test publishes them. The page is left logged in as admin.
 */
export async function prepareEndedExam(
    course: Course,
    exerciseType: ExerciseType,
    page: Page,
    numberOfCorrectionRounds: number = 1,
    publishResults: boolean = true,
    programmingAssessment?: ProgrammingAssessmentOptions,
): Promise<Exam> {
    const exam = await prepareExam(
        course,
        dayjs().add(EXAM_PARTICIPATION_WINDOW_IN_MINUTES, 'minutes'),
        exerciseType,
        page,
        numberOfCorrectionRounds,
        false,
        programmingAssessment,
    );
    await Commands.login(page, admin);
    const examAPIRequests = new ExamAPIRequests(page);
    try {
        return await examAPIRequests.concludeExam(exam, { publishResults });
    } catch (error) {
        await deleteQuietly(page, examAPIRequests, exam);
        throw error;
    }
}

/** Deletes an exam of a failed preparation as admin; a failure to delete must not hide the failure of the preparation. */
async function deleteQuietly(page: Page, examAPIRequests: ExamAPIRequests, exam: Exam) {
    try {
        await Commands.login(page, admin);
        await examAPIRequests.deleteExam(exam);
    } catch (deleteError) {
        console.warn(`[cleanup] could not delete exam ${exam.id} after a failed preparation: ${deleteError}`);
    }
}

/** How long an exam stays open while a test participates in it, before {@link prepareEndedExam} ends it. */
const EXAM_PARTICIPATION_WINDOW_IN_MINUTES = 30;

/** How the programming exercise of a prepared exam is assessed; without it, tutors assess it manually. */
export type ProgrammingAssessmentOptions = {
    assessmentType: ProgrammingExerciseAssessmentType;
    allowComplaintsForAutomaticAssessments?: boolean;
};

export async function prepareExam(
    course: Course,
    end: dayjs.Dayjs,
    exerciseType: ExerciseType,
    page: Page,
    numberOfCorrectionRounds: number = 1,
    publishResultsAtEnd: boolean = true,
    programmingAssessment?: ProgrammingAssessmentOptions,
): Promise<Exam> {
    const examAPIRequests = new ExamAPIRequests(page);
    const exerciseAPIRequests = new ExerciseAPIRequests(page);
    const examExerciseGroupCreation = new ExamExerciseGroupCreationPage(page, examAPIRequests, exerciseAPIRequests);
    const modelingExerciseEditor = new ModelingEditor(page);
    const programmingExerciseEditor = new OnlineEditorPage(page);
    const quizExerciseMultipleChoice = new MultipleChoiceQuiz(page);
    const textExerciseEditor = new TextEditorPage(page);
    const examNavigation = new ExamNavigationBar(page);
    const examStartEnd = new ExamStartEndPage(page);
    const examParticipation = new ExamParticipationPage(
        examNavigation,
        examStartEnd,
        modelingExerciseEditor,
        programmingExerciseEditor,
        quizExerciseMultipleChoice,
        textExerciseEditor,
        page,
    );

    await Commands.login(page, admin);
    const resultDate = end.add(1, 'second');
    const examConfig = {
        course,
        startDate: dayjs(),
        endDate: end,
        numberOfCorrectionRoundsInExam: numberOfCorrectionRounds,
        ...(publishResultsAtEnd ? { examStudentReviewStart: resultDate, examStudentReviewEnd: resultDate.add(5, 'minutes'), publishResultsDate: resultDate } : {}),
        gracePeriod: EXAM_GRACE_PERIOD_IN_SECONDS,
    };
    const exam = await examAPIRequests.createExam(examConfig);
    // The exam is deleted again when the preparation fails, so that a failed setup does not leave it behind for the next run.
    try {
        let additionalData = {};
        switch (exerciseType) {
            case ExerciseType.PROGRAMMING:
                additionalData = {
                    submission: cPartiallySuccessful,
                    progExerciseAssessmentType: programmingAssessment?.assessmentType ?? ProgrammingExerciseAssessmentType.SEMI_AUTOMATIC,
                    allowComplaintsForAutomaticAssessments: programmingAssessment?.allowComplaintsForAutomaticAssessments,
                    programmingLanguage: ProgrammingLanguage.C,
                    skipBuildResultCheck: true,
                };
                break;
            case ExerciseType.TEXT:
                additionalData = { textFixture: 'loremIpsum-short.txt' };
                break;
            case ExerciseType.QUIZ:
                additionalData = { quizExerciseID: 0 };
                break;
            case ExerciseType.FILE_UPLOAD:
                additionalData = { fileUploadFixture: 'pdf-test-file.pdf' };
                break;
        }

        const exercise = await examExerciseGroupCreation.addGroupWithExercise(exam, exerciseType, additionalData);
        await examAPIRequests.registerStudentForExam(exam, studentOne);
        await examAPIRequests.generateMissingIndividualExams(exam);
        await examAPIRequests.prepareExerciseStartForExam(exam);
        exercise.additionalData = additionalData;
        await makeExamSubmission(course, exam, exercise, page, examParticipation, examNavigation, examStartEnd);
        return exam;
    } catch (error) {
        await deleteQuietly(page, examAPIRequests, exam);
        throw error;
    }
}

export async function makeExamSubmission(
    course: Course,
    exam: Exam,
    exercise: Exercise,
    page: Page,
    examParticipation: ExamParticipationPage,
    examNavigation: ExamNavigationBar,
    examStartEnd: ExamStartEndPage,
) {
    await examParticipation.startParticipation(studentOne, course, exam);
    await examNavigation.openOrSaveExerciseByTitle(exercise.exerciseGroup!.title!);
    await examParticipation.makeSubmission(exercise.id!, exercise.type!, exercise.additionalData);
    await examNavigation.handInEarly();
    await examStartEnd.finishExam();
}

export async function startAssessing(
    courseID: number,
    examID: number,
    timeout: number,
    examManagement: ExamManagementPage,
    courseAssessment: CourseAssessmentDashboardPage,
    exerciseAssessment: ExerciseAssessmentDashboardPage,
    toggleSecondRound: boolean = false,
    isFirstTimeAssessing: boolean = true,
) {
    await examManagement.openAssessmentDashboard(courseID, examID, timeout);
    await courseAssessment.clickExerciseDashboardButton(0, timeout);
    if (toggleSecondRound) {
        await exerciseAssessment.toggleSecondCorrectionRound();
    }
    if (isFirstTimeAssessing) {
        await exerciseAssessment.clickHaveReadInstructionsButton();
    }
    await exerciseAssessment.clickStartNewAssessment();
    exerciseAssessment.getLockedMessage();
}

/**
 * Asserts that nothing on the page can be scrolled past the Apollon canvas.
 *
 * The canvas captures the wheel, so anything parked below it inside a scrolling ancestor is
 * unreachable: the reader scrolls, the diagram zooms, and the content underneath never arrives.
 *
 * Only ancestors are checked — a panel that scrolls beside the canvas is fine, since reaching it
 * never means scrolling past the diagram. Do not call this on the exercise create/edit form, which
 * is a form first and runs the editor with Apollon's scroll lock engaged so the wheel reaches the page.
 */
export async function expectNoScrollPastApollonCanvas(page: Page) {
    const canvas = page.locator('.apollon-editor').first();
    await expect(canvas).toBeVisible();

    const overflowing = await canvas.evaluate((element) => {
        const describe = (node: Element) =>
            node.tagName.toLowerCase() +
            (node.id ? `#${node.id}` : '') +
            (typeof node.className === 'string' && node.className.trim() ? `.${node.className.trim().split(/\s+/)[0]}` : '');

        const offenders: string[] = [];
        for (let node: Element | null = element; node; node = node.parentElement) {
            const scrolls = node.scrollHeight > node.clientHeight + 1;
            if (!scrolls) {
                continue;
            }
            const overflowY = getComputedStyle(node).overflowY;
            const isScrollContainer = overflowY === 'auto' || overflowY === 'scroll' || node === document.documentElement || node === document.body;
            if (isScrollContainer) {
                offenders.push(`${describe(node)} overflows by ${node.scrollHeight - node.clientHeight}px`);
            }
        }
        return offenders;
    });

    expect(overflowing, 'content below the Apollon canvas forces the page to scroll').toEqual([]);
}

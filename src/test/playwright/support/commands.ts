import { UserCredentials } from './users';
import { Locator, Page, errors, expect } from '@playwright/test';
import { StudentParticipationDTO } from 'app/exercise/shared/entities/participation/student-participation.dto';
import { ExerciseAPIRequests } from './requests/ExerciseAPIRequests';
import { readUntil } from './polling';
import { annotateRecovery } from './recovery';

/**
 * A class that encapsulates static helper command methods.
 */
export class Commands {
    /**
     * Logs in via API authentication.
     * @param page - Playwright page object.
     * @param credentials - UserCredentials object containing username and password.
     * @param url - Optional URL to navigate to after successful login.
     */
    static login = async (page: Page, credentials: UserCredentials, url?: string): Promise<void> => {
        // A new page has no session to end.
        if (await Commands.hasSession(page)) {
            await Commands.logout(page);
        }
        await page.context().clearCookies();
        const { username, password } = credentials;
        // The server may still be starting on a node, and the cookie of the answer has to be in the context before the page loads. Any other failure,
        // e.g. a wrong password, is final.
        let status = 0;
        await expect(async () => {
            const response = await page.request.post(`api/core/public/authenticate`, { data: { username, password, rememberMe: true } });
            status = response.status();
            expect(status).toBeLessThan(500);
            expect((await Commands.hasSession(page)) || status !== 200, 'the login sets the jwt cookie').toBe(true);
        }).toPass({ intervals: [1500, 3000], timeout: 30_000 });
        expect(status, `login of ${username}`).toBe(200);

        if (url) {
            // page.goto triggers a full document navigation, which re-bootstraps Angular and the
            // APP_INITIALIZER fetches /api/core/public/account with the freshly-set JWT cookie.
            // Even so, under heavy parallel load we have observed Angular components occasionally
            // rendering with the previous user's cached identity (the AccountService userIdentity
            // signal is initialized from APP_INITIALIZER but a stale Angular state from the prior
            // route can persist briefly). Verify the navbar shows the expected user before letting
            // the test interact with the page; if not, force a hard reload to discard any cached
            // SPA state and re-bootstrap from scratch.
            await page.goto(url);
            await Commands.verifyAuthenticatedAs(page, credentials);
            // Under heavy multi-node CI load the post-goto URL has been observed to drift to
            // a bare /courses (the Angular auth/router fall-back when a lazy route chunk fails
            // to resolve). Detect that specific drift and re-issue the goto so callers actually
            // land on the target URL rather than the fall-back. We only act on the bare
            // /courses pathname — other URL transformations (e.g. trailing slashes, querystring
            // additions, redirects to legitimate sub-routes) are left alone.
            if (Commands.driftedToCoursesFallback(url, page.url())) {
                annotateRecovery(`login: landed on /courses instead of ${url}; navigating again`);
                await page.goto(url);
            }
        }
    };

    private static async hasSession(page: Page): Promise<boolean> {
        return (await page.context().cookies()).some(({ name, value }) => name === 'jwt' && value !== '');
    }

    /**
     * Whether the page currently sits on the route that was asked for.
     * <p>
     * Only the path is compared. A reload re-bootstraps the app, and several pages rewrite their own query
     * parameters afterwards, so requiring the full URL to match would report a failed restore for a page that
     * did come back correctly. The path is what distinguishes the requested route from the `/courses`
     * fallback, from an authentication redirect, and from anywhere else the router may land.
     *
     * @param requestedUrl the url the caller asked for, absolute or relative
     * @param currentUrl   the url the page is on now
     */
    static isOnRequestedRoute(requestedUrl: string, currentUrl: string): boolean {
        // The app opens an exercise under its type as soon as the student takes part in it: `exercises/1` becomes `exercises/quiz-exercises/1/live`.
        const normalize = (path: string) => (path.length > 1 ? path.replace(/\/$/, '') : path).replace(/\/exercises\/[a-z-]+-exercises\/(?=\d)/, '/exercises/');
        const requestedAbsolute = requestedUrl.startsWith('http') ? new URL(requestedUrl) : new URL(requestedUrl, currentUrl);
        const requested = normalize(requestedAbsolute.pathname);
        const current = normalize(new URL(currentUrl).pathname);
        // A child of the requested route still counts as being on it: the page of an exercise also becomes
        // `.../<id>/code-editor/<participationId>` by itself, and going back to the parent would only repeat that.
        //
        // Deliberately not relaxed further: "any path that is not /courses" would report an authentication
        // redirect as a successful restore, and the caller would then poll for content it can never reach.
        return current === requested || current.startsWith(requested + '/');
    }

    /**
     * Detects the specific lazy-chunk-load fallback where Angular routes the page to a bare
     * `/courses` after a navigation to a different intended URL. Returns true only when
     * the caller-requested URL does not lead to the bare `/courses` by itself and the current
     * URL has resolved to exactly that fall-back.
     *
     * Public so the single source of truth for this heuristic can be reused by the
     * `page.goto` render-check wrapper in `support/fixtures.ts` rather than duplicating it.
     */
    static driftedToCoursesFallback(requestedUrl: string, currentUrl: string): boolean {
        const currentPath = new URL(currentUrl).pathname;
        const isOnCoursesFallback = /^\/courses\/?$/.test(currentPath);
        if (!isOnCoursesFallback) {
            return false;
        }
        // Whoever asks for /courses, or for the root that redirects there, is where they want to be.
        const requestedAbsolute = requestedUrl.startsWith('http') ? new URL(requestedUrl) : new URL(requestedUrl, currentUrl);
        return !/^\/(courses\/?)?$/.test(requestedAbsolute.pathname);
    }

    /**
     * After page.goto, the navbar must render the just-authenticated user. Wait for
     * #account-menu to show the expected login. If a stale identity persists past the first
     * verification window, force a full page reload to rebuild Angular from scratch — this is
     * cheaper than retrying the whole login and reliably recovers from the rare race.
     * <p>
     * Routes that legitimately do not render a navbar (exam participation, problem-statement
     * standalone, LTI iframe) are detected by URL pattern and skipped — there is nothing
     * observable to verify against on those routes.
     * <p>
     * If the route SHOULD have a navbar but the navbar never attaches, the SPA's lazy-loaded
     * route module likely failed to chunk-load (a common symptom under heavy parallel load:
     * the page renders only the app shell and footer). We force one full reload to retry the
     * chunk fetch before giving up.
     */
    private static verifyAuthenticatedAs = async (page: Page, credentials: UserCredentials): Promise<void> => {
        const accountMenu = page.locator('#account-menu');
        const expectsNavbar = !Commands.isNoNavbarRoute(page.url());

        const attachedWithin = async (timeout: number): Promise<boolean> =>
            accountMenu
                .waitFor({ state: 'attached', timeout })
                .then(() => true)
                .catch(() => false);

        if (!(await attachedWithin(5_000))) {
            if (!expectsNavbar) {
                // Legitimate no-navbar route — there is nothing to verify.
                return;
            }
            // Navbar missing on a route that should have one ⇒ chunk-load failure or other
            // bootstrap glitch. Reload to retry; this typically recovers in one round-trip.
            annotateRecovery(`login: the navigation bar did not appear at ${page.url()}; reloading`);
            await page.reload();
            if (!(await attachedWithin(30_000))) {
                // Reload did not help — fall through so the calling test surfaces a useful
                // error against the missing target element rather than failing here.
                return;
            }
        }

        // Use a word-boundary regex rather than `toContainText(username)`. Plain substring
        // matching silently passes on the exact race this helper exists to catch: in the
        // instructor→studentOne transition the navbar still showing `artemis_test_user_16`
        // contains `artemis_test_user_1` as a prefix, so the substring assertion would pass
        // against the stale identity. `\b` after the user index (digit/underscore are word
        // chars) anchors the match to the full token.
        const escaped = credentials.username.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
        const expectedUser = new RegExp(`\\b${escaped}\\b`);
        const containsExpectedUser = async () => {
            try {
                await expect(accountMenu).toContainText(expectedUser, { timeout: 15000 });
                return true;
            } catch {
                return false;
            }
        };
        if (await containsExpectedUser()) {
            return;
        }
        // Mismatch — the SPA bootstrapped before the new JWT was committed to Angular's
        // AccountService cache. Hard-reload to rebuild against the now-current cookie.
        annotateRecovery(`login: the navigation bar does not show ${credentials.username}; reloading`);
        await page.reload();
        await expect(accountMenu).toContainText(expectedUser, { timeout: 30000 });
    };

    /**
     * Routes whose route component intentionally suppresses the app navbar — exam
     * participation, problem-statement standalone view, LTI launch views, quiz/exercise
     * "live" or "participate" views, and exam conduction. The login verification helper
     * skips navbar checks on these routes so we do not pay a reload overhead on tests
     * targeting them.
     *
     * Note: Artemis LTI routes are mounted at `/lti/{launch|dynamic-registration|select-content|...}`
     * (`app.routes.ts` `path: 'lti'`); the literal `lti13` only appears in API endpoint
     * paths (`/api/lti/public/lti13/...`), not in router URLs.
     */
    static isNoNavbarRoute(url: string): boolean {
        return /\/exam-participation\/|\/problem-statement\/|\/lti\/(?:launch|dynamic-registration|select-content)\b|\/exercises\/[^/]+\/live\b|\/exercises\/[^/]+\/participate\b|\/exams\/\d+\/.+\/conduction/.test(
            url,
        );
    }

    static logout = async (page: Page): Promise<void> => {
        // The page may have no session, or one that has ended.
        await page.request.post('api/core/public/logout', { failOnStatusCode: false });
    };

    /**
     * How long a restored route gets to prove it stayed off the `/courses` fallback.
     * <p>
     * Short on purpose: this only covers the router resolving the lazy route it was just sent to, and
     * the common case — the navigation landed where it was asked to — returns immediately.
     */
    private static readonly ROUTE_RESTORE_TIMEOUT = 15_000;

    /**
     * How long the page has to stay on a route before it counts as restored.
     * <p>
     * The drift this whole mechanism guards against happens *after* the document has loaded: the router
     * resolves the lazy route, the chunk fails, and only then does the URL change to `/courses`. Reading the
     * URL once therefore reports success for a page that is about to leave the route again.
     * <p>
     * Kept short because a healthy reload pays it too, and because the fallback redirect follows the load
     * closely rather than arbitrarily later.
     */
    private static readonly ROUTE_SETTLE_TIMEOUT = 1_000;

    /**
     * Whether the page is on the requested route and is still on it {@link ROUTE_SETTLE_TIMEOUT} later.
     * <p>
     * `waitForURL` resolves the moment its predicate holds, so it cannot express "and keeps holding". Waiting
     * for the opposite does: a redirect away resolves the wait, and nothing happening times out. Playwright
     * reports the router's same-document navigation, so the fallback redirect is observed rather than missed.
     *
     * @param page        the page to observe
     * @param expectedUrl the url the caller asked for
     */
    private static holdsRequestedRoute = async (page: Page, expectedUrl: string): Promise<boolean> => {
        if (!Commands.isOnRequestedRoute(expectedUrl, page.url())) {
            return false;
        }
        try {
            await page.waitForURL((url) => !Commands.isOnRequestedRoute(expectedUrl, url.toString()), { timeout: Commands.ROUTE_SETTLE_TIMEOUT });
            return false;
        } catch (error) {
            // Only the timeout means the route held. Anything else — a closed page above all — is not a
            // restored route, and reporting one would send the caller back to polling for content it can
            // never see.
            return error instanceof errors.TimeoutError;
        }
    };

    /**
     * Re-navigates to {@link expectedUrl} if the page has landed on the bare `/courses` fallback instead,
     * and reports whether the page is on the expected route afterwards.
     * <p>
     * A reload re-bootstraps the SPA from scratch. When a lazy route chunk fails to resolve — a known
     * symptom under heavy parallel CI load — the router falls back to `/courses`, and nothing ever
     * navigates back. Any assertion about route-specific content then waits for an element that cannot
     * exist, and every further reload re-loads the fallback, so a retry loop makes it worse rather than
     * better. Restoring the route explicitly turns that dead end into one more attempt.
     * <p>
     * The document being loaded is not the readiness signal to wait for: `load` fires once the shell and
     * its resources have arrived, while the router may still be resolving the lazy route — and it lands
     * back on the fallback when that resolution fails again. The URL is what separates a restored route
     * from a page that merely finished loading, so that is what this waits on, and it has to still be the
     * requested one a moment later rather than only at the instant it is read.
     */
    static restoreRouteIfDrifted = async (page: Page, expectedUrl: string): Promise<boolean> => {
        if (await Commands.holdsRequestedRoute(page, expectedUrl)) {
            return true;
        }
        // Deliberately not "anything that is not the fallback": an authentication redirect, or any other route
        // the app decides on, would otherwise be reported as a successful restore, and the caller would keep
        // polling for route-specific content that cannot appear there.
        await page.goto(expectedUrl);
        const arrived = await page
            .waitForURL((url) => Commands.isOnRequestedRoute(expectedUrl, url.toString()), { timeout: Commands.ROUTE_RESTORE_TIMEOUT })
            .then(() => true)
            .catch(() => false);
        // Arriving is not the same as staying: the re-navigation can hit the same lazy-chunk failure and drop
        // back to the fallback, which is precisely the case the caller needs reported as a failed restore.
        return arrived && (await Commands.holdsRequestedRoute(page, expectedUrl));
    };

    /**
     * Reloads the page, then restores the route if the reload drifted to the `/courses` fallback.
     * Returns whether the page ended up on the expected route.
     * <p>
     * Pass {@link expectedUrl} when reloading in a loop: the URL the loop started on is the one to
     * return to, whereas the URL immediately before a later reload may already be the fallback.
     * Defaults to the current URL, which is what a single reload wants.
     *
     * @see restoreRouteIfDrifted for why the fallback is a dead end without this.
     */
    static reloadAndRestoreRoute = async (page: Page, expectedUrl?: string): Promise<boolean> => {
        const targetUrl = expectedUrl ?? page.url();
        await page.reload();
        return Commands.restoreRouteIfDrifted(page, targetUrl);
    };

    /** Reloads the page until the element is visible. Only for data that the page does not update by itself. */
    static reloadUntilFound = async (page: Page, locator: Locator, interval = 10000, timeout = 60000) => {
        // Every reload returns to the route on which the wait started, so a drift to the /courses fallback costs one attempt instead of the whole time.
        const requestedUrl = page.url();
        let isFirstAttempt = true;
        await expect(async () => {
            if (!isFirstAttempt) {
                await Commands.reloadAndRestoreRoute(page, requestedUrl);
            }
            isFirstAttempt = false;
            await expect(locator).toBeVisible({ timeout: interval });
        }).toPass({ intervals: [0], timeout });
    };

    /** Reloads the page until the element contains the text, see {@link reloadUntilFound}. */
    static reloadUntilTextFound = async (page: Page, locator: Locator, expectedText: string | RegExp, interval = 5000, timeout = 60000) => {
        await Commands.reloadUntilFound(page, locator.filter({ hasText: expectedText }), interval, timeout);
    };

    /** The number of build results of all submissions of a participation. */
    static countBuildResults = (participation: StudentParticipationDTO): number =>
        (participation.submissions ?? []).reduce((sum, submission) => sum + (submission.results?.length ?? 0), 0);

    /**
     * Waits until an exercise's participation stops gaining build results.
     *
     * waitForExerciseBuildToFinish returns as soon as one more result than it started with exists, which is not the
     * same as the exercise being idle. An exam programming exercise receives two builds - the scheduled
     * after-due-date one and an on-demand instructor trigger - so the first return can leave a second result still
     * being written. Anything that then mutates the participation, such as submitting a manual assessment, races
     * that write and is rejected.
     *
     * @param quietMs how long the result count has to stay unchanged before the exercise counts as settled
     */
    static waitForExerciseResultsToSettle = async (exerciseAPIRequests: ExerciseAPIRequests, exerciseId: number, kind: 'course' | 'exam', quietMs = 8000): Promise<number> => {
        let lastCount: number | undefined;
        let lastChange = Date.now();
        return await readUntil(
            `the build results of exercise ${exerciseId} settle`,
            async () => {
                // A failed read says nothing about whether results still arrive, so the quiet time starts again after it.
                const previousCount = lastCount;
                lastCount = undefined;
                const count = Commands.countBuildResults(await exerciseAPIRequests.getProgrammingExerciseParticipation(exerciseId, kind));
                if (count !== previousCount) {
                    lastChange = Date.now();
                }
                lastCount = count;
                return count;
            },
            () => Date.now() - lastChange >= quietMs,
        );
    };

    /**
     * Waits until the first participation of an exercise has at least the given number of build results.
     *
     * @param exerciseAPIRequests - the requests of a user who may see the participations of the exercise.
     * @param exerciseId - ID of the exercise to wait for.
     * @param minResults - the number of build results to wait for.
     * @param kind - whether the exercise belongs to a course or to an exam.
     */
    static waitForExerciseBuildToFinish = async (exerciseAPIRequests: ExerciseAPIRequests, exerciseId: number, minResults: number, kind: 'course' | 'exam') => {
        await readUntil(
            `${minResults} build results of exercise ${exerciseId}`,
            async () => Commands.countBuildResults(await exerciseAPIRequests.getProgrammingExerciseParticipation(exerciseId, kind)),
            (count) => count >= minResults,
        );
    };

    /** The ID of the newest build result of a participation, or null when it has none. */
    static latestResultId = (participation: StudentParticipationDTO): number | null => {
        const ids = (participation.submissions ?? []).flatMap((submission) => submission.results ?? []).map((result) => result.id);
        return ids.length > 0 ? Math.max(...ids) : null;
    };

    /**
     * Waits for the build of a specific participation to finish.
     * This method uses a student-accessible endpoint (by participation ID).
     * Use this when logged in as a student who owns the participation.
     *
     * The wait ends with a result whose ID differs from the newest one before the build. The number of results would not do: when the build finishes
     * before the first read, it never changes again.
     *
     * @param exerciseAPIRequests - ExerciseAPIRequests object.
     * @param participationId - ID of the participation to wait for.
     * @param interval - Interval in milliseconds between checks.
     * @param timeout - Timeout in milliseconds to wait for the build to finish.
     * @param initialResultId - Latest result ID before the build starts. Pass null when there was no previous result; omit to let this helper take the snapshot.
     */
    static waitForParticipationBuildToFinish = async (
        exerciseAPIRequests: ExerciseAPIRequests,
        participationId: number,
        interval?: number,
        timeout?: number,
        initialResultId?: number | null,
    ): Promise<StudentParticipationDTO> => {
        const previousResultId =
            initialResultId === undefined ? Commands.latestResultId(await exerciseAPIRequests.getParticipationWithLatestResult(participationId)) : initialResultId;
        return await readUntil(
            `a build result of participation ${participationId} that is newer than ${previousResultId}`,
            () => exerciseAPIRequests.getParticipationWithLatestResult(participationId),
            (participation) => ![null, previousResultId].includes(Commands.latestResultId(participation)),
            { interval, timeout },
        );
    };

    static toggleSidebar = async (page: Page) => {
        await page.keyboard.press('Control+m');
    };
}

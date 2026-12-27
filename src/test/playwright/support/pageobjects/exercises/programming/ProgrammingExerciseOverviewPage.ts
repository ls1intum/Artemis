import { expect, Locator, Page } from '@playwright/test';
import { StudentParticipationDTO } from 'app/exercise/shared/entities/participation/student-participation.dto';
import { UserCredentials } from '../../../users';
import { Commands } from '../../../commands';
import { RELOAD_RENDER_TIMEOUT } from '../../../timeouts';
import { CourseOverviewPage } from '../../course/CourseOverviewPage';
import { readResponseJson } from '../../../utils';

export class ProgrammingExerciseOverviewPage {
    private static readonly NON_ZERO_RESULT_SCORE_PATTERN = /(?:[1-9]\d*(?:\.\d+)?|0\.\d*[1-9]\d*)%/;

    private readonly page: Page;
    private readonly courseOverview: CourseOverviewPage;

    constructor(page: Page, courseOverview: CourseOverviewPage) {
        this.page = page;
        this.courseOverview = courseOverview;
    }

    /**
     * Opens the exercise and checks the score in its header. Call it once the build has finished, see `waitForParticipationBuildToFinish`.
     */
    async checkResultScore(courseId: number, exerciseId: number, expectedResult: string) {
        await this.page.goto(`/courses/${courseId}/exercises/${exerciseId}`);
        // Accept any non-zero score rather than an exact string match, consistent with verifyResultScore. A '0%' expectation is matched literally.
        const textPattern = ProgrammingExerciseOverviewPage.buildResultScorePattern(expectedResult);
        await expect(this.page.getByTestId('exercise-status').locator('#result-score')).toContainText(textPattern, { timeout: RELOAD_RENDER_TIMEOUT });
    }

    static buildResultScorePattern(expectedResult: string): string | RegExp {
        const isZeroExpected = expectedResult === '0%' || expectedResult === '0';
        return isZeroExpected ? '0%' : ProgrammingExerciseOverviewPage.NON_ZERO_RESULT_SCORE_PATTERN;
    }

    async startParticipation(courseId: number, exerciseId: number, credentials: UserCredentials): Promise<number> {
        await Commands.login(this.page, credentials, `/courses/${courseId}/exercises/${exerciseId}`);
        const startButton = this.courseOverview.getStartExerciseButton(exerciseId);
        await Commands.reloadUntilFound(this.page, startButton);
        const responsePromise = this.page.waitForResponse(
            (resp) => resp.url().includes(`/exercises/${exerciseId}/participations`) && resp.request().method() === 'POST' && resp.status() === 201,
        );
        await startButton.click();
        const response = await responsePromise;
        const participation = await readResponseJson(response);
        if (!participation?.id) {
            throw new Error(`[startParticipation] Participation response missing id for exercise ${exerciseId}. Response: ${JSON.stringify(participation)}`);
        }
        await this.waitForEditor(exerciseId, participation.id);
        return participation.id;
    }

    /**
     * Waits until the exercise page has moved a student with a participation to the page with the online editor. Both pages show the same
     * header, so a click on the first one gets lost with it.
     */
    async waitForEditor(exerciseId: number, participationId: number) {
        await this.page.waitForURL(`**/programming-exercises/${exerciseId}/code-editor/${participationId}`);
    }

    async openCloneMenu(cloneMethod: GitCloneMethod, codeButton?: Locator) {
        const authenticationMethodTestId = {
            [GitCloneMethod.httpsWithToken]: 'authentication-method-token',
            [GitCloneMethod.ssh]: 'authentication-method-ssh',
        };

        await (codeButton ?? this.getCodeButton()).click();
        await this.getRepositoryActionsDialog().getByTestId('authentication-method-menu-trigger').click();
        await this.page.getByTestId(authenticationMethodTestId[cloneMethod]).click();
    }

    /** Dismisses repository actions without clicking the trigger covered by the popover backdrop. */
    async closeCloneMenu() {
        const dialog = this.getRepositoryActionsDialog();
        if (await dialog.isVisible()) {
            await dialog.press('Escape');
        }
        await expect(dialog).toBeHidden();
    }

    /**
     * Reads the clone URL from the code popover, waiting until it belongs to the selected clone method.
     * <p>
     * The popover keeps showing the previously selected URL until the switch has propagated through its async
     * re-render, so a URL read too early is the wrong one. An ssh test then cloned the https URL, which carries no
     * credentials, and the server rejected it as invalid credentials - a failure that reads like a broken token but
     * is only a stale read.
     *
     * @param cloneMethod the clone method whose URL is expected to be on screen.
     */
    async getCloneUrl(cloneMethod: GitCloneMethod = GitCloneMethod.httpsWithToken) {
        const cloneUrl = this.getRepositoryActionsDialog().getByTestId('clone-url');
        await expect.poll(async () => this.cloneUrlBelongsTo(cloneMethod, (await cloneUrl.innerText()).trim()), { timeout: 15000 }).toBeTruthy();
        return (await cloneUrl.innerText()).trim();
    }

    /**
     * Whether the displayed clone URL is the one of the given method. The token URL carries the login and the token in its
     * credentials, so the check waits for them: the popover keeps showing the URL left over from a previous selection until
     * the switch has propagated.
     */
    private cloneUrlBelongsTo(cloneMethod: GitCloneMethod, url: string): boolean {
        if (cloneMethod === GitCloneMethod.ssh) {
            return url.startsWith('ssh://');
        }
        if (!url.startsWith('http')) {
            return false;
        }
        // `//login:token@host`
        return /\/\/[^/@]+:[^/@]+@/.test(url);
    }

    async copyCloneUrl(cloneMethod: GitCloneMethod = GitCloneMethod.httpsWithToken, codeButton?: Locator) {
        if (cloneMethod !== GitCloneMethod.httpsWithToken) {
            return await this.getCloneUrl(cloneMethod);
        }
        const codeButtonLocator = codeButton ?? this.getCodeButton();
        await this.page.context().grantPermissions(['clipboard-read', 'clipboard-write']);
        const popover = this.getRepositoryActionsDialog();
        if (!(await popover.isVisible())) {
            await codeButtonLocator.click();
        }
        // The button is enabled once the token is part of the URL.
        await this.getCloneUrlButton().click({ timeout: 30_000 });
        return await this.page.evaluate(() => navigator.clipboard.readText());
    }

    getCodeButton() {
        return this.page.getByTestId('code-button');
    }

    getExerciseDetails() {
        return this.page.locator('#course-exercise-details');
    }

    getCloneUrlButton() {
        return this.getRepositoryActionsDialog().getByTestId('copy-repository-url');
    }

    private getRepositoryActionsDialog() {
        return this.page.getByRole('dialog', { name: /repository actions/i });
    }

    /**
     * Verifies the build result score from the participation data returned by API.
     * For "successful" submissions (expectedResult contains a non-zero %), verifies
     * that the score is > 0. For "build error" submissions (expectedResult is "0%"),
     * verifies score is 0. Exact percentages can vary between CI environments due to
     * sanitizer test behavior (e.g., TestOutputLSan fails on ARM64 Docker).
     */
    static verifyResultScore(participation: StudentParticipationDTO, expectedResult: string) {
        const results = (participation.submissions ?? []).flatMap((submission) => submission.results ?? []).sort((a, b) => b.id - a.id);
        const score = results[0]?.score;
        if (expectedResult === '0%' || expectedResult === '0') {
            expect(score, `score of participation ${participation.id}, whose build fails`).toBe(0);
        } else {
            expect(score, `score of participation ${participation.id}`).toBeGreaterThan(0);
        }
    }
}

export enum GitCloneMethod {
    httpsWithToken = 'https with token',
    ssh = 'ssh',
}

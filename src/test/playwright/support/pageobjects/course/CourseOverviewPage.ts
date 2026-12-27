import { Locator, Page, expect } from '@playwright/test';
import { RELOAD_RENDER_TIMEOUT } from '../../timeouts';

/**
 * A class which encapsulates UI selectors and actions for the Course Overview page (/courses/*).
 */
export class CourseOverviewPage {
    private readonly page: Page;

    constructor(page: Page) {
        this.page = page;
    }

    /**
     * Initiates the start of an exercise given its ID.
     * @param exerciseId The ID of the exercise to start.
     */
    async startExercise(exerciseId: number) {
        await this.getStartExerciseButton(exerciseId).click();
    }

    /**
     * Starts a practice attempt for an ended quiz via the dedicated "Start practice" action button in the exercise
     * header. Works for both the first attempt and subsequent attempts (the button reappears after each submit).
     * @param exerciseId The id of the quiz exercise to practice.
     */
    async startQuizPractice(exerciseId: number) {
        const startButton = this.getStartPracticeButton(exerciseId);
        await startButton.click();
        // The button is only shown while no attempt is running, so the question below belongs to the new attempt.
        await expect(startButton).toBeHidden();
        await expect(this.page.locator('#question0')).toBeVisible();
    }

    getStartPracticeButton(exerciseId: number) {
        return this.page.locator(`#quiz-start-practice-${exerciseId}`);
    }

    /**
     * Retrieves the Locator for an exercise card by its title.
     * @param exerciseName title of the exercise.
     * @returns The Locator for the exercise card.
     */
    getExercise(exerciseName: string): Locator {
        return this.page.locator('#test-sidebar-card-medium').getByText(exerciseName);
    }

    /** Filters the exercises in the sidebar. The search opens all groups, so every match is shown. */
    async searchExercise(text: string) {
        await this.page.locator('jhi-sidebar').getByRole('searchbox').fill(text);
    }

    /**
     * Retrieves the Locator for the button opening running exercise with the given ID.
     * @param exerciseId The ID of the exercise.
     * @returns The Locator for the button opening running exercise.
     */
    getOpenRunningExerciseButton(exerciseId: number) {
        return this.page.locator(`#open-exercise-${exerciseId}`);
    }
    /**
     * Retrieves the Locator for the start exercise button by its ID.
     * @param exerciseId The ID of the exercise.
     * @returns The Locator for the start exercise button.
     */
    getStartExerciseButton(exerciseId: number) {
        return this.page.locator(`#start-exercise-${exerciseId}`);
    }

    /**
     * Enters an exercise participation regardless of whether it still has to be started.
     *
     * For a TEAM exercise the participation belongs to the whole team, so as soon as one member starts
     * it, every other member's open page is pushed a participation update over the websocket and
     * navigated straight into the participation (the editor) — where neither "Start exercise" nor
     * "Open exercise" exists any more. A second member calling {@link startExercise} therefore waits
     * for a button that is already gone and times out. The failure was timing-dependent, because it
     * only happened once the update had arrived.
     *
     * This helper is defined by its outcome instead: end up in the participation view. If the page is
     * already there, there is nothing to click; otherwise click whichever button is present, tolerating
     * a lost race against that navigation.
     *
     * @param exerciseId The ID of the exercise to enter.
     */
    async startOrOpenExercise(exerciseId: number) {
        if (this.isInParticipationView()) {
            return;
        }
        const button = this.getStartExerciseButton(exerciseId).or(this.getOpenRunningExerciseButton(exerciseId)).first();
        try {
            await button.click({ timeout: 30_000 });
        } catch (error) {
            // The click races the websocket participation update: if it lands first this page has
            // already navigated into the editor and both buttons are gone, so the click fails on a
            // detached/absent element. Being in the participation view is the outcome we wanted.
            if (!this.isInParticipationView()) {
                throw error;
            }
        }
    }

    /** True once this page shows an exercise participation (the editor), rather than the exercise details. */
    private isInParticipationView(): boolean {
        return this.page.url().includes('/participate/');
    }

    /**
     * Verifies that the result badge for the given exercise renders with the expected score in the course-overview
     * sidebar card. This exercises the `isInSidebarCard` placement of {@code jhi-result} (rendered via
     * {@code jhi-updating-result}, non-clickable, no completion timestamp), which the code-editor / exercise-header
     * placements do not cover. Call this after the build/assessment has completed.
     * @param courseId The id of the course to open.
     * @param exerciseTitle The title of the exercise whose sidebar card to check.
     * @param expectedResult The expected result score text (or pattern) shown in the badge.
     */
    async checkExerciseResultInSidebar(courseId: number, exerciseTitle: string, expectedResult: string | RegExp) {
        await this.page.goto(`/courses/${courseId}/exercises`);
        await expect(this.getExerciseSidebarCard(exerciseTitle).locator('#result-score')).toContainText(expectedResult, { timeout: RELOAD_RENDER_TIMEOUT });
    }

    /**
     * Returns the sidebar card element for the given exercise (the `#test-sidebar-card-medium` entry whose text
     * contains the title). Useful for asserting live, websocket-driven state transitions of its result badge
     * without re-navigating.
     * @param exerciseTitle The title of the exercise whose sidebar card to locate.
     */
    getExerciseSidebarCard(exerciseTitle: string): Locator {
        return this.page.locator('#test-sidebar-card-medium', { hasText: exerciseTitle }).first();
    }

    /**
     * Navigates to the Exams tab on the course overview page.
     */
    async openExamsTab() {
        await this.page.locator('#exam-tab').click();
    }

    /**
     * Verifies that the exercise title is shown in the exercise header.
     * @param exerciseTitle The expected exercise title.
     */
    async shouldShowExerciseTitleInHeader(exerciseTitle: string): Promise<void> {
        await expect(this.page.locator('#exercise-header').getByText(exerciseTitle)).toBeVisible();
    }

    /**
     * Verifies that the problem statement panel is visible.
     */
    async shouldShowProblemStatement(): Promise<void> {
        await expect(this.page.locator('#problem-statement')).toBeVisible();
    }

    /**
     * Clicks the submit button in the shared exercise header and waits for the API response.
     * @param apiPattern The URL pattern of the submission API endpoint to wait for.
     */
    async submitExercise(apiPattern: string) {
        const responsePromise = this.page.waitForResponse(apiPattern);
        await this.page.locator('#submit-exercise, [data-testid="submit-exercise-popover"]').first().click();
        return await responsePromise;
    }
}

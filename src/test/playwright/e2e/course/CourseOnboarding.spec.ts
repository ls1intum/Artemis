import dayjs from 'dayjs';
import { test } from '../../support/fixtures';
import { Fixtures } from '../../fixtures/fixtures';
import { Course } from 'app/course/shared/entities/course.model';
import { admin } from '../../support/users';
import { expect } from '@playwright/test';
import { generateUUID } from '../../support/utils';
import { BASE_API } from '../../support/constants';

const COURSE_UPDATE_BASE = `${BASE_API}/course/courses`;

test.describe('Course onboarding wizard', { tag: '@fast' }, () => {
    let course: Course;

    test.beforeEach('Create course', async ({ login, courseManagementAPIRequests }) => {
        await login(admin, '/');
        const uid = generateUUID();
        course = await courseManagementAPIRequests.createCourse({ courseName: 'Onboarding ' + uid, courseShortName: 'pw' + uid });
    });

    test('The approval link and course overview open preparation, with a personal dismiss and reopen action', async ({ page }) => {
        await page.goto(`/course-management/${course.id}/onboarding`);
        await expect(page.getByTestId('course-preparation')).toBeVisible();
        await expect(page.getByTestId('preparation-create-exercise')).toBeVisible();
        await page.getByTestId('preparation-dismiss').click();
        await page.goto(`/course-management/${course.id}`);
        await expect(page.getByTestId('preparation-reopen')).toBeVisible();
        await page.getByTestId('preparation-reopen').click();
        await expect(page.getByTestId('preparation-create-exercise')).toBeVisible();
    });

    for (const type of ['text', 'file-upload'] as const) {
        test(`Creates the first ${type} assignment in Simple mode and shows its release and student access`, async ({
            page,
            exerciseForm,
            textExerciseCreation,
            fileUploadExerciseCreation,
        }) => {
            await page.goto(`/course-management/${course.id}`);
            await page.getByTestId('preparation-create-exercise').click();
            await page.getByTestId(`create-${type}-exercise`).click();

            await expect(exerciseForm.modeSwitch.getByRole('button', { name: 'Simple mode', exact: true })).toHaveAttribute('aria-pressed', 'true');
            const editor = type === 'text' ? textExerciseCreation : fileUploadExerciseCreation;
            const title = 'First assignment';
            await editor.setTitle(title);
            await editor.typeProblemStatement('Describe your design decision.');
            await editor.typeMaxPoints(10);
            const release = dayjs().add(1, 'day').startOf('hour');
            await editor.setReleaseDate(release);
            if (type === 'file-upload') {
                await page.getByTestId('file-format-preset-zip').click();
            }

            const response = await editor.create();
            expect(response.ok()).toBe(true);
            const saved = await response.json();
            expect(saved.title).toBe(title);
            expect(dayjs(saved.releaseDate).isSame(release)).toBe(true);
            if (type === 'file-upload') {
                expect(saved.filePattern).toContain('zip');
            }
            await expect(page.getByTestId('preparation-content')).toContainText(title);
            await expect(page.getByTestId('preparation-content')).toContainText('Scheduled');
            await expect(page.getByTestId('preparation-access')).toBeVisible();
            await page.goBack();
            await expect(page).toHaveURL(new RegExp(`/course-management/${course.id}$`));
            await expect(exerciseForm.modeSwitch).toBeHidden();
        });
    }

    test('Back and Forward show the assignment saved at each preparation URL', async ({ page, textExerciseCreation }) => {
        await page.goto(`/course-management/${course.id}`);
        const titles = ['First assignment', 'Second assignment'];
        const savedUrls: string[] = [];
        const savedTitle = page.getByTestId('preparation-content').getByRole('link');
        for (const title of titles) {
            await page.getByTestId('preparation-create-exercise').click();
            await page.getByTestId('create-text-exercise').click();
            await textExerciseCreation.setTitle(title);
            await textExerciseCreation.typeProblemStatement('Write a short answer.');
            await textExerciseCreation.typeMaxPoints(10);
            const response = await textExerciseCreation.create();
            expect(response.ok()).toBe(true);
            const saved = await response.json();
            const url = `/course-management/${course.id}/onboarding?exercise=${saved.id}`;
            await expect(page).toHaveURL(url);
            await expect(savedTitle).toHaveText(title);
            savedUrls.push(url);
        }
        await page.goBack();
        await expect(page).toHaveURL(savedUrls[0]);
        await expect(savedTitle).toHaveText(titles[0]);
        await page.goForward();
        await expect(page).toHaveURL(savedUrls[1]);
        await expect(savedTitle).toHaveText(titles[1]);
    });

    test('Shares a PDF through the lecture upload dialog and returns to the saved material', async ({ page }) => {
        await page.goto(`/course-management/${course.id}`);
        await page.getByTestId('preparation-share-materials').click();
        await page.getByTestId('pdf-drop-zone').locator('input[type=file]').setInputFiles(Fixtures.getAbsoluteFilePath('pdf-test-file.pdf'));
        await expect(page.getByTestId('pdf-upload-target-dialog')).toContainText('pdf-test-file.pdf');
        await page.getByTestId('pdf-upload-confirm').click();

        const content = page.getByTestId('preparation-content');
        await expect(content.getByRole('link')).toHaveText('pdf test file');
        await expect(content).toContainText('Scheduled');
        await expect(page.getByTestId('preparation-access')).toBeVisible();
    });

    test('Shows imported course material in preparation after the instructor chooses what to reuse', async ({ page, courseManagementAPIRequests, exerciseAPIRequests }) => {
        const source = await courseManagementAPIRequests.createCourse();
        try {
            const exercise = await exerciseAPIRequests.createTextExercise({ course: source });
            await page.goto(`/course-management/${course.id}`);
            await page.getByTestId('preparation-import').click();
            const dialog = page.getByRole('dialog');
            await dialog.getByRole('searchbox').fill(source.title!);
            await dialog.getByRole('row').filter({ hasText: source.title }).getByRole('button', { name: 'Select' }).click();
            await dialog.getByRole('checkbox', { name: /Exercises/ }).check();
            await dialog.getByRole('button', { name: 'Import', exact: true }).click();

            await expect(page.getByTestId('preparation-content').getByRole('link')).toContainText(exercise.title!);
            await expect(page.getByTestId('preparation-access')).toBeVisible();
        } finally {
            await courseManagementAPIRequests.deleteCourse(source, admin);
        }
    });

    test('Walks through all wizard steps and finishes setup', async ({ page, courseOnboarding }) => {
        await page.goto(`/course-management/${course.id}/onboarding/settings`);
        await courseOnboarding.expectWizardVisible();

        // Step 0: General Settings
        await expect(courseOnboarding.getActiveStepItem()).toBeVisible();
        await courseOnboarding.expectNoPreviousButton();
        await courseOnboarding.expectNextButtonVisible();

        // Advance to step 1: Enrollment
        const nextResponse1 = page.waitForResponse((resp) => resp.url().includes(`${COURSE_UPDATE_BASE}/${course.id}`) && resp.request().method() === 'PUT');
        await courseOnboarding.clickNext();
        await nextResponse1;
        await expect(page.locator('[data-testid="onboarding_enrollmentEnabled"]')).toBeVisible();
        await courseOnboarding.expectPreviousButtonVisible();

        // Advance to step 2: Communication
        const nextResponse2 = page.waitForResponse((resp) => resp.url().includes(`${COURSE_UPDATE_BASE}/${course.id}`) && resp.request().method() === 'PUT');
        await courseOnboarding.clickNext();
        await nextResponse2;
        await expect(page.locator('[data-testid="onboarding_communicationEnabled"]')).toBeVisible();

        // Advance to step 3: Assessment & AI
        const nextResponse3 = page.waitForResponse((resp) => resp.url().includes(`${COURSE_UPDATE_BASE}/${course.id}`) && resp.request().method() === 'PUT');
        await courseOnboarding.clickNext();
        await nextResponse3;
        await expect(page.locator('[data-testid="onboarding_complaintsEnabled"]')).toBeVisible();
        await courseOnboarding.expectFinishButtonVisible();

        // Finish setup (saves onboardingDone=true and advances to step 4: Explore)
        const finishResponse = page.waitForResponse((resp) => resp.url().includes(`${COURSE_UPDATE_BASE}/${course.id}`) && resp.request().method() === 'PUT');
        await courseOnboarding.clickFinishSetup();
        await finishResponse;
        await courseOnboarding.expectExploreCardsVisible();

        // Go to course overview
        await courseOnboarding.clickGoToCourse();
        await page.waitForURL(`**/course-management/${course.id}**`);
        await expect(page.getByTestId('onboarding-wizard')).toBeHidden();
    });

    test('Previous button navigates back', async ({ page, courseOnboarding }) => {
        await page.goto(`/course-management/${course.id}/onboarding/settings`);
        await courseOnboarding.expectWizardVisible();

        // Go to step 1
        const nextResponse = page.waitForResponse((resp) => resp.url().includes(`${COURSE_UPDATE_BASE}/${course.id}`) && resp.request().method() === 'PUT');
        await courseOnboarding.clickNext();
        await nextResponse;
        await expect(page.locator('[data-testid="onboarding_enrollmentEnabled"]')).toBeVisible();

        // Go back to step 0
        await courseOnboarding.clickPrevious();
        await courseOnboarding.expectNoPreviousButton();
    });

    test('Replay wizard from course overview', async ({ page, courseOnboarding }) => {
        await page.goto(`/course-management/${course.id}/onboarding/settings`);
        await courseOnboarding.expectWizardVisible();

        // Walk through steps 0→1→2→3 using Next
        for (let i = 0; i < 3; i++) {
            const resp = page.waitForResponse((r) => r.url().includes(`${COURSE_UPDATE_BASE}/${course.id}`) && r.request().method() === 'PUT');
            await courseOnboarding.clickNext();
            await resp;
        }

        // Finish setup on step 3 (advances to step 4)
        const finishResponse = page.waitForResponse((resp) => resp.url().includes(`${COURSE_UPDATE_BASE}/${course.id}`) && resp.request().method() === 'PUT');
        await courseOnboarding.clickFinishSetup();
        await finishResponse;

        // Go to course overview from step 4
        await courseOnboarding.clickGoToCourse();
        await page.waitForURL(`**/course-management/${course.id}**`);

        await page.getByTestId('preparation-reopen').click();
        await page.getByTestId('preparation-wizard').click();

        // Should open the onboarding wizard again
        await page.waitForURL(`**/course-management/${course.id}/onboarding/settings`);
        await expect(page.getByTestId('onboarding-wizard')).toBeVisible();
    });

    test.afterEach('Delete course', async ({ courseManagementAPIRequests }) => {
        await courseManagementAPIRequests.deleteCourse(course, admin);
    });
});

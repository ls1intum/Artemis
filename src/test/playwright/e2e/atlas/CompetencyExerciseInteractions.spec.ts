import { test } from '../../support/fixtures';
import { admin, UserRole } from '../../support/users';
import { randomUUID } from 'node:crypto';
import { expect } from '@playwright/test';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { SEED_COURSES } from '../../support/seedData';
import { generateUUID } from '../../support/utils';

const course = SEED_COURSES.atlas1;

test.describe('Competency Exercise Linking', { tag: '@fast' }, () => {
    let exercise: TextExercise;
    let competenciesData: Array<{ title: string; description: string }>;

    test.beforeEach('Setup competencies and exercise', async ({ login, courseManagementAPIRequests, exerciseAPIRequests }) => {
        await login(admin);
        const uid = generateUUID();
        competenciesData = [
            { title: 'Problem Solving ' + uid, description: 'Ability to solve complex problems' },
            { title: 'Code Quality ' + uid, description: 'Writing clean and maintainable code' },
        ];
        for (const competency of competenciesData) {
            await courseManagementAPIRequests.createCompetency(course, competency.title, competency.description);
        }
        exercise = await exerciseAPIRequests.createTextExercise({ course }, 'Text ' + uid);
    });

    // Seed courses are persistent — no cleanup needed

    test('Keeps German relevance headings readable in a narrow editor', async ({ page, login, exerciseForm, courseManagementAPIRequests, userManagementAPIRequests }) => {
        const owner = { username: 'picker' + generateUUID(), password: randomUUID() };
        expect((await userManagementAPIRequests.createUser(owner.username, owner.password, UserRole.Instructor)).status()).toBe(201);
        try {
            await courseManagementAPIRequests.addInstructorToCourse(course, owner);
            await login(owner);
            const language = await page.request.post('api/core/public/account/change-language', { data: 'de', headers: { 'Content-Type': 'text/plain' } });
            expect(language.ok()).toBe(true);
            await page.setViewportSize({ width: 390, height: 844 });
            await page.goto(`/course-management/${course.id}/text-exercises/${exercise.id}/edit`);
            await exerciseForm.switchMode('Advanced', 'de');
            await exerciseForm.openFold('Kompetenzen');
            const headings = page.getByRole('table', { name: 'Relevanz', exact: true }).getByRole('columnheader');
            await expect(headings).toContainText(['Kompetenz', 'Nicht verknüpft', 'Niedrig', 'Mittel', 'Hoch']);
            const overflowing = await headings.evaluateAll((cells) => cells.filter((cell) => cell.scrollWidth > cell.clientWidth + 1).map((cell) => cell.textContent.trim()));
            expect(overflowing).toEqual([]);
        } finally {
            await login(admin);
            let deletion = await userManagementAPIRequests.deleteUser(owner.username);
            if (deletion.status() === 409 && (await deletion.json()).status === 'PLAN_CHANGED') {
                // A late audit entry changes the deletion plan for this disposable account.
                deletion = await userManagementAPIRequests.deleteUser(owner.username);
            }
            expect(deletion.ok(), await deletion.text()).toBe(true);
        }
    });

    test('Links exercise to single competency', async ({ page, courseManagementExercises, exerciseForm, competencyManagement }) => {
        await page.goto(`/course-management/${course.id}/exercises`);
        await courseManagementExercises.openExerciseEditForm(exercise.id!);
        await exerciseForm.switchMode('Advanced');

        // Link competency
        await exerciseForm.openFold('Competencies');
        await competencyManagement.setRelevance(competenciesData[0].title, 'medium');
        await page.getByRole('button', { name: 'Save' }).click();
        await expect(page.getByText(competenciesData[0].title)).toBeVisible();

        // Verify exercise is linked
        await competencyManagement.openCompetencyDetail(course.id!, competenciesData[0].title);
        await expect(page.getByRole('button', { name: 'Start exercise' })).toBeVisible();
    });

    test('Updates competency-exercise linking', async ({ page, courseManagementExercises, exerciseForm, competencyManagement }) => {
        // This test does 4 exercise-list page navigations + 2 competencyManagement.goto +
        // multiple saves; under heavy multi-node load even test.slow()'s 180s budget can run
        // tight (observed ~230s wallclock in CI run 26360071860). Use an explicit 6-minute
        // timeout so the happy path has comfortable headroom without forcing a flake retry.
        test.setTimeout(360_000);
        // Link to first competency
        await page.goto(`/course-management/${course.id}/exercises`);
        await courseManagementExercises.openExerciseEditForm(exercise.id!);
        await exerciseForm.switchMode('Advanced');
        await exerciseForm.openFold('Competencies');
        await competencyManagement.setRelevance(competenciesData[0].title, 'medium');
        await page.getByRole('button', { name: 'Save' }).click();
        await expect(page.getByText(competenciesData[0].title)).toBeVisible();

        // Link to second competency
        await page.goto(`/course-management/${course.id}/exercises`);
        await courseManagementExercises.openExerciseEditForm(exercise.id!);

        await exerciseForm.openFold('Competencies');
        // Remove first competency
        await competencyManagement.setRelevance(competenciesData[0].title, 'notLinked');
        // Add second competency
        await competencyManagement.setRelevance(competenciesData[1].title, 'medium');
        await page.getByRole('button', { name: 'Save' }).click();

        // Verify first competency is unlinked and second is linked
        await expect(page.getByText(competenciesData[0].title)).not.toBeVisible();
        await expect(page.getByText(competenciesData[1].title)).toBeVisible();

        // Verify first competency no longer shows exercise
        await competencyManagement.openCompetencyDetail(course.id!, competenciesData[0].title);
        await expect(page.getByRole('heading', { name: competenciesData[0].title })).toBeVisible();
        await expect(page.getByRole('button', { name: 'Start exercise' })).toHaveCount(0);

        // Verify second competency shows the exercise
        await competencyManagement.openCompetencyDetail(course.id!, competenciesData[1].title);
        await expect(page.getByRole('button', { name: 'Start exercise' })).toBeVisible();
    });

    test('Removes competency from exercise when unlinking', async ({ page, courseManagementExercises, exerciseForm, competencyManagement }) => {
        // Link exercise first
        await page.goto(`/course-management/${course.id}/exercises`);
        await courseManagementExercises.openExerciseEditForm(exercise.id!);
        await exerciseForm.switchMode('Advanced');
        await exerciseForm.openFold('Competencies');
        await competencyManagement.setRelevance(competenciesData[0].title, 'medium');
        await page.getByRole('button', { name: 'Save' }).click();
        await expect(page.getByText(competenciesData[0].title)).toBeVisible();

        // Unlink exercise
        await page.goto(`/course-management/${course.id}/exercises`);
        await courseManagementExercises.openExerciseEditForm(exercise.id!);
        await exerciseForm.openFold('Competencies');
        await competencyManagement.setRelevance(competenciesData[0].title, 'notLinked');
        const saved = page.waitForResponse((response) => response.url().includes('/api/text/text-exercises') && response.request().method() === 'PUT');
        await page.getByRole('button', { name: 'Save' }).click();
        expect((await saved).status()).toBe(200);
        await expect(page.getByText(competenciesData[0].title)).toBeHidden();

        // Verify the competency no longer shows the exercise
        await competencyManagement.openCompetencyDetail(course.id!, competenciesData[0].title);
        await expect(page.getByRole('heading', { name: competenciesData[0].title })).toBeVisible();
        await expect(page.getByRole('button', { name: 'Start exercise' })).toHaveCount(0);
    });
});

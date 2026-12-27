import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';

import { ExerciseType } from '../../../support/constants';
import { test } from '../../../support/fixtures';
import { Locator, expect } from '@playwright/test';
import { admin, instructor } from '../../../support/users';
import { SEED_COURSES } from '../../../support/seedData';
import { GitCloneMethod } from '../../../support/pageobjects/exercises/programming/ProgrammingExerciseOverviewPage';

const course = { id: SEED_COURSES.programmingParticipation.id } as any;

// Verifies that course staff get a repository-scoped VCS access token in the clone dialog of every base repository
// (template, solution, tests, auxiliary), instead of having to fall back to their account password.
test.describe('Programming exercise staff repository access token', { tag: '@fast' }, () => {
    let exercise: ProgrammingExercise;

    test.beforeEach('Create programming exercise', async ({ login, exerciseAPIRequests }) => {
        await login(admin);
        exercise = await exerciseAPIRequests.createProgrammingExercise({
            course,
            // The name must not collide with the reserved repository type names (exercise, solution, tests, auxiliary, user).
            auxiliaryRepositories: [{ name: 'auxrepo', checkoutDirectory: 'auxrepo', description: 'Auxiliary repository' }],
        });
    });

    test.afterEach('Delete programming exercise', ({ cleanup }) => cleanup.deleteExercise(ExerciseType.PROGRAMMING, exercise.id));

    test('Instructor obtains a repository-scoped token in the clone dialog of every base repository', async ({ login, page, programmingExerciseOverview }) => {
        await login(instructor);
        const exerciseUrl = `/course-management/${course.id}/programming-exercises/${exercise.id}`;

        /** The clone URL must embed a repository-scoped VCS access token (prefix "vcpat-") for the instructor and point at the requested repository. */
        const expectTokenInCloneUrl = async (slugSuffix: string, codeButton?: Locator) => {
            await programmingExerciseOverview.openCloneMenu(GitCloneMethod.httpsWithToken, codeButton);
            const cloneUrl = await programmingExerciseOverview.copyCloneUrl(GitCloneMethod.httpsWithToken, codeButton);
            expect(cloneUrl).toContain('vcpat-');
            expect(cloneUrl).toContain(instructor.username);
            expect(cloneUrl).toContain(slugSuffix);
        };

        // The clone dialog of this page used to show a "set up your VCS token manually" warning and a disabled copy button to staff who had no
        // personal token. It must provide a repository-scoped token as well. This step comes first, because the template repository has no token yet.
        await test.step('Exercise detail page', async () => {
            await page.goto(exerciseUrl);
            await expectTokenInCloneUrl('-exercise.git', page.getByTestId('template-build-panel').getByTestId('code-button'));
        });

        // The route segments of the staff repository views and the slug suffix the resulting clone URL must end with.
        const baseRepositories = [
            { route: 'TEMPLATE', slugSuffix: '-exercise.git' },
            { route: 'SOLUTION', slugSuffix: '-solution.git' },
            { route: 'TESTS', slugSuffix: '-tests.git' },
            { route: `AUXILIARY/${exercise.auxiliaryRepositories![0].id}`, slugSuffix: '-auxrepo.git' },
        ];
        for (const { route, slugSuffix } of baseRepositories) {
            await test.step(`Repository view ${route}`, async () => {
                await page.goto(`${exerciseUrl}/repository/${route}`);
                await expectTokenInCloneUrl(slugSuffix);
            });
        }
    });
});

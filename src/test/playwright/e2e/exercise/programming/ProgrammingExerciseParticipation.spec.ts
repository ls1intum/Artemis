import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';

import cBuildErrorSubmission from '../../../fixtures/exercise/programming/c/build_error/submission.json';
import cPartiallySuccessfulSubmission from '../../../fixtures/exercise/programming/c/partially_successful/submission.json';
import { ExerciseCommit, ExerciseMode, ProgrammingLanguage } from '../../../support/constants';
import { test } from '../../../support/fixtures';
import { Browser, expect } from '@playwright/test';
import { BUILD_RESULT_TIMEOUT } from '../../../support/timeouts';
import { SshEncryptionAlgorithm } from '../../../support/pageobjects/exercises/programming/GitClient';
import cAllSuccessful from '../../../fixtures/exercise/programming/c/all_successful/submission.json';
import { admin, instructor, studentFour, studentOne, studentThree, studentTwo, tutor, UserCredentials } from '../../../support/users';
import { Commands } from '../../../support/commands';
import { ExerciseAPIRequests } from '../../../support/requests/ExerciseAPIRequests';
import { UserManagementAPIRequests } from '../../../support/requests/UserManagementAPIRequests';
import { newBrowserPage } from '../../../support/utils';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import { GitCloneMethod, ProgrammingExerciseOverviewPage } from 'src/test/playwright/support/pageobjects/exercises/programming/ProgrammingExerciseOverviewPage';

import { Participation } from 'app/exercise/shared/entities/participation/participation.model';
import { GitExerciseParticipation } from '../../../support/pageobjects/exercises/programming/GitExerciseParticipation';
import { SEED_COURSES } from '../../../support/seedData';

const course = { id: SEED_COURSES.programmingParticipation.id } as any;

/** Creates an exercise that several tests share. Every test uses a student of its own, so that no test depends on another one. */
async function createSharedExercise(browser: Browser, options: Omit<Parameters<ExerciseAPIRequests['createProgrammingExercise']>[0], 'course'> = {}): Promise<ProgrammingExercise> {
    const page = await newBrowserPage(browser);
    try {
        await Commands.login(page, admin);
        return await new ExerciseAPIRequests(page).createProgrammingExercise({ course, programmingLanguage: ProgrammingLanguage.C, ...options });
    } finally {
        await page.context().close();
    }
}

/**
 * Waits for the solution build, which has to finish before a student submits something that is graded. Artemis creates the test cases of an
 * exercise only from the result of the solution build. A student result that is graded before keeps the score 0, and nothing grades it again.
 * The solution build in C takes about 70 seconds, because one test of the template runs into its own timeout. Therefore the tests below share
 * their exercises, and the tests that need no graded result come first.
 */
async function waitForSolutionBuild(login: (user: UserCredentials) => Promise<void>, exerciseAPIRequests: ExerciseAPIRequests, exercise: ProgrammingExercise) {
    await login(admin);
    await exerciseAPIRequests.waitForSolutionBuild(exercise.id!);
}

test.describe('Programming exercise submissions', { tag: '@slow' }, () => {
    // One worker runs these tests one after the other, so that the exercise is created only once.
    test.describe.configure({ mode: 'default' });

    let exercise: ProgrammingExercise;

    test.beforeAll('Create the exercise', async ({ browser }) => {
        exercise = await createSharedExercise(browser);
    });

    test.beforeEach('Wait for the test cases', async ({ login, exerciseAPIRequests }) => {
        // C builds can take longer under CI parallel load
        test.slow();
        await waitForSolutionBuild(login, exerciseAPIRequests, exercise);
    });

    test('Makes a failing submission using the code editor', async ({ courseOverview, programmingExerciseOverview, programmingExerciseEditor }) => {
        const expectedResultPattern = ProgrammingExerciseOverviewPage.buildResultScorePattern(cBuildErrorSubmission.expectedResult);
        await programmingExerciseOverview.startParticipation(course.id!, exercise.id!, studentOne);
        await programmingExerciseEditor.makeSubmissionAndVerifyResults(exercise.id!, cBuildErrorSubmission, async () => {
            await expect(programmingExerciseEditor.getResultScoreFromExercise(exercise.id!)).toContainText(expectedResultPattern, { timeout: BUILD_RESULT_TIMEOUT * 2 });
        });
        await courseOverview.checkExerciseResultInSidebar(course.id!, exercise.title!, expectedResultPattern);
    });

    test('Makes a failing git submission through HTTPS', async ({ programmingExerciseOverview, waitForParticipationBuildToFinish }) => {
        const participationId = await programmingExerciseOverview.startParticipation(course.id!, exercise.id!, studentTwo);
        await GitExerciseParticipation.makeSubmission(programmingExerciseOverview, studentTwo, cBuildErrorSubmission, 'Initial commit');
        const participation = await waitForParticipationBuildToFinish(participationId);
        ProgrammingExerciseOverviewPage.verifyResultScore(participation, cBuildErrorSubmission.expectedResult);
    });

    test('Makes a successful submission using the code editor and shows its result everywhere', async ({
        login,
        page,
        courseOverview,
        programmingExerciseOverview,
        programmingExerciseEditor,
    }) => {
        const expectedResult = cAllSuccessful.expectedResult;
        const expectedResultPattern = ProgrammingExerciseOverviewPage.buildResultScorePattern(expectedResult);
        const participationId = await programmingExerciseOverview.startParticipation(course.id!, exercise.id!, studentThree);
        await programmingExerciseEditor.makeSubmissionAndVerifyResults(exercise.id!, cAllSuccessful, async () => {
            await expect(programmingExerciseEditor.getResultScoreFromExercise(exercise.id!)).toContainText(expectedResultPattern, { timeout: BUILD_RESULT_TIMEOUT * 2 });
        });

        await test.step('The sidebar card of the course overview shows the result', async () => {
            // The `isInSidebarCard` placement of jhi-result, which the placements in the editor and the header do not cover.
            await courseOverview.checkExerciseResultInSidebar(course.id!, exercise.title!, expectedResultPattern);
        });

        await test.step('The sidebar card follows a new build through websocket messages, without a reload', async () => {
            // Trigger a fresh build via REST while staying on the overview. The card must update from websocket pushes
            // alone: first the building/queued indicator, then the result again — proving the live re-render.
            const card = courseOverview.getExerciseSidebarCard(exercise.title!);
            const buildingIndicator = card.locator('#test-building, #test-queued, jhi-result-progress-bar');
            // The live building/queued indicator is driven by the per-user /user/topic/newSubmissions and
            // /user/topic/submissionProcessing websocket notifications. In the multi-node cluster these user-destination
            // messages are delivered cross-node via the broker's user-destination broadcast, which is best-effort under
            // load: a single notification can be missed when the trigger-build request is processed on a different node
            // than the student's websocket session. The build (and its eventual result) always run; only the transient
            // building push may be lost. Re-trigger a fresh build until the card shows the live indicator — mirroring how
            // other tests here re-issue best-effort async server actions (e.g. the message-search retry) — so this
            // assertion reliably observes the websocket-driven re-render instead of depending on a single push.
            let buildingObserved = false;
            for (let attempt = 0; attempt < 6 && !buildingObserved; attempt++) {
                // A transient non-2xx (the build dispatch itself can briefly fail under heavy multi-node load) is just
                // retried — only the final "never observed" outcome fails the test.
                const triggerResponse = await page.request
                    .post(`/api/programming/participations/${participationId}/trigger-build?submissionType=MANUAL`, { data: {} })
                    .catch(() => undefined);
                if (!triggerResponse?.ok()) {
                    continue;
                }
                buildingObserved = await buildingIndicator.waitFor({ state: 'visible', timeout: 20000 }).then(
                    () => true,
                    () => false,
                );
            }
            expect(buildingObserved, 'the course-overview sidebar card never showed the live building/queued indicator after re-triggering the build').toBe(true);
            // After the live building indicator, the card must transition back to the result purely from the websocket result push.
            await expect(card.locator('#result-score')).toContainText(expectedResultPattern, { timeout: BUILD_RESULT_TIMEOUT * 2 });
        });

        await test.step('The build overview of the course shows the result', async () => {
            // The finished-jobs table renders jhi-result with a result only, without a participation or an exercise.
            await login(instructor);
            await page.goto(`/course-management/${course.id}/build-overview`);
            await page.waitForLoadState('domcontentloaded');
            await expect(page.locator('jhi-result #result-score').filter({ hasText: expectedResult }).first()).toBeVisible({ timeout: 30000 });
        });
    });

    test('Makes a successful git submission through HTTPS, and the instructor adds a commit to the same repository', async ({
        login,
        page,
        programmingExerciseParticipations,
        programmingExerciseOverview,
        programmingExerciseSubmissions,
        waitForParticipationBuildToFinish,
    }) => {
        const participationId = await programmingExerciseOverview.startParticipation(course.id!, exercise.id!, studentFour);
        await GitExerciseParticipation.makeSubmission(programmingExerciseOverview, studentFour, cAllSuccessful, 'student commit');
        const participation = await waitForParticipationBuildToFinish(participationId);
        ProgrammingExerciseOverviewPage.verifyResultScore(participation, cAllSuccessful.expectedResult);

        await login(instructor);
        // Under multi-node CI load the course-management lazy chunk occasionally fails to
        // resolve and Angular's auth/router fall-back lands the page on /courses instead.
        // Verify the URL after navigation and re-issue the goto if it drifted — without
        // this the subsequent `openCloneMenu` reloads /courses forever and times out.
        const participationsUrl = `/course-management/${course.id}/programming-exercises/${exercise.id!}/participations`;
        const expectedParticipationsUrl = new RegExp(`/course-management/${course.id}/programming-exercises/${exercise.id!}/participations(?:[/?#].*)?$`);
        const gotoParticipations = async () => {
            for (let attempt = 0; attempt < 2; attempt++) {
                await page.goto(participationsUrl);
                const settled = await page.waitForURL(expectedParticipationsUrl, { timeout: 15000 }).then(
                    () => true,
                    () => false,
                );
                if (settled) {
                    return;
                }
            }
            throw new Error(`Failed to navigate to participations page after 2 attempts — landed on ${page.url()}`);
        };
        await gotoParticipations();
        const codeButton = programmingExerciseParticipations.getStudentParticipation(studentFour).getByTestId('code-button');
        await GitExerciseParticipation.makeSubmission(programmingExerciseOverview, instructor, cPartiallySuccessfulSubmission, 'instructor commit', { codeButton });
        await gotoParticipations();
        await programmingExerciseParticipations.openStudentParticipationSubmissions(studentFour);
        await programmingExerciseSubmissions.checkInstructorSubmission(60000);
        await programmingExerciseSubmissions.checkStudentSubmission();
    });
});

test.describe('Programming exercise participation', { tag: '@slow' }, () => {
    test.describe.configure({ mode: 'default' });

    const studentOnlyFile = 'studentOnly.c';
    let exercise: ProgrammingExercise;

    test.beforeAll('Create the exercise', async ({ browser }) => {
        exercise = await createSharedExercise(browser);
    });

    // Reproduces tester feedback (@laadvo): when a student starts an exercise in place on the course overview, the
    // sidebar card must update live (from "Not yet started" to the started/result state) WITHOUT a page reload. It
    // previously stayed at "Not yet started" until refreshing. No build is required: the participation creation alone
    // must flip the sidebar card.
    test('Sidebar card leaves "Not yet started" right after starting (no reload)', async ({ page, login, courseOverview }) => {
        test.slow();
        await login(studentTwo, `/courses/${course.id}/exercises/${exercise.id}`);
        const card = courseOverview.getExerciseSidebarCard(exercise.title!);
        await expect(card).toContainText('Not yet started', { timeout: 30000 });

        const startButton = courseOverview.getStartExerciseButton(exercise.id!);
        await startButton.waitFor({ state: 'visible', timeout: 30000 });
        const participationResponse = page.waitForResponse(
            (resp) => resp.url().includes(`/exercises/${exercise.id}/participations`) && resp.request().method() === 'POST' && resp.status() === 201,
        );
        await startButton.click();
        await participationResponse;

        // Without any reload, the sidebar card must no longer show "Not yet started".
        await expect(card).not.toContainText('Not yet started', { timeout: 15000 });
    });

    // Regression test for #14612. The "Online editor" action of the participations page linked to the exercise page of the
    // student, which only ever shows the participation of the viewer: an instructor without one saw "Start exercise" and no
    // code, and an instructor with one had the participation in the URL replaced with their own. So the instructor starts the
    // exercise here as well, and the repository of the student holds a file that the one of the instructor does not.
    test('Instructor opens the repository of the student in the online editor although the instructor has a participation of their own', async ({
        login,
        page,
        exerciseAPIRequests,
        programmingExerciseParticipations,
        programmingExerciseEditor,
    }) => {
        await login(studentThree);
        const studentParticipation: Participation = await (await exerciseAPIRequests.startExerciseParticipation(exercise.id!)).json();
        const createResponse = await exerciseAPIRequests.createProgrammingExerciseFile(studentParticipation.id!, studentOnlyFile);
        expect(createResponse.ok(), `Creating the file failed: ${createResponse.status()}`).toBeTruthy();
        const commitResponse = await page.request.put(`/api/programming/participations/${studentParticipation.id}/repository/files?commit=yes`, {
            data: [{ fileName: studentOnlyFile, fileContent: 'int studentOnly(void) { return 1; }\n' }],
        });
        expect(commitResponse.ok(), `Committing the file failed: ${commitResponse.status()}`).toBeTruthy();

        await login(instructor);
        const instructorParticipation: Participation = await (await exerciseAPIRequests.startExerciseParticipation(exercise.id!)).json();
        expect(instructorParticipation.id).not.toBe(studentParticipation.id);

        await page.goto(`/course-management/${course.id}/programming-exercises/${exercise.id}/participations`);
        // The participations table fills asynchronously after navigation.
        const studentRow = programmingExerciseParticipations.getStudentParticipation(studentThree);
        await studentRow.waitFor({ state: 'visible', timeout: 60_000 });
        await studentRow.getByTestId('participation-online-editor').click();

        const studentEditorUrl = new RegExp(`/course-management/${course.id}/programming-exercises/${exercise.id}/code-editor/participations/${studentParticipation.id}$`);
        await expect(page).toHaveURL(studentEditorUrl);
        const fileOfStudent = programmingExerciseEditor.findFileBrowser(exercise.id!).getByTestId('file-browser-file').filter({ hasText: studentOnlyFile });
        await expect(fileOfStudent).toBeVisible({ timeout: 30_000 });
        // The URL still names the participation of the student, so nothing replaced it with the one of the instructor.
        await expect(page).toHaveURL(studentEditorUrl);
    });

    test.describe('SSH', () => {
        test.beforeEach('Ensure no SSH key exists', async ({ login, accountManagementAPIRequests }) => {
            await login(studentOne);
            await accountManagementAPIRequests.deleteSshPublicKey();
        });

        test.afterEach('Delete SSH key', async ({ login, accountManagementAPIRequests }) => {
            await login(studentOne);
            await accountManagementAPIRequests.deleteSshPublicKey();
        });

        test('Lets only a key of an accepted type be saved', async ({ page }) => {
            const saveButton = page.getByTestId('saveSshKeyButton').getByRole('button');
            await page.goto('/user-settings/credentials');
            await page.getByTestId('addNewSshKeyButton').click();
            await page.getByTestId('sshKeyField').fill(await GitExerciseParticipation.readSshPublicKey(SshEncryptionAlgorithm.ed25519));
            const keyError = page.getByTestId('ssh-public-key-form-field').getByRole('alert');
            await expect(keyError).toBeVisible();
            await expect(keyError).toHaveText('This key type cannot be saved.');
            await expect(saveButton).toBeDisabled();

            // RSA keys of at least 3072 bits are accepted.
            await page.getByTestId('sshKeyField').fill(await GitExerciseParticipation.readSshPublicKey(SshEncryptionAlgorithm.rsa));
            await expect(keyError).toBeHidden();
            await expect(saveButton).toBeEnabled();
        });

        test('Makes a git submission using SSH with an ECDSA key', async ({ login, page, exerciseAPIRequests, programmingExerciseOverview, waitForParticipationBuildToFinish }) => {
            test.slow();
            await waitForSolutionBuild(login, exerciseAPIRequests, exercise);
            const participationId = await programmingExerciseOverview.startParticipation(course.id!, exercise.id!, studentOne);
            await programmingExerciseOverview.openCloneMenu(GitCloneMethod.ssh);
            await expect(programmingExerciseOverview.getCloneUrlButton()).toBeEnabled();
            const sshKeyNotFoundAlert = page.getByTestId('ssh-key-missing-alert');
            await expect(sshKeyNotFoundAlert).toBeVisible();
            // SSH-setup happens in a separate page context, then we reload the main
            // page. Under heavy multi-node CI load the reload-vs-SSH-key-registration
            // race occasionally lands the main page on /courses (Angular's
            // auth/router fall-back) instead of the exercise route. Navigate to the
            // exercise URL explicitly so the subsequent `makeSubmission` reliably
            // finds the code button. A direct goto is idempotent — it costs ~200ms on
            // the happy path and eliminates the drift-recovery branch.
            const exerciseUrl = `/courses/${course.id}/exercises/${exercise.id!}`;
            await GitExerciseParticipation.setupSSHCredentials(page.context(), SshEncryptionAlgorithm.ecdsa);
            await page.goto(exerciseUrl);
            await GitExerciseParticipation.makeSubmission(programmingExerciseOverview, studentOne, cAllSuccessful, 'Solution', { cloneMethod: GitCloneMethod.ssh });
            const participation = await waitForParticipationBuildToFinish(participationId);
            ProgrammingExerciseOverviewPage.verifyResultScore(participation, cAllSuccessful.expectedResult);
        });
    });
});

test.describe('Programming exercise team participation', { tag: '@slow' }, () => {
    test.describe.configure({ mode: 'default' });

    let exercise: ProgrammingExercise;
    let team: Team;
    let tutorUser: any;

    const submissions = [
        { student: studentOne, submission: cBuildErrorSubmission, commitMessage: 'Initial commit' },
        { student: studentTwo, submission: { ...cPartiallySuccessfulSubmission, deleteFiles: [] }, commitMessage: 'Initial implementation' },
    ];

    test.beforeAll('Create the team exercise and a team', async ({ browser }) => {
        exercise = await createSharedExercise(browser, { mode: ExerciseMode.TEAM, teamAssignmentConfig: { minTeamSize: 2, maxTeamSize: 3 } });
        const page = await newBrowserPage(browser);
        const userManagementAPIRequests = new UserManagementAPIRequests(page);
        await Commands.login(page, admin);
        const students = await Promise.all(
            submissions.map(async ({ student }) => {
                const response = await userManagementAPIRequests.getUser(student.username);
                return response.json();
            }),
        );
        tutorUser = await (await userManagementAPIRequests.getUser(tutor.username)).json();
        const response = await new ExerciseAPIRequests(page).createTeam(exercise.id!, students, tutorUser);
        expect(response.ok(), `Team creation failed: ${response.status()} ${response.statusText()}`).toBeTruthy();
        team = await response.json();
        await page.context().close();
    });

    test('Students without a team can not participate in the team exercise', async ({ login, page, courseOverview, programmingExerciseOverview }) => {
        await login(studentThree, '/');
        await page.waitForURL(/\/courses/);
        await courseOverview.openExerciseById(course.id!, exercise.id!);
        await expect(programmingExerciseOverview.getExerciseDetails().getByText('No team yet')).toBeVisible();
        await expect(courseOverview.getStartExerciseButton(exercise.id!)).not.toBeVisible();
        await expect(programmingExerciseOverview.getCodeButton()).not.toBeVisible();
    });

    test('Students of other teams have their own submission', async ({
        login,
        userManagementAPIRequests,
        exerciseAPIRequests,
        page,
        courseOverview,
        programmingExerciseOverview,
    }) => {
        await login(admin);
        const response = await userManagementAPIRequests.getUser(studentFour.username);
        const studentFourUser = await response.json();
        await exerciseAPIRequests.createTeam(exercise.id!, [studentFourUser], tutorUser);

        await login(studentFour, '/');
        await page.waitForURL(/\/courses/);
        await courseOverview.openExerciseById(course.id!, exercise.id!);
        await expect(programmingExerciseOverview.getCodeButton()).not.toBeVisible();
        await expect(programmingExerciseOverview.getExerciseDetails().getByText('Not yet started')).toBeVisible();
        await courseOverview.startExercise(exercise.id!);
        // Starting gives this student their own fresh participation, so the header shows the graded-result
        // placeholder `artemisApp.result.noGradedResult` ("Not graded") instead of the other team's score. The text
        // asserted before ("No graded result") belongs to `courseOverview.exerciseDetails.noGradedResult`, a
        // translation key the client stopped rendering in 2019 — long before this test was added — so the
        // assertion could never match and failed deterministically.
        await expect(programmingExerciseOverview.getExerciseDetails().getByText('Not graded')).toBeVisible();
    });

    test('Team members submit with Git and the online editor, and the instructor sees all commits in the participation of the team', async ({
        login,
        page,
        courseOverview,
        navigationBar,
        courseManagement,
        courseManagementExercises,
        exerciseAPIRequests,
        programmingExerciseOverview,
        programmingExerciseParticipations,
        waitForParticipationBuildToFinish,
    }) => {
        test.slow();
        await waitForSolutionBuild(login, exerciseAPIRequests, exercise);
        const [firstSubmission, secondSubmission] = submissions;
        const participationId = await programmingExerciseOverview.startParticipation(course.id!, exercise.id!, firstSubmission.student);
        await GitExerciseParticipation.makeSubmission(programmingExerciseOverview, firstSubmission.student, firstSubmission.submission, firstSubmission.commitMessage);
        const participation = await waitForParticipationBuildToFinish(participationId);
        ProgrammingExerciseOverviewPage.verifyResultScore(participation, firstSubmission.submission.expectedResult);

        await login(secondSubmission.student, '/');
        await page.waitForURL(/\/courses/);
        await courseOverview.openExerciseById(course.id!, exercise.id!);
        await GitExerciseParticipation.makeSubmission(programmingExerciseOverview, secondSubmission.student, secondSubmission.submission, secondSubmission.commitMessage);
        await programmingExerciseOverview.checkResultScoreAfterBuild(course.id!, exercise.id!, secondSubmission.submission.expectedResult);
        // The same student commits through the endpoint of the online editor. The commit history below waits for the result.
        await exerciseAPIRequests.makeProgrammingExerciseSubmission(participationId, cAllSuccessful);

        await login(studentThree, '/');
        await page.waitForURL(/\/courses/);
        await courseOverview.openExerciseById(course.id!, exercise.id!);
        await expect(programmingExerciseOverview.getCodeButton()).not.toBeVisible();

        await test.step('Instructor checks the participation', async () => {
            await login(instructor, '/');
            await navigationBar.openCourseManagement();
            await courseManagement.openExercisesOfCourse(course.id!);
            await courseManagementExercises.openExerciseParticipations(exercise.id!);
            // The participations table fills asynchronously after navigation; give it a
            // generous timeout because under heavy parallel load both the API response
            // and Angular's grid-render can be slow.
            await programmingExerciseParticipations.getParticipation(team.name!).waitFor({ state: 'visible', timeout: 60_000 });
            await programmingExerciseParticipations.checkParticipationTeam(team.name!, team.name!);
            const studentUsernames = submissions.map(({ student }) => student.username!);
            await programmingExerciseParticipations.checkParticipationStudents(team.name!, studentUsernames);
            const programmingExerciseRepository = await programmingExerciseParticipations.openRepositoryOnNewPage(team.name!);
            await programmingExerciseRepository.openCommitHistory();
            const commits: ExerciseCommit[] = [
                ...submissions.map(({ submission, commitMessage }) => ({ message: commitMessage, result: submission.expectedResult })),
                { message: 'Changes by Online Editor', result: cAllSuccessful.expectedResult },
            ];
            await programmingExerciseRepository.checkCommitHistory(commits);
        });
    });
});

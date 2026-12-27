import { test } from '../../support/fixtures';
import { Commands } from '../../support/commands';
import { Exercise, ExerciseType, ProgrammingExerciseAssessmentType } from '../../support/constants';
import { admin, instructor, studentFour, studentOne, studentThree, studentTwo, UserCredentials } from '../../support/users';
import { addE2EInitScript, addExercisesToSubmit, asAdmin, generateUUID, getExercise, prepareRunningTextExam } from '../../support/utils';
import { ExamAPIRequests } from '../../support/requests/ExamAPIRequests';
import { ExerciseAPIRequests } from '../../support/requests/ExerciseAPIRequests';
import { ExamExerciseGroupCreationPage } from '../../support/pageobjects/exam/ExamExerciseGroupCreationPage';
import { startSaveOutage } from '../../support/saveOutage';
import cAllSuccessfulSubmission from '../../fixtures/exercise/programming/c/all_successful/submission.json';
import dayjs from 'dayjs';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { expectStoredAnswers } from '../../support/examAnswerAssertions';
import { Browser, expect } from '@playwright/test';
import { ExamStartEndPage } from '../../support/pageobjects/exam/ExamStartEndPage';
import { ModalDialogBox } from '../../support/pageobjects/exam/ModalDialogBox';
import { ExamParticipationActions, TextDifferenceType } from '../../support/pageobjects/exam/ExamParticipationActions';
import { ExamNavigationBar } from '../../support/pageobjects/exam/ExamNavigationBar';
import textExerciseTemplate from '../../fixtures/exercise/text/template.json';
import { GitExerciseParticipation } from '../../support/pageobjects/exercises/programming/GitExerciseParticipation';
import { GitCloneMethod } from '../../support/pageobjects/exercises/programming/ProgrammingExerciseOverviewPage';
import { SshEncryptionAlgorithm } from '../../support/pageobjects/exercises/programming/GitClient';
import { SEED_COURSES } from '../../support/seedData';
import { BUILD_RESULT_TIMEOUT, RELOAD_RENDER_TIMEOUT } from '../../support/timeouts';

// Common primitives
const textFixture = 'loremIpsum.txt';
const textFixtureShort = 'loremIpsum-short.txt';
const course = { id: SEED_COURSES.examParticipation.id } as any;

/** Registers the students for the exam and starts their exercises, so that they only have to open the exam. */
async function prepareStudentExams(examAPIRequests: ExamAPIRequests, exam: Exam, students: UserCredentials[]) {
    for (const student of students) {
        await examAPIRequests.registerStudentForExam(exam, student);
    }
    await examAPIRequests.generateMissingIndividualExams(exam);
    await examAPIRequests.prepareExerciseStartForExam(exam);
}

/** Creates a running exam with one text exercise for the given students. */
async function createTextExam(browser: Browser, title: string, students: UserCredentials[]) {
    return await asAdmin(browser, async (examAPIRequests, page) => {
        const { exam, exerciseGroup, exercise } = await prepareRunningTextExam(examAPIRequests, new ExerciseAPIRequests(page), { course, students, examOptions: { title } });
        return { exam, textExercise: { ...exercise, exerciseGroup, additionalData: { textFixture } } as Exercise };
    });
}

test.describe('Exam participation', () => {
    test.describe('Early Hand-in', { tag: '@slow' }, () => {
        // Every test takes the exam as another student, so one worker runs them on an exam that is created only once.
        test.describe.configure({ mode: 'default' });

        let exerciseArray: Exercise[];
        let exam: Exam;
        const examTitle = 'exam' + generateUUID();

        test.beforeAll('Create exam', async ({ browser }) => {
            await asAdmin(browser, async (examAPIRequests, page) => {
                exam = await examAPIRequests.createRunningExam({ course, title: examTitle, examMaxPoints: 40, numberOfExercisesInExam: 4 });
                exerciseArray = await addExercisesToSubmit(page, exam, { textFixture, programming: { submission: cAllSuccessfulSubmission } });
                await prepareStudentExams(examAPIRequests, exam, [studentTwo, studentThree, studentFour]);
            });
        });

        test.afterAll('Delete exam', ({ cleanup }) => cleanup.deleteExam(exam));

        test('Participates as a student in a registered exam', async ({ login, examAPIRequests, examParticipation, examNavigation, examStartEnd, examManagement }) => {
            // Submits an answer to each of four exercises, one of them in the code editor.
            test.slow();
            await examParticipation.startParticipation(studentTwo, course, exam);
            for (let j = 0; j < exerciseArray.length; j++) {
                const exercise = exerciseArray[j];
                await examNavigation.openOrSaveExerciseByTitle(exercise.exerciseGroup!.title!);
                await examParticipation.makeSubmission(exercise.id!, exercise.type!, exercise.additionalData);
            }
            await examParticipation.handInEarly();
            // The one early hand-in that opens the summary with its button, the others load it directly to save the countdown of the button.
            await examStartEnd.pressShowSummary();
            for (let j = 0; j < exerciseArray.length; j++) {
                const exercise = exerciseArray[j];
                await examParticipation.verifyExerciseTitleOnFinalPage(exercise.id!, exercise.exerciseGroup!.title!);
                if (exercise.type === ExerciseType.TEXT) {
                    await examParticipation.verifyTextExerciseOnFinalPage(exercise.id!, exercise.additionalData!.textFixture!);
                }
            }
            await examParticipation.checkExamTitle(examTitle);

            // What the summary shows is what the server stored: every exercise, with the answer the student gave.
            const summary = await examAPIRequests.getOwnStudentExamSummary(exam);
            expect(summary.submitted).toBe(true);
            expect(summary.exercises).toHaveLength(exerciseArray.length);
            await expectStoredAnswers(summary, exerciseArray, { [ExerciseType.TEXT]: true, [ExerciseType.QUIZ]: true, [ExerciseType.MODELING]: true });

            await login(instructor);
            await examManagement.verifySubmitted(course.id!, exam.id!, studentTwo.displayName!);
        });

        test('Using navigation sidebar to navigate within exam', async ({ login, examAPIRequests, examParticipation, examNavigation, examStartEnd, examManagement }) => {
            await examParticipation.startParticipation(studentThree, course, exam);
            for (let j = 0; j < exerciseArray.length; j++) {
                const exercise = exerciseArray[j];
                await examNavigation.openOrSaveExerciseByTitle(exercise.exerciseGroup!.title!);
                // Skip programming exercise this time to save execution time
                // (we also need to use the navigation bar here, since programming  exercises do not have a "Save and continue" button)
                if (exercise.type !== ExerciseType.PROGRAMMING) {
                    await examParticipation.makeSubmission(exercise.id!, exercise.type!, exercise.additionalData);
                    await examNavigation.openOrSaveExerciseByTitle(exercise.exerciseGroup!.title!);
                }
            }
            await examParticipation.handInEarly();
            await examStartEnd.openSummary();

            // Saving through the sidebar stored the answers of the exercises that were worked on; the programming exercise was only opened.
            const summary = await examAPIRequests.getOwnStudentExamSummary(exam);
            expect(summary.submitted).toBe(true);
            expect(summary.exercises).toHaveLength(exerciseArray.length);
            await expectStoredAnswers(summary, exerciseArray, { [ExerciseType.TEXT]: true, [ExerciseType.QUIZ]: true, [ExerciseType.MODELING]: true });

            await login(instructor);
            await examManagement.verifySubmitted(course.id!, exam.id!, studentThree.displayName!);
        });

        test('Using exercise overview to navigate within exam', async ({ login, examAPIRequests, examParticipation, examNavigation, examStartEnd, examManagement }) => {
            await examParticipation.startParticipation(studentFour, course, exam);
            for (let j = 0; j < exerciseArray.length; j++) {
                const exercise = exerciseArray[j];
                await examNavigation.openFromOverviewByTitle(exercise.exerciseGroup!.title!);
                await examNavigation.openOverview();
            }
            await examParticipation.handInEarly();
            await examStartEnd.openSummary();

            // Only browsing through the exercises must neither lose nor invent answers: all exercises are there, none has an answer.
            const summary = await examAPIRequests.getOwnStudentExamSummary(exam);
            expect(summary.submitted).toBe(true);
            expect(summary.exercises).toHaveLength(exerciseArray.length);
            await expectStoredAnswers(summary, exerciseArray, { [ExerciseType.TEXT]: false, [ExerciseType.QUIZ]: false, [ExerciseType.MODELING]: false });

            await login(instructor);
            await examManagement.verifySubmitted(course.id!, exam.id!, studentFour.displayName!);
        });
    });

    test.describe('Early hand-in with continue and reload page', { tag: '@slow' }, () => {
        // Every test takes the exam as another student, so one worker runs them on an exam that is created only once.
        test.describe.configure({ mode: 'default' });

        let exam: Exam;
        let textExercise: Exercise;
        const examTitle = 'exam' + generateUUID();

        test.beforeAll('Create exam', async ({ browser }) => {
            ({ exam, textExercise } = await createTextExam(browser, examTitle, [studentOne, studentTwo, studentThree, studentFour]));
        });

        test.afterAll('Delete exam', ({ cleanup }) => cleanup.deleteExam(exam));

        test('Participates in the exam, hand-in early, but instead continues', async ({
            page,
            login,
            examParticipation,
            examNavigation,
            examStartEnd,
            textExerciseEditor,
            examManagement,
        }) => {
            await examParticipation.startParticipation(studentTwo, course, exam);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);
            await examParticipation.makeTextExerciseSubmission(textExercise.id!, textFixture);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);
            await examNavigation.handInEarly();

            await examStartEnd.clickContinue();
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);
            await textExerciseEditor.clearSubmission(textExercise.id!);
            // The old answer must really be gone, on screen and in the client's copy that the character badge is rendered from.
            await expect(page.locator(`#exercise-${textExercise.id} #text-editor`)).toHaveValue('');
            await expect(page.locator(`#exercise-${textExercise.id}`).getByTestId('character-count')).toHaveText(/:\s*0\s*$/);
            await examParticipation.makeTextExerciseSubmission(textExercise.id!, textFixtureShort);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);

            await examParticipation.handInEarly();
            await examStartEnd.openSummary();
            await examParticipation.verifyTextExerciseOnFinalPage(textExercise.id!, textFixtureShort);
            await examParticipation.checkExamTitle(examTitle);

            await login(instructor);
            await examManagement.verifySubmitted(course.id!, exam.id!, studentTwo.displayName!);
        });

        /*
         * A reload during an exam has two legitimate outcomes, and which one the student gets depends on whether the last save reached the server.
         * That used to be decided by a race between the reload and the autosave request, so a test that reloaded right after typing passed or
         * failed by chance. Both outcomes are therefore set up explicitly, one test each:
         *  - the save completed: the client shows the start cover again, the student types the name and confirms the rules, which starts a
         *    new exam session, and the saved answer is shown (this is the intended behavior after a reload, it must not resume by itself);
         *  - the save failed: the unsaved answer exists only in local storage, so the client resumes the exam without the cover and restores it
         *    (the one automatic resume, see handleStudentExam).
         */
        test('Reloads exam page after the answer was saved: shows the start cover, and a new start shows the saved answer', async ({
            page,
            login,
            examParticipation,
            examNavigation,
            textExerciseEditor,
            examStartEnd,
            examManagement,
        }) => {
            await examParticipation.startParticipation(studentThree, course, exam);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);
            await examParticipation.makeTextExerciseSubmission(textExercise.id!, textFixture);

            // Save explicitly and wait until the server has answered and the client has processed the answer (the save button is disabled again once
            // the answer counts as synced). Only then is the reload not racing the save.
            const saveButton = getExercise(page, textExercise.id!).getByTestId('exam-save-button');
            const savedResponse = page.waitForResponse(
                (response) => response.request().method() === 'PUT' && response.url().includes(`/api/text/exercises/${textExercise.id}/text-submissions`),
            );
            await saveButton.click();
            expect((await savedResponse).status()).toBe(200);
            await expect(saveButton).toBeDisabled();

            await page.reload();
            // The start cover is shown again and the exam is not resumed.
            await expect(page.locator('#confirmBox')).toBeVisible({ timeout: RELOAD_RENDER_TIMEOUT });
            await expect(page.getByTestId('hand-in-early')).toHaveCount(0);

            // Typing the name and confirming the rules starts the exam again, with the answer that was saved before the reload.
            await examStartEnd.startExam(true);
            await expect(page.getByTestId('hand-in-early')).toBeVisible();
            await expect(page.getByTestId('exam-bar-title')).toContainText(examTitle);
            await expect(page.getByTestId('displayTime')).toHaveText(/\S/);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);
            await textExerciseEditor.checkCurrentContent(textFixture);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);
            await examParticipation.handInEarly();
            await examStartEnd.openSummary();
            await examParticipation.verifyTextExerciseOnFinalPage(textExercise.id!, textFixture);
            await examParticipation.checkExamTitle(examTitle);

            await login(instructor);
            await examManagement.verifySubmitted(course.id!, exam.id!, studentThree.displayName!);
        });

        test('Reloads exam page after a failed save: resumes the exam with the unsaved answer restored', async ({
            page,
            login,
            examParticipation,
            examNavigation,
            textExerciseEditor,
            examStartEnd,
            examManagement,
        }) => {
            await examParticipation.startParticipation(studentOne, course, exam);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);

            // Break the save endpoint before the answer is typed, so the save that follows cannot reach the server.
            const outage = await startSaveOutage(page, `*://*/api/text/exercises/${textExercise.id}/text-submissions`);
            await examParticipation.makeTextExerciseSubmission(textExercise.id!, textFixture);
            await getExercise(page, textExercise.id!).getByTestId('exam-save-button').click();
            await outage.waitForFirstFailedSave();

            // The 503 appearing on the wire is not enough: the client records the failed save only afterwards, and a reload in between would
            // find a page that believes everything was saved. Wait until the client has written the flag the resume decision is based on.
            const saveFailedKey = `artemis_student_exam_${course.id}_${exam.id}-save-failed`;
            await expect
                .poll(() => page.evaluate((key) => window.localStorage.getItem(key), saveFailedKey), {
                    message: 'the client never recorded the failed save, so a reload would not attempt any recovery',
                    timeout: RELOAD_RENDER_TIMEOUT,
                })
                .toBe('true');

            await page.reload();
            // The exam resumes without the start cover, with its timer running and the answer that was only in local storage.
            await expect(page.getByTestId('hand-in-early')).toBeVisible({ timeout: RELOAD_RENDER_TIMEOUT });
            await expect(page.locator('#confirmBox')).toHaveCount(0);
            await expect(page.getByTestId('exam-bar-title')).toContainText(examTitle);
            await expect(page.getByTestId('displayTime')).toHaveText(/\S/);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);
            await textExerciseEditor.checkCurrentContent(textFixture);

            // The server is reachable again; the hand-in sends the restored answer, which the summary then shows.
            await outage.end();
            await examParticipation.handInEarly();
            await examStartEnd.openSummary();
            await examParticipation.verifyTextExerciseOnFinalPage(textExercise.id!, textFixture);
            await examParticipation.checkExamTitle(examTitle);

            await login(instructor);
            await examManagement.verifySubmitted(course.id!, exam.id!, studentOne.displayName!);
        });

        test('Reloads exam result page and ensures that everything is as expected', async ({ page, login, examParticipation, examNavigation, examStartEnd, examManagement }) => {
            // Full exam-participation flow (startParticipation → submit → hand-in → summary →
            // reload + re-verify → instructor verifySubmitted) plus the post-reload toHaveValue
            // wait can exceed the 90s @slow budget when the conduction view lazy-chunks slowly.
            // Lift to 270s via test.slow() — observed worst case ~140s.
            test.slow();
            await examParticipation.startParticipation(studentFour, course, exam);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);
            await examParticipation.makeTextExerciseSubmission(textExercise.id!, textFixture);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);
            await examParticipation.handInEarly();
            await examStartEnd.openSummary();
            await examParticipation.verifyTextExerciseOnFinalPage(textExercise.id!, textFixture);
            await examParticipation.checkExamTitle(examTitle);

            // Reload through the route-restoring helper rather than page.reload() directly. A reload re-bootstraps the
            // SPA, and when a lazy route chunk fails to resolve behind the multi-node HTTPS load balancer the router
            // drops to the /courses fallback and never returns. The summary is then not on screen, and the assertions
            // below wait for content that cannot appear - which is how this test failed on develop. Restoring the route
            // turns that dead end into one more attempt, and reports honestly when the SPA could not load the route.
            const summaryUrl = page.url();
            const restoredSummary = await Commands.reloadAndRestoreRoute(page, summaryUrl);
            expect(restoredSummary, 'the exam summary route did not survive the reload').toBe(true);

            // First assertion after the reload still absorbs the full client re-bootstrap: the summary view lazy-loads
            // its chunks, so the default 10s expect timeout is not enough under parallel CI load. checkExamTitle
            // renders in the same pass and keeps the default.
            await examParticipation.verifyTextExerciseOnFinalPage(textExercise.id!, textFixture, RELOAD_RENDER_TIMEOUT);
            await examParticipation.checkExamTitle(examTitle);

            await login(instructor);
            await examManagement.verifySubmitted(course.id!, exam.id!, studentFour.displayName!);
        });
    });

    test.describe('Normal Hand-in', { tag: '@slow' }, () => {
        let exam: Exam;
        let textExercise: Exercise;
        const examTitle = 'exam' + generateUUID();

        test.beforeEach('Create exam', async ({ browser }) => {
            ({ exam, textExercise } = await createTextExam(browser, examTitle, [studentFour]));
        });

        test('Participates as a student in a registered exam', async ({
            page,
            login,
            examAPIRequests,
            adminExamAPIRequests,
            examParticipation,
            examNavigation,
            examStartEnd,
            examManagement,
        }) => {
            await examParticipation.startParticipation(studentFour, course, exam);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);
            await examParticipation.makeTextExerciseSubmission(textExercise.id!, textFixture);
            await examNavigation.openOrSaveExerciseByTitle(textExercise.exerciseGroup!.title!);

            // The student works until the exam runs out: its deadline is set now that the student is working, so a slow setup cannot cut it short.
            await adminExamAPIRequests.endExamIn(exam, 20);
            const workingTimeDialog = new ModalDialogBox(page);
            await workingTimeDialog.checkDialogMessage('The working time of the exam has been changed.');
            await workingTimeDialog.closeDialog();
            await examParticipation.checkExamFullnameInputExists();
            await examParticipation.checkYourFullname(studentFour.displayName!);
            const response = await examStartEnd.finishExam();
            expect(response.status()).toBe(200);
            await examStartEnd.pressShowSummary();
            await examParticipation.verifyTextExerciseOnFinalPage(textExercise.id!, textFixture);
            await examParticipation.checkExamTitle(examTitle);

            // The exam ended on its own and the server stored the answer the student gave before that.
            const summary = await examAPIRequests.getOwnStudentExamSummary(exam);
            expect(summary.submitted).toBe(true);
            await expectStoredAnswers(summary, [textExercise], { [ExerciseType.TEXT]: true });

            await login(instructor);
            await examManagement.verifySubmitted(course.id!, exam.id!, studentFour.displayName!);
        });

        test.afterEach('Delete exam', ({ cleanup }) => cleanup.deleteExam(exam));
    });

    test.describe('Programming exam with Git submissions', { tag: '@slow' }, () => {
        // Every test takes the exam as another student, so one worker runs them on an exam that is created only once.
        test.describe.configure({ mode: 'default' });

        const submissions = [
            { cloneMethod: GitCloneMethod.httpsWithToken, student: studentTwo },
            { cloneMethod: GitCloneMethod.ssh, student: studentThree },
        ];
        let exam: Exam;
        let programmingExercise: Exercise;

        test.beforeAll('Create exam', async ({ browser }) => {
            await asAdmin(browser, async (examAPIRequests, page) => {
                exam = await examAPIRequests.createRunningExam({ course, title: 'exam' + generateUUID() });
                programmingExercise = await new ExamExerciseGroupCreationPage(page, examAPIRequests, new ExerciseAPIRequests(page)).addGroupWithExercise(
                    exam,
                    ExerciseType.PROGRAMMING,
                    {
                        submission: cAllSuccessfulSubmission,
                        progExerciseAssessmentType: ProgrammingExerciseAssessmentType.AUTOMATIC,
                        // The tests check that the student sees no test results during the exam. That is what the server puts into the plan of the template.
                        useTemplateBuildPlan: true,
                    },
                );
                await prepareStudentExams(
                    examAPIRequests,
                    exam,
                    submissions.map(({ student }) => student),
                );
            });
        });

        test.afterEach('Delete SSH key', async ({ login, accountManagementAPIRequests }) => {
            await login(studentThree);
            await accountManagementAPIRequests.deleteSshPublicKey();
        });

        test.afterAll('Delete exam', ({ cleanup }) => cleanup.deleteExam(exam));

        for (const { cloneMethod, student } of submissions) {
            test(`Participates in exam by Git submission using ${cloneMethod}`, async ({
                page,
                login,
                examAPIRequests,
                examParticipation,
                examNavigation,
                programmingExerciseOverview,
                examManagement,
                waitForParticipationBuildToFinish,
            }) => {
                // Git clone + push + CI build takes longer under parallel CI load.
                test.slow();
                if (cloneMethod === GitCloneMethod.ssh) {
                    await login(student);
                    await GitExerciseParticipation.setupSSHCredentials(page.context(), SshEncryptionAlgorithm.ecdsa);
                }
                await examParticipation.startParticipation(student, course, exam);
                await examNavigation.openOrSaveExerciseByTitle(programmingExercise.exerciseGroup!.title!);
                const participationId = await examAPIRequests.getOwnParticipationId(exam, programmingExercise.id!);
                await GitExerciseParticipation.makeSubmission(programmingExerciseOverview, student, cAllSuccessfulSubmission, 'Solution', { cloneMethod });
                // Wait for build via API (student-accessible endpoint) before checking UI.
                await waitForParticipationBuildToFinish(participationId);
                await examParticipation.checkExerciseScore(
                    programmingExercise.id!,
                    programmingExercise.exerciseGroup!.title!,
                    'Build successful, no tests executed',
                    BUILD_RESULT_TIMEOUT * 2,
                );
                await examParticipation.handInEarly();
                await login(instructor);
                await examManagement.verifySubmitted(course.id!, exam.id!, student.displayName!);
            });
        }
    });

    test.describe('Exam announcements', () => {
        let exam: Exam;
        const students = [studentOne, studentTwo];
        let exercise: Exercise;

        test.beforeEach('Create exam', async ({ login, adminExamAPIRequests: examAPIRequests, examExerciseGroupCreation }) => {
            await login(admin);
            exam = await examAPIRequests.createRunningExam({ course });
            exercise = await examExerciseGroupCreation.addGroupWithExercise(exam, ExerciseType.TEXT, { textFixture });
            for (const student of students) {
                await examAPIRequests.registerStudentForExam(exam, student);
            }

            await examAPIRequests.generateMissingIndividualExams(exam);
            await examAPIRequests.prepareExerciseStartForExam(exam);
        });

        test('Instructor sends an announcement message and all participants receive it', { tag: '@slow' }, async ({ browser, login, page, examManagement }) => {
            await login(instructor);
            await page.goto(`/course-management/${course.id}/exams/${exam.id!}`);
            await page.waitForLoadState('domcontentloaded');

            const studentPages = [];

            for (const student of [studentOne, studentTwo]) {
                const studentContext = await browser.newContext();
                const studentPage = await studentContext.newPage();
                await addE2EInitScript(studentPage);
                studentPages.push(studentPage);

                await Commands.login(studentPage, student);
                await studentPage.goto(`/courses/${course.id!}/exams/${exam.id!}`);
                const examStartEnd = new ExamStartEndPage(studentPage);
                await examStartEnd.startExam(false);
            }

            // Wait for WebSocket connections to be established on student pages
            for (const studentPage of studentPages) {
                await studentPage.waitForLoadState('domcontentloaded');
            }

            const announcement = 'Important announcement!';
            await examManagement.openAnnouncementDialog();
            const announcementTypingTime = dayjs();
            await examManagement.typeAnnouncementMessage(announcement);
            await examManagement.verifyAnnouncementContent(announcementTypingTime, announcement, instructor.username);
            await examManagement.sendAnnouncement();

            for (const studentPage of studentPages) {
                const modalDialog = new ModalDialogBox(studentPage);
                await modalDialog.checkDialogTime(announcementTypingTime);
                await modalDialog.checkDialogMessage(announcement);
                await modalDialog.closeDialog();
            }
        });

        test('Instructor changes working time and all participants are informed', { tag: '@slow' }, async ({ browser, login, page, examManagement }) => {
            await login(instructor);
            await page.goto(`/course-management/${course.id}/exams/${exam.id!}`);
            await page.waitForLoadState('domcontentloaded');

            const studentPages = [];

            for (const student of students) {
                const studentContext = await browser.newContext();
                const studentPage = await studentContext.newPage();
                await addE2EInitScript(studentPage);
                studentPages.push(studentPage);

                await Commands.login(studentPage, student);
                await studentPage.goto(`/courses/${course.id!}/exams/${exam.id!}`);
                const examStartEnd = new ExamStartEndPage(studentPage);
                await examStartEnd.startExam(false);
            }

            await examManagement.openEditWorkingTimeDialog();
            await examManagement.changeExamWorkingTime({ minutes: -30 });
            await examManagement.verifyExamWorkingTimeChange('1h 2min', '32min');
            const workingTimeChangeTime = dayjs();
            await examManagement.confirmWorkingTimeChange(exam.title!);

            for (const studentPage of studentPages) {
                const modalDialog = new ModalDialogBox(studentPage);
                const timeChangeMessage = 'The working time of the exam has been changed.';
                await modalDialog.checkExamTimeChangeDialog('1h 2min', '32min');
                await modalDialog.checkDialogTime(workingTimeChangeTime);
                await modalDialog.checkDialogMessage(timeChangeMessage);
                await modalDialog.closeDialog();
                // After reducing working time by 30min (from 1h2min to 32min), verify timer shows ~25-31min remaining
                await expect(studentPage.locator('[data-testid="displayTime"]')).toContainText(/2[5-9]|3[0-1]/);
            }
        });

        test(
            'Instructor changes problem statement and all participants are informed',
            { tag: '@fast' },
            async ({ browser, login, page, examExerciseGroups, examDetails, textExerciseCreation }) => {
                await login(instructor);
                await page.goto(`/course-management/${course.id}/exams/${exam.id!}`);
                await page.waitForLoadState('domcontentloaded');

                const studentPages = [];

                for (const student of students) {
                    const studentContext = await browser.newContext();
                    const studentPage = await studentContext.newPage();
                    await addE2EInitScript(studentPage);
                    studentPages.push(studentPage);

                    await Commands.login(studentPage, student);
                    await studentPage.goto(`/courses/${course.id!}/exams/${exam.id!}`);
                    const examStartEnd = new ExamStartEndPage(studentPage);
                    await examStartEnd.startExam(false);
                    const examNavigation = new ExamNavigationBar(studentPage);
                    await examNavigation.openOrSaveExerciseByTitle(exercise.exerciseGroup!.title!);
                }

                await examDetails.openExerciseGroups();
                await examExerciseGroups.clickEditExercise(exercise.exerciseGroup!.id!, exercise.id!);

                const problemStatementText = textExerciseTemplate.problemStatement;
                const startOfChangesIndex = problemStatementText.lastIndexOf(' ') + 1;
                const removedText = problemStatementText.slice(startOfChangesIndex);
                const unchangedText = problemStatementText.slice(0, startOfChangesIndex);
                const addedText = 'Changed';
                await textExerciseCreation.clearProblemStatement();
                await textExerciseCreation.typeProblemStatement(unchangedText + addedText);
                await textExerciseCreation.create();

                for (const studentPage of studentPages) {
                    const modalDialog = new ModalDialogBox(studentPage);
                    const exerciseUpdateMessage = `The problem statement of the exercise '${exercise.exerciseGroup!.title!}' was updated. Please open the exercise to see the changes.`;
                    await modalDialog.checkDialogType('Problem Statement Update');
                    await modalDialog.checkDialogMessage(exerciseUpdateMessage);
                    await modalDialog.pressModalButton('Navigate to exercise');
                    const examParticipationActions = new ExamParticipationActions(studentPage);
                    await examParticipationActions.checkExerciseProblemStatementDifference([
                        { text: unchangedText, differenceType: TextDifferenceType.NONE },
                        { text: removedText, differenceType: TextDifferenceType.DELETE },
                        { text: addedText, differenceType: TextDifferenceType.ADD },
                    ]);
                    await studentPage.locator('#highlightDiffButton').click();
                    await examParticipationActions.checkExerciseProblemStatementDifference([{ text: unchangedText + addedText, differenceType: TextDifferenceType.NONE }]);
                }
            },
        );

        test.afterEach('Delete exam', ({ cleanup }) => cleanup.deleteExam(exam));
    });
});

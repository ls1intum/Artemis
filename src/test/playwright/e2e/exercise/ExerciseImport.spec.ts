import dayjs from 'dayjs';

import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';

import multipleChoiceQuizTemplate from '../../fixtures/exercise/quiz/multiple_choice/template.json';
import shortAnswerQuizTemplate from '../../fixtures/exercise/quiz/short_answer/template.json';
import { admin, instructor, studentOne } from '../../support/users';
import { generateUUID, readResponseJson } from '../../support/utils';
import { test } from '../../support/fixtures';
import { expect } from '@playwright/test';
import { Fixtures } from '../../fixtures/fixtures';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import { QuizSubmission } from 'app/quiz/shared/entities/quiz-submission.model';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { ProgrammingLanguage, QuizMode } from '../../support/constants';
import { SEED_COURSES } from '../../support/seedData';

const course = { id: SEED_COURSES.exerciseManagement.id } as any;
const secondCourse = { id: SEED_COURSES.import.id } as any;

test.describe('Import exercises', () => {
    test.describe('Imports non-programming exercises', () => {
        let textExercise: TextExercise;
        let multipleChoiceQuizExercise: QuizExercise;
        let shortAnswerQuizExercise: QuizExercise;
        let modelingExercise: ModelingExercise;

        test.beforeEach('Setup exercises', async ({ login, exerciseAPIRequests }) => {
            await login(admin);
            textExercise = await exerciseAPIRequests.createTextExercise({ course });
            multipleChoiceQuizExercise = await exerciseAPIRequests.createQuizExercise({ body: { course }, quizQuestions: [multipleChoiceQuizTemplate] });
            shortAnswerQuizExercise = await exerciseAPIRequests.createQuizExercise({ body: { course }, quizQuestions: [shortAnswerQuizTemplate], quizMode: QuizMode.INDIVIDUAL });
            modelingExercise = await exerciseAPIRequests.createModelingExercise({ course });
        });
        test(
            'Imports text exercise',
            { tag: '@fast' },
            async ({ login, page, courseManagementExercises, exerciseForm, textExerciseCreation, courseOverview, textExerciseEditor }) => {
                await login(instructor, `/course-management/${secondCourse.id}/exercises`);
                await courseManagementExercises.importTextExercise();
                const destination = new RegExp(`/api/course/courses/${secondCourse.id}/for-(?:instructor|tutor)$`);
                const destinationRequests: string[] = [];
                page.on('request', (request) => {
                    if (destination.test(request.url())) destinationRequests.push(request.url());
                });
                const source = new RegExp(`/api/text/text-exercises/${textExercise.id}(?:[?].*)?$`);
                let releaseSource!: () => void;
                const pending = new Promise<void>((resolve) => (releaseSource = resolve));
                await page.route(
                    source,
                    async (route) => {
                        await pending;
                        await route.continue();
                    },
                    { times: 1 },
                );
                try {
                    await Promise.all([page.waitForRequest(source), courseManagementExercises.clickImportExercise(textExercise.id!)]);
                    await expect(page.locator('#save-entity')).toHaveCount(0);
                } finally {
                    releaseSource();
                }

                await textExerciseCreation.waitForFormToLoad();
                expect(destinationRequests).toEqual([]);
                await exerciseForm.switchMode('Advanced');
                await expect(page.locator('#field_title')).toHaveValue(textExercise.title!);
                await expect(page.locator('#field_points')).toHaveValue(`${textExercise.maxPoints!}`);

                await textExerciseCreation.setReleaseDate(dayjs());
                await textExerciseCreation.setDueDate(dayjs().add(1, 'days'));
                await textExerciseCreation.setAssessmentDueDate(dayjs().add(2, 'days'));

                const importResponse = await textExerciseCreation.import();
                expect(importResponse.request().postDataJSON().courseId).toBe(secondCourse.id);
                const exercise = await readResponseJson(importResponse);
                await login(studentOne, `/courses/${secondCourse.id}/exercises/${exercise.id}`);
                await courseOverview.startExercise(exercise.id!);
                const submissionText = await Fixtures.get('loremIpsum-short.txt');
                await textExerciseEditor.shouldShowNumberOfWords(0);
                await textExerciseEditor.shouldShowNumberOfCharacters(0);
                await textExerciseEditor.typeSubmission(exercise.id!, submissionText!);
                await textExerciseEditor.shouldShowNumberOfWords(16);
                await textExerciseEditor.shouldShowNumberOfCharacters(83);
                const submissionResponse = await courseOverview.submitExercise('api/text/exercises/*/text-submissions');
                const submission: TextSubmission = await readResponseJson(submissionResponse);
                expect(submission.text).toBe(submissionText);
                expect(submission.submitted).toBe(true);
                expect(submissionResponse.status()).toBe(200);
            },
        );

        test(
            'Exports a text exercise to a file and imports it into another course',
            { tag: '@fast' },
            async ({ login, page, courseManagementExercises, exerciseForm, textExerciseCreation }, testInfo) => {
                await login(instructor, `/course-management/${course.id}/exercises`);
                const download = await courseManagementExercises.exportExercise('text', textExercise.id!);
                const exportedFile = testInfo.outputPath(download.suggestedFilename());
                await download.saveAs(exportedFile);

                await page.goto(`/course-management/${secondCourse.id}/exercises`);
                await courseManagementExercises.importExerciseFromFile('text', exportedFile);

                await textExerciseCreation.waitForFormToLoad();
                await exerciseForm.switchMode('Advanced');
                await expect(page.locator('#field_title')).toHaveValue(textExercise.title!);
                await expect(page.locator('#field_points')).toHaveValue(`${textExercise.maxPoints!}`);

                await textExerciseCreation.setReleaseDate(dayjs());
                await textExerciseCreation.setDueDate(dayjs().add(1, 'days'));
                await textExerciseCreation.setAssessmentDueDate(dayjs().add(2, 'days'));

                const createResponse = await textExerciseCreation.create();
                expect(createResponse.status()).toBe(201);
                const exercise: TextExercise = await readResponseJson(createResponse);
                expect(exercise.id).not.toBe(textExercise.id);
                expect(exercise.title).toBe(textExercise.title);
            },
        );

        test(
            'Imports multiple choice quiz exercise',
            { tag: '@fast' },
            async ({ login, page, courseManagementExercises, quizExerciseCreation, courseOverview, quizExerciseMultipleChoice }) => {
                await login(instructor, `/course-management/${secondCourse.id}/exercises`);
                await courseManagementExercises.importQuizExercise();
                await courseManagementExercises.clickImportExercise(multipleChoiceQuizExercise.id!);

                await quizExerciseCreation.waitForFormToLoad();
                await expect(page.locator('#field_title')).toHaveValue(multipleChoiceQuizExercise.title!);
                await expect(page.locator('#quiz-duration-minutes')).toHaveValue(`${multipleChoiceQuizExercise.duration! / 60}`);

                await quizExerciseCreation.setReleaseDate(dayjs());

                const importResponse = await quizExerciseCreation.import();
                const exercise: QuizExercise = await readResponseJson(importResponse);
                await courseManagementExercises.startQuiz(exercise.id!);
                await login(studentOne, `/courses/${secondCourse.id}/exercises/${exercise.id}`);
                await quizExerciseMultipleChoice.tickAnswerOption(exercise.id!, 0);
                await quizExerciseMultipleChoice.tickAnswerOption(exercise.id!, 2);
                const submitResponse = await quizExerciseMultipleChoice.submit();
                const submission: QuizSubmission = await readResponseJson(submitResponse);
                expect(submission.submitted).toBe(true);
                expect(submitResponse.status()).toBe(200);
            },
        );

        test(
            'Imports short answer quiz exercise',
            { tag: '@fast' },
            async ({
                login,
                page,
                courseManagementExercises,
                quizExerciseCreation,
                quizExerciseShortAnswerQuiz,
                exerciseResult,
                quizExerciseParticipation,
                exerciseAPIRequests,
            }) => {
                // The instructor → student → end-quiz → student round trip used to require a
                // third instructor UI login (openCourseManagement → openExercises → endQuiz
                // with a confirmation dialog) which routinely overran even test.slow()'s 180s
                // budget under multi-node CI load. We end the quiz directly via API instead,
                // which keeps the student session in place and removes one full login cycle.
                test.slow();
                await login(instructor, `/course-management/${secondCourse.id}/exercises`);
                await courseManagementExercises.importQuizExercise();
                await courseManagementExercises.clickImportExercise(shortAnswerQuizExercise.id!);

                await quizExerciseCreation.waitForFormToLoad();
                await expect(page.locator('#field_title')).toHaveValue(shortAnswerQuizExercise.title!);
                await expect(page.locator('#quiz-duration-minutes')).toHaveValue(`${shortAnswerQuizExercise.duration! / 60}`);

                await quizExerciseCreation.setReleaseDate(dayjs());

                const importResponse = await quizExerciseCreation.import();
                const exercise: QuizExercise = await readResponseJson(importResponse);
                const questionId = exercise.quizQuestions![0].id!;
                await login(studentOne, `/courses/${secondCourse.id}/exercises/${exercise.id}`);
                await quizExerciseParticipation.startIndividualQuizBatch();
                await page.getByTestId('quiz-waiting-for-start').waitFor({ state: 'hidden' });
                await quizExerciseShortAnswerQuiz.typeAnswer(0, 1, questionId, 'give');
                await quizExerciseShortAnswerQuiz.typeAnswer(1, 1, questionId, 'let');
                await quizExerciseShortAnswerQuiz.typeAnswer(2, 1, questionId, 'run');
                await quizExerciseShortAnswerQuiz.typeAnswer(2, 3, questionId, 'desert');
                await quizExerciseShortAnswerQuiz.typeAnswer(3, 1, questionId, 'cry');
                await quizExerciseShortAnswerQuiz.typeAnswer(4, 1, questionId, 'goodbye');
                const submitResponse = await quizExerciseShortAnswerQuiz.submit();
                const submission: QuizSubmission = await readResponseJson(submitResponse);
                expect(submission.submitted).toBe(true);
                expect(submitResponse.status()).toBe(200);

                // End the quiz via API (admin auth) so the student's result can be evaluated.
                await login(admin);
                await exerciseAPIRequests.endQuizNow(exercise.id!);

                await login(studentOne, `/courses/${secondCourse.id}/exercises/${exercise.id}`);
                await exerciseResult.shouldShowScore(100);
            },
        );

        test(
            'Imports modeling exercise',
            { tag: '@fast' },
            async ({ login, page, courseManagementExercises, modelingExerciseCreation, courseOverview, modelingExerciseEditor }) => {
                await login(instructor, `/course-management/${secondCourse.id}/exercises`);
                await courseManagementExercises.importModelingExercise();
                await courseManagementExercises.clickImportExercise(modelingExercise.id!);

                await modelingExerciseCreation.waitForFormToLoad();
                await expect(page.locator('#field_title')).toHaveValue(modelingExercise.title!);
                await expect(page.locator('#field_points')).toHaveValue(`${modelingExercise.maxPoints!}`);

                await modelingExerciseCreation.setReleaseDate(dayjs());
                await modelingExerciseCreation.setDueDate(dayjs().add(1, 'days'));
                await modelingExerciseCreation.setAssessmentDueDate(dayjs().add(2, 'days'));

                const importResponse = await modelingExerciseCreation.import();
                const exercise: ModelingExercise = await readResponseJson(importResponse);
                await login(studentOne, `/courses/${secondCourse.id}/exercises/${exercise.id}`);
                await courseOverview.startExercise(exercise.id!);
                await modelingExerciseEditor.addComponentToModel(exercise.id!, 1);
                await modelingExerciseEditor.addComponentToModel(exercise.id!, 2);
                await modelingExerciseEditor.addComponentToModel(exercise.id!, 3);
                const submitResponse = await courseOverview.submitExercise('api/modeling/exercises/*/modeling-submissions');
                const submission: ModelingSubmission = await readResponseJson(submitResponse);
                expect(submission.submitted).toBe(true);
                expect(submitResponse.status()).toBe(200);
            },
        );
    });

    test.describe('Import programming exercise', () => {
        let programmingExercise: ProgrammingExercise;

        test.beforeEach('Setup programming exercise', async ({ login, exerciseAPIRequests }) => {
            await login(admin);
            programmingExercise = await exerciseAPIRequests.createProgrammingExercise({ course, programmingLanguage: ProgrammingLanguage.C });
        });

        test('Imports programming exercise', { tag: '@slow' }, async ({ login, page, courseManagementExercises, programmingExerciseCreation }) => {
            await login(instructor, `/course-management/${secondCourse.id}/exercises`);
            await courseManagementExercises.importProgrammingExercise();
            await courseManagementExercises.clickImportExercise(programmingExercise.id!);

            await programmingExerciseCreation.waitForFormToLoad();
            await expect(page.locator('#field_points')).toHaveValue(`${programmingExercise.maxPoints!}`);

            const uuid = generateUUID();
            await programmingExerciseCreation.setTitle('Import Test ' + uuid);
            await programmingExerciseCreation.setShortName('importtest' + uuid);
            await programmingExerciseCreation.setDueDate(dayjs().add(3, 'days'));

            const importResponse = await programmingExerciseCreation.import();
            expect(importResponse.status()).toBe(200);
            const exercise: ProgrammingExercise = await readResponseJson(importResponse);
            expect(exercise.id).toBeDefined();
            expect(exercise.title).toBe('Import Test ' + uuid);
            // Student participation is tested by ProgrammingExerciseParticipation tests
        });
    });

    // Seed courses are persistent — no cleanup needed
});

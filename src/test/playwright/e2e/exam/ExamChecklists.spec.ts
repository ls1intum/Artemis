import { test } from '../../support/fixtures';
import { admin, instructor, studentOne } from '../../support/users';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { generateUUID, prepareExam, startAssessing } from '../../support/utils';
import { SEED_COURSES } from '../../support/seedData';
import dayjs from 'dayjs';
import { ExamChecklistItem } from '../../support/pageobjects/exam/ExamDetailsPage';
import { ExerciseType } from '../../support/constants';
import textExerciseTemplate from '../../fixtures/exercise/text/template.json';
import { ExamExerciseGroupCreationPage } from '../../support/pageobjects/exam/ExamExerciseGroupCreationPage';
import { ExamExerciseGroupsPage } from '../../support/pageobjects/exam/ExamExerciseGroupsPage';
import { Page, expect } from '@playwright/test';
import { Commands } from '../../support/commands';
import { ExamAPIRequests } from '../../support/requests/ExamAPIRequests';

const course = SEED_COURSES.examManagement;

test.describe('Exam Checklists', () => {
    let lastCreatedExam: Exam | undefined;

    test.afterEach('Delete exam', ({ cleanup }) => {
        if (lastCreatedExam) {
            cleanup.deleteExam(lastCreatedExam);
            lastCreatedExam = undefined;
        }
    });

    test(
        'The checks for the number of exercise groups follow the groups that the instructor adds',
        { tag: '@fast' },
        async ({ page, login, examDetails, examExerciseGroups, examExerciseGroupCreation }) => {
            const exam = (lastCreatedExam = await createExam(course, page));
            const addGroups = async (...mandatory: boolean[]) => {
                await examDetails.openExerciseGroups();
                for (const isMandatory of mandatory) {
                    await addExamExerciseGroup(examExerciseGroups, examExerciseGroupCreation, isMandatory);
                }
                await navigateToExamDetailsPage(page, course, exam);
            };
            await login(instructor);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemUnchecked(ExamChecklistItem.LEAST_ONE_EXERCISE_GROUP);
            await examDetails.checkItemUnchecked(ExamChecklistItem.NUMBER_OF_EXERCISE_GROUPS);

            // The exam has two exercises, so one group is not enough.
            await addGroups(true);
            await examDetails.checkItemChecked(ExamChecklistItem.LEAST_ONE_EXERCISE_GROUP);
            await examDetails.checkItemUnchecked(ExamChecklistItem.NUMBER_OF_EXERCISE_GROUPS);

            // Two mandatory groups fill the exam, and an optional one does not hurt.
            await addGroups(true, false);
            await examDetails.checkItemChecked(ExamChecklistItem.NUMBER_OF_EXERCISE_GROUPS);

            // Three mandatory groups are more than the exam has exercises.
            await addGroups(true);
            await examDetails.checkItemUnchecked(ExamChecklistItem.NUMBER_OF_EXERCISE_GROUPS);
        },
    );

    test(
        'The checks for the exercises and points of the groups follow the content of the groups',
        { tag: '@fast' },
        async ({ page, login, examDetails, examAPIRequests, exerciseAPIRequests, examExerciseGroupCreation }) => {
            const exam = (lastCreatedExam = await createExam(course, page));
            await login(instructor);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemUnchecked(ExamChecklistItem.EACH_EXERCISE_GROUP_HAS_EXERCISES);
            await examDetails.checkItemUnchecked(ExamChecklistItem.POINTS_IN_EXERCISE_GROUPS_EQUAL);
            await examDetails.checkItemUnchecked(ExamChecklistItem.TOTAL_POINTS_POSSIBLE);

            // The exam is worth 20 points and every exercise is worth 10.
            const firstGroup = await examAPIRequests.addExerciseGroupForExam(exam);
            await exerciseAPIRequests.createTextExercise({ exerciseGroup: firstGroup }, 'Exercise ' + generateUUID(), textExerciseTemplate);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemChecked(ExamChecklistItem.EACH_EXERCISE_GROUP_HAS_EXERCISES);
            await examDetails.checkItemChecked(ExamChecklistItem.POINTS_IN_EXERCISE_GROUPS_EQUAL);
            await examDetails.checkItemUnchecked(ExamChecklistItem.TOTAL_POINTS_POSSIBLE);

            await examExerciseGroupCreation.addGroupWithExercise(exam, ExerciseType.TEXT, {}, false);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemChecked(ExamChecklistItem.TOTAL_POINTS_POSSIBLE);

            await examExerciseGroupCreation.addGroupWithExercise(exam, ExerciseType.TEXT);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemChecked(ExamChecklistItem.TOTAL_POINTS_POSSIBLE);

            // Three mandatory groups are worth more than the exam.
            await examExerciseGroupCreation.addGroupWithExercise(exam, ExerciseType.TEXT);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemChecked(ExamChecklistItem.EACH_EXERCISE_GROUP_HAS_EXERCISES);
            await examDetails.checkItemChecked(ExamChecklistItem.POINTS_IN_EXERCISE_GROUPS_EQUAL);
            await examDetails.checkItemUnchecked(ExamChecklistItem.TOTAL_POINTS_POSSIBLE);

            // The exercises of the first group now differ in points, and a new group has no exercise.
            const exerciseWithFewerPoints = { ...textExerciseTemplate, maxPoints: textExerciseTemplate.maxPoints - 1 };
            await exerciseAPIRequests.createTextExercise({ exerciseGroup: firstGroup }, 'Exercise ' + generateUUID(), exerciseWithFewerPoints);
            await examAPIRequests.addExerciseGroupForExam(exam);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemUnchecked(ExamChecklistItem.POINTS_IN_EXERCISE_GROUPS_EQUAL);
            await examDetails.checkItemUnchecked(ExamChecklistItem.EACH_EXERCISE_GROUP_HAS_EXERCISES);
        },
    );

    test('Instructor registers a student to exam and at least one student check is marked', { tag: '@fast' }, async ({ page, login, examDetails, studentExamManagement }) => {
        const exam = (lastCreatedExam = await createExam(course, page));
        await login(instructor);
        await navigateToExamDetailsPage(page, course, exam);
        await examDetails.checkItemUnchecked(ExamChecklistItem.LEAST_ONE_STUDENT);
        await examDetails.clickStudentsToRegister();
        await studentExamManagement.clickRegisterCourseStudents();
        await navigateToExamDetailsPage(page, course, exam);
        await examDetails.checkItemChecked(ExamChecklistItem.LEAST_ONE_STUDENT);
    });

    test.describe('Individual exam generation and exam preparation checks', { tag: '@fast' }, () => {
        let exam: Exam;

        test.beforeEach('Create exam', async ({ page }) => {
            exam = lastCreatedExam = await createExam(course, page);
        });

        test.beforeEach('Add exercise groups and register exam students', async ({ login, examExerciseGroupCreation, examAPIRequests }) => {
            await login(admin);
            for (let i = 0; i < exam.numberOfExercisesInExam!; i++) {
                await examExerciseGroupCreation.addGroupWithExercise(exam, ExerciseType.TEXT);
            }
            await examAPIRequests.registerAllCourseStudentsForExam(exam);
        });

        test('Instructor generates individual exams, prepares exercises for start and corresponding checks are marked', async ({
            page,
            login,
            examDetails,
            studentExamManagement,
        }) => {
            await login(instructor);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemUnchecked(ExamChecklistItem.ALL_EXAMS_GENERATED);
            await examDetails.checkItemUnchecked(ExamChecklistItem.ALL_EXERCISES_PREPARED);
            await examDetails.clickStudentExamsToGenerate();
            await studentExamManagement.clickGenerateStudentExams();
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemChecked(ExamChecklistItem.ALL_EXAMS_GENERATED);
            await examDetails.checkItemUnchecked(ExamChecklistItem.ALL_EXERCISES_PREPARED);
            await examDetails.clickStudentExamsToPrepareStart();
            // The checklist loads a snapshot; wait for preparation before navigating away from the students page.
            const preparationResponse = page.waitForResponse(
                (response) => response.request().method() === 'POST' && response.url().endsWith(`/api/exam/courses/${course.id}/exams/${exam.id}/student-exams/start-exercises`),
            );
            await studentExamManagement.clickPrepareExerciseStart();
            expect((await preparationResponse).status()).toBe(200);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemChecked(ExamChecklistItem.ALL_EXAMS_GENERATED);
            await examDetails.checkItemChecked(ExamChecklistItem.ALL_EXERCISES_PREPARED);
        });
    });

    test('Instructor sets the publish results and review dates and the corresponding checks are marked', { tag: '@fast' }, async ({ page, login, examDetails, examCreation }) => {
        const exam = (lastCreatedExam = await createExam(course, page));
        await login(instructor);
        await navigateToExamDetailsPage(page, course, exam);
        await examDetails.checkItemUnchecked(ExamChecklistItem.PUBLISHING_DATE_SET);
        await examDetails.checkItemUnchecked(ExamChecklistItem.START_DATE_REVIEW_SET);
        await examDetails.checkItemUnchecked(ExamChecklistItem.END_DATE_REVIEW_SET);
        await examDetails.clickEditExamForPublishDate();
        const examEndDate = dayjs(exam.endDate! as dayjs.Dayjs);
        await examCreation.setPublishResultsDate(examEndDate.add(1, 'hour'));
        await examCreation.update();
        await page.waitForURL(`**/exams/${exam.id}`);
        await examDetails.checkItemChecked(ExamChecklistItem.PUBLISHING_DATE_SET);
        await examDetails.checkItemUnchecked(ExamChecklistItem.START_DATE_REVIEW_SET);
        await examDetails.checkItemUnchecked(ExamChecklistItem.END_DATE_REVIEW_SET);
        await examDetails.clickEditExamForReviewDate();
        await examCreation.setStudentReviewStartDate(examEndDate.add(2, 'hour'));
        await examCreation.setStudentReviewEndDate(examEndDate.add(1, 'day'));
        await examCreation.update();
        await page.waitForURL(`**/exams/${exam.id}`);
        await examDetails.checkItemChecked(ExamChecklistItem.PUBLISHING_DATE_SET);
        await examDetails.checkItemChecked(ExamChecklistItem.START_DATE_REVIEW_SET);
        await examDetails.checkItemChecked(ExamChecklistItem.END_DATE_REVIEW_SET);
    });

    test(
        'Student makes a submission and missing assessment check is marked for instructor after assessment',
        { tag: '@slow' },
        async ({ page, login, examDetails, examManagement, courseAssessment, exerciseAssessment, textExerciseAssessment, examAPIRequests }) => {
            const exam = (lastCreatedExam = await prepareExam(course, dayjs().add(1, 'day'), ExerciseType.TEXT, page));
            await login(instructor);
            await examAPIRequests.finishExam(exam);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemUnchecked(ExamChecklistItem.UNFINISHED_ASSESSMENTS);
            await startAssessing(course.id!, exam.id!, 60000, examManagement, courseAssessment, exerciseAssessment);
            await textExerciseAssessment.addNewFeedback(5, 'OK');
            expect((await textExerciseAssessment.submit()).status()).toBe(200);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemChecked(ExamChecklistItem.UNFINISHED_ASSESSMENTS);
        },
    );

    test(
        'Student makes a quiz submission and unassessed quizzes check is marked for instructor after assessment',
        { tag: '@slow' },
        async ({ page, login, examDetails, examAPIRequests }) => {
            const exam = (lastCreatedExam = await prepareExam(course, dayjs().add(1, 'day'), ExerciseType.QUIZ, page));
            await login(instructor);
            await examAPIRequests.finishExam(exam);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemUnchecked(ExamChecklistItem.UNASSESSED_QUIZZES);
            await examDetails.clickEvaluateQuizExercises();
            await examDetails.checkItemChecked(ExamChecklistItem.UNASSESSED_QUIZZES);
        },
    );

    test(
        'Student does not submit the exam on time and corresponding check is marked',
        { tag: '@slow' },
        async ({ page, login, examDetails, examAPIRequests, examExerciseGroupCreation, examParticipation }) => {
            const examConfig = {
                startDate: dayjs(),
                endDate: dayjs().add(1, 'day'),
                publishResultsDate: dayjs().add(2, 'day'),
                gracePeriod: 0,
            };
            const exam = (lastCreatedExam = await createExam(course, page, examConfig));
            for (let i = 0; i < exam.numberOfExercisesInExam!; i++) {
                await examExerciseGroupCreation.addGroupWithExercise(exam, ExerciseType.TEXT, { textFixture: 'loremIpsum-short.txt' });
            }
            await examAPIRequests.registerStudentForExam(exam, studentOne);
            await examAPIRequests.generateMissingIndividualExams(exam);
            await examAPIRequests.prepareExerciseStartForExam(exam);
            await examParticipation.startParticipation(studentOne, course, exam);
            await login(instructor);
            await examAPIRequests.finishExam(exam);
            await navigateToExamDetailsPage(page, course, exam);
            await examDetails.checkItemUnchecked(ExamChecklistItem.UNSUBMITTED_EXERCISES);
            await examDetails.clickAssessUnsubmittedParticipations();
            await examDetails.checkItemChecked(ExamChecklistItem.UNSUBMITTED_EXERCISES);
        },
    );
});

async function createExam(course: Course, page: Page, customConfig?: Omit<Parameters<ExamAPIRequests['createExam']>[0], 'course'>) {
    const NUMBER_OF_EXERCISES = 2;
    const EXAM_MAX_POINTS = NUMBER_OF_EXERCISES * 10;

    await Commands.login(page, admin);
    const examConfig = {
        ...customConfig,
        course,
        examMaxPoints: EXAM_MAX_POINTS,
        numberOfExercisesInExam: NUMBER_OF_EXERCISES,
    };

    const examAPIRequests = new ExamAPIRequests(page);
    return await examAPIRequests.createExam(examConfig);
}

async function navigateToExamDetailsPage(page: Page, course: Course, exam: Exam) {
    await page.goto(`/course-management/${course.id}/exams/${exam.id}`);
    await expect(page.locator('jhi-exam-checklist')).toBeVisible();
}

async function addExamExerciseGroup(examExerciseGroups: ExamExerciseGroupsPage, examExerciseGroupCreation: ExamExerciseGroupCreationPage, isMandatory: boolean) {
    await examExerciseGroups.clickAddExerciseGroup();
    await examExerciseGroupCreation.typeTitle(`Group ${generateUUID()}`);
    await examExerciseGroupCreation.setMandatoryBox(isMandatory);
    await examExerciseGroupCreation.clickSave();
}

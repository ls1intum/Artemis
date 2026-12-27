import { APIRequestContext } from '@playwright/test';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExerciseType } from './constants';
import { deleteCourse, deleteExam, deleteExercise } from './deletion';

/**
 * Deletes the data of finished tests in the background, as an administrator and independent of the page of the test.
 * <p>
 * A deletion takes seconds, and more than 15 seconds when a build of the exercise is still running, because its container has to be stopped
 * first. So the worker starts its next test meanwhile. It waits for all deletions before it ends, and one that failed is an error of the run.
 * Only when the worker ends because a test failed, Playwright counts the error to that attempt of the test, so a retry that passes hides it.
 * <p>
 * This is only for data that no running test needs any more. A test that depends on the end of a deletion deletes through the API request
 * classes. Deletions of different calls overlap: do not delete an exam together with its course.
 */
export class Cleanup {
    private readonly deletions: Promise<Error | undefined>[] = [];
    private adminRequest?: Promise<APIRequestContext>;

    /**
     * @param createAdminRequest logs in an administrator, which happens with the first deletion
     * @param currentSpec        names the spec that is running, so that a failure at the end of the worker tells whose data is left
     */
    constructor(
        private readonly createAdminRequest: () => Promise<APIRequestContext>,
        private readonly currentSpec: () => string,
    ) {}

    /** Deletes the exam with its exercises. Nothing happens when the setup failed before the exam existed; the same applies to the other methods. */
    deleteExam(exam: Exam | undefined) {
        this.deleteExamsInOrder(exam);
    }

    /** Deletes one exam after the other. An exam with a bonus has to be deleted before its bonus exam, because it refers to the grading scale of that exam. */
    deleteExamsInOrder(...exams: (Exam | undefined)[]) {
        const existingExams = exams.filter((exam) => exam?.id);
        if (existingExams.length) {
            this.run(async (request) => {
                for (const exam of existingExams) {
                    await deleteExam(request, exam, (what) => console.warn(`[cleanup] ${what}`));
                }
            });
        }
    }

    /** Deletes the course with everything in it, so its exams and exercises need no deletion of their own. */
    deleteCourse(course: Course | undefined) {
        const courseId = course?.id;
        if (courseId) {
            this.run((request) => deleteCourse(request, courseId));
        }
    }

    deleteExercise(type: ExerciseType, exerciseId: number | undefined) {
        if (exerciseId) {
            this.run((request) => deleteExercise(request, type, exerciseId));
        }
    }

    /** Waits for all deletions and fails when one of them failed. */
    async finish() {
        const failures = (await Promise.all(this.deletions)).filter((failure) => failure !== undefined);
        await (await this.adminRequest)?.dispose();
        if (failures.length) {
            throw new AggregateError(failures, `The cleanup after the tests failed:\n${failures.map((failure) => failure.message).join('\n')}`);
        }
    }

    private run(deletion: (request: APIRequestContext) => Promise<void>) {
        const spec = this.currentSpec();
        this.adminRequest ??= this.createAdminRequest();
        // The failure is kept as a value: an unhandled rejection would be reported as an error of the test that happens to run at that moment.
        this.deletions.push(
            this.adminRequest.then(deletion).then(
                () => undefined,
                (failure) => new Error(`${spec}: ${failure.message}`, { cause: failure }),
            ),
        );
    }
}

import { APIRequestContext } from '@playwright/test';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { COURSE_ADMIN_BASE, ExerciseType, MODELING_EXERCISE_BASE, PROGRAMMING_EXERCISE_BASE, QUIZ_EXERCISE_BASE, TEXT_EXERCISE_BASE, UPLOAD_EXERCISE_BASE } from './constants';
import { DELETION_COMPLETION_TIMEOUT } from './timeouts';

/** What is being deleted; mirrors the entity types of the server-side deletion progress. */
type DeletionTarget = { entityType: 'EXERCISE'; entityId: number } | { entityType: 'EXAM'; entityId: number; courseId: number };

/** How a background deletion ended. */
type DeletionOutcome = { failed: false } | { failed: true; errorMessage: string };

type DeletionProgressBody = { entityType?: string; entityId?: number; status?: string; errorMessage?: string };

const POLL_INTERVALS_MS = [250, 500, 1000, 2000];

function statusUrl(target: DeletionTarget): string {
    switch (target.entityType) {
        case 'EXERCISE':
            return `api/exercise/exercises/${target.entityId}/deletion-progress`;
        case 'EXAM':
            return `api/exam/courses/${target.courseId}/exams/${target.entityId}/deletion-progress`;
    }
}

/** URL that answers 404 once the entity does not exist any more. Used when the progress endpoint knows nothing (204). */
function entityUrl(target: DeletionTarget): string {
    switch (target.entityType) {
        case 'EXERCISE':
            return `api/exercise/exercises/${target.entityId}`;
        case 'EXAM':
            return `api/exam/courses/${target.courseId}/exams/${target.entityId}`;
    }
}

/**
 * Waits until no deletion of the given exam or of one of its exercise groups is running, however it ends.
 * <p>
 * A delete request that was answered with 409 collided with such a deletion. Its own progress will never show up, because the exam status
 * describes the deletion that holds the exam, so the caller has to wait for the conflicting job to end and then send its request again.
 *
 * @param request the API context of a user who may delete in the course
 * @param courseId the course of the exam
 * @param examId the exam whose deletions are awaited
 * @param timeoutMs how long a conflicting deletion may stay in progress
 * @return how long was waited, in milliseconds
 */
async function awaitNoRunningExamDeletion(request: APIRequestContext, courseId: number, examId: number, timeoutMs = DELETION_COMPLETION_TIMEOUT): Promise<number> {
    const start = Date.now();
    const deadline = start + timeoutMs;
    for (let attempt = 0; ; attempt++) {
        const statusResponse = await request.get(statusUrl({ entityType: 'EXAM', entityId: examId, courseId }));
        const status = statusResponse.status();
        if (status === 200) {
            const progress = (await statusResponse.json()) as DeletionProgressBody;
            if (progress.status !== 'IN_PROGRESS') {
                return Date.now() - start;
            }
        } else if (status === 204 || status === 404) {
            // Nothing is known about a deletion (any more), or the exam itself is gone.
            return Date.now() - start;
        } else {
            throw new Error(`Could not read the deletion progress of exam ${examId}: ${status} ${await statusResponse.text()}`);
        }
        if (Date.now() > deadline) {
            throw new Error(`A deletion in exam ${examId} did not finish within ${timeoutMs} ms`);
        }
        await new Promise((resolve) => setTimeout(resolve, POLL_INTERVALS_MS[Math.min(attempt, POLL_INTERVALS_MS.length - 1)]));
    }
}

/**
 * Waits until an accepted (202) deletion finished in the background, by following the progress the server reports instead of sleeping.
 * <p>
 * The status endpoint of an exercise or an exam answers 404 once the entity is gone, which is the usual way a successful deletion ends here.
 * A deletion that failed on the server is reported as a failure and not as a timeout, so callers can retry or fail with the server's reason.
 *
 * @param request the API context of a user who may delete the entity
 * @param target the entity whose deletion was started
 * @param timeoutMs how long a deletion may stay in progress
 */
async function awaitDeletion(request: APIRequestContext, target: DeletionTarget, timeoutMs = DELETION_COMPLETION_TIMEOUT): Promise<DeletionOutcome> {
    const deadline = Date.now() + timeoutMs;
    for (let attempt = 0; ; attempt++) {
        const statusResponse = await request.get(statusUrl(target));
        const status = statusResponse.status();
        if (status === 404) {
            return { failed: false };
        }
        if (status === 200) {
            const progress = (await statusResponse.json()) as DeletionProgressBody;
            // The status of an exam is shared by the exam and its exercise groups; only a message about this entity counts.
            if (progress.entityType === target.entityType && progress.entityId === target.entityId) {
                if (progress.status === 'COMPLETED') {
                    return { failed: false };
                }
                if (progress.status === 'FAILED') {
                    return { failed: true, errorMessage: progress.errorMessage ?? 'the server did not report a reason' };
                }
            } else if ((await request.get(entityUrl(target))).status() === 404) {
                // The status describes another operation that replaced ours before its end was seen. The entity itself tells how ours ended: it is gone.
                return { failed: false };
            }
        } else if (status === 204) {
            // Nothing known about a deletion: it either finished long ago or never started. The entity itself tells which.
            const entityResponse = await request.get(entityUrl(target));
            if (entityResponse.status() === 404) {
                return { failed: false };
            }
        } else if (status >= 400) {
            throw new Error(`Could not read the progress of the deletion of ${target.entityType} ${target.entityId}: ${status} ${await statusResponse.text()}`);
        }
        if (Date.now() > deadline) {
            throw new Error(`The deletion of ${target.entityType} ${target.entityId} did not finish within ${timeoutMs} ms`);
        }
        await new Promise((resolve) => setTimeout(resolve, POLL_INTERVALS_MS[Math.min(attempt, POLL_INTERVALS_MS.length - 1)]));
    }
}

type CourseOperationProgressBody = { operationType?: string; status?: string; errorMessage?: string };

/**
 * Waits until an accepted (202) deletion of a course finished in the background, by following the progress of the course operation.
 * <p>
 * The status endpoint of a course operation is open to administrators and does not depend on the course, so the course itself is only
 * checked when the endpoint knows nothing about a deletion (204, or the status of another operation): then the course is gone when the
 * course endpoint answers 404. A deletion that failed on the server is reported as a failure and not as a timeout.
 *
 * @param request the API context of an administrator
 * @param courseId the course whose deletion was started
 * @param timeoutMs how long a deletion may stay in progress
 */
async function awaitCourseDeletion(request: APIRequestContext, courseId: number, timeoutMs = DELETION_COMPLETION_TIMEOUT): Promise<DeletionOutcome> {
    const deadline = Date.now() + timeoutMs;
    for (let attempt = 0; ; attempt++) {
        const statusResponse = await request.get(`api/admin/courses/${courseId}/operation-progress`);
        const status = statusResponse.status();
        if (status !== 200 && status !== 204) {
            throw new Error(`Could not read the progress of the deletion of course ${courseId}: ${status} ${await statusResponse.text()}`);
        }
        const progress = status === 200 ? ((await statusResponse.json()) as CourseOperationProgressBody) : undefined;
        if (progress?.operationType === 'DELETE' && progress.status === 'COMPLETED') {
            return { failed: false };
        }
        if (progress?.operationType === 'DELETE' && progress.status === 'FAILED') {
            return { failed: true, errorMessage: progress.errorMessage ?? 'the server did not report a reason' };
        }
        if (progress?.operationType !== 'DELETE' || progress.status !== 'IN_PROGRESS') {
            // Nothing known about a deletion: it either finished long ago or never started. The course itself tells which.
            const courseResponse = await request.get(`api/course/courses/${courseId}/for-instructor`);
            if (courseResponse.status() === 404) {
                return { failed: false };
            }
        }
        if (Date.now() > deadline) {
            throw new Error(`The deletion of course ${courseId} did not finish within ${timeoutMs} ms`);
        }
        await new Promise((resolve) => setTimeout(resolve, POLL_INTERVALS_MS[Math.min(attempt, POLL_INTERVALS_MS.length - 1)]));
    }
}

/**
 * Deletes the exam and waits until the server finished the deletion in the background.
 *
 * @param request the API context of a user who may delete the exam
 * @param exam the exam, which may be undefined when its creation failed
 * @param reportRecovery receives a description when the deletion only succeeded after a retry
 */
export async function deleteExam(request: APIRequestContext, exam: Exam | undefined, reportRecovery: (what: string) => void) {
    // The setup may have failed before the exam existed.
    if (!exam?.id || !exam.course?.id) {
        return;
    }
    const courseId = exam.course.id;
    // Deleting an exam whose programming exercises still have builds in flight fails, because the build results are written while the
    // exercise is being removed. The server now reports that as a failed background deletion (or a 5xx when it cannot even start one).
    // Such builds finish within seconds, so the delete is repeated for a bounded time; a retry is recorded in the report and anything
    // that still fails afterwards is a real failure.
    let retryDeadline = Date.now() + 30_000;
    // A conflict can also come from the deletion of a single exercise of the exam, which the exam progress does not report. It is retried until
    // the same bounded deadline a deletion may take, instead of a fixed number of attempts that a slow deletion would exhaust.
    const conflictDeadline = Date.now() + DELETION_COMPLETION_TIMEOUT;
    for (let attempt = 1; ; attempt++) {
        const response = await request.delete(`api/exam/courses/${courseId}/exams/${exam.id}`);
        const status = response.status();
        // A missing exam is fine (a test may already have deleted it); anything else would leak the exam into later tests.
        if (status === 404) {
            return;
        }
        if (status === 409) {
            // A deletion that holds the exam or one of its exercise groups is running, so this request was refused and its own progress will
            // never show up. Wait for the conflicting job to end, then send the request again. The wait is not a retry caused by builds,
            // so it does not use up the retry budget.
            if (Date.now() > conflictDeadline) {
                throw new Error(`Failed to delete exam ${exam.id}: it keeps conflicting with other deletions (${await response.text()})`);
            }
            const waited = await awaitNoRunningExamDeletion(request, courseId, exam.id);
            retryDeadline += waited;
            await new Promise((resolve) => setTimeout(resolve, 500));
            continue;
        }
        let failure: string;
        if (status >= 500) {
            failure = `${status} ${await response.text()}`;
        } else if (response.ok()) {
            // 202: the deletion runs in the background.
            const outcome = await awaitDeletion(request, { entityType: 'EXAM', entityId: exam.id, courseId });
            if (!outcome.failed) {
                return;
            }
            failure = outcome.errorMessage;
        } else {
            // Authorization and validation errors are permanent: retry only failures caused by active builds.
            throw new Error(`Failed to delete exam ${exam.id}: ${status} ${await response.text()}`);
        }
        if (Date.now() > retryDeadline) {
            throw new Error(`Failed to delete exam ${exam.id}: ${failure}`);
        }
        if (attempt === 1) {
            reportRecovery(`deleteExam: exam ${exam.id} could not be deleted at first (${failure}), retrying while its builds finish`);
        }
        await new Promise((resolve) => setTimeout(resolve, 2000));
    }
}

/**
 * Deletes the course and waits until the server finished the deletion in the background. A course that is already gone (404) is fine,
 * because that is the state a cleanup wants to reach.
 * <p>
 * When a test ends, the server may still store what follows from its last action, for example the notifications for a new message. A deletion
 * that collides with this fails, so it is repeated for a bounded time. Anything that still fails afterwards is a real failure.
 *
 * @param request the API context of an administrator
 * @param courseId the course to delete
 */
export async function deleteCourse(request: APIRequestContext, courseId: number) {
    let retryDeadline: number | undefined;
    while (true) {
        const response = await request.delete(`${COURSE_ADMIN_BASE}/${courseId}`);
        let failure: string;
        if (response.status() === 202) {
            const outcome = await awaitCourseDeletion(request, courseId);
            if (!outcome.failed) {
                return;
            }
            failure = outcome.errorMessage;
        } else if (response.ok() || response.status() === 404) {
            return;
        } else {
            failure = `${response.status()} ${await response.text()}`;
        }
        // The time starts with the first failure, because a large course takes longer to delete
        retryDeadline ??= Date.now() + 5_000;
        if (Date.now() > retryDeadline) {
            throw new Error(`Failed to delete course ${courseId}: ${failure}`);
        }
        console.warn(`[recovery] deleteCourse: course ${courseId} could not be deleted (${failure}), trying again`);
        await new Promise((resolve) => setTimeout(resolve, 500));
    }
}

const EXERCISE_BASES: Record<ExerciseType, string> = {
    [ExerciseType.TEXT]: TEXT_EXERCISE_BASE,
    [ExerciseType.MODELING]: MODELING_EXERCISE_BASE,
    [ExerciseType.PROGRAMMING]: PROGRAMMING_EXERCISE_BASE,
    [ExerciseType.QUIZ]: QUIZ_EXERCISE_BASE,
    [ExerciseType.FILE_UPLOAD]: UPLOAD_EXERCISE_BASE,
};

/**
 * Deletes the exercise and waits until the server finished the deletion in the background. An exercise that is already gone (404) is fine.
 * A conflict (409) means that another deletion of the same exercise is running, which is awaited the same way.
 *
 * @param request the API context of a user who may delete the exercise
 * @param type the type of the exercise, which decides about the endpoint
 * @param exerciseId the exercise to delete
 */
export async function deleteExercise(request: APIRequestContext, type: ExerciseType, exerciseId: number) {
    const response = await request.delete(`${EXERCISE_BASES[type]}/${exerciseId}`, {
        params: type === ExerciseType.PROGRAMMING ? { deleteStudentReposBuildPlans: true, deleteBaseReposBuildPlans: true } : undefined,
    });
    if (response.status() === 404) {
        return;
    }
    if (!response.ok() && response.status() !== 409) {
        throw new Error(`Failed to delete exercise ${exerciseId}: ${response.status()} ${await response.text()}`);
    }
    const outcome = await awaitDeletion(request, { entityType: 'EXERCISE', entityId: exerciseId });
    if (outcome.failed) {
        throw new Error(`Failed to delete exercise ${exerciseId}: ${outcome.errorMessage}`);
    }
}

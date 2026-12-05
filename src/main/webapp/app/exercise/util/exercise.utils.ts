import { Exercise, ExerciseType, getCourseFromExercise, hasDueDatePassed } from 'app/exercise/shared/entities/exercise/exercise.model';
import dayjs from 'dayjs/esm';
import { InitializationState, Participation } from 'app/exercise/shared/entities/participation/participation.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { Observable, from, of } from 'rxjs';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { ExerciseUpdateWarningService } from 'app/exercise/exercise-update-warning/exercise-update-warning.service';
import type { ExerciseServicable, ExerciseUpdateRequestOptions } from 'app/exercise/services/exercise.service';
import { map, mergeMap, mergeWith, takeUntil } from 'rxjs/operators';
import { StudentParticipation, isPracticeMode } from 'app/exercise/shared/entities/participation/student-participation.model';
import type { TeamAssignmentPayload } from 'app/exercise/shared/entities/team/team.model';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { SubmissionType } from 'app/exercise/shared/entities/submission/submission-type.model';

export enum EditType {
    IMPORT,
    CREATE,
    UPDATE,
}

/**
 * Validates that every configured preceding date is strictly before the date to validate and that the date to validate is strictly before every configured following date.
 * Missing dates do not violate the sequence.
 */
export function validateStrictDateSequence(
    shouldPrecede: (dayjs.Dayjs | undefined)[],
    dateToValidate: dayjs.Dayjs | undefined,
    shouldFollow: (dayjs.Dayjs | undefined)[],
): boolean {
    return (
        shouldPrecede.every((precedingDate) => isStrictlyBeforeIfBothDefined(precedingDate, dateToValidate)) &&
        shouldFollow.every((followingDate) => isStrictlyBeforeIfBothDefined(dateToValidate, followingDate))
    );
}

function isStrictlyBeforeIfBothDefined(previousDate: dayjs.Dayjs | undefined, laterDate: dayjs.Dayjs | undefined): boolean {
    return previousDate === undefined || laterDate === undefined || previousDate.isBefore(laterDate);
}

export class SaveExerciseCommand<T extends Exercise> {
    constructor(
        private modalService: TumAetUiDialogService,
        private popupService: ExerciseUpdateWarningService,
        private exerciseService: ExerciseServicable<T>,
        private backupExercise: T,
        private editType: EditType,
    ) {}

    save(exercise: T, isExamMode: boolean, notificationText?: string): Observable<T> {
        const prepareRequestOptions = (): ExerciseUpdateRequestOptions => {
            switch (this.editType) {
                case EditType.UPDATE:
                    return notificationText ? { notificationText } : {};
                default:
                    return {};
            }
        };

        type SaveStep = [shouldReevaluate: boolean, requestOptions?: ExerciseUpdateRequestOptions];

        const callServer = ([shouldReevaluate, requestOptions]: SaveStep) => {
            const ex = Exercise.sanitize(exercise);
            switch (this.editType) {
                case EditType.IMPORT:
                    return this.exerciseService.import!(ex);
                case EditType.CREATE:
                    return this.exerciseService.create(ex);
                case EditType.UPDATE:
                    if (shouldReevaluate) {
                        return this.exerciseService.reevaluateAndUpdate(ex, requestOptions);
                    } else {
                        return this.exerciseService.update(ex, requestOptions);
                    }
            }
        };

        let saveObservable: Observable<SaveStep> = of([false, prepareRequestOptions()]);

        const popupRefObs = from(this.popupService.checkExerciseBeforeUpdate(exercise, this.backupExercise, isExamMode));

        if (this.modalService.hasOpenDialogs()) {
            const confirmedCase = popupRefObs.pipe(mergeMap((ref) => ref.componentInstance.confirmed.pipe(map((): SaveStep => [false, prepareRequestOptions()]))));
            const reEvaluatedCase = popupRefObs.pipe(
                mergeMap((ref) => ref.componentInstance.reEvaluated.pipe(map((): SaveStep => [true, { deleteFeedback: ref.componentInstance.deleteFeedback() }]))),
            );
            const canceledCase = popupRefObs.pipe(mergeMap((ref) => ref.componentInstance.canceled));

            saveObservable = confirmedCase.pipe(mergeWith(reEvaluatedCase), takeUntil(canceledCase));
        }

        return saveObservable.pipe(
            mergeMap(callServer),
            map((res) => res.body!),
        );
    }
}

/**
 * Checks if the due date of a given exercise lies in the past. If there is no due date it evaluates to false.
 *
 * @param exercise the participation belongs to.
 * @param participation needed to check for an individual due date.
 * @return {boolean} true, if the (individual) due date is in the past.
 */
export const hasExerciseDueDatePassed = (exercise: Exercise, participation?: Participation): boolean => {
    if (exercise.dueDate === undefined) {
        return false;
    }

    const referenceDate = getExerciseDueDate(exercise, participation)!;
    return dayjs(referenceDate).isBefore(dayjs());
};

/**
 * Returns the due date for an exercise.
 *
 * This might either be an individual due date for a participation, the
 * exercise due date itself, or no due date if the exercise has none.
 * @param exercise the participation belongs to.
 * @param participation for which the due date should be found.
 */
export function getExerciseDueDate(exercise: Exercise, participation?: Participation): dayjs.Dayjs | undefined {
    if (exercise.dueDate === undefined) {
        return undefined;
    } else {
        return participation?.individualDueDate ?? exercise.dueDate;
    }
}

/**
 * Determines if the exercise can be started, this is the case if:
 * - The current time is before the due date and there is no participation yet
 * - Or for programming exercises also if:
 *   - The current time is before the due date and the programming setup is not finished yet
 * @param exercise the exercise that should be started
 * @param participation the potentially existing participation
 */
export const isStartExerciseAvailable = (exercise: Exercise, participation?: StudentParticipation): boolean => {
    const isProgrammingExercise = exercise.type === ExerciseType.PROGRAMMING;

    const deadline = isProgrammingExercise ? (participation?.individualDueDate ?? exercise.dueDate ?? getCourseFromExercise(exercise)?.endDate) : exercise.dueDate;
    const isBeforeDueDate = !deadline || !dayjs().isAfter(deadline);
    if (!isProgrammingExercise) {
        return isBeforeDueDate && !participation;
    }

    return isBeforeDueDate && (!participation || programmingSetupNotFinished(participation));
};

/**
 * Determines if the student can resume a participation
 * @param exercise the exercise that should be started
 * @param participation the optional student participation with possibly an individual due date
 * @param gradedParticipation the individual or team participation whose extension postpones practice
 */
export const isResumeExerciseAvailable = (exercise: Exercise, participation?: StudentParticipation, gradedParticipation?: StudentParticipation): boolean => {
    if (exercise.type === ExerciseType.PROGRAMMING && !exercise.exerciseGroup) {
        const courseEnd = getCourseFromExercise(exercise)?.endDate;
        if (isPracticeMode(participation)) {
            return (!courseEnd || !dayjs().isAfter(courseEnd)) && isPracticeDeadlineOver(exercise, gradedParticipation);
        }
        const deadline = participation?.individualDueDate ?? exercise.dueDate ?? courseEnd;
        return !deadline || !dayjs().isAfter(deadline);
    }
    const dueDate = participation?.individualDueDate ?? exercise.dueDate;
    // A normal participation may only be resumed before the due date, a testrun only afterwards
    return (!dueDate || dayjs().isBefore(dueDate)) === !isPracticeMode(participation);
};

/**
 * Whether the work period for practicing is over, the same condition as the server checks before it starts the practice mode: the exercise due date has passed and, if the
 * graded participation has an individual due date (an extension), that due date has passed as well. There is no practice without a due date.
 * @param exercise the exercise that the student wants to practice
 * @param deadlineParticipation the graded participation of the student or the team, which may carry an individual due date
 */
const isPracticeDeadlineOver = (exercise: Exercise, deadlineParticipation?: StudentParticipation): boolean => {
    const dueDate = getExerciseDueDate(exercise, deadlineParticipation);
    return exercise.dueDate != undefined && dueDate != undefined && dayjs().isAfter(exercise.dueDate) && dayjs().isAfter(dueDate);
};

/**
 * The start practice button should be available for programming, quiz, text, and modeling exercises
 * - For quizzes when they are open for practice and the regular work period is over
 * - For programming, text, and modeling exercises when it's after the due date, also for a team exercise, which is practiced individually by each student.
 *   While the graded participation has an individual due date (an extension), practicing is only possible after that one, the server answers 403 before.
 * @param exercise the exercise that the student wants to practice
 * @param participation the potentially existing practice participation
 * @param deadlineParticipation the graded participation of the student (or of the team for a team exercise), which defines the individual due date.
 */
export const isStartPracticeAvailable = (exercise: Exercise, participation?: StudentParticipation, deadlineParticipation?: StudentParticipation): boolean => {
    switch (exercise.type) {
        case ExerciseType.QUIZ:
            return hasDueDatePassed(exercise);
        case ExerciseType.PROGRAMMING:
            const courseEnd = getCourseFromExercise(exercise)?.endDate;
            return (
                (!courseEnd || !dayjs().isAfter(courseEnd)) &&
                isPracticeDeadlineOver(exercise, deadlineParticipation) &&
                (!participation || programmingSetupNotFinished(participation))
            );
        case ExerciseType.TEXT:
        case ExerciseType.MODELING:
            return isPracticeDeadlineOver(exercise, deadlineParticipation) && !isPracticeMode(participation);
        default:
            return false;
    }
};

/**
 * The participations of a team exercise after the team assignment of the student changed.
 * The assignment delivers the participations of the team only. The practice participation of the student is individual, it belongs to the student rather than to the team,
 * so it has to survive the replacement.
 * @param current the participations the exercise currently has
 * @param delivered the participations that the team assignment delivers, missing when the student was unassigned because the server leaves an empty list out of the JSON
 */
export const withPracticeParticipations = (current: StudentParticipation[] | undefined, delivered: StudentParticipation[] | undefined): StudentParticipation[] => {
    const deliveredParticipations = delivered ?? [];
    const practiceParticipations = (current ?? []).filter(
        (participation) => isPracticeMode(participation) && !deliveredParticipations.some((other) => other.id === participation.id),
    );
    return [...deliveredParticipations, ...practiceParticipations];
};

/**
 * The participations of a team exercise after a team assignment arrived. The server leaves an empty list of participations out of the JSON, which happens for two different
 * messages that the team tells apart: an unassignment has no team, so the participations of the team the student left are dropped, whereas a team without participations,
 * for example a new one, leaves the participations of the student as they are, which also keeps a replayed message of that kind from erasing a participation the student started since.
 * @param current the participations the exercise currently has
 * @param assignment the team assignment that arrived
 */
export const participationsAfterTeamAssignment = (
    current: StudentParticipation[] | undefined,
    assignment: Pick<TeamAssignmentPayload, 'teamId' | 'studentParticipations'>,
): StudentParticipation[] | undefined => {
    if (assignment.studentParticipations === undefined && assignment.teamId !== undefined) {
        return current;
    }
    return withPracticeParticipations(current, assignment.studentParticipations);
};

/**
 * Checks whether the given exercise is eligible for receiving manual results.
 * If it is a programming exercise, the due date also has to be in the past.
 *
 * @param exercise
 */
export const areManualResultsAllowed = (exercise: Exercise): boolean => {
    if (exercise.type === ExerciseType.QUIZ) {
        return false;
    } else if (exercise.type !== ExerciseType.PROGRAMMING) {
        return !exercise.dueDate || dayjs().isAfter(exercise.dueDate);
    } else {
        const relevantDueDate = (exercise as ProgrammingExercise).buildAndTestStudentSubmissionsAfterDueDate ?? exercise.dueDate;
        return exercise.assessmentType !== AssessmentType.AUTOMATIC && (!relevantDueDate || dayjs().isAfter(relevantDueDate));
    }
};

/**
 * Gets the positive and capped to maximum points which is fixed at two decimal numbers
 *
 * @param totalScore the calculated score of a student
 * @param maxPoints the maximal points (including bonus points) of an exercise
 */
export const getPositiveAndCappedTotalScore = (totalScore: number, maxPoints: number): number => {
    // Do not allow negative score
    if (totalScore < 0) {
        totalScore = 0;
    }
    // Cap totalScore to maxPoints
    if (totalScore > maxPoints) {
        totalScore = maxPoints;
    }

    // Points have up to three decimal places, so rounding to two can exceed the maximum again (10.006 becomes 10.01) and the server rejects such a score
    return Math.min(+totalScore.toFixed(2), maxPoints);
};

export const getTotalMaxPoints = (exercise?: Exercise): number => {
    return (exercise?.maxPoints ?? 0) + (exercise?.bonusPoints ?? 0);
};

const programmingSetupNotFinished = (participation: StudentParticipation): boolean => {
    return (
        !!participation.initializationState &&
        [InitializationState.UNINITIALIZED, InitializationState.BUILD_PLAN_CONFIGURED, InitializationState.REPO_CONFIGURED, InitializationState.REPO_COPIED].includes(
            participation.initializationState,
        )
    );
};
export const countSubmissions = (participation?: StudentParticipation): number => {
    const commitHashSet = new Set<string>();

    participation?.submissions
        ?.filter((submission) => submission.type === SubmissionType.MANUAL)
        .map((submission) => (submission as ProgrammingSubmission).commitHash)
        .filter((commitHash): commitHash is string => commitHash !== undefined)
        .forEach((commitHash) => commitHashSet.add(commitHash));
    return commitHashSet.size;
};

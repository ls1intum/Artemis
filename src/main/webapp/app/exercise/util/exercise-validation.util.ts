import { Exercise, ExerciseMode, IncludedInOverallScore, ValidationField, ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { InvalidTimelineItem, TimelineStatus } from 'app/shared-ui/timeline/timeline.component';
import type { ExerciseUpdatePlagiarismComponent } from 'app/plagiarism/manage/exercise-update-plagiarism/exercise-update-plagiarism.component';
import { TranslateService } from '@ngx-translate/core';
import { validateStrictDateSequence } from 'app/exercise/util/exercise.utils';

/** Tooltips and aria-describedby targets both need resolved strings rather than keys. */
export function translateValidationReasons(reasons: readonly ValidationReason[], translateService: TranslateService): string[] {
    return reasons.map(({ translateKey, translateValues }) => translateService.instant(translateKey, translateValues));
}

const MIN_POINTS = 1;
const MAX_POINTS = 9999;
const MIN_BONUS_POINTS = 0;
const MAX_BONUS_POINTS = 9999;
const MIN_TEAM_SIZE = 1;
const MAX_TEAM_SIZE = 99;

export const TITLE_FIELD: ValidationField = { labelKey: 'artemisApp.lecture.title', elementId: 'field_title' };
export const CHANNEL_NAME_FIELD: ValidationField = { labelKey: 'artemisApp.lecture.channelName', elementId: 'field_channel_name' };
export const POINTS_FIELD: ValidationField = { labelKey: 'artemisApp.exercise.points', elementId: 'field_points' };
export const BONUS_POINTS_FIELD: ValidationField = { labelKey: 'artemisApp.exercise.bonusPoints', elementId: 'field_bonusPoints' };
// Both inputs share the label above them. Their own labels, Min and Max, do not say what is meant.
const TEAM_SIZE_FIELDS: Record<'minTeamSize' | 'maxTeamSize', ValidationField> = {
    minTeamSize: { labelKey: 'artemisApp.exercise.teamAssignmentConfig.teamSize', elementId: 'field_minTeamSize' },
    maxTeamSize: { labelKey: 'artemisApp.exercise.teamAssignmentConfig.teamSize', elementId: 'field_maxTeamSize' },
};
const EXAMPLE_SOLUTION_PUBLICATION_DATE_LABEL = 'artemisApp.exercise.exampleSolutionPublicationDate';

/** Facts a form's validity depends on that cannot be read off the exercise model itself. */
export interface ExerciseValidationViewState {
    isExamMode: boolean;
    /** Omit when the form does not enforce a minimum title length. */
    minTitleLength?: number;
    isTitleDisallowed: boolean;
    isChannelNameRequired: boolean;
    timelineStatus: TimelineStatus;
}

/**
 * The checks every exercise type shares; type-specific ones are added by the calling component. The reasons are in the order of the
 * fields on the page, because the footer leads to the field of the first one.
 */
export function getCommonExerciseInvalidReasons(exercise: Exercise, viewState: ExerciseValidationViewState): ValidationReason[] {
    return [
        ...getGeneralSectionInvalidReasons(exercise, viewState),
        ...getModeSectionInvalidReasons(exercise),
        ...getScheduleSectionInvalidReasons(exercise, viewState),
        ...getGradingSectionInvalidReasons(exercise),
    ];
}

/** The title and the channel name, which make up the general section of every form. */
export function getGeneralSectionInvalidReasons(exercise: Exercise, viewState: ExerciseValidationViewState): ValidationReason[] {
    const reasons: ValidationReason[] = [];
    validateTitle(exercise, viewState, reasons);
    validateChannelName(exercise, viewState, reasons);
    return reasons;
}

/** The team size, the only part of the mode section that can be invalid. */
export function getModeSectionInvalidReasons(exercise: Exercise): ValidationReason[] {
    const reasons: ValidationReason[] = [];
    validateTeamSize(exercise, reasons);
    return reasons;
}

/** The dates of the timeline. The exam sets the dates of its exercises, so there is nothing to check in one. */
export function getScheduleSectionInvalidReasons(exercise: Exercise, viewState: ExerciseValidationViewState): ValidationReason[] {
    if (viewState.isExamMode) {
        return [];
    }
    const reasons = getTimelineInvalidReasons(viewState.timelineStatus);
    // The last date of the timeline.
    validateExampleSolutionPublicationDate(exercise, viewState.timelineStatus, reasons);
    return reasons;
}

/** The points and the bonus points. */
export function getGradingSectionInvalidReasons(exercise: Exercise): ValidationReason[] {
    const reasons: ValidationReason[] = [];
    validatePoints(exercise, reasons);
    reasons.push(...getBonusPointsInvalidReasons(exercise));
    return reasons;
}

export function getPlagiarismInvalidReasons(plagiarismComponent: ExerciseUpdatePlagiarismComponent | undefined): ValidationReason[] {
    if (!plagiarismComponent) {
        return [];
    }

    const reasonsByControl: Record<string, ValidationReason> = {
        similarityThreshold: {
            translateKey: 'artemisApp.exercise.form.continuousPlagiarismControl.similarityThreshold.pattern',
            translateValues: {},
            field: { labelKey: 'artemisApp.plagiarism.similarityThreshold', elementId: 'plagiarism-similarity-threshold' },
        },
        minimumScore: {
            translateKey: 'artemisApp.exercise.form.continuousPlagiarismControl.minimumScore.customMin',
            translateValues: {},
            field: { labelKey: 'artemisApp.plagiarism.minimumScore', elementId: 'plagiarism-minimum-score' },
        },
        minimumSize: {
            translateKey: 'artemisApp.exercise.form.continuousPlagiarismControl.minimumSize.customMin',
            translateValues: {},
            field: {
                // A getter, because the label needs the exercise of the component. A host's computed() can run before that input is bound,
                // while no control is invalid yet.
                get labelKey() {
                    return plagiarismComponent.getMinimumSizeLabel();
                },
                elementId: 'plagiarism-minimum-size',
            },
        },
        continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod: {
            translateKey: 'artemisApp.exercise.form.continuousPlagiarismControl.continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod.pattern',
            translateValues: {},
            field: { labelKey: 'artemisApp.plagiarism.plagiarismCaseResponsePeriod', elementId: 'plagiarism-case-response-period' },
        },
    };

    // Read from a signal, so that a computed() calling this follows which control is invalid, not only whether one is.
    return plagiarismComponent
        .invalidControlNames()
        .filter((controlName) => controlName in reasonsByControl)
        .map((controlName) => reasonsByControl[controlName]);
}

/** Every date of the timeline that is missing, unreadable or in the wrong order. */
export function getTimelineInvalidReasons(timelineStatus: TimelineStatus): ValidationReason[] {
    return timelineStatus.invalidItems.map((item) => ({ translateKey: item.reasonKey, translateValues: { dateName: item.dateName }, field: getTimelineField(item) }));
}

function getTimelineField(item: InvalidTimelineItem): ValidationField {
    return { labelKey: item.labelStringKey, elementId: item.elementId };
}

function validateTitle(exercise: Exercise, viewState: ExerciseValidationViewState, reasons: ValidationReason[]): void {
    const title = exercise.title;
    if (title === undefined || title === '') {
        reasons.push({ translateKey: 'artemisApp.exercise.form.title.undefined', translateValues: {}, field: TITLE_FIELD });
        return;
    }

    const minTitleLength = viewState.minTitleLength;
    if (minTitleLength !== undefined && title.length < minTitleLength) {
        reasons.push({ translateKey: 'artemisApp.exercise.form.title.minlength', translateValues: { min: minTitleLength }, field: TITLE_FIELD });
        return;
    }

    if (viewState.isTitleDisallowed) {
        reasons.push({ translateKey: 'artemisApp.exercise.form.title.disallowedValue', translateValues: {}, field: TITLE_FIELD });
    }
}

function validateChannelName(exercise: Exercise, viewState: ExerciseValidationViewState, reasons: ValidationReason[]): void {
    if (viewState.isChannelNameRequired && !exercise.channelName) {
        reasons.push({ translateKey: 'artemisApp.exercise.form.channelName.empty', translateValues: {}, field: CHANNEL_NAME_FIELD });
    }
}

function validateTeamSize(exercise: Exercise, reasons: ValidationReason[]): void {
    if (exercise.mode !== ExerciseMode.TEAM) {
        return;
    }

    const config = exercise.teamAssignmentConfig;
    validateTeamSizeBound(config?.minTeamSize, 'minTeamSize', reasons);
    validateTeamSizeBound(config?.maxTeamSize, 'maxTeamSize', reasons);
    // The inputs move the other bound along, so only a stored or synchronized exercise can have the bounds the wrong way round.
    if (!reasons.length && config!.minTeamSize! > config!.maxTeamSize!) {
        reasons.push({ translateKey: 'artemisApp.exercise.form.minTeamSize.greaterThanMax', translateValues: {}, field: TEAM_SIZE_FIELDS.minTeamSize });
    }
}

function validateTeamSizeBound(teamSize: number | undefined, bound: 'minTeamSize' | 'maxTeamSize', reasons: ValidationReason[]): void {
    const field = TEAM_SIZE_FIELDS[bound];
    if (teamSize === undefined || teamSize === null) {
        reasons.push({ translateKey: `artemisApp.exercise.form.${bound}.required`, translateValues: {}, field });
    } else if (teamSize < MIN_TEAM_SIZE) {
        reasons.push({ translateKey: `artemisApp.exercise.form.${bound}.min`, translateValues: {}, field });
    } else if (teamSize > MAX_TEAM_SIZE) {
        reasons.push({ translateKey: `artemisApp.exercise.form.${bound}.max`, translateValues: {}, field });
    }
}

function validatePoints(exercise: Exercise, reasons: ValidationReason[]): void {
    const maxPoints = exercise.maxPoints;
    if (maxPoints === undefined || maxPoints === null) {
        reasons.push({ translateKey: 'artemisApp.exercise.form.points.undefined', translateValues: {}, field: POINTS_FIELD });
    } else if (maxPoints < MIN_POINTS) {
        reasons.push({ translateKey: 'artemisApp.exercise.form.points.customMin', translateValues: {}, field: POINTS_FIELD });
    } else if (maxPoints > MAX_POINTS) {
        reasons.push({ translateKey: 'artemisApp.exercise.form.points.customMax', translateValues: {}, field: POINTS_FIELD });
    }
}

/** Every form hides the input and resets the value to 0 on save unless the score includes it, so a stale value is not the user's to fix. */
export function getBonusPointsInvalidReasons(exercise: Exercise): ValidationReason[] {
    const reasons: ValidationReason[] = [];
    if (exercise.includedInOverallScore !== IncludedInOverallScore.INCLUDED_COMPLETELY) {
        return reasons;
    }

    const bonusPoints = exercise.bonusPoints;
    if (bonusPoints === undefined || bonusPoints === null) {
        reasons.push({ translateKey: 'artemisApp.exercise.form.bonusPoints.undefined', translateValues: {}, field: BONUS_POINTS_FIELD });
    } else if (bonusPoints < MIN_BONUS_POINTS) {
        reasons.push({ translateKey: 'artemisApp.exercise.form.bonusPoints.customMin', translateValues: {}, field: BONUS_POINTS_FIELD });
    } else if (bonusPoints > MAX_BONUS_POINTS) {
        reasons.push({ translateKey: 'artemisApp.exercise.form.bonusPoints.customMax', translateValues: {}, field: BONUS_POINTS_FIELD });
    }
    return reasons;
}

/** Derived from the dates rather than read off the flag {@link ExerciseService.validateDate} sets, so that it cannot lag behind them. */
function validateExampleSolutionPublicationDate(exercise: Exercise, timelineStatus: TimelineStatus, reasons: ValidationReason[]): void {
    const precedingDates = [exercise.releaseDate, exercise.startDate, exercise.dueDate, exercise.assessmentDueDate];
    if (!validateStrictDateSequence(precedingDates, exercise.exampleSolutionPublicationDate, [])) {
        // The timeline knows the input of the date. It checks the same order, so it reports the date as well.
        const item = timelineStatus.invalidItems.find((invalidItem) => invalidItem.labelStringKey === EXAMPLE_SOLUTION_PUBLICATION_DATE_LABEL);
        reasons.push({ translateKey: 'artemisApp.exercise.exampleSolutionPublicationDateError', translateValues: {}, field: item && getTimelineField(item) });
    }
}

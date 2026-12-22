import { ValidationField, ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { BONUS_POINTS_FIELD, CHANNEL_NAME_FIELD, POINTS_FIELD, TITLE_FIELD } from 'app/exercise/util/exercise-validation.util';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';

/** The sections of the programming exercise form. */
export const PROGRAMMING_FORM_SECTIONS = ['general', 'problem', 'language', 'build', 'participation', 'schedule', 'grading', 'comprehension'] as const;
export type ProgrammingFormSection = (typeof PROGRAMMING_FORM_SECTIONS)[number];

/** Something that blocks saving. The navigation marks its section, the simple mode shows its setting and the footer leads to the field of its reason. */
export interface ProgrammingFormProblem {
    section: ProgrammingFormSection;
    setting: ProgrammingExerciseInputField;
    reason: ValidationReason;
}

/** Where the user corrects a setting. */
type ProgrammingFormInput = Omit<ProgrammingFormProblem, 'reason'> & { field?: ValidationField };

const input = (section: ProgrammingFormSection, setting: ProgrammingExerciseInputField, labelKey: string, elementId: string): ProgrammingFormInput => ({
    section,
    setting,
    field: { labelKey, elementId },
});

const text = (key: string) => `artemisApp.programmingExercise.${key}`;
const { EDIT_REPOSITORIES_CHECKOUT_PATH: CHECKOUT_PATH, ADD_AUXILIARY_REPOSITORY: AUXILIARY_REPOSITORY, SUBMISSION_POLICY, BUILD_TIME_WINDOW } = ProgrammingExerciseInputField;

/** The inputs of the form that can hold an invalid value, with the label that the user sees and the id of the element that takes the focus. */
export const PROGRAMMING_FORM_INPUTS = {
    title: { section: 'general', setting: ProgrammingExerciseInputField.TITLE, field: TITLE_FIELD },
    channelName: { section: 'general', setting: ProgrammingExerciseInputField.CHANNEL_NAME, field: CHANNEL_NAME_FIELD },
    shortName: input('general', ProgrammingExerciseInputField.SHORT_NAME, 'artemisApp.exercise.shortName', 'field_shortName'),
    offlineIde: input('participation', ProgrammingExerciseInputField.ALLOW_OFFLINE_IDE, text('allowOfflineIde.title'), 'field_allowOfflineIde'),
    onlineIdeImage: input('participation', ProgrammingExerciseInputField.ALLOW_ONLINE_IDE, text('theiaImage.title'), 'field_theiaImage'),
    packageName: input('language', ProgrammingExerciseInputField.PACKAGE_NAME, text('packageName'), 'field_packageName'),
    appName: input('language', ProgrammingExerciseInputField.PACKAGE_NAME, text('appName'), 'field_appName'),
    assignmentCheckoutPath: input('build', CHECKOUT_PATH, text('checkoutPath.assignment'), 'field_assignmentRepositoryCheckoutPath'),
    testCheckoutPath: input('build', CHECKOUT_PATH, text('checkoutPath.tests'), 'field_testRepositoryCheckoutPath'),
    solutionCheckoutPath: input('build', CHECKOUT_PATH, text('checkoutPath.solution'), 'field_solutionRepositoryCheckoutPath'),
    buildTimeWindowStart: input('build', BUILD_TIME_WINDOW, text('buildTimeWindow.start'), 'build-time-window-start'),
    buildTimeWindowEnd: input('build', BUILD_TIME_WINDOW, text('buildTimeWindow.end'), 'build-time-window-end'),
    // The timeout is edited with the build plan. The id is not on this page, so the footer leads to the section.
    timeout: input('build', ProgrammingExerciseInputField.TIMEOUT, text('timeout.title'), 'field_timeout'),
    problemStatement: input('problem', ProgrammingExerciseInputField.PROBLEM_STATEMENT, text('problemStatement.title'), 'field_problemStatement'),
    points: { section: 'grading', setting: ProgrammingExerciseInputField.POINTS, field: POINTS_FIELD },
    bonusPoints: { section: 'grading', setting: ProgrammingExerciseInputField.BONUS_POINTS, field: BONUS_POINTS_FIELD },
    maxPenalty: input('grading', ProgrammingExerciseInputField.MAX_STATIC_CODE_ANALYSIS_PENALTY, text('maxStaticCodeAnalysisPenalty.title'), 'field_maxPenalty'),
    submissionLimit: input('grading', SUBMISSION_POLICY, text('submissionPolicy.submissionLimitTitle'), 'field_submissionLimit'),
    submissionPenalty: input('grading', SUBMISSION_POLICY, text('submissionPolicy.submissionPenalty.penaltyInputFieldTitle'), 'field_submissionLimitExceededPenalty'),
    /** Only the submission policy can hold an entry that no named check reports. */
    otherGradingEntry: { section: 'grading', setting: SUBMISSION_POLICY },
} satisfies Record<string, ProgrammingFormInput>;

/** The ids of the inputs of an auxiliary repository. A new repository has no id, so its position in the exercise identifies it. */
export const auxiliaryRepositoryInputId = (index: number, column: 'name' | 'directory' | 'description') => `auxiliary-repository-${index}-${column}`;

export const auxiliaryRepositoryInput = (index: number, column: 'name' | 'directory'): ProgrammingFormInput =>
    input('build', AUXILIARY_REPOSITORY, text(`auxiliaryRepository.${column === 'name' ? 'repositoryName' : 'checkoutDirectory'}`), auxiliaryRepositoryInputId(index, column));

export function createProblem(
    { section, setting, field }: ProgrammingFormInput,
    translateKey: string,
    translateValues: ValidationReason['translateValues'] = {},
): ProgrammingFormProblem {
    return { section, setting, reason: field ? { translateKey, translateValues, field } : { translateKey, translateValues } };
}

/** Assigns reasons that a shared check found to a section and a setting. */
export const assignReasons = (section: ProgrammingFormSection, setting: ProgrammingExerciseInputField, reasons: ValidationReason[]): ProgrammingFormProblem[] =>
    reasons.map((reason) => ({ section, setting, reason }));

/**
 * The settings that the Build section shows, and what it takes to show them as they are. The other sections change the exercise and its config in place, so the
 * Build section would not notice. A changed object makes it render again.
 */
export interface DisplayedBuildSettings {
    staticCodeAnalysis: boolean;
    sequentialTestRuns: boolean;
    checkoutSolutionRepository: boolean;
    recreateBuildPlans: boolean;
    preview: boolean;
    auxiliaryRepositories: boolean;
    programmingLanguage?: ProgrammingLanguage;
    projectType?: ProjectType;
}

export function getDisplayedBuildSettings(
    exercise: ProgrammingExercise,
    config: ProgrammingExerciseCreationConfig,
    isDisplayed: Record<ProgrammingExerciseInputField, boolean>,
    isShortNameValid: boolean,
): DisplayedBuildSettings {
    const { id, programmingLanguage, projectType, shortName } = exercise;
    const areRepositoriesDisplayed = isDisplayed.addAuxiliaryRepository || isDisplayed.editRepositoriesCheckoutPath;
    return {
        staticCodeAnalysis: isDisplayed.enableStaticCodeAnalysis && !!programmingLanguage && config.staticCodeAnalysisAllowed,
        sequentialTestRuns: isDisplayed.sequentialTestRuns && !!config.sequentialTestRunsAllowed,
        checkoutSolutionRepository: !id && !!programmingLanguage && config.checkoutSolutionRepositoryAllowed,
        recreateBuildPlans: config.isImportFromExistingExercise,
        preview: areRepositoriesDisplayed && !!shortName && isShortNameValid,
        auxiliaryRepositories: areRepositoriesDisplayed && !config.isImportFromExistingExercise && config.auxiliaryRepositoriesSupported,
        programmingLanguage,
        projectType,
    };
}

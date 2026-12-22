import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';

/** The translation key of the text that sums up the assessment instructions while they are folded. It takes the number of criteria as `count`. */
export function getAssessmentInstructionsSummaryKey(exercise: Exercise): string {
    if (exercise.gradingCriteria?.length) {
        return 'artemisApp.exercise.form.folds.criteria';
    }
    return exercise.gradingInstructions ? 'artemisApp.exercise.form.folds.text' : 'artemisApp.exercise.form.folds.none';
}

import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';

export type ExerciseFormType = 'create' | 'edit' | 'import';

/** What a form does. The title bar asks before the exercise is there, because the shell renders before the page. */
export function getExerciseFormType(exercise: Exercise | undefined, isImport: boolean): ExerciseFormType | undefined {
    if (!exercise) {
        return undefined;
    }
    if (!exercise.id) {
        return 'create';
    }
    return isImport ? 'import' : 'edit';
}

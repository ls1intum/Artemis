import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';

/**
 * @param exercise a programming exercise
 * @returns whether the tests of the exercise can run in the sandbox: only the Java templates integrate Ares, and the black-box template runs its tests without it
 */
export function supportsSandbox(exercise: ProgrammingExercise): boolean {
    return exercise.id !== undefined && exercise.programmingLanguage === ProgrammingLanguage.JAVA && exercise.projectType !== ProjectType.MAVEN_BLACKBOX;
}

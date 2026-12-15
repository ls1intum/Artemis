import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';

/**
 * Connects the exercises of a student exam with its exam. The server sends the exercise group of an exercise without its exam, so without this
 * the course of an exercise, and with it the course settings such as the rounding of scores, cannot be found from the exercise.
 *
 * The groups are built field by field and not copied: the `exercises` of a group are the very objects that are connected here, so they must stay the
 * same instances. An exercise without a group gets a group that only carries the exam.
 *
 * @param studentExam the student exam whose exercises are connected, changed in place
 */
export function connectExercisesToExam(studentExam: StudentExam): void {
    studentExam.exercises = studentExam.exercises?.map((exercise: Exercise) => {
        const group = exercise.exerciseGroup ?? new ExerciseGroup();
        const groupWithExam = new ExerciseGroup();
        groupWithExam.id = group.id;
        groupWithExam.title = group.title;
        groupWithExam.isMandatory = group.isMandatory;
        groupWithExam.exercises = group.exercises;
        groupWithExam.exam = studentExam.exam;
        exercise.exerciseGroup = groupWithExam;
        return exercise;
    });
}

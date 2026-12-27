import { describe, expect, it } from 'vitest';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { toProgrammingExerciseTimelineUpdateDTO } from 'app/programming/manage/services/programming-exercise-timeline-update-dto.model';

describe('toProgrammingExerciseTimelineUpdateDTO', () => {
    it.each([true, false, undefined])('should pass the assessment options on (%s)', (value) => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.id = 5;
        exercise.allowComplaintsForAutomaticAssessments = value;
        exercise.showTestNamesToStudents = value;
        exercise.releaseTestsWithExampleSolution = value;

        const dto = toProgrammingExerciseTimelineUpdateDTO(exercise);

        expect(dto).toHaveProperty('allowComplaintsForAutomaticAssessments', value);
        expect(dto).toHaveProperty('showTestNamesToStudents', value);
        expect(dto).toHaveProperty('releaseTestsWithExampleSolution', value);
    });
});

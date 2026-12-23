import { convertDateFromClient } from 'app/foundation/util/date.utils';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { getSavedAssessmentDueDate } from 'app/programming/shared/utils/programming-exercise.utils';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';

/**
 * DTO for updating the timeline of a programming exercise.
 * Contains only the fields that can be updated via the timeline endpoint: the dates and the assessment options.
 * The server clears a missing date, but keeps the stored value of a missing assessment option.
 */
export interface ProgrammingExerciseTimelineUpdateDTO {
    id: number;
    releaseDate?: string;
    startDate?: string;
    dueDate?: string;
    assessmentType?: AssessmentType;
    assessmentDueDate?: string;
    exampleSolutionPublicationDate?: string;
    buildAndTestStudentSubmissionsAfterDueDate?: string;
    allowComplaintsForAutomaticAssessments?: boolean;
    showTestNamesToStudents?: boolean;
    releaseTestsWithExampleSolution?: boolean;
}

/**
 * Converts a ProgrammingExercise entity to a ProgrammingExerciseTimelineUpdateDTO
 * for sending only timeline-related fields to the server.
 *
 * @param exercise the programming exercise to convert
 * @returns a ProgrammingExerciseTimelineUpdateDTO with only timeline fields
 */
export function toProgrammingExerciseTimelineUpdateDTO(exercise: ProgrammingExercise): ProgrammingExerciseTimelineUpdateDTO {
    return {
        id: exercise.id!,
        releaseDate: convertDateFromClient(exercise.releaseDate),
        startDate: convertDateFromClient(exercise.startDate),
        dueDate: convertDateFromClient(exercise.dueDate),
        assessmentType: exercise.assessmentType,
        assessmentDueDate: convertDateFromClient(getSavedAssessmentDueDate(exercise)),
        exampleSolutionPublicationDate: convertDateFromClient(exercise.exampleSolutionPublicationDate),
        buildAndTestStudentSubmissionsAfterDueDate: convertDateFromClient(exercise.buildAndTestStudentSubmissionsAfterDueDate),
        allowComplaintsForAutomaticAssessments: exercise.allowComplaintsForAutomaticAssessments,
        showTestNamesToStudents: exercise.showTestNamesToStudents,
        releaseTestsWithExampleSolution: exercise.releaseTestsWithExampleSolution,
    };
}

import { IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { convertDateFromClient } from 'app/foundation/util/date.utils';
import type { UpdateTextExercise } from 'app/openapi/model/update-text-exercise';

/**
 * Converts a TextExercise to the DTO that the create, update, re-evaluate and import endpoints take,
 * with courseId and exerciseGroupId as IDs instead of full objects.
 */
export function toUpdateTextExerciseDTO(textExercise: TextExercise): UpdateTextExercise {
    // Compute constrained bonus points without mutating the input
    const bonusPoints = textExercise.includedInOverallScore !== IncludedInOverallScore.INCLUDED_COMPLETELY ? 0 : (textExercise.bonusPoints ?? 0);

    // Convert competency links to DTOs (just competency ID and weight)
    const competencyLinkDTOs = (textExercise.competencyLinks ?? []).map((link) => ({
        competency: link.competency && { id: link.competency.id },
        weight: link.weight,
    }));

    // Convert grading criteria to DTOs
    const gradingCriteriaDTOs = textExercise.gradingCriteria?.map((criterion) => ({
        id: criterion.id,
        title: criterion.title,
        structuredGradingInstructions: criterion.structuredGradingInstructions?.map((instruction) => ({
            id: instruction.id,
            credits: instruction.credits,
            gradingScale: instruction.gradingScale,
            instructionDescription: instruction.instructionDescription,
            feedback: instruction.feedback,
            usageCount: instruction.usageCount,
        })),
    }));

    // Determine courseId and exerciseGroupId - only one should be set (mutually exclusive)
    // For course exercises: set courseId, leave exerciseGroupId undefined
    // For exam exercises: set exerciseGroupId, leave courseId undefined
    const exerciseGroupId = textExercise.exerciseGroup?.id;
    const courseId = exerciseGroupId ? undefined : textExercise.course?.id;

    // Convert categories to JSON strings
    const categories = ExerciseService.stringifyExerciseDTOCategories(textExercise);

    return {
        id: textExercise.id,
        title: textExercise.title,
        shortName: textExercise.shortName,
        maxPoints: textExercise.maxPoints,
        bonusPoints,
        releaseDate: convertDateFromClient(textExercise.releaseDate),
        startDate: convertDateFromClient(textExercise.startDate),
        dueDate: convertDateFromClient(textExercise.dueDate),
        assessmentDueDate: convertDateFromClient(textExercise.assessmentDueDate),
        exampleSolutionPublicationDate: convertDateFromClient(textExercise.exampleSolutionPublicationDate),
        difficulty: textExercise.difficulty,
        includedInOverallScore: textExercise.includedInOverallScore,
        problemStatement: textExercise.problemStatement,
        gradingInstructions: textExercise.gradingInstructions,
        categories,
        presentationScoreEnabled: textExercise.presentationScoreEnabled,
        secondCorrectionEnabled: textExercise.secondCorrectionEnabled,
        allowComplaintsForAutomaticAssessments: textExercise.allowComplaintsForAutomaticAssessments,
        channelName: textExercise.channelName,
        gradingCriteria: gradingCriteriaDTOs,
        competencyLinks: competencyLinkDTOs,
        courseId,
        exerciseGroupId,
        exampleSolution: textExercise.exampleSolution,
        mode: textExercise.mode,
        teamAssignmentConfig: textExercise.teamAssignmentConfig
            ? { minTeamSize: textExercise.teamAssignmentConfig.minTeamSize, maxTeamSize: textExercise.teamAssignmentConfig.maxTeamSize }
            : undefined,
        plagiarismDetectionConfig: textExercise.plagiarismDetectionConfig,
    };
}

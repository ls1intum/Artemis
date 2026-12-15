import { ExerciseService } from 'app/exercise/services/exercise.service';
import { convertDateFromClient } from 'app/foundation/util/date.utils';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { DiagramType, DiagramTypeValues } from 'app/openapi/model/diagram-type';
import type { ImportModelingExercise } from 'app/openapi/model/import-modeling-exercise';
import type { UpdateModelingExercise } from 'app/openapi/model/update-modeling-exercise';

/**
 * Convert ModelingExercise → Update DTO.
 */
export function toUpdateModelingExerciseDTO(modelingExercise: ModelingExercise): UpdateModelingExercise {
    modelingExercise = ExerciseService.setBonusPointsConstrainedByIncludedInOverallScore(modelingExercise);
    const categories = ExerciseService.stringifyExerciseDTOCategories(modelingExercise);
    // Determine courseId and exerciseGroupId - only one should be set (mutually exclusive).
    // For course exercises: set courseId, leave exerciseGroupId undefined.
    // For exam exercises: set exerciseGroupId, leave courseId undefined (checkCourseAndExerciseGroupExclusivity rejects both).
    const exerciseGroupId = modelingExercise.exerciseGroup?.id;
    const courseId = exerciseGroupId ? undefined : (modelingExercise.course?.id ?? modelingExercise.exerciseGroup?.exam?.course?.id);
    return {
        id: modelingExercise.id,
        title: modelingExercise.title,
        channelName: modelingExercise.channelName,
        shortName: modelingExercise.shortName,
        problemStatement: modelingExercise.problemStatement,
        categories: categories,
        difficulty: modelingExercise.difficulty,
        maxPoints: modelingExercise.maxPoints,
        bonusPoints: modelingExercise.bonusPoints,
        includedInOverallScore: modelingExercise.includedInOverallScore,
        allowComplaintsForAutomaticAssessments: modelingExercise.allowComplaintsForAutomaticAssessments ?? false,
        presentationScoreEnabled: modelingExercise.presentationScoreEnabled ?? false,
        secondCorrectionEnabled: modelingExercise.secondCorrectionEnabled ?? false,
        releaseDate: convertDateFromClient(modelingExercise.releaseDate),
        startDate: convertDateFromClient(modelingExercise.startDate),
        dueDate: convertDateFromClient(modelingExercise.dueDate),
        assessmentDueDate: convertDateFromClient(modelingExercise.assessmentDueDate),
        exampleSolutionPublicationDate: convertDateFromClient(modelingExercise.exampleSolutionPublicationDate),
        diagramType: toDiagramType(modelingExercise.diagramType),
        exampleSolutionModel: modelingExercise.exampleSolutionModel,
        exampleSolutionExplanation: modelingExercise.exampleSolutionExplanation,
        courseId,
        exerciseGroupId,
        mode: modelingExercise.mode,
        teamAssignmentConfig: modelingExercise.teamAssignmentConfig
            ? { minTeamSize: modelingExercise.teamAssignmentConfig.minTeamSize, maxTeamSize: modelingExercise.teamAssignmentConfig.maxTeamSize }
            : undefined,
        plagiarismDetectionConfig: modelingExercise.plagiarismDetectionConfig,
        gradingCriteria: modelingExercise.gradingCriteria ?? [],
        gradingInstructions: modelingExercise.gradingInstructions,
        competencyLinks: (modelingExercise.competencyLinks ?? []).map((link) => ({
            competency: { id: link.competency!.id! },
            weight: link.weight ?? 1,
        })),
    };
}

/**
 * Converts a ModelingExercise entity to an ImportModelingExerciseDTO (flat course/exerciseGroup ids plus mode, team and
 * plagiarism configuration), so the import endpoint receives the dumb DTO shape instead of a nested entity.
 *
 * @param modelingExercise the (adapted) source exercise to import
 * @returns the corresponding ImportModelingExerciseDTO
 */
export function toImportModelingExerciseDTO(modelingExercise: ModelingExercise): ImportModelingExercise {
    return toUpdateModelingExerciseDTO(modelingExercise);
}

/**
 * Apollon knows one diagram type more than the server (ReachabilityGraph). The exercise form never offers it, so every
 * type the editor sends is one the server knows.
 */
function toDiagramType(diagramType: ModelingExercise['diagramType']): DiagramType | undefined {
    return DiagramTypeValues.find((serverType) => serverType === diagramType);
}

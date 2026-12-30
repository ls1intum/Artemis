import { Competency, CompetencyExerciseLink, CourseCompetency } from 'app/atlas/shared/entities/competency.model';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { TeamAssignmentConfig } from 'app/exercise/shared/entities/team/team-assignment-config.model';
import { parseJson } from 'app/foundation/util/json.util';
import { CompetencyExerciseLinkSnapshot } from 'app/openapi/model/competency-exercise-link-snapshot';
import { GradingCriterion as GradingCriterionResponse } from 'app/openapi/model/grading-criterion';
import { GradingInstruction as GradingInstructionResponse } from 'app/openapi/model/grading-instruction';
import { TeamAssignmentConfigSnapshot } from 'app/openapi/model/team-assignment-config-snapshot';

export const toTeamAssignmentConfig = (snapshot?: TeamAssignmentConfigSnapshot): TeamAssignmentConfig | undefined => {
    if (!snapshot) {
        return undefined;
    }
    const config = new TeamAssignmentConfig();
    config.id = snapshot.id;
    config.minTeamSize = snapshot.minTeamSize;
    config.maxTeamSize = snapshot.maxTeamSize;
    return config;
};

/**
 * Normalizes a single category entry from various input formats into an ExerciseCategory.
 * Handles JSON-encoded strings, plain text strings, ExerciseCategory instances, and plain objects with {category, color}.
 */
export const normalizeCategoryEntry = (value: unknown): ExerciseCategory | undefined => {
    if (!value) {
        return undefined;
    }
    if (value instanceof ExerciseCategory) {
        const category = value.category?.trim();
        return category ? new ExerciseCategory(category, value.color) : undefined;
    }
    if (typeof value === 'string') {
        const trimmed = value.trim();
        if (!trimmed) {
            return undefined;
        }
        try {
            const parsed = parseJson(trimmed);
            if (parsed && typeof parsed === 'object' && 'category' in parsed) {
                const category = (parsed as { category?: string }).category?.trim();
                if (!category) {
                    return undefined;
                }
                return new ExerciseCategory(category, (parsed as { color?: string }).color);
            }
        } catch {
            // not JSON-encoded, treat as plain text
        }
        return new ExerciseCategory(trimmed, undefined);
    }
    if (typeof value === 'object' && 'category' in value) {
        const category = (value as { category?: string }).category?.trim();
        if (!category) {
            return undefined;
        }
        return new ExerciseCategory(category, (value as { color?: string }).color);
    }
    return undefined;
};

/**
 * Normalizes an array of category entries into ExerciseCategory instances.
 */
export const normalizeCategoryArray = (values: unknown[]): ExerciseCategory[] => {
    return values.map(normalizeCategoryEntry).filter((entry): entry is ExerciseCategory => entry !== undefined);
};

/**
 * Maps competency link snapshots onto the current exercise's resolved competencies.
 */
export const toCompetencyLinks = (exercise: Exercise, snapshotLinks: CompetencyExerciseLinkSnapshot[] | undefined): CompetencyExerciseLink[] | undefined => {
    if (!snapshotLinks) {
        return undefined;
    }
    const competencyById = new Map<number, CourseCompetency>();
    const existingLinks = exercise.competencyLinks ?? [];
    for (const link of existingLinks) {
        if (link.competency?.id != undefined) {
            competencyById.set(link.competency.id, link.competency);
        }
    }
    const courseCompetencies = exercise.course?.competencies ?? [];
    const coursePrerequisites = exercise.course?.prerequisites ?? [];
    for (const competency of [...courseCompetencies, ...coursePrerequisites]) {
        if (competency.id != undefined) {
            competencyById.set(competency.id, competency);
        }
    }
    const mapped: CompetencyExerciseLink[] = [];
    for (const link of snapshotLinks) {
        const competencyId = link.competencyId?.competencyId;
        if (competencyId == undefined) {
            continue;
        }
        let competency = competencyById.get(competencyId);
        if (!competency) {
            // The form may not know a competency that somebody else has just linked. Keep the link by its id: the competency
            // selection finds the competency with it, and dropping the link would remove it with the next save of this form.
            competency = new Competency();
            competency.id = competencyId;
        }
        mapped.push(new CompetencyExerciseLink(competency, exercise, link.weight));
    }
    return mapped;
};

/**
 * Converts a grading instruction of a snapshot (plain JSON) into a GradingInstruction class instance.
 */
const toGradingInstruction = (dto: GradingInstructionResponse): GradingInstruction => {
    const instruction = new GradingInstruction();
    instruction.id = dto.id;
    instruction.credits = dto.credits ?? 0;
    instruction.gradingScale = dto.gradingScale ?? '';
    instruction.instructionDescription = dto.instructionDescription ?? '';
    instruction.feedback = dto.feedback ?? '';
    instruction.usageCount = dto.usageCount;
    return instruction;
};

/**
 * Converts a grading criterion of a snapshot (plain JSON) into a GradingCriterion class instance
 * with nested GradingInstruction instances.
 */
const toGradingCriterionEntry = (dto: GradingCriterionResponse): GradingCriterion => {
    const criterion = new GradingCriterion();
    criterion.id = dto.id;
    criterion.title = dto.title ?? '';
    criterion.structuredGradingInstructions = (dto.structuredGradingInstructions ?? []).map(toGradingInstruction);
    return criterion;
};

/**
 * Converts grading criteria of a snapshot to proper GradingCriterion class instances.
 * The server sends {@code Set<GradingCriterionDTO>} which arrives as plain JSON objects after
 * deserialization; this mapper creates proper class instances expected by the exercise model.
 */
export const toGradingCriteria = (snapshotCriteria: GradingCriterionResponse[] | undefined): GradingCriterion[] | undefined => {
    if (!snapshotCriteria) {
        return undefined;
    }
    // Sort by ID for a deterministic order — the server collects criteria into a Set
    // (unordered), so without sorting the incoming side can appear in a different order
    // than the user's local criteria in the conflict modal.
    return snapshotCriteria.map(toGradingCriterionEntry).sort((a, b) => (a.id ?? -1) - (b.id ?? -1));
};

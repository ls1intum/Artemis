import { PresentationRubricCriterion, PresentationRubricScale } from 'app/presentation/shared/entities/presentation-assessment.model';
import { MAX_RUBRIC_CRITERIA, rubricLevelCount } from 'app/presentation/shared/presentation-rubric.util';
import { parseJson } from 'app/foundation/util/json.util';

/** A valid template of at most MAX_RUBRIC_CRITERIA criteria stays far below this size. */
export const MAX_TEMPLATE_FILE_SIZE = 1024 * 1024;

/** Writes the criteria as a template file. */
export function writeRubricTemplate(criteria: PresentationRubricCriterion[]): string {
    return JSON.stringify(criteria, (key, value) => (key === 'id' ? undefined : value), 2);
}

/**
 * Reads the criteria of a template, or undefined if the text is no template.
 * Weights and texts outside their limits are kept, so that the editor shows them as errors.
 */
export function readRubricTemplate(text: string): PresentationRubricCriterion[] | undefined {
    let criteria: unknown;
    try {
        criteria = parseJson<unknown>(text);
    } catch {
        return undefined;
    }
    if (!Array.isArray(criteria) || criteria.length > MAX_RUBRIC_CRITERIA || !criteria.every(isCriterion)) {
        return undefined;
    }
    // Copying only the known fields drops ids, which would make the server update criteria of another rubric
    return criteria.map((criterion: PresentationRubricCriterion) => ({
        name: criterion.name,
        description: criterion.description,
        weight: criterion.weight,
        scale: criterion.scale,
        levels: criterion.levels.map((level) => ({ description: level.description })),
    }));
}

function isCriterion(value: unknown): value is PresentationRubricCriterion {
    return (
        isRecord(value) &&
        typeof value.name === 'string' &&
        isOptionalText(value.description) &&
        Number.isInteger(value.weight) &&
        Object.values(PresentationRubricScale).includes(value.scale as PresentationRubricScale) &&
        Array.isArray(value.levels) &&
        value.levels.length <= rubricLevelCount(value.scale as PresentationRubricScale) &&
        value.levels.every((level) => isRecord(level) && isOptionalText(level.description))
    );
}

function isRecord(value: unknown): value is Record<string, unknown> {
    return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function isOptionalText(value: unknown): boolean {
    return value === undefined || typeof value === 'string';
}

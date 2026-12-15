import { describe, expect, it } from 'vitest';

import { readRubricTemplate, writeRubricTemplate } from 'app/presentation/manage/presentation-rubric-template';
import { PresentationRubricScale } from 'app/presentation/shared/entities/presentation-assessment.model';
import { MAX_RUBRIC_CRITERIA } from 'app/presentation/shared/presentation-rubric.util';
import { rubricCriterion } from 'test/helpers/presentation-rubric-test-helpers';

describe('presentation rubric template', () => {
    const criterion = { name: 'Content', weight: 100, scale: PresentationRubricScale.THREE_POINT, levels: [{}, { description: 'Clear' }, {}] };

    function template(changes: Record<string, unknown>): string {
        return JSON.stringify([Object.assign({}, criterion, changes)]);
    }

    it('should read a written template back without the ids of the rubric', () => {
        const criteria = [
            rubricCriterion('Content', 60, PresentationRubricScale.FIVE_POINT, { id: 1, texts: true }),
            rubricCriterion('Delivery', 40, PresentationRubricScale.THREE_POINT, { id: 2 }),
        ];

        expect(readRubricTemplate(writeRubricTemplate(criteria))).toEqual([
            rubricCriterion('Content', 60, PresentationRubricScale.FIVE_POINT, { texts: true }),
            rubricCriterion('Delivery', 40, PresentationRubricScale.THREE_POINT),
        ]);
    });

    it('should drop ids and keep values outside their limits for the editor to show as errors', () => {
        expect(readRubricTemplate(template({ id: 7, name: ' ', weight: 0 }))).toEqual([
            { name: ' ', weight: 0, scale: PresentationRubricScale.THREE_POINT, levels: [{}, { description: 'Clear' }, {}] },
        ]);
    });

    it.each([
        { case: 'no JSON', text: '{' },
        { case: 'no list', text: JSON.stringify(criterion) },
        { case: 'too many criteria', text: JSON.stringify(Array.from({ length: MAX_RUBRIC_CRITERIA + 1 }, () => criterion)) },
        { case: 'a name that is no text', text: template({ name: 1 }) },
        { case: 'a description that is no text', text: template({ description: 1 }) },
        { case: 'a fractional weight', text: template({ weight: 12.5 }) },
        { case: 'an unknown scale', text: template({ scale: 'TEN_POINT' }) },
        { case: 'no levels', text: template({ levels: undefined }) },
        { case: 'more levels than the scale has', text: template({ levels: [{}, {}, {}, {}] }) },
        { case: 'a level description that is no text', text: template({ levels: [{ description: 1 }] }) },
    ])('should reject a file with $case', ({ text }) => {
        expect(readRubricTemplate(text)).toBeUndefined();
    });
});

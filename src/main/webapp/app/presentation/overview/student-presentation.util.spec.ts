import { describe, expect, it } from 'vitest';

import { StudentPresentationAssessment } from 'app/openapi/model/student-presentation-assessment';
import { isAssessed, presentationResultText } from 'app/presentation/overview/student-presentation.util';

describe('isAssessed', () => {
    it.each([
        { presentation: { resultPoints: 0 }, assessed: true },
        { presentation: { passed: false }, assessed: true },
        { presentation: { rubricScore: 0 }, assessed: true },
        { presentation: {}, assessed: false },
    ] as { presentation: StudentPresentationAssessment; assessed: boolean }[])('should be $assessed for $presentation', ({ presentation, assessed }) => {
        expect(isAssessed(presentation)).toBe(assessed);
    });
});

describe('presentationResultText', () => {
    const translate = (key: string) => key;

    it.each([
        {
            presentation: { presentationAssessment: { gradingMethod: 'SCORE', maxPoints: 100 }, resultPoints: 72.5 },
            text: '72.5 / 100 artemisApp.presentationAssessment.pointsUnit',
        },
        { presentation: { presentationAssessment: { gradingMethod: 'PASS_FAIL' }, passed: true }, text: 'artemisApp.presentationAssessment.result.passed' },
        { presentation: { presentationAssessment: { gradingMethod: 'PASS_FAIL' }, passed: false }, text: 'artemisApp.presentationAssessment.result.failed' },
        { presentation: { presentationAssessment: { gradingMethod: 'RUBRIC' }, rubricScore: 80 }, text: '80 %' },
        { presentation: { presentationAssessment: { gradingMethod: 'SCORE', maxPoints: 100 } }, text: 'artemisApp.presentationAssessment.pending' },
        { presentation: { presentationAssessment: { gradingMethod: 'PASS_FAIL' } }, text: 'artemisApp.presentationAssessment.pending' },
        { presentation: { presentationAssessment: { gradingMethod: 'RUBRIC' } }, text: 'artemisApp.presentationAssessment.pending' },
    ] as { presentation: StudentPresentationAssessment; text: string }[])('should describe the result as $text', ({ presentation, text }) => {
        expect(presentationResultText(presentation, translate)).toBe(text);
    });
});

import { describe, expect, it } from 'vitest';

import { StudentPresentationAssessment } from 'app/openapi/model/student-presentation-assessment';
import { presentationResultText } from 'app/presentation/overview/student-presentation.util';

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

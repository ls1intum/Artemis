import { PresentationGradingMethod } from 'app/openapi/model/presentation-grading-method';
import { StudentPresentationAssessment } from 'app/openapi/model/student-presentation-assessment';
import { isSet } from 'app/presentation/shared/presentation.util';

/** Whether the presentation has a result, whichever way it is graded. */
export function isAssessed(presentation: StudentPresentationAssessment): boolean {
    return [presentation.resultPoints, presentation.passed, presentation.rubricScore].some(isSet);
}

/** Describes the result of a presentation as its grading method expresses it, or that it is not assessed yet. */
export function presentationResultText(presentation: StudentPresentationAssessment, translate: (key: string) => string): string {
    const pending = translate('artemisApp.presentationAssessment.pending');
    switch (presentation.presentationAssessment?.gradingMethod) {
        case PresentationGradingMethod.PassFail:
            if (!isSet(presentation.passed)) {
                return pending;
            }
            return translate(presentation.passed ? 'artemisApp.presentationAssessment.result.passed' : 'artemisApp.presentationAssessment.result.failed');
        case PresentationGradingMethod.Rubric:
            return isSet(presentation.rubricScore) ? `${presentation.rubricScore} %` : pending;
        default:
            if (!isSet(presentation.resultPoints)) {
                return pending;
            }
            return `${presentation.resultPoints} / ${presentation.presentationAssessment?.maxPoints} ${translate('artemisApp.presentationAssessment.pointsUnit')}`;
    }
}

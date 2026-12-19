import { PresentationAssessmentGradingMethodEnum } from 'app/openapi/model/presentation-assessment';
import { StudentPresentationAssessment } from 'app/openapi/model/student-presentation-assessment';
import { isSet } from 'app/presentation/shared/presentation.util';

/** Describes the result of a presentation as its grading method expresses it, or that it is not assessed yet. */
export function presentationResultText(presentation: StudentPresentationAssessment, translate: (key: string) => string): string {
    const pending = translate('artemisApp.presentationAssessment.pending');
    switch (presentation.presentationAssessment?.gradingMethod) {
        case PresentationAssessmentGradingMethodEnum.PassFail:
            if (!isSet(presentation.passed)) {
                return pending;
            }
            return translate(presentation.passed ? 'artemisApp.presentationAssessment.result.passed' : 'artemisApp.presentationAssessment.result.failed');
        case PresentationAssessmentGradingMethodEnum.Rubric:
            return isSet(presentation.rubricScore) ? `${presentation.rubricScore} %` : pending;
        default:
            if (!isSet(presentation.resultPoints)) {
                return pending;
            }
            return `${presentation.resultPoints} / ${presentation.presentationAssessment?.maxPoints} ${translate('artemisApp.presentationAssessment.pointsUnit')}`;
    }
}

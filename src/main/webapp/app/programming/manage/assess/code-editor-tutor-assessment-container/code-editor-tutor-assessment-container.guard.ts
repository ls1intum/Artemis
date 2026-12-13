import { inject } from '@angular/core';
import { CanDeactivateFn } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import type { CodeEditorTutorAssessmentContainerComponent } from 'app/programming/manage/assess/code-editor-tutor-assessment-container/code-editor-tutor-assessment-container.component';

/**
 * Asks before leaving a programming assessment with unsaved changes or an open inline feedback draft. In its own file, so
 * routes that load the assessment lazily can use it without loading the component.
 */
export const canLeaveCodeEditorTutorAssessmentContainer: CanDeactivateFn<CodeEditorTutorAssessmentContainerComponent> = (component) => {
    if (component.codeEditorContainer()?.hasUnsavedInlineFeedback()) {
        // The same confirmation also covers the other pending changes.
        return component.confirmDiscardInlineFeedback();
    }
    if (component.hasPendingChanges && component.submission() !== undefined) {
        const translate = inject(TranslateService);
        return window.confirm(translate.instant('artemisApp.programmingAssessment.confirmLeave'));
    }
    return true;
};

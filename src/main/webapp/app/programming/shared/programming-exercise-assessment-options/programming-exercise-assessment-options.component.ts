import { Component, computed, effect, inject, input, model } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiCheckboxChangeEvent, TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { Dayjs } from 'dayjs/esm';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';

/** What students see of the assessment and whether they can complain about it. The schedule decides how the exercise is assessed. */
@Component({
    selector: 'jhi-programming-exercise-assessment-options',
    templateUrl: './programming-exercise-assessment-options.component.html',
    imports: [FormsModule, HelpIconComponent, TranslateDirective, TumAetUiCheckboxComponent, TumAetUiConfirmDialogComponent],
    providers: [TumAetUiConfirmationService],
})
export class ProgrammingExerciseAssessmentOptionsComponent {
    private readonly confirmationService = inject(TumAetUiConfirmationService);
    private readonly translateService = inject(TranslateService);

    readonly isExamMode = input.required<boolean>();
    readonly isImport = input(false);
    readonly assessmentType = input<AssessmentType>();
    readonly dueDate = input<Dayjs>();
    readonly complaintsInCourseEnabled = input(false);
    readonly canChangeTestCaseVisibility = input(false);
    /** Without a record, every option that applies is shown. */
    readonly isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord = input<Record<ProgrammingExerciseInputField, boolean>>();

    readonly allowComplaintsForAutomaticAssessments = model<boolean>();
    readonly showTestNamesToStudents = model<boolean>();
    readonly setTestCaseVisibilityToAfterDueDate = model<boolean>();

    protected readonly areTestNamesDisplayed = computed(() => this.isDisplayed(ProgrammingExerciseInputField.SHOW_TEST_NAMES_TO_STUDENTS));
    protected readonly areComplaintsDisplayed = computed(
        () => this.isDisplayed(ProgrammingExerciseInputField.COMPLAINT_ON_AUTOMATIC_ASSESSMENT) && (this.isExamMode() || this.complaintsInCourseEnabled()),
    );
    protected readonly areComplaintsDisabled = computed(() => this.assessmentType() !== AssessmentType.AUTOMATIC || (!this.isExamMode() && !this.dueDate()));
    /** The simple mode has no setting of its own for this option, which belongs to the test names. */
    protected readonly isTestCaseVisibilityDisplayed = computed(() => this.areTestNamesDisplayed() && this.isExamMode() && this.canChangeTestCaseVisibility());

    constructor() {
        effect(() => {
            // Do NOT reset the choice for automatic assessment: it is the only assessment type where it is meaningful, and this effect also runs on load,
            // so resetting it would wipe the persisted value every time the exercise editor is opened (issue #13070).
            if (this.assessmentType() === AssessmentType.SEMI_AUTOMATIC) {
                this.allowComplaintsForAutomaticAssessments.set(false);
            }
        });
    }

    /**
     * Applies a change of the test case visibility checkbox. Unchecking it for an imported exam exercise can leak
     * feedback, so that change only takes effect after the user confirmed it; until then the checkbox stays checked.
     *
     * @param event the change the checkbox reported
     * @param checkbox the checkbox that reported the change
     */
    onSetTestCaseVisibilityChange(event: TumAetUiCheckboxChangeEvent, checkbox: TumAetUiCheckboxComponent) {
        const newValue = event.checked;
        if (!newValue && this.isImport() && this.isExamMode()) {
            checkbox.checked.set(true);
            // The click already unchecked the native input, and the binding sees no change to write back, so check it
            // again here. Otherwise the box shows a tick while the input, and with it assistive technology, says unchecked.
            const input = event.originalEvent.target;
            if (input instanceof HTMLInputElement) {
                input.checked = true;
            }

            this.confirmationService.confirm({
                message: this.translateService.instant('artemisApp.programmingExercise.timeline.warningLeakFeedback'),
                header: this.translateService.instant('artemisApp.programmingExercise.timeline.warningLeakFeedbackHeader'),
                acceptLabel: this.translateService.instant('entity.action.confirm'),
                acceptSeverity: 'danger',
                rejectLabel: this.translateService.instant('entity.action.cancel'),
                rejectSeverity: 'secondary',
                accept: () => {
                    this.setTestCaseVisibilityToAfterDueDate.set(false);
                },
            });
        } else {
            this.setTestCaseVisibilityToAfterDueDate.set(newValue);
        }
    }

    private isDisplayed(field: ProgrammingExerciseInputField): boolean {
        return this.isInputDisplayedAccordingToCurrentOfSimpleOrAdvancedModeRecord()?.[field] ?? true;
    }
}

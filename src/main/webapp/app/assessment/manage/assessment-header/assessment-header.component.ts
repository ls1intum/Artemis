import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { Component, HostListener, input, model, output, signal } from '@angular/core';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { RouterLink } from '@angular/router';
import { ComplaintType } from 'app/assessment/shared/entities/complaint.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { faSave } from '@fortawesome/free-solid-svg-icons/faSave';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faSquareCaretRight } from '@fortawesome/free-regular-svg-icons/faSquareCaretRight';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { AssessmentTrainingDialogComponent } from 'app/assessment/manage/assessment-training-dialog/assessment-training-dialog.component';
import type { ExampleSubmissionImportRequest } from 'app/openapi/model/example-submission-import-request';
import { AssessmentWarningComponent } from '../assessment-warning/assessment-warning.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

/**
 * The <jhi-assessment-header> component is used in the shared assessment layout.
 * It displays a header bar above the assessment editor with information of locking, as well as offering save/submit/etc buttons.
 * This guarantees a unified look and feel for both interfaces.
 * Depending Components need to perform actions based on the save/submit/cancel/nextSubmission outputs.
 */
@Component({
    selector: 'jhi-assessment-header',
    templateUrl: './assessment-header.component.html',
    styleUrls: ['./assessment-header.component.css'],
    imports: [
        TranslateDirective,
        TumAetUiTooltipDirective,
        FaIconComponent,
        RouterLink,
        AssessmentTrainingDialogComponent,
        AssessmentWarningComponent,
        ArtemisTranslatePipe,
        TumAetUiMessageComponent,
        TumAetUiButtonDirective,
    ],
})
export class AssessmentHeaderComponent {
    readonly isLoading = input.required<boolean>();
    readonly saveBusy = input.required<boolean>();
    readonly submitBusy = input.required<boolean>();
    readonly cancelBusy = input.required<boolean>();
    readonly nextSubmissionBusy = input.required<boolean>();
    readonly correctionRound = input(0); // correctionRound defaults to 0

    readonly isTeamMode = input.required<boolean>();
    readonly isAssessor = input.required<boolean>();
    readonly isTestRun = input(false);
    readonly exerciseDashboardLink = input.required<string[]>();
    readonly canOverride = input.required<boolean>();
    /** Another user cancelled or took over the assessment: the result still names the user as its assessor, but the server refuses their changes. */
    readonly lockLost = input(false);

    readonly exercise = input<Exercise>();
    readonly result = input<Result>();
    readonly hasComplaint = input(false);
    readonly hasMoreFeedbackRequest = input(false);
    readonly complaintHandled = input(false);
    readonly complaintType = input<ComplaintType>();
    readonly assessmentsAreValid = input.required<boolean>();
    readonly hasAssessmentDueDatePassed = model.required<boolean>();
    readonly isProgrammingExercise = input(false); // remove once diff view activated for programming exercises
    readonly highlightDifferences = model(false);

    readonly save = output();
    readonly onSubmit = output();
    readonly onCancel = output();
    readonly nextSubmission = output();
    readonly useAsExampleSubmission = output<ExampleSubmissionImportRequest>();
    protected readonly trainingDialogVisible = signal(false);

    readonly ExerciseType = ExerciseType;
    readonly ComplaintType = ComplaintType;
    readonly AssessmentType = AssessmentType;

    // Icons
    faSpinner = faSpinner;
    faSave = faSave;
    faSquareCaretRight = faSquareCaretRight;

    get overrideVisible() {
        return this.result()?.completionDate && this.canOverride();
    }

    get assessNextVisible() {
        return this.result()?.completionDate && (this.isAssessor() || this.exercise()?.isAtLeastInstructor) && !this.hasComplaint() && !this.isTeamMode() && !this.isTestRun();
    }

    get saveDisabled() {
        // if there is no 'save' button
        const result = this.result();
        if (result?.completionDate) {
            return true;
        } else if (Result.hasNonEmptyAssessmentNote(result)) {
            return this.saveDisabledWithAssessmentNotePresent;
        } else {
            return this.saveDisabledWithoutAssessmentNotePresent;
        }
    }

    get saveDisabledWithAssessmentNotePresent() {
        // this is almost identical to submitDisabled, but without the assessmentsAreValid check
        // otherwise, we wouldn't be able to save the assessment note without making prior changes to the feedback
        return !this.isAssessor() || this.lockLost() || this.saveBusy() || this.submitBusy() || this.cancelBusy();
    }

    get saveDisabledWithoutAssessmentNotePresent() {
        return !this.assessmentsAreValid() || this.saveDisabledWithAssessmentNotePresent;
    }

    get submitDisabled() {
        return !this.assessmentsAreValid() || !this.isAssessor() || this.lockLost() || this.saveBusy() || this.submitBusy() || this.cancelBusy();
    }

    get overrideDisabled() {
        if (this.overrideVisible) {
            return !this.assessmentsAreValid() || this.lockLost() || this.submitBusy();
        } else {
            return true;
        }
    }

    get assessNextDisabled() {
        if (this.assessNextVisible) {
            return this.nextSubmissionBusy() || this.submitBusy();
        } else {
            return true;
        }
    }

    /**
     * Points typed into a feedback field are rounded to the course accuracy when the field is left. A keyboard shortcut does not leave it,
     * so the field is left and entered again before the assessment is saved or submitted, otherwise the unrounded value would be sent.
     */
    private commitFocusedInput(): void {
        const active = document.activeElement;
        if (active instanceof HTMLInputElement) {
            active.blur();
            active.focus();
        }
    }

    @HostListener('document:keydown.control.s', ['$event'])
    saveOnControlAndS(event: Event) {
        event.preventDefault();
        if (!this.saveDisabled) {
            this.commitFocusedInput();
            this.save.emit();
        }
    }

    @HostListener('document:keydown.control.enter', ['$event'])
    submitOnControlAndEnter(event: Event) {
        event.preventDefault();
        if (this.trainingDialogVisible()) {
            return;
        }
        if (!this.overrideDisabled) {
            this.commitFocusedInput();
            this.onSubmit.emit();
        } else if (!this.submitDisabled) {
            this.commitFocusedInput();
            this.onSubmit.emit();
        }
    }

    @HostListener('document:keydown.control.shift.arrowRight', ['$event'])
    assessNextOnControlShiftAndArrowRight(event: Event) {
        if (this.trainingDialogVisible()) {
            return;
        }
        event.preventDefault();
        if (!this.assessNextDisabled) {
            this.nextSubmission.emit();
        }
    }

    /**
     * In ExamMode:
     * Highlight the difference between the first and second correction round
     */
    public toggleHighlightDifferences() {
        this.highlightDifferences.update((value) => !value);
    }
}

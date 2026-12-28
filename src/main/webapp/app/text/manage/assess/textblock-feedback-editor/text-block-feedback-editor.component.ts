import { Component, computed, inject, input, output, viewChild } from '@angular/core';
import { FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER, FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER, Feedback } from 'app/assessment/shared/entities/feedback.model';
import { StructuredGradingCriterionService } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMenuComponent, TumAetUiMenuItemDirective, TumAetUiMenuTriggerDirective } from '@tumaet/ui-angular/menu';
import { faCaretDown } from '@fortawesome/free-solid-svg-icons/faCaretDown';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { Course } from 'app/course/shared/entities/course.model';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { UnifiedFeedbackComponent } from 'app/shared/components/unified-feedback/unified-feedback.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

@Component({
    selector: 'jhi-text-block-feedback-editor',
    templateUrl: './text-block-feedback-editor.component.html',
    imports: [
        UnifiedFeedbackComponent,
        TumAetUiButtonDirective,
        TumAetUiMenuComponent,
        TumAetUiMenuItemDirective,
        TumAetUiMenuTriggerDirective,
        HelpIconComponent,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
    ],
})
export class TextBlockFeedbackEditorComponent {
    private structuredGradingCriterionService = inject(StructuredGradingCriterionService);
    private artemisTranslatePipe = inject(ArtemisTranslatePipe);

    feedback = input<Feedback>(new Feedback());
    feedbackChange = output<Feedback>();
    onClose = output<void>();
    onFocus = output<void>();
    readOnly = input<boolean>(false);
    highlightDifferences = input<boolean>(false);
    criteria = input<GradingCriterion[]>();
    /** The course of the assessed exercise; its score accuracy decides to how many decimal places typed credits are rounded. */
    course = input<Course>();

    private readonly unifiedFeedback = viewChild.required(UnifiedFeedbackComponent);

    faCaretDown = faCaretDown;

    readonly connectToInstructionAriaLabel = computed(() => this.artemisTranslatePipe.transform('artemisApp.textAssessment.feedbackEditor.connectToInstruction'));

    /**
     * Dismiss changes in feedback editor
     */
    dismiss(): void {
        this.onClose.emit();
    }

    /**
     * Hook to indicate pressed Escape key
     */
    escKeyup(): void {
        this.unifiedFeedback().toggleDeleteConfirm();
    }

    /**
     * Set focus to the text area
     */
    focus(): void {
        this.unifiedFeedback().focusTextarea();
    }

    /** Links the armed grading instruction; {@link didChange} marks an accepted suggestion as adapted. */
    applyArmedInstruction(): void {
        if (!this.readOnly() && this.structuredGradingCriterionService.applyArmedInstructionToFeedback(this.feedback())) {
            this.onScoreChange();
        }
    }

    /**
     * Hook to indicate a score change; resets the correction status because it is now stale
     */
    onScoreChange(): void {
        this.feedback().correctionStatus = undefined;
        this.didChange();
    }

    /**
     * Hook to indicate changes in the feedback editor. Single entry point for every assessor mutation on this
     * feedback (unified title/detail/score inputs, rubric-dropdown selection, connectFeedbackWithInstruction),
     * so the accepted->adapted transition is centralized here rather than duplicated per mutation path.
     */
    didChange(): void {
        const feedbackValue = this.feedback();
        // The unified inputs already rewrite an accepted suggestion's prefix to adapted themselves before this
        // runs; other mutation paths (grading-instruction connect/drop, rubric dropdown) don't, so do it here too.
        if (feedbackValue.text?.startsWith(FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER)) {
            feedbackValue.text = FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER + feedbackValue.text.slice(FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER.length);
        }

        this.feedbackChange.emit(feedbackValue);
    }

    /** Whether the menu offers the instruction: once its usage limit is reached, it can only stay linked where it already is. */
    protected canChooseInstruction(instruction: GradingInstruction): boolean {
        return this.structuredGradingCriterionService.canLinkInstruction(this.feedback(), instruction);
    }

    /**
     * Connects the feedback with the structured grading instruction that was chosen in the menu, within the instruction's usage limit.
     * @param instruction the chosen grading instruction
     */
    updateAssessmentWithDropdown(instruction: GradingInstruction): void {
        const feedbackValue = this.feedback();
        if (!this.structuredGradingCriterionService.linkInstruction(feedbackValue, instruction)) {
            return;
        }

        // Reset the feedback correction status upon setting grading instruction in order to hide it.
        feedbackValue.correctionStatus = undefined;

        this.didChange();
    }

    /**
     * Get the color for grading instruction based on the credits of the instruction
     * @param instr the instruction object we get its color based on its credits
     */
    getInstrColour(instr: GradingInstruction): string | undefined {
        if (instr.credits === 0) {
            return 'var(--warning-bg)';
        } else if (instr.credits < 0) {
            return 'var(--danger-bg)';
        } else if (instr.credits > 0) {
            return 'var(--success-bg)';
        }
        return undefined;
    }

    connectFeedbackWithInstruction(event: Event) {
        const feedbackValue = this.feedback();
        if (!this.structuredGradingCriterionService.updateFeedbackWithStructuredGradingInstructionEvent(feedbackValue, event)) {
            return;
        }

        // Reset the feedback correction status upon setting grading instruction in order to hide it.
        feedbackValue.correctionStatus = undefined;

        this.didChange();
    }
}

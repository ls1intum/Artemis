import { GradingInstructionUsageWarningComponent } from 'app/assessment/manage/grading-instruction-usage-warning/grading-instruction-usage-warning.component';
import { Component, OnInit, inject, input, model, output } from '@angular/core';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { StructuredGradingCriterionService } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { FeedbackService } from 'app/exercise/feedback/services/feedback.service';
import { UnifiedFeedbackComponent } from 'app/shared/components/unified-feedback/unified-feedback.component';
import { Course } from 'app/course/shared/entities/course.model';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

@Component({
    selector: 'jhi-unreferenced-feedback-detail',
    templateUrl: './unreferenced-feedback-detail.component.html',
    imports: [UnifiedFeedbackComponent, GradingInstructionUsageWarningComponent],
})
export class UnreferencedFeedbackDetailComponent implements OnInit {
    structuredGradingCriterionService = inject(StructuredGradingCriterionService);
    private feedbackService = inject(FeedbackService);

    public readonly feedback = model.required<Feedback>();
    readonly resultId = input.required<number>();
    public readonly readOnly = input.required<boolean>();
    readonly highlightDifferences = input<boolean>(false);
    readonly allFeedbacks = input<Feedback[]>([]);
    readonly capAutomaticTestSubtotal = input(false);
    /** The course of the assessed exercise; its score accuracy decides to how many decimal places typed credits are rounded. */
    readonly course = input<Course>();

    public readonly onFeedbackChange = output<Feedback>();
    public readonly onFeedbackDelete = output<Feedback>();

    ngOnInit() {
        void this.loadLongFeedback();
    }

    /**
     * Call this method to load long feedback if needed
     */
    public async loadLongFeedback() {
        const feedback = this.feedback();
        if (feedback.id && feedback.hasLongFeedbackText) {
            const detailText = await this.feedbackService.getLongFeedbackText(feedback.id);
            const updatedFeedback = cloneWith(feedback, { detailText, hasLongFeedbackText: false });
            this.feedback.set(updatedFeedback);
            this.onFeedbackChange.emit(updatedFeedback);
        }
    }

    /**
     * Emits assessment changes to parent component
     */
    public emitChanges(): void {
        const feedback = this.feedback();
        if (feedback.type === FeedbackType.AUTOMATIC) {
            feedback.type = FeedbackType.AUTOMATIC_ADAPTED;
        }
        this.feedback.set(feedback);
        this.onFeedbackChange.emit(feedback);
    }

    updatePoints(points: number | undefined): void {
        const feedback = this.feedback();
        if (feedback.featureBonusPoints != undefined) {
            feedback.featureBonusPoints = points ?? 0;
        } else {
            feedback.credits = points;
        }
        this.emitChanges();
    }

    /**
     * Emits the deletion of a feedback
     */
    public delete() {
        this.onFeedbackDelete.emit(this.feedback());
    }

    applyArmedInstruction(): void {
        const feedback = this.feedback();
        if (!this.readOnly() && feedback.featureBonusPoints === undefined && this.structuredGradingCriterionService.applyArmedInstructionToFeedback(feedback)) {
            if (feedback.text) {
                feedback.text = Feedback.markAdaptedIfAcceptedSuggestion(feedback.text);
            }
            this.emitChanges();
        }
    }

    updateFeedbackOnDrop(event: Event) {
        event.stopPropagation();
        if (this.readOnly()) {
            return;
        }
        const feedback = this.feedback();
        if (feedback.featureBonusPoints != undefined) {
            return;
        }
        if (!this.structuredGradingCriterionService.updateFeedbackWithStructuredGradingInstructionEvent(feedback, event)) {
            return;
        }
        if (feedback.text) {
            feedback.text = Feedback.markAdaptedIfAcceptedSuggestion(feedback.text);
        }
        this.feedback.set(feedback);
        this.onFeedbackChange.emit(feedback);
    }
}

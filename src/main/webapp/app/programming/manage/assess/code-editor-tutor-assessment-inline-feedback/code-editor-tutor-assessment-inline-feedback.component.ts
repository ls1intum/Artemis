import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { Component, ElementRef, OnDestroy, computed, inject, input, linkedSignal, output, signal, viewChild } from '@angular/core';
import { Feedback, FeedbackType, buildFeedbackTextForReview } from 'app/assessment/shared/entities/feedback.model';
import { StructuredGradingCriterionService } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { Course } from 'app/course/shared/entities/course.model';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faPencilAlt } from '@fortawesome/free-solid-svg-icons/faPencilAlt';
import { faSave } from '@fortawesome/free-solid-svg-icons/faSave';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { UnifiedFeedbackComponent } from 'app/shared/components/unified-feedback/unified-feedback.component';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { TranslateService } from '@ngx-translate/core';

type EditableField = 'text' | 'detailText' | 'credits';

/**
 * How long a card waits after the last change before it reports its feedback again. The first change of a burst is
 * reported at once, so the assessment knows about the edit right away; later ones are combined while the tutor types.
 */
export const INLINE_FEEDBACK_COMMIT_DEBOUNCE_MS = 300;

@Component({
    selector: 'jhi-code-editor-tutor-assessment-inline-feedback',
    templateUrl: './code-editor-tutor-assessment-inline-feedback.component.html',
    styleUrl: './code-editor-tutor-assessment-inline-feedback.component.css',
    imports: [TranslateDirective, FaIconComponent, UnifiedFeedbackComponent, TumAetUiButtonDirective],
    // Monaco anchors the widget on this host. Several cards may share a line, so the line is a data attribute,
    // not an HTML id that would be duplicated when two suggestions refer to the same location.
    host: {
        'data-testid': 'code-editor-inline-feedback',
        '[attr.data-code-line]': 'codeLine()',
        '[style.max-width.%]': '95',
        '(focusout)': 'onFocusOut($event)',
    },
})
export class CodeEditorTutorAssessmentInlineFeedbackComponent implements OnDestroy {
    private readonly structuredGradingCriterionService = inject(StructuredGradingCriterionService);
    private readonly translateService = inject(TranslateService);
    public readonly elementRef = inject(ElementRef);

    protected readonly faSave = faSave;
    protected readonly faBan = faBan;
    protected readonly faCheck = faCheck;
    protected readonly faPencilAlt = faPencilAlt;

    /** The feedback in the assessment, or undefined for a new card before its first change. */
    readonly feedback = input<Feedback>();
    /**
     * Whether this card was added on a line and not closed yet. It opens for editing and stays open when its first change
     * adds its feedback to the assessment, so the tutor keeps typing in the same fields.
     */
    readonly newCard = input(false);
    readonly selectedFile = input.required<string>();
    readonly codeLine = input.required<number>();
    /** The last line (0-based) of a new feedback that spans several lines; a stored feedback reads its range from its reference. */
    readonly codeLineEnd = input<number | undefined>(undefined);
    readonly readOnly = input.required<boolean>();
    readonly highlightDifferences = input(false);
    readonly course = input<Course>();
    readonly gradingCriteria = input<GradingCriterion[]>([]);

    readonly onUpdateFeedback = output<Feedback>();
    readonly onCancelFeedback = output<number>();
    readonly onDeleteFeedback = output<Feedback>();
    readonly onEditFeedback = output<number>();

    private readonly unifiedFeedback = viewChild(UnifiedFeedbackComponent);

    /** The lines (0-based) the feedback refers to: the range in its reference, or the lines a new feedback was opened on. */
    protected readonly lineRange = computed(() => {
        const feedback = this.feedback();
        const storedRange = feedback && Feedback.getReferenceLineRange(feedback);
        return storedRange ?? { start: this.codeLine(), end: Math.max(this.codeLineEnd() ?? this.codeLine(), this.codeLine()) };
    });

    /** Names the line(s) a feedback refers to, e.g. "Line 7" or "Lines 7–11", shown as the reference above the feedback. */
    protected readonly lineRangeLabel = computed(() => {
        const { start, end } = this.lineRange();
        return end > start
            ? this.translateService.instant('artemisApp.programmingAssessment.lineRange', { from: start + 1, to: end + 1 })
            : this.translateService.instant('artemisApp.programmingAssessment.line', { line: start + 1 });
    });

    /**
     * Manual feedback, including accepted suggestions, is saved live: every edit changes the feedback in the assessment.
     * Automatic feedback (tests, static analysis) is edited on a {@link workingCopy} and needs an explicit save, which
     * turns it into manual feedback.
     */
    protected readonly isManual = computed(() => {
        const type = this.feedback()?.type;
        return type === undefined || type === FeedbackType.MANUAL;
    });

    /** Saved cards are collapsed until the tutor opens them with Edit; a new card starts open. */
    readonly viewOnly = linkedSignal(() => !this.newCard());

    /** Edits of automatic feedback, kept apart from the assessment until Save. */
    private readonly workingCopy = signal<Feedback | undefined>(undefined);
    /** The feedback of a new card until its first change hands it to the assessment, which then binds it as {@link feedback}. */
    private readonly newFeedback = new Feedback();
    /** Whether the working copy was changed, so Save marks an accepted suggestion as adapted only after an actual edit. */
    private readonly edited = signal(false);
    /** Edits change the feedback in place, so the computeds below also depend on this counter. */
    private readonly revision = signal(0);

    readonly currentFeedback = computed(
        () => {
            this.revision();
            return this.workingCopy() ?? this.feedback() ?? this.newFeedback;
        },
        { equal: () => false },
    );

    protected readonly saveEnabled = computed(() => {
        const feedback = this.currentFeedback();
        return !this.readOnly() && Number.isFinite(feedback.credits) && Feedback.hasContent(feedback) && this.linkFitsUsageLimit(feedback);
    });

    /**
     * A link on the working copy only counts once it is saved, so another card may have used the last application of its
     * instruction in the meantime.
     */
    private linkFitsUsageLimit(workingCopy: Feedback): boolean {
        const instruction = workingCopy.gradingInstruction;
        const savedFeedback = this.feedback();
        return !instruction || !savedFeedback || this.structuredGradingCriterionService.canLinkInstruction(savedFeedback, instruction);
    }

    protected readonly displayTitle = computed(() => {
        const feedback = this.currentFeedback();
        const instructionId = feedback.gradingInstruction?.id;
        if (instructionId !== undefined) {
            const criterion = this.gradingCriteria().find((item) => item.structuredGradingInstructions?.some((instruction) => instruction.id === instructionId));
            if (criterion?.title) {
                return criterion.title;
            }
        }
        // The title is edited in place, which the shared card does not notice by itself, so it is handed over here.
        const hasOwnTitle = Feedback.isFeedbackSuggestion(feedback) || (instructionId === undefined && feedback.type === FeedbackType.MANUAL && Feedback.isTextTitle(feedback));
        return hasOwnTitle ? Feedback.stripSuggestionPrefix(feedback.text ?? '') || undefined : undefined;
    });

    protected readonly feedbackContent = computed(() => buildFeedbackTextForReview(this.currentFeedback(), false));

    private commitTimer?: ReturnType<typeof setTimeout>;
    private commitPending = false;
    /**
     * Whether a new card already handed its feedback to the assessment. Its {@link feedback} input only follows with the
     * next change detection, so a close in the same task would otherwise take the card for one without feedback.
     */
    private newFeedbackReported = false;

    /** The feedback this card holds in the assessment, if any. */
    private feedbackInAssessment(): Feedback | undefined {
        return this.feedback() ?? (this.newFeedbackReported ? this.newFeedback : undefined);
    }

    protected setField<K extends EditableField>(field: K, value: Feedback[K]): void {
        this.currentFeedback()[field] = value;
        this.onChanged();
    }

    /** The shared card unlinks the instruction on the feedback it was given. Usage counts follow the report, so it is not debounced. */
    protected onInstructionUnlinked(): void {
        this.onChanged();
        this.flushPendingCommit();
    }

    private onChanged(): void {
        this.revision.update((revision) => revision + 1);
        if (this.workingCopy()) {
            this.edited.set(true);
        } else {
            this.scheduleCommit();
        }
    }

    /** Reports the first change of a burst at once and the last one once the tutor stops typing for a moment. */
    private scheduleCommit(): void {
        if (this.commitTimer === undefined) {
            this.commitFeedback();
        } else {
            clearTimeout(this.commitTimer);
            this.commitPending = true;
        }
        this.commitTimer = setTimeout(() => {
            this.commitTimer = undefined;
            if (this.commitPending) {
                this.commitPending = false;
                this.commitFeedback();
            }
        }, INLINE_FEEDBACK_COMMIT_DEBOUNCE_MS);
    }

    /**
     * Reports a change that is still waiting for the debounce, for example before the assessment is saved.
     * @returns whether a change was reported
     */
    flushPendingCommit(): boolean {
        this.clearCommitTimer();
        if (!this.commitPending) {
            return false;
        }
        this.commitPending = false;
        this.commitFeedback();
        return true;
    }

    private clearCommitTimer(): void {
        if (this.commitTimer !== undefined) {
            clearTimeout(this.commitTimer);
            this.commitTimer = undefined;
        }
    }

    /** Sets the fields the assessment needs on a manual feedback and reports it. */
    private commitFeedback(): void {
        const feedback = this.currentFeedback();
        this.prepareForAssessment(feedback, true);
        if (feedback === this.newFeedback) {
            this.newFeedbackReported = true;
        }
        this.onUpdateFeedback.emit(feedback);
    }

    private prepareForAssessment(feedback: Feedback, edited: boolean): void {
        // A manual feedback keeps the reference of its first report. Its card may report a last change while the editor
        // already loads another file.
        if (feedback.type !== FeedbackType.MANUAL || !feedback.reference) {
            // Keep the whole range: the first line alone would drop the end of a multi-line selection.
            const { start, end } = this.lineRange();
            feedback.reference = `file:${this.selectedFile()}_line:${start}${end > start ? `-${end}` : ''}`;
        }
        feedback.type = FeedbackType.MANUAL;
        if (feedback.text && edited) {
            feedback.text = Feedback.markAdaptedIfAcceptedSuggestion(feedback.text);
        }
        feedback.positive = (feedback.credits ?? 0) > 0;
    }

    /** Leaving the card reports its last change right away instead of after the debounce. */
    protected onFocusOut(event: FocusEvent): void {
        if (!(event.relatedTarget instanceof Node) || !this.elementRef.nativeElement.contains(event.relatedTarget)) {
            this.flushPendingCommit();
        }
    }

    /**
     * Closes a manual card. Its edits are already in the assessment. A new card leaves the new cards of its line; one
     * without any content is removed instead, as nothing would be kept.
     */
    closeFeedback(): void {
        this.flushPendingCommit();
        if (!this.newCard()) {
            this.viewOnly.set(true);
            return;
        }
        const feedback = this.feedbackInAssessment();
        if (feedback && !Feedback.hasContent(feedback) && !feedback.credits) {
            this.onDeleteFeedback.emit(feedback);
        } else {
            this.onCancelFeedback.emit(this.codeLine());
        }
    }

    /** Saves the working copy of an automatic feedback as manual feedback. */
    updateFeedback(): void {
        const workingCopy = this.workingCopy();
        if (!workingCopy || !this.saveEnabled()) {
            return;
        }
        const feedback = deepClone(workingCopy);
        this.prepareForAssessment(feedback, this.edited());
        this.closeWorkingCopy();
        this.viewOnly.set(true);
        this.onUpdateFeedback.emit(feedback);
    }

    /** Drops the working copy of an automatic feedback. */
    cancelFeedback(): void {
        if (this.readOnly()) {
            return;
        }
        this.closeWorkingCopy();
        this.viewOnly.set(true);
    }

    private closeWorkingCopy(): void {
        this.workingCopy.set(undefined);
        this.edited.set(false);
    }

    /** Deletes a manual feedback, or closes a new card that has none yet. Automatic feedback stays in the assessment. */
    removeFeedback(): void {
        if (this.readOnly() || !this.isManual()) {
            return;
        }
        this.clearCommitTimer();
        this.commitPending = false;
        this.closeWorkingCopy();
        const feedback = this.feedbackInAssessment();
        if (feedback) {
            this.onDeleteFeedback.emit(feedback);
        } else {
            this.onCancelFeedback.emit(this.codeLine());
        }
    }

    editFeedback(): void {
        if (this.readOnly()) {
            return;
        }
        if (!this.isManual() && !this.workingCopy()) {
            this.workingCopy.set(deepClone(this.currentFeedback()));
            this.edited.set(false);
        }
        this.viewOnly.set(false);
        this.onEditFeedback.emit(this.codeLine());
        setTimeout(() => this.unifiedFeedback()?.focusTextarea());
    }

    updateFeedbackOnDrop(event: Event): void {
        if (this.readOnly()) {
            return;
        }
        this.linkInstruction((feedback) => this.structuredGradingCriterionService.updateFeedbackWithStructuredGradingInstructionEvent(feedback, event));
    }

    applyArmedInstruction(): void {
        if (this.readOnly() || this.viewOnly()) {
            return;
        }
        this.linkInstruction((feedback) => this.structuredGradingCriterionService.applyArmedInstructionToFeedback(feedback));
    }

    /**
     * Links an instruction and opens the card to show it. Automatic feedback gets its working copy first, so a refused
     * link leaves both the assessment and the card unchanged.
     */
    private linkInstruction(link: (feedback: Feedback) => boolean): void {
        const needsWorkingCopy = !this.isManual() && !this.workingCopy();
        const target = needsWorkingCopy ? deepClone(this.currentFeedback()) : this.currentFeedback();
        if (!link(target)) {
            return;
        }
        if (needsWorkingCopy) {
            this.workingCopy.set(target);
        }
        if (this.viewOnly()) {
            this.editFeedback();
        }
        // Usage counts follow the report, so a link is not debounced: the next one already sees it.
        this.onChanged();
        this.flushPendingCommit();
    }

    ngOnDestroy(): void {
        // The feedback already holds the edit, but the score follows the report, which is still waiting for the debounce.
        // Angular runs this before it removes the output listeners, so the report still reaches the assessment.
        this.flushPendingCommit();
    }

    /**
     * Monaco forwards keys typed in a content widget to the editor, which would run its own commands, for example
     * Backspace deleting code in the read-only editor. Only the assessment shortcuts handled by the assessment
     * header (Ctrl+S, Ctrl+Enter, Ctrl+Shift+ArrowRight) may leave the card.
     */
    protected handleKeydown(event: KeyboardEvent): void {
        if (event.ctrlKey && (event.key.toLowerCase() === 's' || event.key === 'Enter' || (event.shiftKey && event.key === 'ArrowRight'))) {
            return;
        }
        event.stopPropagation();
    }
}

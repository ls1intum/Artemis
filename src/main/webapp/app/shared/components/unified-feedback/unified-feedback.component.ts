import { GradingInstructionSelectionService } from 'app/exercise/structured-grading-criterion/grading-instruction-selection.service';
import { Component, ElementRef, WritableSignal, afterRenderEffect, computed, effect, inject, input, model, output, signal, viewChild } from '@angular/core';
import { NgClass, NgTemplateOutlet } from '@angular/common';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { faInfo } from '@fortawesome/free-solid-svg-icons/faInfo';
import { faLink } from '@fortawesome/free-solid-svg-icons/faLink';
import { faMinus } from '@fortawesome/free-solid-svg-icons/faMinus';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { faTrashAlt } from '@fortawesome/free-solid-svg-icons/faTrashAlt';
import { faPaste } from '@fortawesome/free-solid-svg-icons/faPaste';
import {
    FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER,
    FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER,
    FEEDBACK_SUGGESTION_IDENTIFIER,
    Feedback,
    MAX_MANUAL_CREDITS,
    NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER,
    STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER,
} from 'app/assessment/shared/entities/feedback.model';
import { AssessmentNamesForModelId } from 'app/modeling/manage/assess/modeling-assessment.util';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { LocaleConversionService } from 'app/foundation/service/locale-conversion.service';
import { ConfirmIconComponent } from 'app/shared-ui/confirm-icon/confirm-icon.component';
import { GradingInstructionLinkIconComponent } from 'app/shared-ui/grading-instruction-link-icon/grading-instruction-link-icon.component';
import { FeedbackSuggestionBadgeComponent } from 'app/exercise/feedback/feedback-suggestion-badge/feedback-suggestion-badge.component';
import { AssessmentCorrectionRoundBadgeComponent } from 'app/assessment/manage/unreferenced-feedback-detail/assessment-correction-round-badge/assessment-correction-round-badge.component';
import { FormsModule } from '@angular/forms';
import { POINTS_MAX_FRACTION_DIGITS, PointsInputComponent } from 'app/shared-ui/tum-aet-ui-integration/points-input/points-input.component';
import { autogrowTextarea } from 'app/foundation/util/textarea-autogrow.util';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { MAX_SCORE_ACCURACY, roundValueSpecifiedByCourseSettings } from 'app/foundation/util/utils';

/** The most fraction digits that number formatting accepts. */
const MAX_DISPLAY_FRACTION_DIGITS = 20;

/**
 * The number of fraction digits that a stored credit needs to be shown exactly. They are counted in the shortest representation of the number, so that a value
 * such as 0.1 needs one digit and not the digits of its binary approximation, and a stored credit with more than five digits is not rounded either.
 */
function fractionDigitsOf(value: number): number {
    const [mantissa, exponent] = Math.abs(value).toString().split('e');
    const digits = (mantissa.split('.')[1]?.length ?? 0) - Number(exponent ?? 0);
    return Math.min(Math.max(digits, 0), MAX_DISPLAY_FRACTION_DIGITS);
}

export type FeedbackType = 'correct' | 'needs_revision' | 'not_attempted' | 'non_compliant';

interface FeedbackTypeConfig {
    icon: IconDefinition;
    alertClass: string;
}

@Component({
    selector: 'jhi-unified-feedback',
    standalone: true,
    templateUrl: './unified-feedback.component.html',
    styleUrls: ['./unified-feedback.component.css'],
    imports: [
        NgClass,
        NgTemplateOutlet,
        MarkdownDirective,
        FaIconComponent,
        TumAetUiTooltipDirective,
        TumAetUiButtonDirective,
        FormsModule,
        ConfirmIconComponent,
        GradingInstructionLinkIconComponent,
        FeedbackSuggestionBadgeComponent,
        AssessmentCorrectionRoundBadgeComponent,
        PointsInputComponent,
        ArtemisTranslatePipe,
    ],
})
export class UnifiedFeedbackComponent {
    protected readonly selectionService = inject(GradingInstructionSelectionService);
    private artemisTranslatePipe = inject(ArtemisTranslatePipe);
    private localeConversionService = inject(LocaleConversionService);

    constructor() {
        // afterRenderEffect (not effect): the textarea DOM read/write here must happen after the view -
        // and its viewChild query - is guaranteed to be resolved, which a plain effect() does not promise
        // on its first flush. A brand-new feedback item (e.g. an AI suggestion appended to the list) mounts
        // with feedbackDetail already populated, so that first flush is exactly when this matters.
        afterRenderEffect(() => {
            this.feedbackDetail();
            this.feedbackTitle();
            if (this.editable()) {
                this.autogrowDetailTextarea();
                this.autogrowTitleTextarea();
            }
        });

        // Watch each mounted textarea's width; viewChild changes when an assessment card opens or closes.
        afterRenderEffect((onCleanup) => {
            const detailTextarea = this.detailTextarea()?.nativeElement;
            const titleTextarea = this.titleTextarea()?.nativeElement;
            if (!detailTextarea && !titleTextarea) {
                return;
            }
            let lastDetailWidth = detailTextarea?.clientWidth;
            let lastTitleWidth = titleTextarea?.clientWidth;
            // Render-effect cleanup disconnects on both textarea replacement and component destruction.
            // eslint-disable-next-line localRules/enforce-cleanup-on-destroy
            const resizeObserver = new ResizeObserver((entries) => {
                for (const entry of entries) {
                    const width = entry.contentRect.width;
                    if (entry.target === detailTextarea && width !== lastDetailWidth) {
                        lastDetailWidth = width;
                        this.autogrowDetailTextarea();
                    } else if (entry.target === titleTextarea && width !== lastTitleWidth) {
                        lastTitleWidth = width;
                        this.autogrowTitleTextarea();
                    }
                }
            });
            if (detailTextarea) {
                resizeObserver.observe(detailTextarea);
            }
            if (titleTextarea) {
                resizeObserver.observe(titleTextarea);
            }
            onCleanup(() => resizeObserver.disconnect());
        });

        // The title and the reference and criterion chips repeat themselves in a tooltip once a narrow card cuts them off
        this.observeTruncation(() => [this.titleText()?.nativeElement], this.titleTruncated);
        this.observeTruncation(() => [this.referenceText()?.nativeElement], this.referenceTruncated);
        this.observeTruncation(() => [this.criterionTitle()?.nativeElement, this.gradingScaleSegment()?.nativeElement], this.linkedCriterionTruncated);
    }

    feedbackContent = input<string>('');
    points = input<number>(0);
    /** Decimal places of the course score accuracy. Typed credits are rounded to it; without it, they stay as typed. */
    scoreAccuracy = input<number | undefined>(undefined);
    type = input<FeedbackType | undefined>(undefined);
    title = input<string | undefined>(undefined);
    reference = input<string | undefined>(undefined);
    // Plain label shown before the reference chip (e.g. "Attribute"), matching how Apollon's own
    // feedback popup separates the element's type from its highlighted name chip.
    referenceType = input<string | undefined>(undefined);
    // Whether the reference chip always repeats its text as a tooltip. A consumer with short references turns it off;
    // the text is still repeated once the chip cuts it off.
    referenceTooltip = input<boolean>(true);
    feedback = input<Feedback | undefined>(undefined);
    assessmentsNames = input<AssessmentNamesForModelId | undefined>(undefined);
    showReference = input<boolean>(true);

    /** Assessment card presentation; other feedback views keep their existing layout. */
    assessmentLayout = input(false);

    /** Shows the editing controls. Set it only together with {@link assessmentLayout}, because only that header has the title, points and delete controls. */
    editable = input<boolean>(false);
    readOnly = input<boolean>(false);
    highlightDifferences = input<boolean>(false);
    /**
     * Whether the title may be edited while {@link editable} is true. Consumers that derive the title themselves on
     * save (e.g. the programming inline feedback, which auto-generates "File X at line Y" for non-suggestions) set
     * this to false so the UI never invites editing a value that would be discarded. Defaults to true.
     */
    titleEditable = input<boolean>(true);
    /** Hides generated file/line titles when an assessment editor supplies its own context. */
    showTitle = input(true);
    /** Whether the toolbar offers to delete the feedback. Automatic feedback, for example, can be edited but not deleted. */
    deletable = input(true);

    feedbackTitle = model<string | undefined>(undefined);
    feedbackDetail = model<string | undefined>(undefined);
    feedbackCredits = model<number | undefined>(0);

    readonly onDelete = output<void>();
    readonly applyInstruction = output<void>();
    readonly instructionUnlinked = output<void>();

    private readonly detailTextarea = viewChild<ElementRef<HTMLTextAreaElement>>('detailTextarea');
    private readonly titleTextarea = viewChild<ElementRef<HTMLTextAreaElement>>('titleTextarea');
    private readonly confirmIcon = viewChild(ConfirmIconComponent);
    private readonly titleText = viewChild<ElementRef<HTMLElement>>('titleText');
    /** Whether a read-only feedback cuts off its title, which its tooltip then repeats in full. */
    readonly titleTruncated = signal(false);
    private readonly referenceText = viewChild<ElementRef<HTMLElement>>('referenceText');
    /** Whether the reference chip cuts off the reference, which its tooltip then repeats in full. */
    readonly referenceTruncated = signal(false);
    private readonly criterionTitle = viewChild<ElementRef<HTMLElement>>('criterionTitle');
    private readonly gradingScaleSegment = viewChild<ElementRef<HTMLElement>>('gradingScaleSegment');
    /** Whether the criterion chip cuts off the criterion's name or its grading scale, which its tooltip then repeats in full. */
    readonly linkedCriterionTruncated = signal(false);

    /** Whether the tutor changed the points since they were last committed, so that a stored value that was not touched is not rounded when the field is left. */
    private creditsEdited = false;
    private static nextDetailInputId = 0;
    /** Connects the visible Feedback label of the assessment card to its textarea. */
    protected readonly detailInputId = `unified-feedback-detail-${UnifiedFeedbackComponent.nextDetailInputId}`;
    /** Connects the visible Title label of the assessment card to its textarea. */
    protected readonly titleInputId = `unified-feedback-title-${UnifiedFeedbackComponent.nextDetailInputId++}`;

    private readonly feedbackTypeConfigs: Record<FeedbackType, FeedbackTypeConfig> = {
        correct: { icon: faCheck, alertClass: 'unified-feedback--success' },
        // Feedback without points informs rather than warns, like the zero badge on the Apollon canvas
        needs_revision: { icon: faInfo, alertClass: 'unified-feedback--info' },
        not_attempted: { icon: faMinus, alertClass: 'unified-feedback--neutral' },
        non_compliant: { icon: faTimes, alertClass: 'unified-feedback--danger' },
    };

    private readonly feedbackTypeTitleKeys: Record<FeedbackType, string> = {
        correct: 'artemisApp.feedback.type.positive',
        needs_revision: 'artemisApp.feedback.type.feedback',
        not_attempted: 'artemisApp.feedback.type.notAttempted',
        non_compliant: 'artemisApp.feedback.type.needsRevision',
    };

    private readonly effectivePoints = computed(() => (this.editable() ? (this.feedbackCredits() ?? 0) : this.points()));

    readonly inferredType = computed(() => {
        const explicitType = this.type();
        if (explicitType) {
            return explicitType;
        }

        if (this.feedback()?.isSubsequent) {
            return 'needs_revision';
        }

        const points = this.effectivePoints();
        if (points > 0) {
            return 'correct';
        }
        if (points < 0) {
            return 'non_compliant';
        }
        return 'needs_revision';
    });

    readonly inferredTitle = computed(() => {
        const explicitTitle = this.title();
        if (explicitTitle) {
            return explicitTitle;
        }

        const feedback = this.feedback();
        if (feedback) {
            return this.getReferencedFeedbackTitle(feedback);
        }

        return this.artemisTranslatePipe.transform(this.feedbackTypeTitleKeys[this.inferredType()]);
    });

    readonly inferredReference = computed(() => {
        const explicitReference = this.reference();
        if (explicitReference) {
            return explicitReference;
        }

        const feedback = this.feedback();
        if (feedback) {
            return this.getReferencedFeedbackReference(feedback);
        }

        return undefined;
    });

    readonly inferredIcon = computed(() => {
        return this.feedbackTypeConfigs[this.inferredType()].icon;
    });

    readonly inferredAlertClass = computed(() => {
        return this.feedbackTypeConfigs[this.inferredType()].alertClass;
    });

    /**
     * Signed, compact points label for the read-only pill, e.g. `+10`, `-5`, `0` (no "Point(s)" word).
     * Assessment cards show the exact credits the tutor gives, which may have more digits than the course rounds scores to, and at least the digits that the course keeps for typed credits and that the stored value has, up to the largest course accuracy.
     */
    readonly pointsLabel = computed(() => {
        const points = this.effectivePoints();
        const formatted = this.localeConversionService.toLocaleString(
            points,
            this.assessmentLayout() ? Math.max(POINTS_MAX_FRACTION_DIGITS, this.scoreAccuracy() ?? 1, fractionDigitsOf(points)) : this.scoreAccuracy(),
        );
        return points > 0 ? `+${formatted}` : formatted;
    });

    /** Read-only pill color: follows the sign of the points value directly, independent of the inferred/explicit type. */
    readonly pointsSeverity = computed<'positive' | 'negative' | 'neutral'>(() => {
        const points = this.effectivePoints();
        if (points > 0) {
            return 'positive';
        }
        if (points < 0) {
            return 'negative';
        }
        return 'neutral';
    });

    readonly displayTitle = computed(() => Feedback.stripSuggestionPrefix(this.feedbackTitle() ?? ''));

    readonly defaultTitlePlaceholder = computed(() => this.artemisTranslatePipe.transform(this.feedbackTypeTitleKeys[this.inferredType()]));

    /** Plain method, not computed: see {@link gradingInstructionText} for why this must re-read on every call. */
    canDismissWithoutConfirm(): boolean {
        return (
            (this.feedbackCredits() ?? 0) === 0 &&
            (this.feedbackDetail() ?? '').length === 0 &&
            this.displayTitle().length === 0 &&
            !this.feedback()?.gradingInstruction &&
            !this.feedback()?.id
        );
    }

    readonly detailPlaceholder = computed(() => this.artemisTranslatePipe.transform('artemisApp.assessment.feedbackCommentPlaceholder'));

    /** Plain method, not computed: see {@link gradingInstructionText} for why this must re-read on every call. */
    isDetailMissing(): boolean {
        return this.editable() && !this.feedback()?.reference && !this.feedbackDetail() && !this.feedback()?.gradingInstruction?.feedback;
    }

    readonly rubricHint = computed(() => this.artemisTranslatePipe.transform('artemisApp.assessment.feedbackHint'));
    readonly dismissTooltip = computed(() => this.artemisTranslatePipe.transform('artemisApp.textAssessment.feedbackEditor.dismissFeedback'));
    readonly dismissConfirmTooltip = computed(() => this.artemisTranslatePipe.transform('artemisApp.textAssessment.feedbackEditor.dismissFeedbackConfirmation'));
    readonly pointsAriaLabel = computed(() => this.artemisTranslatePipe.transform('artemisApp.exercise.score'));
    /**
     * Keeps `truncated` telling whether any of the segments is cut off by its ellipsis. The segments come and go with
     * the feedback (e.g. a dropped grading instruction), so the observer follows them rather than being set up once.
     */
    private observeTruncation(segments: () => (HTMLElement | undefined)[], truncated: WritableSignal<boolean>): void {
        effect((onCleanup) => {
            const elements = segments().filter((element): element is HTMLElement => !!element);
            if (!elements.length) {
                truncated.set(false);
                return;
            }
            const resizeObserver = new ResizeObserver(() => truncated.set(elements.some((element) => element.scrollWidth > element.clientWidth)));
            elements.forEach((element) => resizeObserver.observe(element));
            onCleanup(() => resizeObserver.disconnect());
        });
    }

    /**
     * A plain method, not a computed: consumers (drag-and-drop rubric assignment, the rubric dropdown) mutate
     * `feedback().gradingInstruction` in place rather than replacing the feedback object, so a computed signal
     * keyed on the `feedback` input would never see its dependency change and would keep returning a stale value.
     */
    gradingInstructionText(): string | undefined {
        return this.feedback()?.gradingInstruction?.feedback;
    }

    /**
     * The title of the criterion the feedback is linked to, shown as a chip beside its reference.
     * A plain method, not a computed: consumers (drag-and-drop rubric assignment, the rubric dropdown) mutate
     * `feedback().gradingInstruction` in place rather than replacing the feedback object, so a computed signal
     * keyed on the `feedback` input would never see its dependency change and would keep returning a stale value.
     */
    linkedCriterionTitle(): string | undefined {
        const instruction = this.feedback()?.gradingInstruction;
        // Only the assessor sees which criterion a feedback is linked to, never the student.
        if (!instruction || !this.editable()) {
            return undefined;
        }
        return this.selectionService.criterionTitleOf(instruction) ?? this.artemisTranslatePipe.transform('artemisApp.assessment.linkedCriterionFallback');
    }

    /**
     * Whether the chip names the criterion itself, which it follows with "Criterion"; the generic fallback name already says it.
     * Plain method, not computed: see {@link linkedCriterionTitle} for why this must re-read on every call.
     */
    isLinkedCriterionKnown(): boolean {
        const instruction = this.feedback()?.gradingInstruction;
        return !!instruction && !!this.selectionService.criterionTitleOf(instruction);
    }

    /**
     * The linked instruction's grading scale, e.g. "Partially correct", shown in its own segment of the criterion chip. Instructors may leave it empty.
     * Plain method, not computed: see {@link linkedCriterionTitle} for why this must re-read on every call.
     */
    linkedGradingScale(): string | undefined {
        return this.feedback()?.gradingInstruction?.gradingScale?.trim() || undefined;
    }

    /**
     * The chip's full text, e.g. "Linked to Documentation Criterion | Correct", shown only once the chip cuts the criterion's name or grading scale off.
     * Plain method, not computed: see {@link linkedCriterionTitle} for why this must re-read on every call.
     */
    linkedCriterionTooltip(): string {
        if (!this.linkedCriterionTruncated()) {
            return '';
        }
        const label = this.artemisTranslatePipe.transform('artemisApp.assessment.linkedCriterion');
        const suffix = this.isLinkedCriterionKnown() ? ` ${this.artemisTranslatePipe.transform('artemisApp.assessment.linkedCriterionSuffix')}` : '';
        const gradingScale = this.linkedGradingScale();
        return `${label} ${this.linkedCriterionTitle() ?? ''}${suffix}${gradingScale ? ` | ${gradingScale}` : ''}`;
    }

    /**
     * A plain method, not a computed: tutor-training's `markAllFeedbackToCorrect()` and `markWrongFeedback()`
     * mutate `feedback().correctionStatus` in place, so a computed signal keyed on the `feedback` input would
     * never see its dependency change and would keep returning a stale label.
     */
    correctionStatusLabel(): string | undefined {
        const status = this.feedback()?.correctionStatus;
        return status ? this.artemisTranslatePipe.transform(`artemisApp.exampleSubmission.feedback.${status}`) : undefined;
    }

    /** Plain method, not computed: see {@link correctionStatusLabel} for why this must re-read on every call. */
    isCorrectionStatusCorrect(): boolean {
        return this.feedback()?.correctionStatus === 'CORRECT';
    }

    /** Usage-limit-excess feedback whose credits are excluded from the total score, e.g. a subsequent SCA finding beyond the configured limit. */
    readonly isSubsequentFeedback = computed(() => !!this.feedback()?.isSubsequent);

    readonly subsequentFeedbackTooltip = computed(() => this.artemisTranslatePipe.transform('artemisApp.assessment.subsequentFeedback'));

    protected readonly Feedback = Feedback;
    protected readonly faTimes = faTimes;
    protected readonly faTrashAlt = faTrashAlt;
    protected readonly faLink = faLink;
    protected readonly faPaste = faPaste;
    protected readonly faQuestionCircle = faQuestionCircle;
    protected readonly faExclamationTriangle = faExclamationTriangle;
    protected readonly faMinus = faMinus;

    protected readonly CREDITS_MIN = -MAX_MANUAL_CREDITS;
    protected readonly CREDITS_MAX = MAX_MANUAL_CREDITS;

    /** Step of the arrow keys and buttons of the points input. Typed values are not snapped to it, see {@link onCreditsCommit}. Half a point, or a whole point when the course rounds to whole points: half steps would be rounded away again when the field is left. */
    protected readonly creditsStep = computed(() => (this.scoreAccuracy() === 0 ? 1 : 0.5));
    /**
     * Lets the points input take one digit more than the course keeps, so that the digit that decides the rounding can be typed (0.1236 at accuracy 3),
     * at least the default limit of the points input. A stored credit with more digits, for example after the course accuracy was lowered, stays fully visible.
     */
    protected readonly creditsMaxFractionDigits = computed(() =>
        Math.max(POINTS_MAX_FRACTION_DIGITS, this.scoreAccuracy() === undefined ? MAX_SCORE_ACCURACY : this.scoreAccuracy()! + 1, fractionDigitsOf(this.feedbackCredits() ?? 0)),
    );

    /** Matches Apollon's give-feedback title cap, so a title stays a headline well under the 500-character text column. */
    protected readonly TITLE_MAX_LENGTH = 100;

    /** Matches Apollon's give-feedback description cap, shown to the assessor as an `n/500` counter. */
    protected readonly DETAIL_MAX_LENGTH = 500;

    readonly detailLength = computed(() => (this.feedbackDetail() ?? '').length);

    private currentTitlePrefix(): string {
        const raw = this.feedbackTitle() ?? '';
        for (const prefix of [FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER, FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER, FEEDBACK_SUGGESTION_IDENTIFIER]) {
            if (raw.startsWith(prefix)) {
                return prefix;
            }
        }
        return '';
    }

    /**
     * The prefix to write on the next edit: an accepted suggestion transitions to adapted the moment it is
     * touched; every other state (already adapted, not a suggestion, or the unreachable bare "suggested") is
     * left as-is. This is a one-way, sticky transition — it never reverts even if the edit is undone later.
     */
    private nextTitlePrefix(): string {
        const current = this.currentTitlePrefix();
        return current === FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER ? FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER : current;
    }

    /**
     * Rewrites feedbackTitle's suggestion prefix from accepted to adapted, if applicable, without changing the
     * title text itself. Called whenever the description or the score changes, since neither of those edits
     * goes through onTitleInput.
     */
    private markAdaptedIfSuggestion(): void {
        const title = this.feedbackTitle();
        if (title) {
            this.feedbackTitle.set(Feedback.markAdaptedIfAcceptedSuggestion(title));
        }
    }

    /** Tells the host, whose applied instructions and score depend on the link. For an accepted AI suggestion, unlinking is an edit like any other. */
    onInstructionLinkRemoved(): void {
        this.markAdaptedIfSuggestion();
        this.instructionUnlinked.emit();
    }

    onTitleInput(value: string): void {
        const title = Feedback.withinLength(value, this.displayTitle(), this.TITLE_MAX_LENGTH);
        this.feedbackTitle.set(`${this.nextTitlePrefix()}${title}`);
    }

    onTitleTextareaInput(): void {
        this.autogrowTitleTextarea();
    }

    onDetailChange(value: string): void {
        this.feedbackDetail.set(Feedback.withinLength(value, this.feedbackDetail() ?? '', this.DETAIL_MAX_LENGTH));
        this.markAdaptedIfSuggestion();
    }

    /**
     * Takes over the value of the points input on every keystroke and step, so that clearing the field invalidates the
     * score immediately. The value is only rounded when the field is left, see {@link onCreditsCommit},
     * because rounding while typing would fight the caret (typing `1.25` would jump to `1.3` after the second digit).
     */
    onCreditsChange(value: number | undefined): void {
        this.creditsEdited = true;
        this.feedbackCredits.set(value);
        this.markAdaptedIfSuggestion();
    }

    /**
     * Rounds the typed credits to the score accuracy of the course (without a course they stay as typed) and brings them
     * into the bounds when the field is left or Enter is pressed. Any value with that many decimal places is kept,
     * it is not snapped to the half-point step of the arrow keys.
     * The points input shows the rounded value again because {@link feedbackCredits} is bound to it with `[ngModel]`.
     */
    onCreditsCommit(): void {
        // A stored credit that the tutor did not touch stays as it is, even if it has more decimal places than the course keeps now.
        if (this.feedback()?.gradingInstruction || !this.creditsEdited) {
            return;
        }
        this.creditsEdited = false;
        const normalized = this.normalizedCredits(this.feedbackCredits());
        if (normalized !== this.feedbackCredits()) {
            this.feedbackCredits.set(normalized);
        }
    }

    private normalizedCredits(value: number | null | undefined): number | undefined {
        if (value === null || value === undefined || !Number.isFinite(value)) {
            return undefined;
        }
        // Without a course the credits stay as typed. The examples of the tutor training have none, and a tutor has to be able to enter a stored reference credit exactly.
        const accuracy = this.scoreAccuracy();
        // Round the magnitude so that halves go away from zero like on the server (-0.25 becomes -0.3), and add 0 so that a tiny negative value is 0, not -0.
        const rounded = accuracy === undefined ? value + 0 : Math.sign(value) * roundValueSpecifiedByCourseSettings(Math.abs(value), { accuracyOfScores: accuracy }) + 0;
        return Math.min(this.CREDITS_MAX, Math.max(this.CREDITS_MIN, rounded));
    }

    handleDeleteConfirmed(): void {
        this.onDelete.emit();
    }

    /**
     * Handles Escape in the text block feedback editor. A new, empty feedback is removed right away because nothing would be lost.
     * Any other feedback only arms the inline delete confirmation, like the first click on the delete control.
     */
    toggleDeleteConfirm(): void {
        if (this.readOnly()) {
            return;
        }
        if (this.canDismissWithoutConfirm()) {
            this.handleDeleteConfirmed();
        } else {
            this.confirmIcon()?.toggle();
        }
    }

    focusTextarea(): void {
        const textarea = this.detailTextarea()?.nativeElement;
        textarea?.focus();
        this.autogrowDetailTextarea();
    }

    onDetailInput(): void {
        this.autogrowDetailTextarea();
    }

    private autogrowDetailTextarea(): void {
        const textarea = this.detailTextarea()?.nativeElement;
        if (!textarea) {
            return;
        }
        autogrowTextarea(textarea);
    }

    private autogrowTitleTextarea(): void {
        const textarea = this.titleTextarea()?.nativeElement;
        if (!textarea) {
            return;
        }
        autogrowTextarea(textarea);
    }

    stopToolbarEnterPropagation(event: Event): void {
        if (!(event as KeyboardEvent).ctrlKey) {
            event.stopPropagation();
        }
    }

    private getReferencedFeedbackTitle(feedback: Feedback): string {
        if (this.assessmentLayout() && feedback.gradingInstruction) {
            return '';
        }
        if (feedback.text) {
            // An assessor may clear a suggestion's title, leaving only its prefix; show the same default title the
            // editor offered as placeholder instead of an empty heading.
            if (Feedback.isFeedbackSuggestion(feedback)) {
                return Feedback.stripSuggestionPrefix(feedback.text).trim() || this.defaultTitlePlaceholder();
            }
            if (Feedback.isNonGradedFeedbackSuggestion(feedback)) {
                return feedback.text.slice(NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER.length).trim() || this.defaultTitlePlaceholder();
            }
            if (Feedback.isStaticCodeAnalysisFeedback(feedback)) {
                return feedback.text.slice(STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER.length);
            }
            // Without a body of its own, feedback.text is a comment written before titles existed; buildFeedbackTextForReview
            // shows it as content, so it gets the default title instead of being repeated here.
            if (Feedback.isTextTitle(feedback)) {
                return feedback.text;
            }
            return this.artemisTranslatePipe.transform(this.feedbackTypeTitleKeys[this.inferredType()]);
        }

        if (this.assessmentsNames() && feedback.referenceId) {
            const assessmentName = this.assessmentsNames()![feedback.referenceId];
            if (assessmentName) {
                return `${assessmentName.type}: ${assessmentName.name}`;
            }
        }
        return this.artemisTranslatePipe.transform(this.feedbackTypeTitleKeys[this.inferredType()]);
    }

    private getReferencedFeedbackReference(feedback: Feedback): string | undefined {
        if (this.assessmentsNames() && feedback.referenceId) {
            const assessmentName = this.assessmentsNames()![feedback.referenceId];
            if (assessmentName) {
                return `${assessmentName.type} ${assessmentName.name}`;
            }
        }
        if (feedback.reference) {
            return feedback.reference;
        }
        return undefined;
    }
}

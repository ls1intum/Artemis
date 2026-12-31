import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiTagComponent, TumAetUiTagSeverity } from '@tumaet/ui-angular/tag';
import { Component, computed, effect, inject, input, model } from '@angular/core';
import { Feedback, FeedbackType, instructionCountsOf } from 'app/assessment/shared/entities/feedback.model';
import { StructuredGradingCriterionService } from 'app/exercise/structured-grading-criterion/structured-grading-criterion.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { UnreferencedFeedbackDetailComponent } from 'app/assessment/manage/unreferenced-feedback-detail/unreferenced-feedback-detail.component';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { GradingInstructionSelectionHost, GradingInstructionSelectionService } from 'app/exercise/structured-grading-criterion/grading-instruction-selection.service';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { NgTemplateOutlet } from '@angular/common';
import { Course } from 'app/course/shared/entities/course.model';
import { MAX_SCORE_ACCURACY, round } from 'app/foundation/util/utils';

//One rendered block of the feedback list: the feedback belonging to a single grading criterion.
export interface FeedbackGroup {
    /** Keep criterion groups distinct from Other feedback when linking inserts or removes a group. */
    key: number | GradingCriterion | 'other';
    title: string;
    translateTitle: boolean;
    feedbacks: Feedback[];
    points: number;
    pointsSeverity: TumAetUiTagSeverity;
}

@Component({
    selector: 'jhi-unreferenced-feedback',
    templateUrl: './unreferenced-feedback.component.html',
    styleUrls: ['./unreferenced-feedback.component.css'],
    imports: [
        TumAetUiTagComponent,
        TumAetUiMessageComponent,
        TranslateDirective,
        UnreferencedFeedbackDetailComponent,
        TumAetUiButtonDirective,
        ArtemisTranslatePipe,
        NgTemplateOutlet,
    ],
})
export class UnreferencedFeedbackComponent implements GradingInstructionSelectionHost {
    private structuredGradingCriterionService = inject(StructuredGradingCriterionService);
    private readonly selectionService = inject(GradingInstructionSelectionService);

    FeedbackType = FeedbackType;

    assessmentsAreValid = false;

    readonly readOnly = input<boolean>(undefined!);
    readonly highlightDifferences = input<boolean>(undefined!);
    readonly resultId = input<number>(undefined!);
    /** The course of the assessed exercise; its score accuracy decides to how many decimal places typed credits are rounded. */
    readonly course = input<Course>();

    /**
     * Criteria of the assessed exercise; used to group the feedback cards by the criterion they belong to.
     */
    readonly gradingCriteria = input<GradingCriterion[]>([]);
    /**
     * Max points of the exercise including bonus points. Used to cap the displayed final score the same way the
     * assessment save path does.
     */
    readonly maxPoints = input<number>();
    /**
     * Complete assessment feedback (referenced + unreferenced + automatic, where applicable). When provided, group
     * and final totals follow the structured-grading usageCount rules and include every score-contributing item.
     */
    readonly allFeedbacks = input<Feedback[]>([]);
    /**
     * Whether the automatic test points are capped before the manual points are added, as programming exercises
     * grade them. Passed on to {@link StructuredGradingCriterionService.computeAssessmentScore}.
     */
    readonly capAutomaticTestSubtotal = input(false);

    /**
     * In order to make it possible to mark unreferenced feedback based on the correction status, we assign reference ids to the unreferenced feedback
     */
    readonly addReferenceIdForExampleSubmission = input(false);

    readonly feedbacks = model<Feedback[]>([]);
    readonly featureBonusLimit = input<number>();
    readonly featureBonusFeedbacks = computed(() => this.feedbacks().filter((feedback) => feedback.featureBonusPoints != undefined));
    readonly featureBonusTotal = computed(() => {
        const awarded = this.featureBonusFeedbacks().reduce((sum, feedback) => sum + (feedback.featureBonusPoints ?? 0), 0);
        return Math.min(awarded, this.featureBonusLimit() ?? 0);
    });

    /** Feedback used for scoring: full assessment when the parent supplies it, otherwise this list only. */
    readonly scoringFeedbacks = computed(() => {
        const allFeedbacks = this.allFeedbacks();
        return allFeedbacks.length > 0 ? allFeedbacks : this.feedbacks();
    });

    /**
     * The score of the whole assessment, computed exactly as saving it would. Also carries how many points each
     * single feedback contributes, which is what the per-criterion tags show.
     */
    private readonly assessmentScore = computed(() => {
        const maxPoints = this.maxPoints();
        // The exercise may not be loaded yet; capping against 0 points would wrongly show a score of 0 until it is.
        const cap = maxPoints !== undefined && maxPoints > 0 ? maxPoints : Number.POSITIVE_INFINITY;
        return this.structuredGradingCriterionService.computeAssessmentScore(this.scoringFeedbacks(), cap, this.capAutomaticTestSubtotal());
    });

    /**
     * How often each grading instruction is applied anywhere in the assessment, including on referenced elements
     * such as a line of code or a diagram element.
     */
    readonly appliedInstructionCounts = computed<ReadonlyMap<number, number>>(() => instructionCountsOf(this.scoringFeedbacks()));

    /**
     * Ids of the grading instructions applied anywhere in the assessment. Derived from
     * {@link appliedInstructionCounts} so the checkbox and the usage-aware drag gate share one source of truth.
     */
    readonly appliedInstructionIds = computed<ReadonlySet<number>>(() => new Set(this.appliedInstructionCounts().keys()));

    /**
     * Ids of the applied instructions this list can take back again, i.e. those that produced feedback it owns.
     * An instruction applied only to a referenced element has to be removed on that element instead.
     */
    readonly removableInstructionIds = computed<ReadonlySet<number>>(() => new Set(instructionCountsOf(this.feedbacks()).keys()));

    /**
     * The feedback cards split into one block per grading criterion in instructor order, with every
     * feedback that belongs to no criterion collected in a trailing block.
     */
    readonly feedbackGroups = computed<FeedbackGroup[]>(() => {
        const feedbacks = this.feedbacks().filter((feedback) => feedback.featureBonusPoints == undefined);
        const contributingCredits = this.assessmentScore().contributions;
        const groups: FeedbackGroup[] = [];
        const alreadyGrouped = new Set<Feedback>();
        const roundSum = (value: number) => this.roundSum(value);

        for (const criterion of this.gradingCriteria()) {
            const instructionIds = new Set((criterion.structuredGradingInstructions ?? []).map((instruction) => instruction.id));
            const groupFeedbacks = feedbacks.filter((feedback) => feedback.gradingInstruction?.id !== undefined && instructionIds.has(feedback.gradingInstruction.id));
            if (groupFeedbacks.length === 0) {
                continue;
            }
            groupFeedbacks.forEach((feedback) => alreadyGrouped.add(feedback));
            groups.push(toGroup(criterion.title ?? '', false, groupFeedbacks, contributingCredits, criterion.id ?? criterion, roundSum));
        }

        const ungrouped = feedbacks.filter((feedback) => !alreadyGrouped.has(feedback));
        if (ungrouped.length > 0) {
            groups.push(toGroup('artemisApp.assessment.detail.otherFeedback', true, ungrouped, contributingCredits, 'other', roundSum));
        }
        return groups;
    });

    /**
     * Group headers only add information once the feedback is actually split up.
     * A single block of uncategorized feedback is rendered without a header.
     */
    readonly showGroupHeaders = computed(() => {
        const groups = this.feedbackGroups();
        return groups.length > 1 || (groups.length === 1 && !groups[0].translateTitle);
    });

    /** With group headers, the add button belongs to the Other feedback group instead of standing alone. */
    readonly placeAddButtonWithOtherGroup = computed(() => this.showGroupHeaders() && this.feedbackGroups().some((group) => group.translateTitle));

    /**
     * Rounds a sum of credits to the score accuracy of the course, with halves away from zero like on the server. Sums of decimal credits are not exact in floating point
     * arithmetic (0.1 + 0.2 is 0.30000000000000004), and credits stored with more decimal places than the course keeps are not shown with more either.
     * Without a course, as in the examples of the tutor training, the sum is only rounded to the most decimal places that a course keeps.
     */
    private roundSum(value: number): number {
        const accuracy = this.course()?.accuracyOfScores ?? MAX_SCORE_ACCURACY;
        return Math.sign(value) * round(Math.abs(value), accuracy) + 0;
    }

    /**
     * Awarded / deducted / final points for the assessment, using the same structured-grading usage and
     * positive/max-point capping as the assessment save path.
     */
    readonly pointsSummary = computed(() => {
        const { awarded, deducted, total } = this.assessmentScore();
        return { awarded: this.roundSum(awarded), deducted: this.roundSum(deducted), total: this.roundSum(total) };
    });

    constructor() {
        // The grading-instruction list lives in a different part of the assessment editor and reaches this list
        // through the selection service. Only an editable list may receive instructions.
        effect((onCleanup) => {
            if (this.readOnly()) {
                return;
            }
            this.selectionService.register(this);
            onCleanup(() => this.selectionService.unregister(this));
        });
    }

    get unreferencedFeedback(): Feedback[] {
        return this.feedbacks();
    }

    set unreferencedFeedback(feedbacks: Feedback[]) {
        this.feedbacks.set([...feedbacks]);
    }

    public deleteFeedback(feedbackToDelete: Feedback): void {
        const unreferencedFeedback = [...this.unreferencedFeedback];
        const indexToDelete = unreferencedFeedback.indexOf(feedbackToDelete);
        unreferencedFeedback.splice(indexToDelete, 1);
        this.unreferencedFeedback = unreferencedFeedback;
        this.validateFeedback();
    }

    /**
     * Validates the feedback:
     *   - There must be any form of feedback, either general feedback or feedback referencing a model element or both
     *   - Each reference feedback must have a score that is a valid number
     */
    validateFeedback() {
        if (!this.unreferencedFeedback || this.unreferencedFeedback.length === 0) {
            this.assessmentsAreValid = false;
            return;
        }
        for (const feedback of this.unreferencedFeedback) {
            if (feedback.credits == undefined || isNaN(feedback.credits)) {
                this.assessmentsAreValid = false;
                return;
            }
        }
        this.assessmentsAreValid = true;
    }

    /**
     * Update the feedback in the list of unreferenced feedback, changing or adding it.
     * @param feedback The feedback to update
     */
    updateFeedback(feedback: Feedback) {
        const unreferencedFeedback = [...this.unreferencedFeedback];
        const indexToUpdate = feedback.id != undefined ? unreferencedFeedback.findIndex((existing) => existing.id === feedback.id) : unreferencedFeedback.indexOf(feedback);
        if (indexToUpdate < 0) {
            unreferencedFeedback.push(feedback);
        } else {
            unreferencedFeedback[indexToUpdate] = feedback;
        }
        this.unreferencedFeedback = unreferencedFeedback;
        this.validateFeedback();
    }

    public addUnreferencedFeedback(): void {
        this.appendFeedback(this.createFeedback());
    }

    addFeatureBonus(): void {
        const feedback = this.createFeedback();
        feedback.credits = 0;
        feedback.featureBonusPoints = 0;
        this.appendFeedback(feedback);
    }

    applyInstruction(instruction: GradingInstruction): void {
        const feedback = this.createFeedback();
        feedback.gradingInstruction = instruction;
        feedback.credits = instruction.credits;
        this.appendFeedback(feedback);
    }

    unapplyOneInstruction(instruction: GradingInstruction): void {
        const feedback = this.unreferencedFeedback.findLast((item) => item.gradingInstruction?.id === instruction.id);
        if (feedback) {
            this.deleteFeedback(feedback);
        }
    }

    unapplyInstruction(instruction: GradingInstruction): void {
        const feedbacksToRemove = this.unreferencedFeedback.filter((feedback) => feedback.gradingInstruction?.id === instruction.id);
        feedbacksToRemove.forEach((feedback) => this.deleteFeedback(feedback));
    }

    private createFeedback(): Feedback {
        const feedback = new Feedback();
        feedback.type = FeedbackType.MANUAL_UNREFERENCED;

        // Assign the next id to the unreferenced feedback
        if (this.addReferenceIdForExampleSubmission()) {
            feedback.reference = this.generateNewUnreferencedFeedbackReference().toString();
        }
        return feedback;
    }

    private appendFeedback(feedback: Feedback): void {
        this.unreferencedFeedback = [...this.unreferencedFeedback, feedback];
        this.validateFeedback();
    }

    /**
     * Generate the new reference, by computing what is currently the maximum reference within all feedback and add 1
     */
    private generateNewUnreferencedFeedbackReference(): number {
        if (this.unreferencedFeedback.length === 0) {
            return 1;
        }

        const references = this.unreferencedFeedback.map((feedback) => {
            const id = +(feedback.reference ?? '0');
            if (isNaN(id)) {
                return 0;
            }
            return id;
        });
        return Math.max(...references.concat([0])) + 1;
    }

    /** Adds a feedback for a grading instruction dropped onto the list, unless its usage limit is reached. */
    createAssessmentOnDrop(event: Event) {
        const feedback = this.createFeedback();
        if (this.structuredGradingCriterionService.updateFeedbackWithStructuredGradingInstructionEvent(feedback, event)) {
            this.appendFeedback(feedback);
        }
    }
}

function toGroup(
    title: string,
    translateTitle: boolean,
    feedbacks: Feedback[],
    contributingCredits: Map<Feedback, number>,
    key: FeedbackGroup['key'],
    roundSum: (value: number) => number,
): FeedbackGroup {
    const points = roundSum(feedbacks.reduce((sum, feedback) => sum + (contributingCredits.get(feedback) ?? 0), 0));
    let pointsSeverity: TumAetUiTagSeverity = 'secondary';
    if (points > 0) {
        pointsSeverity = 'success';
    } else if (points < 0) {
        pointsSeverity = 'danger';
    }
    return { key, title, translateTitle, feedbacks, points, pointsSeverity };
}

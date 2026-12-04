import { BaseEntity } from 'app/foundation/model/base-entity';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { TextBlock } from 'app/text/shared/entities/text-block.model';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { convertToHtmlLinebreaks, escapeString } from 'app/foundation/util/text.utils';
import { ProgrammingExerciseTestCase, Visibility } from 'app/programming/shared/entities/programming-exercise-test-case.model';
import { GradingInstructionDTO } from 'app/exercise/shared/exercise-update-shared-dto.model';
import { hydrate } from 'app/foundation/util/deep-clone.util';

export enum FeedbackHighlightColor {
    RED = 'rgba(219, 53, 69, 0.6)',
    // Apollon paints this behind an element's own white body, so a low alpha washed out to nothing on the canvas.
    CYAN = 'rgba(23, 162, 184, 0.6)',
    BLUE = 'rgba(0, 123, 255, 0.6)',
    YELLOW = 'rgba(255, 193, 7, 0.6)',
    GREEN = 'rgba(40, 167, 69, 0.6)',
}

/** The bound the server enforces on the points of a feedback the assessor gives. */
export const MAX_MANUAL_CREDITS = 100;

export enum FeedbackType {
    AUTOMATIC = 'AUTOMATIC',
    MANUAL = 'MANUAL',
    MANUAL_UNREFERENCED = 'MANUAL_UNREFERENCED',
    AUTOMATIC_ADAPTED = 'AUTOMATIC_ADAPTED',
}

export enum FeedbackSuggestionType {
    NO_SUGGESTION = 'NO_SUGGESTION', // No suggestion at all
    SUGGESTED = 'SUGGESTED', // Suggestion is made, but not accepted yet
    ACCEPTED = 'ACCEPTED', // Suggestion is accepted
    ADAPTED = 'ADAPTED', // Suggestion is accepted and then modified by the assessor
}

// Prefixes for the feedback text to identify the feedback type more specifically without having to change the database schema:
export const STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER = 'SCAFeedbackIdentifier:';
export const SUBMISSION_POLICY_FEEDBACK_IDENTIFIER = 'SubPolFeedbackIdentifier:';
export const FEEDBACK_SUGGESTION_IDENTIFIER = 'FeedbackSuggestion:';
export const FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER = 'FeedbackSuggestion:accepted:';
export const FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER = 'FeedbackSuggestion:adapted:';
export const NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER = 'NonGradedFeedbackSuggestion:';

export interface DropInfo {
    instruction: GradingInstruction;
}

/**
 * Possible tutor feedback states upon validation from the server.
 */
export enum FeedbackCorrectionErrorType {
    INCORRECT_SCORE = 'INCORRECT_SCORE',
    UNNECESSARY_FEEDBACK = 'UNNECESSARY_FEEDBACK',
    MISSING_GRADING_INSTRUCTION = 'MISSING_GRADING_INSTRUCTION',
    INCORRECT_GRADING_INSTRUCTION = 'INCORRECT_GRADING_INSTRUCTION',
    EMPTY_NEGATIVE_FEEDBACK = 'EMPTY_NEGATIVE_FEEDBACK',
}

/**
 * Wraps the information returned by the server upon validating tutor feedbacks.
 */
export interface FeedbackCorrectionError {
    // Corresponds to `Feedback.reference`. Reference to the assessed element.
    reference: string;

    // The correction type of the corresponding feedback.
    type: FeedbackCorrectionErrorType;
}

export type FeedbackCorrectionStatus = FeedbackCorrectionErrorType | 'CORRECT';

/** Instantiated and/or deserialized from server data; fields are populated after construction, hence the definite-assignment (!) markers. */
export class Feedback implements BaseEntity {
    public id?: number;
    public gradingInstruction?: GradingInstruction;
    public text?: string;
    public detailText?: string;
    public hasLongFeedbackText?: boolean;
    public reference?: string;
    public credits?: number;
    public type?: FeedbackType;
    public result?: Result;
    public positive?: boolean;
    public testCase?: ProgrammingExerciseTestCase;

    // Specifies whether the tutor feedback is correct relative to the instructor feedback (during tutor training) or if there is a validation error.
    // Client only property.
    public correctionStatus?: FeedbackCorrectionStatus;

    // helper attributes for modeling exercise assessments stored in Feedback
    public referenceType?: string; // this string needs to follow UMLModelElementType in Apollon in typings.d.ts
    public referenceId?: string;

    public copiedFeedbackId?: number; // helper attribute, only calculated locally on the client

    public isSubsequent?: boolean; // helper attribute to find feedback which is not included in the total score on the client

    private static readonly PROGRAMMING_REFERENCE_PREFIX = 'file:';
    private static readonly PROGRAMMING_REFERENCE_LINE_SEPERATOR = '_line:';

    constructor() {
        this.credits = 0;
    }

    /** Automatic programming feedback can represent a test even when the result has no linked test case. */
    public static isTestCaseFeedback(feedback: Feedback): boolean {
        return (
            feedback.type === FeedbackType.AUTOMATIC &&
            !Feedback.isSubmissionPolicyFeedback(feedback) &&
            !Feedback.isStaticCodeAnalysisFeedback(feedback) &&
            !Feedback.isFeedbackSuggestion(feedback) &&
            !Feedback.isNonGradedFeedbackSuggestion(feedback)
        );
    }

    /** Older results may only carry the credits. An explicit outcome also covers zero-point passes and partial credit on failures. */
    public static testCasePassed(feedback: Pick<Feedback, 'positive' | 'credits'>): boolean | undefined {
        if (feedback.positive !== undefined) {
            return feedback.positive;
        }
        return feedback.credits === undefined ? undefined : feedback.credits > 0;
    }

    public static isStaticCodeAnalysisFeedback(that: Feedback): boolean {
        if (!that.text) {
            return false;
        }
        return that.type === FeedbackType.AUTOMATIC && that.text.startsWith(STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER);
    }

    public static isSubmissionPolicyFeedback(that: Feedback): boolean {
        if (!that.text) {
            return false;
        }
        return that.type === FeedbackType.AUTOMATIC && that.text.startsWith(SUBMISSION_POLICY_FEEDBACK_IDENTIFIER);
    }

    public static isFeedbackSuggestion(that: Feedback | string | undefined): boolean {
        const text = typeof that === 'object' ? that.text : that;
        if (!text) {
            return false;
        }
        return text.startsWith(FEEDBACK_SUGGESTION_IDENTIFIER);
    }

    public static isNonGradedFeedbackSuggestion(that: Feedback): boolean {
        if (!that.text) {
            return false;
        }
        return that.text.startsWith(NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER);
    }

    /**
     * Whether the feedback was generated by Athena, as a graded suggestion or as non-graded feedback. Linked to a grading
     * instruction, it keeps its own description, which is all the student reads (see getFeedbackBodyText).
     */
    public static isAIFeedback(that: Feedback): boolean {
        return Feedback.isFeedbackSuggestion(that) || Feedback.isNonGradedFeedbackSuggestion(that);
    }

    /**
     * Determine the type of the feedback suggestion. See FeedbackSuggestionType for more details on the meanings.
     * @param that feedback (or its bare `text`) to determine the type of
     */
    public static getFeedbackSuggestionType(that: Feedback | string | undefined): FeedbackSuggestionType {
        if (!Feedback.isFeedbackSuggestion(that)) {
            return FeedbackSuggestionType.NO_SUGGESTION;
        }
        // guaranteed to be defined here because isFeedbackSuggestion returned true, which requires non-empty text
        const text = typeof that === 'object' ? that.text! : that!;
        if (text.startsWith(FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER)) {
            return FeedbackSuggestionType.ADAPTED;
        }
        if (text.startsWith(FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER)) {
            return FeedbackSuggestionType.ACCEPTED;
        }
        return FeedbackSuggestionType.SUGGESTED;
    }

    /**
     * Strips the internal `FeedbackSuggestion:(suggested|accepted|adapted):` marker off a feedback's `text`, if
     * present. That marker exists only to tag the suggestion state in the database `text` column without a schema
     * change; it must never reach a tutor or a student as literal text.
     */
    public static stripSuggestionPrefix(text: string): string {
        for (const prefix of [FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER, FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER, FEEDBACK_SUGGESTION_IDENTIFIER]) {
            if (text.startsWith(prefix)) {
                return text.slice(prefix.length);
            }
        }
        return text;
    }

    /** Translation keys of the points-based default titles a feedback gets when its title is left empty. */
    public static readonly DEFAULT_TITLE_KEYS = ['artemisApp.feedback.type.positive', 'artemisApp.feedback.type.needsRevision', 'artemisApp.feedback.type.feedback'];

    /** The translation key of the default title for the given points: "Positive", "Needs Revision" or "Feedback". */
    public static getDefaultTitleKey(credits: number | undefined): string {
        const points = credits ?? 0;
        return this.DEFAULT_TITLE_KEYS[points > 0 ? 0 : points < 0 ? 1 : 2];
    }

    /**
     * Rewrites an accepted feedback suggestion's `text` prefix to adapted, leaving everything else unchanged. A
     * suggestion transitions to adapted the moment it is edited in any way; every other state (already adapted,
     * not a suggestion, or the unreachable bare "suggested") is returned as-is. This is a one-way, sticky
     * transition - it never reverts even if the edit is undone later.
     */
    public static markAdaptedIfAcceptedSuggestion(text: string): string {
        if (!text.startsWith(FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER)) {
            return text;
        }
        return `${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}${text.slice(FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER.length)}`;
    }

    public static hasDetailText(that: Feedback): boolean {
        return that.detailText != undefined && that.detailText.length > 0;
    }

    public static hasContent(that: Feedback): boolean {
        // if the feedback is associated with the grading instruction, the detail text is optional
        return Feedback.hasDetailText(that) || !!that.gradingInstruction?.feedback;
    }

    /**
     * Whether `text` holds the feedback's title rather than its comment. It is a title once the feedback has a body of
     * its own, a description or the feedback of its grading instruction; feedback written before titles existed kept
     * its whole comment in `text`, which is then shown as the body under a default title.
     */
    public static isTextTitle(that: Feedback): boolean {
        return Feedback.hasContent(that);
    }

    /**
     * Checks for equality of two feedbacks. Only checking the ids is not enough because they are undefined for inline
     * feedbacks before they are saved.
     * @param f1 The feedback that is compared to f2
     * @param f2 The feedback that is compared to f1
     */
    public static areIdentical(f1: Feedback, f2: Feedback) {
        return f1.id === f2.id && f1.text === f2.text && f1.detailText === f2.detailText;
    }

    /**
     * Get the referenced file path for referenced programming feedbacks, or undefined.
     * Typical reference format for programming feedback: `file:src/com/example/package/MyClass.java_line:13`.
     * Example output in this case: `src/com/example/package/MyClass.java`
     */
    public static getReferenceFilePath(feedback: Feedback): string | undefined {
        if (!feedback.reference?.startsWith(this.PROGRAMMING_REFERENCE_PREFIX)) {
            // Find "file:" prefix
            // No programming feedback
            return undefined;
        }
        const indexOfLine = feedback.reference?.lastIndexOf(this.PROGRAMMING_REFERENCE_LINE_SEPERATOR);
        return feedback.reference.substring(this.PROGRAMMING_REFERENCE_PREFIX.length, indexOfLine); // Split after "_line:"
    }

    /**
     * Get the referenced line for referenced programming feedbacks, or undefined.
     * Typical reference format for programming feedback: `file:src/com/example/package/MyClass.java_line:13`.
     * Example output in this case: 13
     */
    public static getReferenceLine(feedback: Feedback): number | undefined {
        return Feedback.getReferenceLineRange(feedback)?.start;
    }

    /**
     * Get the referenced line range for referenced programming feedbacks, or undefined.
     * Typical reference format for programming feedback: `file:src/com/example/package/MyClass.java_line:13-15`.
     * Example output in this case: `{ start: 13, end: 15 }`
     *
     * Line 0 is a valid line: the online code editor stores the line of an inline feedback 0-based, so a feedback on the
     * first line of a file has the reference `file:<path>_line:0`.
     */
    public static getReferenceLineRange(feedback: Feedback): { start: number; end: number } | undefined {
        if (!feedback.reference?.startsWith(this.PROGRAMMING_REFERENCE_PREFIX)) {
            // Find "file:" prefix
            // No programming feedback
            return undefined;
        }
        const indexOfLine = feedback.reference.lastIndexOf(this.PROGRAMMING_REFERENCE_LINE_SEPERATOR); // Split before "_line:"
        const filePath = feedback.reference.substring(this.PROGRAMMING_REFERENCE_PREFIX.length, indexOfLine);
        if (indexOfLine <= this.PROGRAMMING_REFERENCE_PREFIX.length || !filePath.trim()) {
            return undefined;
        }
        // The pattern only admits non-negative integers, so there is no lower bound to check beyond it
        const lineRange = feedback.reference.substring(indexOfLine + this.PROGRAMMING_REFERENCE_LINE_SEPERATOR.length).match(/^(\d+)(?:-(\d+))?$/);
        if (!lineRange) {
            return undefined;
        }
        const start = Number(lineRange[1]);
        const end = Number(lineRange[2] ?? lineRange[1]);
        if (end < start) {
            return undefined;
        }
        return { start, end };
    }

    /**
     * Feedback is empty if it has 0 credits and the comment is empty.
     * @param that
     */
    public static isEmpty(that: Feedback): boolean {
        return !that.credits && !Feedback.hasContent(that);
    }

    /**
     * Feedback is present if it has non 0 credits, a comment, or both.
     * @param that
     */
    public static isPresent(that: Feedback): boolean {
        return !Feedback.isEmpty(that);
    }

    public static hasCreditsAndComment(that: Feedback): boolean {
        return that.credits != undefined && Feedback.hasContent(that);
    }

    public static haveCredits(that: Feedback[]): boolean {
        return that.filter(Feedback.hasCredits).length > 0 && that.filter(Feedback.hasCredits).length === that.length;
    }

    public static hasCredits(that: Feedback): boolean {
        return that.credits != undefined;
    }

    public static haveCreditsAndComments(that: Feedback[]): boolean {
        return that.filter(Feedback.hasCreditsAndComment).length > 0 && that.filter(Feedback.hasCreditsAndComment).length === that.length;
    }

    /**
     * Checks that every feedback the assessor gives has points the server accepts (Feedback.MAX_MANUAL_CREDITS on the server). A feedback linked to a grading instruction
     * takes the points of the instruction, and an automatic feedback is not given by the assessor, so neither is checked here.
     * @param that the feedback of the assessment
     */
    public static haveCreditsInBounds(that: Feedback[] | undefined): boolean {
        return (that ?? []).every(
            (feedback) =>
                feedback.credits === undefined ||
                feedback.gradingInstruction !== undefined ||
                feedback.type === FeedbackType.AUTOMATIC ||
                (Number.isFinite(feedback.credits) && Math.abs(feedback.credits) <= MAX_MANUAL_CREDITS),
        );
    }

    public static forModeling(credits: number, text?: string, referenceId?: string, referenceType?: string, dropInfo?: DropInfo): Feedback {
        const that = new Feedback();
        that.referenceId = referenceId;
        that.referenceType = referenceType;
        that.credits = credits;
        that.text = text;
        // Apollon stores the GradingInstruction flat on dropInfo (not nested under dropInfo.instruction)
        // Support both: dropInfo.instruction.id (expected shape) and dropInfo.id (actual Apollon shape)
        const flatDropInfo = dropInfo as (GradingInstruction & { instruction?: GradingInstruction }) | undefined;
        const instruction = flatDropInfo?.instruction ?? (flatDropInfo?.id ? flatDropInfo : undefined);
        if (instruction?.id) {
            that.gradingInstruction = instruction;
        }
        if (referenceType && referenceId) {
            that.reference = referenceType + ':' + referenceId;
        }
        return that;
    }

    public static forText(textBlock: TextBlock, credits = 0, detailText?: string): Feedback {
        const that = new Feedback();
        that.reference = textBlock.id;
        that.credits = credits;
        that.detailText = detailText;

        // Delete unused properties
        that.referenceId = undefined;
        that.referenceType = undefined;
        that.text = undefined;
        that.positive = undefined;

        return that;
    }

    public static fromServerResponse(response: Feedback): Feedback {
        return hydrate(new Feedback(), response);
    }
}

/**
 * The body a student reads for a feedback that may be linked to a grading instruction: its description, which is what the
 * assessor sees and edits, or the criterion's feedback text if the description is empty. The assessor's card only names the
 * criterion, not its text, so the text is never shown beside a description the assessor could not see it next to.
 *
 * @param feedback the feedback to read
 * @returns the body of the feedback, or undefined if it has none
 */
export const getFeedbackBodyText = (feedback: Feedback): string | undefined => feedback.detailText || feedback.gradingInstruction?.feedback;

/**
 * Helper method to build the feedback text for the review. When the feedback has a link with grading instruction
 * its body is chosen by {@link getFeedbackBodyText}. Otherwise, it returns the detailed text and/or text properties
 * of the feedback depending on the submission element.
 *
 * An AI feedback suggestion's `text` is never included: it always holds just the suggestion's short title (tagged
 * with the internal `FeedbackSuggestion:...` marker), which is redundant with the suggestion's own `detailText`.
 * That title is shown separately: in the editable unified feedback editor's own title field, in the "name · title"
 * heading of the read-only feedback item, and for modeling exercises in the title of Apollon's assessment box (see
 * `ModelingAssessmentComponent`, which also writes an assessor's description edits into `detailText`). Dropping it
 * here only avoids showing it twice.
 *
 * @param feedback that contains feedback text and grading instruction
 * @param addFeedbackText if the (non-suggestion) text of the feedback should be part of the resulting text.
 *                        Defaults to true. The detailText of the feedback is always added if present.
 * @returns formatted string representing the feedback text ready to display
 */
export const buildFeedbackTextForReview = (feedback: Feedback, addFeedbackText = true): string => {
    const includeText = addFeedbackText && !!feedback.text && !Feedback.isFeedbackSuggestion(feedback);
    // The text of a feedback linked to a criterion is its title, not its body (see Feedback.isTextTitle)
    let feedbackText = getFeedbackBodyText(feedback) ?? '';
    if (!feedbackText && includeText) {
        feedbackText = feedback.text!;
    }

    // escape special characters like "<", ">", "&" to render them correctly
    feedbackText = escapeString(feedbackText);
    return convertToHtmlLinebreaks(feedbackText);
};
/**
 * Helper method to find subsequent feedback for the review. When the feedback has a link with grading instruction,
 * it keeps the number of how many times the grading instructions are applied. If the usage limit is exceeded for the
 * grading instruction, it marks the feedback as subsequent.
 *
 * @param feedbacks the list of feedbacks
 */
export const checkSubsequentFeedbackInAssessment = (feedbacks: Feedback[]) => {
    const encounteredInstructions = new Map<number, number>(); // instructionId -> number of encounters
    for (const feedback of feedbacks) {
        if (feedback.gradingInstruction) {
            const instructionId = feedback.gradingInstruction.id!;
            const maxCount = feedback.gradingInstruction.usageCount ?? 0; // 0 means unlimited
            const encounters = encounteredInstructions.get(instructionId) ?? 0;

            encounteredInstructions.set(instructionId, encounters + 1);

            if (maxCount > 0 && encounters >= maxCount) {
                feedback.isSubsequent = true;
            }
        }
    }
};

/** Count all applications of each persisted grading instruction across an assessment. */
export function instructionCountsOf(feedbacks: Feedback[]): ReadonlyMap<number, number> {
    const counts = new Map<number, number>();
    for (const feedback of feedbacks) {
        const instructionId = feedback.gradingInstruction?.id;
        if (instructionId !== undefined) {
            counts.set(instructionId, (counts.get(instructionId) ?? 0) + 1);
        }
    }
    return counts;
}

/**
 * DTO representing feedback returned by the server.
 */
export interface FeedbackDTO {
    id?: number;
    text?: string;
    detailText?: string;
    hasLongFeedbackText?: boolean;
    reference?: string;
    credits?: number;
    positive?: boolean;
    type?: FeedbackType;
    visibility?: Visibility;
    testCaseName?: string;
    gradingInstruction?: GradingInstructionDTO;
}

export function convertFeedbackFromServer(dto: FeedbackDTO): Feedback {
    const feedback = new Feedback();

    feedback.id = dto.id;
    feedback.text = dto.text;
    feedback.detailText = dto.detailText;
    feedback.hasLongFeedbackText = dto.hasLongFeedbackText;
    feedback.reference = dto.reference;
    feedback.credits = dto.credits;
    feedback.positive = dto.positive;
    feedback.type = dto.type;
    feedback.testCase = dto.testCaseName
        ? {
              testName: dto.testCaseName,
              visibility: dto.visibility,
          }
        : undefined;
    if (dto.reference) {
        const split = dto.reference.split(':');
        if (split.length === 2) {
            feedback.referenceType = split[0];
            feedback.referenceId = split[1];
        }
    }
    if (dto.gradingInstruction) {
        const gradingInstruction: Partial<GradingInstruction> = {
            id: dto.gradingInstruction.id,
            feedback: dto.gradingInstruction.feedback,
            credits: dto.gradingInstruction.credits,
            usageCount: dto.gradingInstruction.usageCount,
            instructionDescription: dto.gradingInstruction.instructionDescription,
            gradingScale: dto.gradingInstruction.gradingScale,
        };
        feedback.gradingInstruction = gradingInstruction as GradingInstruction;
    }
    return feedback;
}

export function convertFeedbacksFromServer(dtos?: FeedbackDTO[]): Feedback[] {
    return dtos?.map((dto) => convertFeedbackFromServer(dto)) ?? [];
}

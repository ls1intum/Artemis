import { describe, expect, it } from 'vitest';

import {
    FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER,
    FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER,
    FEEDBACK_SUGGESTION_IDENTIFIER,
    Feedback,
    FeedbackSuggestionType,
    FeedbackType,
    buildFeedbackTextForReview,
} from 'app/assessment/shared/entities/feedback.model';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';

describe('Feedback', () => {
    describe('haveCreditsInBounds', () => {
        it('should only accept points within the bounds for feedback the assessor gives', () => {
            const withinBounds: Feedback[] = [
                { credits: 100, type: FeedbackType.MANUAL },
                { credits: -100, type: FeedbackType.MANUAL_UNREFERENCED },
            ];
            expect(Feedback.haveCreditsInBounds(withinBounds)).toBe(true);
            expect(Feedback.haveCreditsInBounds([{ credits: 100.5, type: FeedbackType.MANUAL }])).toBe(false);
            expect(Feedback.haveCreditsInBounds([{ credits: Number.NaN }])).toBe(false);
            expect(Feedback.haveCreditsInBounds(undefined)).toBe(true);
        });

        it('should not check the points of an instruction or of automatic feedback', () => {
            const notGivenByAssessor: Feedback[] = [
                { credits: 150, gradingInstruction: new GradingInstruction() },
                { credits: 150, type: FeedbackType.AUTOMATIC },
            ];
            expect(Feedback.haveCreditsInBounds(notGivenByAssessor)).toBe(true);
        });
    });

    describe('getReferenceLineRange', () => {
        it('should parse valid programming reference line ranges', () => {
            expect(Feedback.getReferenceLineRange({ reference: 'file:src/Main.java_line:3-5' })).toEqual({ start: 3, end: 5 });
            expect(Feedback.getReferenceLineRange({ reference: 'file:src/Main.java_line:3' })).toEqual({ start: 3, end: 3 });
        });

        // The online code editor stores the line of an inline feedback 0-based, so line 0 is the first line of the file
        it('should parse references to the first line of a file', () => {
            expect(Feedback.getReferenceLineRange({ reference: 'file:src/Main.java_line:0' })).toEqual({ start: 0, end: 0 });
            expect(Feedback.getReferenceLineRange({ reference: 'file:src/Main.java_line:0-2' })).toEqual({ start: 0, end: 2 });
        });

        it.each(['file:_line:1', 'file:   _line:1', 'file:src/Main.java_line:1-0', 'file:src/Main.java_line:-1', 'file:src/Main.java_line:abc', 'file:src/Main.java'])(
            'should reject malformed programming reference %s',
            (reference) => {
                expect(Feedback.getReferenceLineRange({ reference })).toBeUndefined();
            },
        );
    });

    describe('getReferenceLine', () => {
        it('should return the 0-based line of an inline feedback on the first line of a file', () => {
            expect(Feedback.getReferenceLine({ reference: 'file:src/Main.java_line:0' })).toBe(0);
        });

        it('should return undefined for feedback without a programming reference', () => {
            expect(Feedback.getReferenceLine({ reference: 'GCC' })).toBeUndefined();
            expect(Feedback.getReferenceLine({})).toBeUndefined();
        });
    });

    describe('getFeedbackSuggestionType', () => {
        it('should return NO_SUGGESTION for plain feedback text', () => {
            expect(Feedback.getFeedbackSuggestionType('Just a comment')).toBe(FeedbackSuggestionType.NO_SUGGESTION);
            expect(Feedback.getFeedbackSuggestionType(undefined)).toBe(FeedbackSuggestionType.NO_SUGGESTION);
            expect(Feedback.getFeedbackSuggestionType({ text: 'Just a comment' })).toBe(FeedbackSuggestionType.NO_SUGGESTION);
        });

        it('should return SUGGESTED for a bare suggestion prefix', () => {
            expect(Feedback.getFeedbackSuggestionType(`${FEEDBACK_SUGGESTION_IDENTIFIER}Missing null check`)).toBe(FeedbackSuggestionType.SUGGESTED);
        });

        it('should return ACCEPTED for an accepted-suggestion prefix', () => {
            expect(Feedback.getFeedbackSuggestionType(`${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Missing null check`)).toBe(FeedbackSuggestionType.ACCEPTED);
            expect(Feedback.getFeedbackSuggestionType({ text: `${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Missing null check` })).toBe(FeedbackSuggestionType.ACCEPTED);
        });

        it('should return ADAPTED for an adapted-suggestion prefix, accepting either a string or a Feedback object', () => {
            expect(Feedback.getFeedbackSuggestionType(`${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Missing null check`)).toBe(FeedbackSuggestionType.ADAPTED);
            expect(Feedback.getFeedbackSuggestionType({ text: `${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Missing null check` })).toBe(FeedbackSuggestionType.ADAPTED);
        });
    });

    describe('buildFeedbackTextForReview', () => {
        const gradingInstruction = { feedback: 'Poor' } as GradingInstruction;

        it('should drop an accepted AI suggestion title even with a matched grading instruction, keeping the criterion and detail text', () => {
            const feedback = {
                text: `${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Incorrect city`,
                detailText: 'The answer provided does not name the capital of France.',
                gradingInstruction,
            } as Feedback;

            expect(buildFeedbackTextForReview(feedback)).toBe('Poor<br>The answer provided does not name the capital of France.');
        });

        it('should drop an adapted AI suggestion title without a grading instruction, keeping only the detail text', () => {
            const feedback = {
                text: `${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Incorrect city`,
                detailText: 'The answer provided does not name the capital of France.',
            } as Feedback;

            expect(buildFeedbackTextForReview(feedback)).toBe('The answer provided does not name the capital of France.');
        });

        it('should keep a plain manual text alongside its grading instruction, since it is not an AI suggestion', () => {
            const feedback = { text: 'feedback1', gradingInstruction } as Feedback;

            expect(buildFeedbackTextForReview(feedback)).toBe('Poor<br>feedback1');
        });

        it.each(['', 'Uses private fields'])('should not repeat a title alongside its grading instruction (description "%s")', (detailText) => {
            const feedback = { text: 'Encapsulation', detailText, gradingInstruction } as Feedback;

            expect(buildFeedbackTextForReview(feedback)).toBe(detailText ? `Poor<br>${detailText}` : 'Poor');
        });

        it('should not repeat a title with an empty description as its content without a grading instruction', () => {
            const feedback = { text: 'Encapsulation', detailText: '' } as Feedback;

            expect(buildFeedbackTextForReview(feedback)).toBe('');
        });

        it('should keep a legacy comment without a description as the content', () => {
            const feedback = { text: 'feedback1' } as Feedback;

            expect(buildFeedbackTextForReview(feedback)).toBe('feedback1');
        });

        it('should drop even a non-suggestion text when addFeedbackText is false', () => {
            const feedback = { text: 'File Main.java at line 3', gradingInstruction } as Feedback;

            expect(buildFeedbackTextForReview(feedback, false)).toBe('Poor');
        });
    });
});

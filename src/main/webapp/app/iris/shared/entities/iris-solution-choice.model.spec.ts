import { describe, expect, it } from 'vitest';
import { IrisJsonMessageContent, IrisTextMessageContent } from './iris-content-type.model';
import { isSolutionOffer, offeredChoices, solutionResponse } from './iris-solution-choice.model';
import { ChatServiceMode } from './iris-session-context.model';

describe('Iris solution choice content', () => {
    it('recognizes a solution offer only in structured content', () => {
        expect(isSolutionOffer(new IrisJsonMessageContent({ type: 'solution-offer', chatMode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42 }))).toBe(true);
        expect(isSolutionOffer(new IrisJsonMessageContent({ type: 'mcq' }))).toBe(false);
        expect(isSolutionOffer(new IrisTextMessageContent('solution-offer'))).toBe(false);
    });

    it('reads a response stored on the offer', () => {
        const response = { via: 'CLICK', outcome: 'SHOW_SOLUTION' };
        expect(solutionResponse({ content: [new IrisJsonMessageContent({ type: 'solution-offer', response })] })).toEqual(response);
        expect(solutionResponse({ content: [new IrisTextMessageContent('SHOW_SOLUTION')] })).toBeUndefined();
    });

    it('reads the buttons of an offer in order', () => {
        const offer = (choices?: string[]) => new IrisJsonMessageContent({ type: 'solution-offer', chatMode: ChatServiceMode.PROGRAMMING_EXERCISE, entityId: 42, choices });
        expect(offeredChoices(offer(['SUMMARIZE', 'SKIP_SUMMARY']))).toEqual(['SUMMARIZE', 'SKIP_SUMMARY']);
        expect(offeredChoices(offer())).toEqual([]);
    });
});

import { describe, expect, it } from 'vitest';
import dayjs from 'dayjs/esm';
import { IrisJsonMessageContent, IrisTextMessageContent } from './iris-content-type.model';
import { isSolutionOffer, latestOffer, offeredChoices, solutionResponse } from './iris-solution-choice.model';
import { IrisMessage, IrisSender } from './iris-message.model';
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

    // Messages of Iris after an offer keep it answerable; the student's own message or a context switch ends it, and a newer offer replaces it.
    const text = (id: number, sender: IrisSender) => ({ id, sender, sentAt: dayjs(), content: [new IrisTextMessageContent('text')] }) as IrisMessage;
    const offer = (id: number): IrisMessage => ({
        id,
        sender: IrisSender.LLM,
        sentAt: dayjs(),
        content: [new IrisJsonMessageContent({ type: 'solution-offer', choices: ['TRY_MYSELF'] })],
    });
    it.each([
        ['a message of Iris', text(2, IrisSender.LLM), 1],
        ['a message of the student', text(2, IrisSender.USER), undefined],
        ['a context switch', text(2, IrisSender.CTXSWAP), undefined],
        ['a newer offer', offer(2), 2],
    ])('finds the open offer after %s', (_, later, expected) => {
        expect(latestOffer([text(0, IrisSender.USER), offer(1), later])?.id).toBe(expected);
    });
});

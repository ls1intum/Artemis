import { IrisJsonMessageContent, IrisMessageContent, isJsonContent } from './iris-content-type.model';
import { IrisMessage, IrisSender } from './iris-message.model';

export type IrisSolutionChoice = 'TRY_MYSELF' | 'SHOW_SOLUTION' | 'SUMMARIZE' | 'SKIP_SUMMARY';

/** The label of each choice, under artemisApp.iris.solutionChoice; used by the offer buttons. */
export const SOLUTION_CHOICE_LABEL_KEYS: Record<IrisSolutionChoice, string> = {
    TRY_MYSELF: 'artemisApp.iris.solutionChoice.tryMyself',
    SHOW_SOLUTION: 'artemisApp.iris.solutionChoice.showSolution',
    SUMMARIZE: 'artemisApp.iris.solutionChoice.summarize',
    SKIP_SUMMARY: 'artemisApp.iris.solutionChoice.skipSummary',
};

/** The structured part of an Iris answer that offers the choice; the server validates its binding when a choice arrives. */
export function isSolutionOffer(content: IrisMessageContent): content is IrisJsonMessageContent {
    return isJsonContent(content) && content.attributes?.['type'] === 'solution-offer';
}

/** The buttons of an offer, in order. */
export function offeredChoices(offer: IrisJsonMessageContent): IrisSolutionChoice[] {
    return (offer.attributes?.['choices'] as IrisSolutionChoice[] | undefined) ?? [];
}

export function offerResponse(offer: IrisJsonMessageContent): { outcome?: string } | undefined {
    return offer.attributes?.['response'] as { outcome?: string } | undefined;
}

export function solutionResponse(message: Pick<IrisMessage, 'content'> | undefined): { outcome?: string } | undefined {
    const contents: IrisMessageContent[] | undefined = message?.content;
    const offer = contents?.find(isSolutionOffer);
    return offer ? offerResponse(offer) : undefined;
}

/**
 * The message with the newest offer Iris made since the student's last own message or the last context switch, whether answered or not.
 * Later messages of Iris, such as a proactive hint, keep the offer answerable; the server applies the same rule.
 */
export function latestOffer(messages: IrisMessage[]): IrisMessage | undefined {
    for (let index = messages.length - 1; index >= 0; index--) {
        const message = messages[index];
        if (message.sender === IrisSender.USER || message.sender === IrisSender.CTXSWAP) {
            return undefined;
        }
        if (message.content?.some(isSolutionOffer)) {
            return message;
        }
    }
    return undefined;
}

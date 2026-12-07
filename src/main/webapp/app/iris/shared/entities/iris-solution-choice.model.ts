import { IrisJsonMessageContent, IrisMessageContent, isJsonContent } from './iris-content-type.model';
import { IrisMessage } from './iris-message.model';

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
    const offer = message?.content.find(isSolutionOffer);
    return offer && isSolutionOffer(offer) ? offerResponse(offer) : undefined;
}

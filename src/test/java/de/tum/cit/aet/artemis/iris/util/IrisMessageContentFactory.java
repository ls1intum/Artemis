package de.tum.cit.aet.artemis.iris.util;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisSolutionChoice;
import de.tum.cit.aet.artemis.iris.domain.message.IrisTextMessageContent;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.dto.IrisSolutionOfferDTO;

public class IrisMessageContentFactory {

    public static final List<IrisSolutionChoice> SOLUTION_CHOICES = List.of(IrisSolutionChoice.TRY_MYSELF, IrisSolutionChoice.SHOW_SOLUTION);

    public static final List<IrisSolutionChoice> SUMMARY_CHOICES = List.of(IrisSolutionChoice.SUMMARIZE, IrisSolutionChoice.SKIP_SUMMARY);

    /**
     * This is a utility class that should not be instantiated, which is why the constructor is private.
     */
    private IrisMessageContentFactory() {
    }

    public static List<IrisMessageContent> createIrisMessageContents() {
        return createIrisMessageContents(3);
    }

    private static IrisMessageContent createMockTextContent() {
        String[] adjectives = { "happy", "sad", "angry", "funny", "silly", "crazy", "beautiful", "smart" };
        String[] nouns = { "dog", "cat", "house", "car", "book", "computer", "phone", "shoe" };

        ThreadLocalRandom randomGenerator = ThreadLocalRandom.current();
        String randomAdjective = adjectives[randomGenerator.nextInt(adjectives.length)];
        String randomNoun = nouns[randomGenerator.nextInt(nouns.length)];

        String randomizedText = "The " + randomAdjective + " " + randomNoun + " jumped over the lazy dog.";
        return new IrisTextMessageContent(randomizedText);
    }

    public static List<IrisMessageContent> createIrisMessageContents(int numberOfMessages) {
        List<IrisMessageContent> messageContents = new ArrayList<>();
        for (int i = 0; i < numberOfMessages; i++) {
            messageContents.add(createMockTextContent());
        }
        return messageContents;
    }

    public static IrisMessage solutionOfferMessage(long exerciseId) {
        var offer = new IrisMessage();
        offer.addContent(new IrisTextMessageContent("Choose how to continue"), solutionOffer(IrisChatMode.PROGRAMMING_EXERCISE_CHAT, exerciseId, SOLUTION_CHOICES));
        return offer;
    }

    public static IrisJsonMessageContent solutionOffer(IrisChatMode chatMode, long entityId, List<IrisSolutionChoice> choices) {
        return IrisJsonMessageContent.of(new IrisSolutionOfferDTO(IrisSolutionOfferDTO.TYPE, chatMode, entityId, choices, null, null));
    }
}

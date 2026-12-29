package de.tum.cit.aet.artemis.iris.util;

import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.session.IrisSession;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageContentDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisMessageRequestDTO;

public class IrisMessageFactory {

    /**
     * This is a utility class that should not be instantiated, which is why the constructor is private.
     */
    private IrisMessageFactory() {
    }

    public static IrisMessage createIrisMessage(IrisMessageSender irisMessageSender) {
        IrisMessage message = new IrisMessage();
        message.setSender(irisMessageSender);
        // Use addContent() which properly sets the back-reference from content to message
        IrisMessageContentFactory.createIrisMessageContents().forEach(message::addContent);
        return message;
    }

    public static IrisMessage createIrisMessageForSession(IrisSession irisSession) {
        IrisMessage message = new IrisMessage();
        message.setSession(irisSession);
        return message;
    }

    /**
     * Creates the request with which the client sends a text message.
     *
     * @param message the message to send
     * @return the request
     */
    public static IrisMessageRequestDTO createRequest(IrisMessage message) {
        return createRequest(message, null);
    }

    /**
     * Creates the request with which the client sends a text message that it wants to recognize in the answers of the server.
     *
     * @param message               the message to send
     * @param messageDifferentiator the number that the server sends back with the message
     * @return the request
     */
    public static IrisMessageRequestDTO createRequest(IrisMessage message, @Nullable Integer messageDifferentiator) {
        List<IrisMessageContentDTO> content = message.getContent().stream().map(part -> new IrisMessageContentDTO("text", part.getContentAsString(), null)).toList();
        return new IrisMessageRequestDTO(content, messageDifferentiator, Map.of(), null, null);
    }

    public static IrisMessage createIrisMessageForSessionWithContent(IrisSession irisSession) {
        IrisMessage message = createIrisMessageForSession(irisSession);
        // Use addContent() which properly sets the back-reference from content to message
        IrisMessageContentFactory.createIrisMessageContents().forEach(message::addContent);
        return message;
    }
}

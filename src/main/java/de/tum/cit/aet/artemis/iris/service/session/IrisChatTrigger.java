package de.tum.cit.aet.artemis.iris.service.session;

import java.util.Comparator;
import java.util.List;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;

/**
 * The accepted user message and the browser tab that sent it. A concurrent send can already be in
 * the reloaded history when the pipeline starts.
 *
 * @param messageId the persisted message being sent or resent
 * @param clientId  the originating browser tab, when provided
 */
public record IrisChatTrigger(long messageId, @Nullable String clientId) {

    /** Return the transcript through this message in insertion order, independent of application node clocks. */
    List<IrisMessage> historyThroughMessage(List<IrisMessage> history) {
        return history.stream().filter(message -> message.getId() <= messageId).sorted(Comparator.comparing(IrisMessage::getId)).toList();
    }
}

package de.tum.cit.aet.artemis.iris.service.session;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;

/**
 * The accepted user message and the browser tab that sent it. A concurrent send can already be in
 * the reloaded history when the pipeline starts.
 *
 * @param messageId    the persisted message being sent or resent
 * @param clientId     the originating browser tab, when provided
 * @param historyEndId the last ID at acceptance, including any summaries already saved before a retry
 */
public record IrisChatTrigger(long messageId, @Nullable String clientId, long historyEndId) {

    /** A new send ends at the user message itself. */
    public IrisChatTrigger(long messageId, @Nullable String clientId) {
        this(messageId, clientId, messageId);
    }

    /**
     * Keep the timestamp/ID order of the preceding conversation. IDs delimit the accepted turn because
     * another tab can append a message with an earlier timestamp. Put this prompt last among visible
     * messages even under clock skew. A failed run may have saved a summary needed for its retry.
     */
    List<IrisMessage> historyThroughMessage(List<IrisMessage> history) {
        var transcript = new ArrayList<IrisMessage>(history.size());
        for (var message : history) {
            if (message.getId() < messageId) {
                transcript.add(message);
            }
        }
        var prompt = history.stream().filter(message -> message.getId() == messageId).findFirst().orElseThrow(() -> new IllegalStateException("Missing accepted Iris message"));
        transcript.add(prompt);
        if (historyEndId > messageId) {
            history.stream().filter(message -> message.getSender() == IrisMessageSender.SUMMARY && message.getId() > messageId && message.getId() <= historyEndId)
                    .forEach(transcript::add);
        }
        return transcript;
    }
}

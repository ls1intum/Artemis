package de.tum.cit.aet.artemis.core.config.websocket;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ChannelInterceptor;

/**
 * Drops a SUBSCRIBE frame that repeats a subscription which its session already has: the same subscription id for the same destination.
 * <p>
 * A subscription id is unique within a session. The broker answers a second SUBSCRIBE frame with the id of an existing subscription with an ERROR frame, and an ERROR
 * frame ends the session, so the client loses all of its subscriptions and has to connect again. A client that repeats a subscription, for example because two of its
 * views ask for the same destination and it uses the destination as the id, wants to receive the messages of that destination, which it already does. Ignoring the
 * repeated frame gives it exactly that and keeps its session.
 * <p>
 * A frame that reuses an id for another destination is not a repetition. It is passed on, and the broker rejects it as before.
 * <p>
 * The subscriptions are remembered in the attributes of the websocket session, so they are gone with the session and nothing has to be cleaned up. The interceptor must
 * be registered behind the one that authorizes subscriptions, so that it only remembers subscriptions that were allowed.
 */
public class RepeatedSubscriptionInterceptor implements ChannelInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RepeatedSubscriptionInterceptor.class);

    /** The session attribute that holds the destinations of the subscriptions of a session by their id. */
    static final String SUBSCRIPTIONS_ATTRIBUTE = RepeatedSubscriptionInterceptor.class.getName() + ".subscriptions";

    @Override
    public Message<?> preSend(@NonNull Message<?> message, @NonNull MessageChannel channel) {
        MessageHeaders headers = message.getHeaders();
        SimpMessageType type = SimpMessageHeaderAccessor.getMessageType(headers);
        if (type != SimpMessageType.SUBSCRIBE && type != SimpMessageType.UNSUBSCRIBE) {
            return message;
        }
        String subscriptionId = SimpMessageHeaderAccessor.getSubscriptionId(headers);
        Map<String, Object> sessionAttributes = SimpMessageHeaderAccessor.getSessionAttributes(headers);
        if (subscriptionId == null || sessionAttributes == null) {
            return message;
        }
        Map<String, String> destinationsById = subscriptionsOf(sessionAttributes);
        if (type == SimpMessageType.UNSUBSCRIBE) {
            destinationsById.remove(subscriptionId);
            return message;
        }
        String destination = SimpMessageHeaderAccessor.getDestination(headers);
        if (destination == null) {
            return message;
        }
        String existingDestination = destinationsById.putIfAbsent(subscriptionId, destination);
        if (destination.equals(existingDestination)) {
            log.debug("Ignored a repeated subscription to {} in session {}", destination, SimpMessageHeaderAccessor.getSessionId(headers));
            // Returning null drops the SUBSCRIBE frame.
            return null;
        }
        return message;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> subscriptionsOf(Map<String, Object> sessionAttributes) {
        return (Map<String, String>) sessionAttributes.computeIfAbsent(SUBSCRIPTIONS_ATTRIBUTE, _ -> new ConcurrentHashMap<String, String>());
    }
}

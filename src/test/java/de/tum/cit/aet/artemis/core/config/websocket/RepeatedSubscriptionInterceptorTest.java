package de.tum.cit.aet.artemis.core.config.websocket;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

class RepeatedSubscriptionInterceptorTest {

    private static final String DESTINATION = "/topic/communication/courses/1";

    private final RepeatedSubscriptionInterceptor interceptor = new RepeatedSubscriptionInterceptor();

    private final MessageChannel channel = mock(MessageChannel.class);

    /** The attributes of a websocket session, which every frame of the session carries. */
    private final Map<String, Object> session = new ConcurrentHashMap<>();

    private static Message<byte[]> frame(StompCommand command, String subscriptionId, String destination, Map<String, Object> sessionAttributes) {
        StompHeaderAccessor headers = StompHeaderAccessor.create(command);
        headers.setSessionId("session");
        headers.setSessionAttributes(sessionAttributes);
        if (subscriptionId != null) {
            headers.setSubscriptionId(subscriptionId);
        }
        if (destination != null) {
            headers.setDestination(destination);
        }
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }

    private boolean passes(Message<byte[]> frame) {
        Message<?> result = interceptor.preSend(frame, channel);
        if (result != null) {
            assertThat(result).isSameAs(frame);
        }
        return result != null;
    }

    @Test
    void dropsASubscriptionThatTheSessionRepeats() {
        assertThat(passes(frame(StompCommand.SUBSCRIBE, DESTINATION, DESTINATION, session))).isTrue();

        assertThat(passes(frame(StompCommand.SUBSCRIBE, DESTINATION, DESTINATION, session))).isFalse();
        assertThat(passes(frame(StompCommand.SUBSCRIBE, DESTINATION, DESTINATION, session))).isFalse();
    }

    @Test
    void passesTheSameSubscriptionOfAnotherSession() {
        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-0", DESTINATION, session))).isTrue();

        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-0", DESTINATION, new ConcurrentHashMap<>()))).isTrue();
    }

    @Test
    void passesSubscriptionsWithDifferentIdsToTheSameDestination() {
        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-0", DESTINATION, session))).isTrue();

        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-1", DESTINATION, session))).isTrue();
    }

    @Test
    void passesASubscriptionAgainAfterItWasEnded() {
        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-0", DESTINATION, session))).isTrue();
        assertThat(passes(frame(StompCommand.UNSUBSCRIBE, "sub-0", null, session))).isTrue();

        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-0", DESTINATION, session))).isTrue();
        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-0", DESTINATION, session))).isFalse();
    }

    @Test
    void leavesAnIdThatIsReusedForAnotherDestinationToTheBroker() {
        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-0", DESTINATION, session))).isTrue();

        // not a repetition: the broker rejects it, and the subscription that exists stays the one that is remembered
        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-0", "/topic/communication/courses/2", session))).isTrue();
        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-0", DESTINATION, session))).isFalse();
    }

    @Test
    void passesFramesThatAreNoSubscriptionAndFramesItCannotTellApart() {
        assertThat(passes(frame(StompCommand.SEND, null, "/app/exercises/1/synchronization", session))).isTrue();
        assertThat(passes(frame(StompCommand.SEND, null, "/app/exercises/1/synchronization", session))).isTrue();
        // without an id
        assertThat(passes(frame(StompCommand.SUBSCRIBE, null, DESTINATION, session))).isTrue();
        assertThat(passes(frame(StompCommand.SUBSCRIBE, null, DESTINATION, session))).isTrue();
        // without a destination
        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-0", null, session))).isTrue();
        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-0", null, session))).isTrue();
        // without the attributes of a session
        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-1", DESTINATION, null))).isTrue();
        assertThat(passes(frame(StompCommand.SUBSCRIBE, "sub-1", DESTINATION, null))).isTrue();
    }
}

package de.tum.cit.aet.artemis.core.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.topic.DistributedTopic;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;

/** Two instances that share one provider behave like two nodes. */
class WebsocketConnectionServiceTest {

    private static final String USER_SESSION = "session";

    private WebsocketConnectionService thisNode;

    private WebsocketConnectionService otherNode;

    private final WebSocketSession connection = mock(WebSocketSession.class);

    private final WebSocketSession secondConnection = mock(WebSocketSession.class);

    @BeforeEach
    void setUp() {
        var provider = new LocalDataProviderService();
        thisNode = new WebsocketConnectionService(provider);
        thisNode.subscribe();
        otherNode = new WebsocketConnectionService(provider);
        otherNode.subscribe();
    }

    @Test
    void closesTheConnectionsOfTheSessionOnAllNodes() throws IOException {
        WebSocketSession connectionOfOtherSession = mock(WebSocketSession.class);
        thisNode.add(USER_SESSION, connection);
        otherNode.add(USER_SESSION, secondConnection);
        otherNode.add("other session", connectionOfOtherSession);

        thisNode.closeConnections(new UserSessionsEndedEvent(Set.of(USER_SESSION)));

        verify(connection).close(CloseStatus.POLICY_VIOLATION);
        verify(secondConnection).close(CloseStatus.POLICY_VIOLATION);
        verify(connectionOfOtherSession, never()).close(any());
    }

    @Test
    void oneConnectionThatCannotBeClosedDoesNotKeepTheOthersOpen() throws IOException {
        doThrow(new IOException("broken pipe")).when(connection).close(any());
        doThrow(new IllegalStateException("already closed")).when(secondConnection).close(any());
        WebSocketSession thirdConnection = mock(WebSocketSession.class);
        thisNode.add(USER_SESSION, connection);
        thisNode.add(USER_SESSION, secondConnection);
        thisNode.add(USER_SESSION, thirdConnection);

        thisNode.closeConnections(new UserSessionsEndedEvent(Set.of(USER_SESSION)));

        verify(thirdConnection).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void aConnectionThatWasClosedIsForgotten() throws IOException {
        thisNode.add(USER_SESSION, connection);
        thisNode.add(USER_SESSION, secondConnection);
        thisNode.remove(USER_SESSION, connection);

        thisNode.closeConnections(new UserSessionsEndedEvent(Set.of(USER_SESSION)));

        verify(connection, never()).close(any());
        verify(secondConnection).close(CloseStatus.POLICY_VIOLATION);
    }

    @Test
    void endingASessionSucceedsWhenTheOtherNodesCannotBeReached() throws IOException {
        DistributedTopic<Object> brokenTopic = mock();
        doThrow(new IllegalStateException("not connected")).when(brokenTopic).publish(any());
        DistributedDataProvider provider = mock(DistributedDataProvider.class);
        when(provider.getTopic(any())).thenReturn(brokenTopic);
        var service = new WebsocketConnectionService(provider);
        service.subscribe();
        service.add(USER_SESSION, connection);

        assertThatCode(() -> service.closeConnections(new UserSessionsEndedEvent(Set.of(USER_SESSION)))).doesNotThrowAnyException();

        verify(connection).close(CloseStatus.POLICY_VIOLATION);
    }
}

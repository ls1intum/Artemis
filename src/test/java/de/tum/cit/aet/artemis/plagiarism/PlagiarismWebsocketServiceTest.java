package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.communication.service.WebsocketMessagingService;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCheckState;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismWebsocketService;

/**
 * The client subscribes to the topics of a running plagiarism check and reads its state and progress messages from the payload.
 */
class PlagiarismWebsocketServiceTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private WebsocketMessagingService websocketMessagingService;

    private PlagiarismWebsocketService service;

    @BeforeEach
    void setUp() {
        websocketMessagingService = mock(WebsocketMessagingService.class);
        service = new PlagiarismWebsocketService(websocketMessagingService, jsonMapper);
    }

    @Test
    void topicsArePerExerciseAndPerExerciseType() {
        assertThat(service.getTextExercisePlagiarismCheckTopic(5L).value()).isEqualTo("/topic/text-exercises/5/plagiarism-check");
        assertThat(service.getProgrammingExercisePlagiarismCheckTopic(5L).value()).isEqualTo("/topic/programming-exercises/5/plagiarism-check");
    }

    @Test
    void notifiesTheStateAndTheMessagesAsOneText() {
        var topic = service.getTextExercisePlagiarismCheckTopic(5L);

        service.notifyInstructorAboutPlagiarismState(topic, PlagiarismCheckState.RUNNING, List.of("Getting submission: 1/2", "Getting submission: 2/2"));

        var payload = ArgumentCaptor.forClass(Object.class);
        verify(websocketMessagingService).sendMessage(eq(topic), payload.capture());
        Map<String, String> message = jsonMapper.readValue((String) payload.getValue(), new TypeReference<>() {
        });
        assertThat(message).containsExactlyInAnyOrderEntriesOf(Map.of("state", "RUNNING", "messages", "Getting submission: 1/2\nGetting submission: 2/2"));
    }

    @Test
    void notifiesACompletedCheckWithoutMessages() {
        var topic = service.getProgrammingExercisePlagiarismCheckTopic(5L);

        service.notifyInstructorAboutPlagiarismState(topic, PlagiarismCheckState.COMPLETED, List.of());

        var payload = ArgumentCaptor.forClass(Object.class);
        verify(websocketMessagingService).sendMessage(eq(topic), payload.capture());
        Map<String, String> message = jsonMapper.readValue((String) payload.getValue(), new TypeReference<>() {
        });
        assertThat(message).containsExactlyInAnyOrderEntriesOf(Map.of("state", "COMPLETED", "messages", ""));
    }
}

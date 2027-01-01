package de.tum.cit.aet.artemis.iris.service.pyris;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.anything;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.URI;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;

/**
 * Unit tests for {@link PyrisRestartWatchScheduler}: only the scheduled poll passes on the boot id of Pyris, and it always asks Pyris for the current one.
 */
class PyrisRestartWatchSchedulerTest {

    private MockRestServiceServer pyris;

    private PyrisHealthIndicator healthIndicator;

    private PyrisRestartWatchService restartWatchService;

    private PyrisRestartWatchScheduler scheduler;

    @BeforeEach
    void setUp() {
        RestClient.Builder restClient = RestClient.builder();
        pyris = MockRestServiceServer.bindTo(restClient).build();
        healthIndicator = new PyrisHealthIndicator(restClient.build(), JsonObjectMapper.get(), URI.create("http://localhost:8000"), "http://localhost:8080");
        restartWatchService = mock(PyrisRestartWatchService.class);
        scheduler = new PyrisRestartWatchScheduler(healthIndicator, restartWatchService);
    }

    @Test
    void shouldPassOnTheCurrentBootIdOnEveryPoll() {
        respondWithBootId("boot-1");
        respondWithBootId("boot-2");

        scheduler.pollPyrisHealth();
        scheduler.pollPyrisHealth();

        verify(restartWatchService).observeBootId("boot-1");
        verify(restartWatchService).observeBootId("boot-2");
        verifyNoMoreInteractions(restartWatchService);
    }

    @Test
    void shouldPassOnNoBootIdAfterAFailedRequest() {
        respondWithBootId("boot-1");
        pyris.expect(anything()).andRespond(withServerError());

        healthIndicator.health();
        scheduler.pollPyrisHealth();

        verify(restartWatchService).observeBootId(null);
        verifyNoMoreInteractions(restartWatchService);
    }

    @Test
    void shouldNotReactToTheBootIdInAHealthCheck() {
        respondWithBootId("boot-1");

        healthIndicator.health();

        verifyNoInteractions(restartWatchService);
    }

    private void respondWithBootId(String bootId) {
        pyris.expect(anything()).andRespond(withSuccess("{\"isHealthy\": true, \"modules\": {}, \"bootId\": \"" + bootId + "\"}", MediaType.APPLICATION_JSON));
    }
}

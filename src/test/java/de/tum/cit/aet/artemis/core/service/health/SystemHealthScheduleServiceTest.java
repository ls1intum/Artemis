package de.tum.cit.aet.artemis.core.service.health;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.Test;

class SystemHealthScheduleServiceTest {

    private final SystemHealthService healthService = mock(SystemHealthService.class);

    @Test
    void recordsOneSampleEveryTimeItRuns() {
        new SystemHealthScheduleService(healthService, true).sample();

        verify(healthService).recordSample();
    }

    @Test
    void recordsNothingWhenTheSamplingIsSwitchedOff() {
        new SystemHealthScheduleService(healthService, false).sample();

        verifyNoInteractions(healthService);
    }

    @Test
    void aFailedSampleDoesNotStopTheSchedule() {
        doThrow(new IllegalStateException("distributed data are not reachable")).when(healthService).recordSample();

        assertThatCode(() -> new SystemHealthScheduleService(healthService, true).sample()).doesNotThrowAnyException();
    }
}

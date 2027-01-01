package de.tum.cit.aet.artemis.localvc.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.scheduling.support.SimpleTriggerContext;

class RepositoryArchiveScheduleServiceTest {

    @Test
    void schedulesAtTwoInTheSchedulerZoneUnlessOverridden() {
        var environment = new MockEnvironment();
        assertThat(nextRun(environment)).isEqualTo(Instant.parse("2026-07-01T00:00:00Z"));

        environment.setProperty("artemis.version-control.repository-archive.zone", "UTC");
        assertThat(nextRun(environment)).isEqualTo(Instant.parse("2026-07-01T02:00:00Z"));
    }

    private static Instant nextRun(MockEnvironment environment) {
        var clock = Clock.fixed(Instant.parse("2026-06-30T22:00:00Z"), ZoneId.of("Europe/Berlin"));
        var registrar = new ScheduledTaskRegistrar();
        var service = new DefaultListableBeanFactory().getBeanProvider(RepositoryArchiveScheduleService.class);
        RepositoryArchiveScheduleService.repositoryArchiveSchedule(environment, service).configureTasks(registrar);
        return registrar.getCronTaskList().getFirst().getTrigger().nextExecution(new SimpleTriggerContext(clock));
    }
}

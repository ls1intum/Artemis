package de.tum.cit.aet.artemis.core.service.connectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.contributor.Health;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import de.tum.cit.aet.artemis.core.DeferredEagerBeanInitializationCompletedEvent;

class PlantUmlDevelopmentHintTest {

    private final PlantUmlHealthIndicator indicator = mock(PlantUmlHealthIndicator.class);

    private final PlantUmlDevelopmentHint hint = new PlantUmlDevelopmentHint(indicator, "http://localhost:8079");

    private final Logger logger = (Logger) LoggerFactory.getLogger(PlantUmlDevelopmentHint.class);

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void captureLog() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void releaseLog() {
        logger.detachAppender(appender);
    }

    @Test
    void saysHowToStartTheRendererWhenItIsNotReachable() {
        when(indicator.health()).thenReturn(Health.down().build());

        hint.warnWhenTheRendererIsNotRunning(new DeferredEagerBeanInitializationCompletedEvent());

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage()).contains("http://localhost:8079")
                    .contains("docker compose --env-file .env -f deployment/docker/plantuml-local.yml up -d --build --wait");
        });
    }

    @Test
    void staysSilentWhenTheRendererAnswers() {
        when(indicator.health()).thenReturn(Health.up().build());

        hint.warnWhenTheRendererIsNotRunning(new DeferredEagerBeanInitializationCompletedEvent());

        assertThat(appender.list).isEmpty();
    }
}

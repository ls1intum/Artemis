package de.tum.cit.aet.artemis.core.service.connectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.context.event.EventListener;

import de.tum.cit.aet.artemis.core.DeferredEagerBeanInitializationCompletedEvent;

/**
 * Tells a developer at startup how to start the diagram renderer when it is not reachable. Without it, the first diagram that a page asks for fails with a bare server error,
 * and the cause is only visible in the stack trace. It is only created in a development run, where the renderer is a container that is easy to forget.
 */
public class PlantUmlDevelopmentHint {

    private static final Logger log = LoggerFactory.getLogger(PlantUmlDevelopmentHint.class);

    private final PlantUmlHealthIndicator indicator;

    private final String url;

    public PlantUmlDevelopmentHint(PlantUmlHealthIndicator indicator, String url) {
        this.indicator = indicator;
        this.url = url;
    }

    /**
     * Probes the renderer once after the lazy beans are initialized, because an {@code ApplicationReadyEvent} listener on a lazy bean would never fire.
     *
     * @param event the event that signals the completed initialization
     */
    @EventListener(DeferredEagerBeanInitializationCompletedEvent.class)
    public void warnWhenTheRendererIsNotRunning(DeferredEagerBeanInitializationCompletedEvent event) {
        Health health = indicator.health();
        if (!Status.UP.equals(health.getStatus())) {
            log.warn(
                    "The PlantUML renderer is not reachable at {}, so diagrams fail. Start it with: docker compose --env-file .env -f deployment/docker/plantuml-local.yml up -d --build --wait "
                            + "(see the developer setup guide, step 'Companion services')",
                    url);
        }
    }
}

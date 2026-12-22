package de.tum.cit.aet.artemis.core.config;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_DEVELOPMENT;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import de.tum.cit.aet.artemis.core.service.PlantUmlClientService;
import de.tum.cit.aet.artemis.core.service.connectors.PlantUmlDevelopmentHint;
import de.tum.cit.aet.artemis.core.service.connectors.PlantUmlHealthIndicator;

@Lazy
@Configuration(proxyBeanMethods = false)
@Conditional(CoreOrHyperionWorkerEnabled.class)
public class PlantUmlConfiguration {

    /**
     * Builds the client used by both the core server and the generation worker. The read timeout includes the renderer’s eight-second execution budget.
     *
     * @param builder     the application’s configured HTTP client builder
     * @param environment configuration containing the base URL of the PlantUML service
     * @return the renderer HTTP client
     */
    @Bean
    public static RestClient plantUmlRestClient(RestClient.Builder builder, Environment environment) {
        return builder.requestFactory(requestFactory(Duration.ofSeconds(2), Duration.ofSeconds(10))).baseUrl(environment.getRequiredProperty("artemis.plantuml.url")).build();
    }

    /**
     * Uses the same base URL and HTTP client configuration as rendering, with short timeouts for management requests and metrics scrapes.
     *
     * @param client      the configured renderer client
     * @param environment configuration containing the base URL of the PlantUML service, which the health check reports
     * @return the core node's renderer health indicator
     */
    @Bean
    @Profile(PROFILE_CORE)
    public static PlantUmlHealthIndicator plantumlHealthIndicator(@Qualifier("plantUmlRestClient") RestClient client, Environment environment) {
        var probe = client.mutate().requestFactory(requestFactory(Duration.ofSeconds(1), Duration.ofSeconds(1))).build();
        return new PlantUmlHealthIndicator(new PlantUmlClientService(probe), environment.getRequiredProperty("artemis.plantuml.url"));
    }

    /**
     * Warns a developer at startup when the renderer container is not running.
     *
     * @param indicator   the health check of the renderer
     * @param environment configuration containing the base URL of the PlantUML service
     * @return the listener that logs the hint
     */
    @Bean
    @Profile(PROFILE_CORE + " & " + SPRING_PROFILE_DEVELOPMENT)
    public static PlantUmlDevelopmentHint plantUmlDevelopmentHint(PlantUmlHealthIndicator indicator, Environment environment) {
        return new PlantUmlDevelopmentHint(indicator, environment.getRequiredProperty("artemis.plantuml.url"));
    }

    private static SimpleClientHttpRequestFactory requestFactory(Duration connectTimeout, Duration readTimeout) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}

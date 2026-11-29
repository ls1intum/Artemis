package de.tum.cit.aet.artemis.core.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Lazy
@Configuration
@Conditional(CoreOrHyperionWorkerEnabled.class)
public class PlantUmlConfiguration {

    /**
     * Builds the client used by both the core server and the generation worker. The read timeout includes the renderer’s eight-second execution budget.
     *
     * @param builder the application’s configured HTTP client builder
     * @param url     base URL of the PlantUML service
     * @return the renderer HTTP client
     */
    @Bean
    public RestClient plantUmlRestClient(RestClient.Builder builder, @Value("${artemis.plantuml.url}") String url) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(10));
        return builder.requestFactory(factory).baseUrl(url).build();
    }
}

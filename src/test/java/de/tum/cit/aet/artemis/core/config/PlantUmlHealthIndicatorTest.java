package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.health.autoconfigure.registry.HealthContributorRegistryAutoConfiguration;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

import com.sun.net.httpserver.HttpServer;

import de.tum.cit.aet.artemis.core.service.connectors.ConnectorHealth;
import de.tum.cit.aet.artemis.core.service.connectors.HealthDetails;

class PlantUmlHealthIndicatorTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(HealthContributorRegistryAutoConfiguration.class))
            .withUserConfiguration(PlantUmlConfiguration.class).withBean(RestClient.Builder.class, RestClient::builder);

    private HttpServer renderer;

    private final AtomicInteger requests = new AtomicInteger();

    private final AtomicReference<String> requestBody = new AtomicReference<>();

    @BeforeEach
    void startRenderer() throws IOException {
        renderer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        renderer.start();
    }

    @AfterEach
    void stopRenderer() {
        renderer.stop(0);
    }

    private void respond(int status, String json) {
        renderer.createContext("/internal/plantuml/validate", exchange -> {
            try (exchange) {
                if (!"POST".equals(exchange.getRequestMethod())) {
                    exchange.sendResponseHeaders(405, -1);
                    return;
                }
                requests.incrementAndGet();
                requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
    }

    private String rendererUrl() {
        return "http://127.0.0.1:" + renderer.getAddress().getPort() + "/internal/plantuml";
    }

    private ApplicationContextRunner core() {
        return context.withPropertyValues("spring.profiles.active=core", "artemis.plantuml.url=" + rendererUrl());
    }

    @Test
    void validatesAFixedDiagramThroughTheConfiguredBasePath() {
        respond(200, "{\"valid\":true}");
        core().run(beans -> {
            var contributor = beans.getBean(HealthContributorRegistry.class).getContributor("plantuml");
            assertThat(contributor).isInstanceOfSatisfying(HealthIndicator.class, indicator -> {
                var health = indicator.health();
                assertThat(health.getStatus()).isEqualTo(Status.UP);
                assertThat(health.getDetails()).containsEntry(HealthDetails.URL, rendererUrl());
            });
            assertThat(requestBody.get()).contains("@startuml", "@enduml");
            assertThat(requests.get()).isOne();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "{\"valid\":false}", "{}", "invalid JSON" })
    void degradesOnAnInvalidOrMissingVerdict(String response) {
        respond(200, response);
        core().run(beans -> {
            var health = beans.getBean("plantumlHealthIndicator", HealthIndicator.class).health();
            assertThat(health.getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
            assertThat(health.getDetails()).containsEntry(HealthDetails.URL, rendererUrl());
            assertThat(requests.get()).isOne();
        });
    }

    @ParameterizedTest
    @ValueSource(ints = { 403, 503 })
    void reportsFailedRequestsWithoutRetrying(int status) {
        respond(status, "{}");
        core().run(beans -> {
            var health = beans.getBean("plantumlHealthIndicator", HealthIndicator.class).health();
            assertThat(health.getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
            assertThat(health.getDetails()).containsEntry(HealthDetails.URL, rendererUrl());
            assertThat(requests.get()).isOne();
        });
    }

    @Test
    void degradesWhenTheRendererDoesNotRespond() {
        var release = new CountDownLatch(1);
        renderer.createContext("/internal/plantuml/validate", exchange -> {
            try (exchange) {
                requests.incrementAndGet();
                if (!release.await(6, TimeUnit.SECONDS)) {
                    byte[] reply = "{\"valid\":true}".getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, reply.length);
                    exchange.getResponseBody().write(reply);
                }
            }
            catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            core().run(beans -> {
                assertThat(beans.getBean("plantumlHealthIndicator", HealthIndicator.class).health().getStatus()).isEqualTo(ConnectorHealth.DEGRADED);
                assertThat(requests.get()).isOne();
            });
        }
        finally {
            release.countDown();
        }
    }

    @Test
    void workerHasTheRendererClientAndNoCoreHealthProbe() {
        context.withPropertyValues("spring.profiles.active=aiworker", "artemis.aiworker.workload=hyperion-generation", "artemis.plantuml.url=http://localhost")
                .run(beans -> assertThat(beans).hasBean("plantUmlRestClient").doesNotHaveBean("plantumlHealthIndicator"));
    }
}

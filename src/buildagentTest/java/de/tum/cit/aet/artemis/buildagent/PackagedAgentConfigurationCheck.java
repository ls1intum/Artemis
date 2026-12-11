package de.tum.cit.aet.artemis.buildagent;

import java.util.List;
import java.util.Map;

import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/** Loads Spring profile defaults directly from the packaged build agent, without contacting cluster services. */
public final class PackagedAgentConfigurationCheck {

    private PackagedAgentConfigurationCheck() {
    }

    public static void main(String[] args) {
        for (String file : List.of("gradlew", "gradle/wrapper/gradle-wrapper.properties", "gradle/wrapper/gradle-wrapper.jar")) {
            if (!new ClassPathResource("templates/java/test/gradle/projectTemplate/" + file).exists()) {
                throw new IllegalStateException("Missing packaged grading wrapper file: " + file);
            }
        }
        checkProfileDefaults(new String[] { "prod", "buildagent" }, Map.of("spring.data.redis.client-name", "artemis-artemis-build-agent-1",
                "artemis.continuous-integration.build-runner", "docker", "spring.threads.virtual.enabled", "true", "spring.task.scheduling.pool.size", "2"));
        checkProfileDefaults(new String[] { "prod", "buildagent", "k8s" }, Map.of("spring.data.redis.client-name", "artemis-artemis-build-agent-1",
                "artemis.continuous-integration.build-runner", "kubernetes", "artemis.continuous-integration.kubernetes.workload-service-account", "artemis-localci-workload"));
    }

    private static void checkProfileDefaults(String[] profiles, Map<String, String> expected) {
        var environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        environment.setActiveProfiles(profiles);
        ConfigDataEnvironmentPostProcessor.applyTo(environment);
        expected.forEach((key, value) -> {
            String actual = environment.getProperty(key);
            if (!value.equals(actual)) {
                throw new IllegalStateException(String.join(",", profiles) + ": expected " + key + "=" + value + ", got " + actual);
            }
        });
    }
}

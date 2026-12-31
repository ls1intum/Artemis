package de.tum.cit.aet.artemis.aiworker;

import java.io.IOException;
import java.nio.file.Path;

import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.StandardEnvironment;

import de.tum.cit.aet.artemis.core.service.PlantUmlClientService;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.GenerationResources;

/** Runs inside Spring Boot's nested archive classloader, with no checkout on its classpath. */
public final class PackagedGenerationResourcesCheck {

    private PackagedGenerationResourcesCheck() {
    }

    public static void main(String[] args) throws IOException {
        verifyGenerationRenderer();
        var resources = new GenerationResources();
        for (var path : new String[] { "prompts/hyperion/critic/specification_review_system.st", "templates/java/gradle_gradle/readme", "templates/phases/java/plain_gradle.yaml",
                "templates/phases/java/plain_maven.yaml", "templates/hyperion/structural/GenericTypeTest.java", "templates/hyperion/java/feedback/feedback.gradle",
                "templates/hyperion/java/feedback/feedback.sh", "templates/hyperion/java/feedback/JavaFeedback.java" }) {
            if (resources.getResource(Path.of(path)).getContentAsByteArray().length == 0) {
                throw new IllegalStateException("Empty generation resource " + path);
            }
        }
        requireFixture(resources, "templates/hyperion/readiness/java", "ScoreCalculatorTest.java");
        requireFixture(resources, "templates/hyperion/style", "solution.md");
        requireFixture(resources, "templates/java/exercise", "BubbleSort.java");
        requireFixture(resources, "templates/java/test/testFiles/structural", "test.json");
    }

    private static void verifyGenerationRenderer() {
        try (var context = new AnnotationConfigApplicationContext()) {
            var environment = context.getEnvironment();
            // Exercise the defaults shipped in the WAR even on a host configured for another workload.
            environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
            environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
            environment.setActiveProfiles("aiworker");
            ConfigDataEnvironmentPostProcessor.applyTo(environment);
            // Instantiate only the renderer. The supervisor connects to Redis and Docker when it starts.
            context.addBeanFactoryPostProcessor(factory -> {
                for (String name : factory.getBeanDefinitionNames()) {
                    factory.getBeanDefinition(name).setLazyInit(true);
                }
            });
            context.register(AiWorkerApplication.class);
            context.refresh();
            context.getBean(PlantUmlClientService.class);
            if (context.containsBean("plantumlHealthIndicator")) {
                throw new IllegalStateException("The standalone worker must not register the core renderer health check");
            }
        }
    }

    private static void requireFixture(GenerationResources resources, String directory, String filename) throws IOException {
        for (var fixture : resources.getFileResources(Path.of(directory))) {
            if (filename.equals(fixture.getFilename()) && fixture.getContentAsByteArray().length > 0) {
                return;
            }
        }
        throw new IllegalStateException("The worker could not discover " + filename + " in " + directory);
    }
}

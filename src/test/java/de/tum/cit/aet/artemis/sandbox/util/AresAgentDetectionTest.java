package de.tum.cit.aet.artemis.sandbox.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;

class AresAgentDetectionTest {

    private static final String GRADLE = "test/gradle/projectTemplate/build.gradle";

    private static final String MAVEN = "test/maven/projectTemplate/pom.xml";

    private static final String GRADLE_AGENT = "aresAgent \"de.tum.cit.ase:ares:${aresVersion}:agent\"";

    private static String template(String path) throws IOException {
        return Files.readString(Path.of("src", "main", "resources", "templates", "java").resolve(path));
    }

    private static boolean attaches(String gradleBuild, String mavenPom) {
        return AresAgentDetection.attachesAresAgent(new BuildFiles(gradleBuild, mavenPom));
    }

    @Test
    void findsTheAgentOfTheGradleTemplateUnlessItIsRemovedOrCommentedOut() throws IOException {
        String build = template(GRADLE);
        assertThat(build).contains(GRADLE_AGENT);

        assertThat(attaches(build, null)).isTrue();
        assertThat(attaches(build.replace(GRADLE_AGENT, ""), null)).isFalse();
        assertThat(attaches(build.replace(GRADLE_AGENT, "// " + GRADLE_AGENT), null)).isFalse();
        assertThat(attaches(build.replace("-javaagent:", ""), null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { MAVEN, "maven_maven/test/projectTemplate/pom.xml" })
    void findsTheAgentOfTheMavenTemplatesUnlessItIsRemovedOrCommentedOut(String path) throws IOException {
        String pom = template(path);
        String argument = "\"-javaagent:${project.build.directory}/ares/ares-agent.jar\"";
        assertThat(pom).contains(argument);

        assertThat(attaches(null, pom)).isTrue();
        assertThat(attaches(null, pom.replace(argument, ""))).isFalse();
        assertThat(attaches(null, pom.replace(argument, "<!-- " + argument + " -->"))).isFalse();
    }

    @Test
    void anotherAgentIsNotTheAresAgent() {
        String build = "ext.aresVersion = '2.2.1'\ntestImplementation \"de.tum.cit.ase:ares:${aresVersion}\"\ntest { jvmArgs '-javaagent:jacoco.jar' }\n";

        assertThat(attaches(build, null)).isFalse();
    }

    @Test
    void readsTheBuildFileThatTheProjectTypeRuns() throws IOException {
        BuildFiles both = new BuildFiles(template(GRADLE).replace(GRADLE_AGENT, ""), template(MAVEN));

        assertThat(AresAgentDetection.attachesAresAgent(both.ranBy(ProjectType.GRADLE_GRADLE))).isFalse();
        assertThat(AresAgentDetection.attachesAresAgent(both.ranBy(ProjectType.MAVEN_MAVEN))).isTrue();
        assertThat(AresAgentDetection.attachesAresAgent(new BuildFiles(null, null))).isFalse();
    }
}

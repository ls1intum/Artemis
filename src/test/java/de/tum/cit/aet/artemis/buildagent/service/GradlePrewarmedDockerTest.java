package de.tum.cit.aet.artemis.buildagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.io.FileUtils;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.ExecInContainerPattern;

import com.github.dockerjava.api.model.HostConfig;

import de.tum.cit.aet.artemis.buildagent.BuildAgentConfiguration;
import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.DockerRunConfig;
import de.tum.cit.aet.artemis.buildagent.dto.RepositoryInfo;
import de.tum.cit.aet.artemis.buildagent.service.runner.DockerBuildJobRunner;
import de.tum.cit.aet.artemis.buildagent.service.runner.PreparedBuildJob;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.localci.exception.LocalCIException;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;

/** Runs offline against a locally installed Artemis Java grading image containing the distribution used by the exercise wrapper. */
@EnabledIfEnvironmentVariable(named = "ARTEMIS_GRADLE_PREWARM_TEST_IMAGE", matches = ".+")
class GradlePrewarmedDockerTest {

    @TempDir
    Path temp;

    @Test
    void onePreparedDaemonGradesOneJobAndTheNextJobBuildsCold() throws Exception {
        var docker = DockerClientFactory.instance().client();
        var configuration = mock(BuildAgentConfiguration.class);
        when(configuration.isDockerAvailable()).thenReturn(true);
        when(configuration.getDockerClient()).thenReturn(docker);
        when(configuration.getThreadPoolSize()).thenReturn(1);
        var host = HostConfig.newHostConfig().withNetworkMode("none").withCpuPeriod(100000L).withCpuQuota(200000L).withMemory(1024L * 1024 * 1024)
                .withMemorySwap(1024L * 1024 * 1024).withAutoRemove(true);
        when(configuration.hostConfig()).thenReturn(BuildAgentConfiguration.restrictPrivileges(host, false));
        when(configuration.applyStorageLimit(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var logs = mock(BuildLogsMap.class);
        var containers = new BuildJobContainerService(configuration, logs, new TempFileUtilService(temp));
        ReflectionTestUtils.setField(containers, "defaultBuildNetwork", "none");
        String prefix = "gradle-test-" + UUID.randomUUID() + "-";
        String image = System.getenv("ARTEMIS_GRADLE_PREWARM_TEST_IMAGE");
        var jobs = mock(BuildJobManagementService.class);
        var queue = mock(SharedQueueProcessingService.class);
        var pool = new GradleContainerPoolService(configuration, containers, () -> jobs, () -> queue, mock(), 1, image, prefix);
        var runner = new DockerBuildJobRunner(configuration, containers, mock(BuildAgentDockerService.class), logs, Optional.of(pool), prefix);
        var repositories = gradingRepositories();
        try {
            // Exercise the Docker filesystem guard without filling the machine.
            ReflectionTestUtils.setField(containers, "imageCleanupDiskSpaceThresholdMb", Integer.MAX_VALUE);
            assertThatThrownBy(() -> containers.prepareGradleContainer(prefix + "full", GradleWarmup.initial(image), containers::stopUnresponsiveContainer))
                    .isInstanceOf(LocalCIException.class).hasMessageContaining("disk space");
            await().atMost(Duration.ofSeconds(10)).until(() -> docker.listContainersCmd().withShowAll(true).withNameFilter(List.of(prefix)).exec().isEmpty());
            ReflectionTestUtils.setField(containers, "imageCleanupDiskSpaceThresholdMb", 1);
            pool.maintain(Instant.now());
            var spares = docker.listContainersCmd().withNameFilter(List.of(prefix)).exec();
            assertThat(spares).hasSize(1);
            String preparedId = spares.getFirst().getId();
            var processes = ExecInContainerPattern.execInContainer(docker, docker.inspectContainerCmd(preparedId).exec(), "jps", "-l");
            String daemon = processes.getStdout().lines().filter(line -> line.endsWith(" org.gradle.launcher.daemon.bootstrap.GradleDaemon")).findFirst().orElseThrow();
            String preparedPid = daemon.split(" ")[0];

            for (String id : List.of("warm", "cold")) {
                try (var result = runner.execute(job(id, image), repositories)) {
                    assertThat(result.exitCode()).isZero();
                    String claimedId = containers.getIDOfRunningContainer(prefix + id);
                    var archive = (TarArchiveInputStream) result.resultArchive();
                    assertThat(archive).isNotNull();
                    var entry = archive.getNextEntry();
                    while (entry != null && entry.isDirectory()) {
                        entry = archive.getNextEntry();
                    }
                    assertThat(entry).isNotNull();
                    assertThat(entry.getName()).endsWith("grade.txt");
                    String grade = new String(archive.readAllBytes(), StandardCharsets.UTF_8);
                    assertThat(grade).matches("passed in daemon [0-9]+");
                    if (id.equals("warm")) {
                        assertThat(claimedId).isEqualTo(preparedId);
                        assertThat(grade).isEqualTo("passed in daemon " + preparedPid);
                        verify(logs).appendBuildLogEntry(id, "Using a prewarmed Gradle container");
                    }
                    else {
                        assertThat(claimedId).isNotNull().isNotEqualTo(preparedId);
                        verify(logs, never()).appendBuildLogEntry(id, "Using a prewarmed Gradle container");
                    }
                }
                await().atMost(Duration.ofSeconds(10)).until(() -> docker.listContainersCmd().withShowAll(true).withNameFilter(List.of(prefix + id)).exec().isEmpty());
            }
        }
        finally {
            pool.shutdown();
            for (var remaining : docker.listContainersCmd().withShowAll(true).withNameFilter(List.of(prefix)).exec()) {
                docker.removeContainerCmd(remaining.getId()).withForce(true).withRemoveVolumes(true).exec();
            }
        }
    }

    private static BuildJobQueueItem job(String id, String image) {
        String script = GradleContainerPoolServiceTest.markedScript(System.getenv("ARTEMIS_GRADLE_PREWARM_TEST_WRAPPER") == null ? "standard" : "split");
        var build = new BuildConfig(script, image, null, null, null, null, ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE, false, false,
                List.of("/var/tmp/testing-dir/grade.txt"), 60, null, null, null, new DockerRunConfig(List.of(), "none", 0, 0, 0));
        var job = mock(BuildJobQueueItem.class);
        when(job.id()).thenReturn(id);
        when(job.buildConfig()).thenReturn(build);
        when(job.repositoryInfo()).thenReturn(new RepositoryInfo(null, null, null, null, null, null, new String[0], new String[0]));
        return job;
    }

    private PreparedBuildJob gradingRepositories() throws Exception {
        Path assignment = Files.createDirectory(temp.resolve("submission"));
        FileUtils.writeStringToFile(assignment.resolve("Answer.java").toFile(), "class Answer { static int answer() { return 42; } }", StandardCharsets.UTF_8);
        Path tests = Files.createDirectory(temp.resolve("tests"));
        for (String file : List.of("gradlew", "gradle/wrapper/gradle-wrapper.jar", "gradle/wrapper/gradle-wrapper.properties")) {
            Path target = tests.resolve(file);
            String directory = System.getenv("ARTEMIS_GRADLE_PREWARM_TEST_WRAPPER");
            byte[] content = directory == null ? new ClassPathResource("templates/java/test/gradle/projectTemplate/" + file).getContentAsByteArray()
                    : Files.readAllBytes(Path.of(directory, file));
            FileUtils.writeByteArrayToFile(target.toFile(), content);
        }
        FileUtils.writeStringToFile(tests.resolve("settings.gradle").toFile(), "rootProject.name = 'grading'", StandardCharsets.UTF_8);
        Files.createDirectory(tests.resolve("grader"));
        FileUtils.writeStringToFile(tests.resolve("grader/Grader.java").toFile(),
                "class Grader { public static void main(String[] args) { if (Answer.answer() != 42) throw new AssertionError(); } }", StandardCharsets.UTF_8);
        FileUtils.writeStringToFile(tests.resolve("build.gradle").toFile(), """
                plugins { id 'java' }
                sourceSets.main.java.srcDirs = ['assignment', 'grader']
                tasks.register('grade', JavaExec) {
                    classpath = sourceSets.main.runtimeClasspath
                    mainClass = 'Grader'
                    doLast { file('grade.txt').text = 'passed in daemon ' + ProcessHandle.current().pid() }
                }
                tasks.named('test') { dependsOn 'grade' }
                """, StandardCharsets.UTF_8);
        try (var git = Git.init().setDirectory(tests.toFile()).call()) {
            git.add().addFilepattern(".").call();
            GitService.commit(git).setMessage("Gradle grading fixture").setAuthor("Test", "test@example.org").setCommitter("Test", "test@example.org").call();
        }
        return new PreparedBuildJob(assignment, tests, null, List.of());
    }
}

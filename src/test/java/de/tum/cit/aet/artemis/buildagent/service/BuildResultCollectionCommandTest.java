package de.tum.cit.aet.artemis.buildagent.service;

import static de.tum.cit.aet.artemis.core.config.Constants.LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs the shell commands that decide which result files of a build are collected with the shell and {@code find} of the machine running the tests.
 */
class BuildResultCollectionCommandTest {

    @TempDir
    Path workingDirectory;

    @Test
    void resultFilesWrittenRightAfterTheMarkerAreKeptAndEarlierOnesRemoved() throws Exception {
        Path results = workingDirectory.resolve("results");
        File earlier = results.resolve("earlier.xml").toFile();
        File earlierNested = results.resolve("nested/earlier.xml").toFile();
        FileUtils.writeStringToFile(earlier, "<testsuite/>", StandardCharsets.UTF_8);
        FileUtils.writeStringToFile(earlierNested, "<testsuite/>", StandardCharsets.UTF_8);

        assertThat(run(BuildJobContainerService.buildStartMarkerCommand())).isZero();
        assertThat(workingDirectory.resolve(".build-start")).exists();
        assertThat(workingDirectory.resolve(".build-start.probe")).doesNotExist();

        // written immediately, as a build that finishes within the same clock tick as the marker would
        for (int i = 0; i < 50; i++) {
            FileUtils.writeStringToFile(results.resolve("written-" + i + ".xml").toFile(), "<testsuite/>", StandardCharsets.UTF_8);
        }
        assertThat(run(BuildJobContainerService.staleResultRemovalCommand(LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/results"))).isZero();

        assertThat(earlier).doesNotExist();
        assertThat(earlierNested).doesNotExist();
        assertThat(results.resolve("nested")).isDirectory();
        for (int i = 0; i < 50; i++) {
            assertThat(results.resolve("written-" + i + ".xml")).exists();
        }
    }

    @Test
    void nothingIsRemovedWithoutAMarker() throws Exception {
        File result = workingDirectory.resolve("results/result.xml").toFile();
        FileUtils.writeStringToFile(result, "<testsuite/>", StandardCharsets.UTF_8);

        assertThat(run(BuildJobContainerService.staleResultRemovalCommand(LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY + "/results"))).isZero();

        assertThat(result).exists();
    }

    /**
     * Runs the command with the container's working directory replaced by the temporary directory of the test.
     */
    private int run(String command) throws IOException, InterruptedException {
        String localCommand = command.replace(LOCAL_CI_DOCKER_CONTAINER_WORKING_DIRECTORY, workingDirectory.toString());
        Process process = new ProcessBuilder("sh", "-c", localCommand).redirectErrorStream(true).start();
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
        return process.exitValue();
    }
}

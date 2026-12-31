package de.tum.cit.aet.artemis.aiworker.service.sandbox;

import static de.tum.cit.aet.artemis.aiworker.service.sandbox.SandboxTestPolicy.sandboxPolicy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.parallel.ResourceLock;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.exception.NotFoundException;
import com.github.dockerjava.api.model.Capability;

import de.tum.cit.aet.artemis.aiworker.api.SandboxUnavailableException;
import de.tum.cit.aet.artemis.aiworker.config.DockerConfiguration;

/** Uses an operator/CI-selected immutable test image; no image pull or shared-server mutation inside tests. */
@EnabledIfEnvironmentVariable(named = "AI_WORKER_TEST_IMAGE", matches = "sha256:[a-f0-9]{64}")
@ResourceLock(SandboxTestPolicy.SANDBOX_RESOURCE)
class DockerSandboxIsolationTest {

    private DockerClient docker;

    private DockerSandboxService sandbox;

    @BeforeEach
    void setup() {
        docker = new DockerConfiguration().dockerClient();
        sandbox = sandbox("test-" + UUID.randomUUID());
    }

    @AfterEach
    void cleanup() throws IOException {
        sandbox.destroyActiveSessions();
        docker.close();
    }

    @Test
    void runsUnprivilegedWithoutNetworkOrHostMountsAndResetsAllWritableState() {
        String session = sandbox.createSession();
        var container = docker.inspectContainerCmd(session).exec();
        var host = container.getHostConfig();
        assertThat(container.getConfig().getUser()).isEqualTo("1000:1000");
        assertThat(host.getNetworkMode()).isEqualTo("none");
        assertThat(host.getReadonlyRootfs()).isTrue();
        assertThat(host.getCapDrop()).contains(Capability.ALL);
        assertThat(host.getSecurityOpts()).contains("no-new-privileges");
        assertThat(host.getBinds()).isNullOrEmpty();
        assertThat(host.getPidsLimit()).isEqualTo(32);
        assertThat(host.getMemory()).isEqualTo(host.getMemorySwap()).isEqualTo(128L * 1024 * 1024);
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", "printf data > /workspace/probe; printf data > /tmp/probe").isSuccess()).isTrue();
        sandbox.resetSession(session);
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", "test ! -e /workspace/probe && test ! -e /tmp/probe").isSuccess()).isTrue();
    }

    @Test
    void repeatedGradingBoundariesRemoveBackgroundProcessesWithoutRestartingTheContainer() {
        String session = sandbox.createSession();
        var original = docker.inspectContainerCmd(session).exec().getState();
        for (int i = 0; i < 2; i++) {
            var command = sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", """
                    set -eu
                    for root in /workspace /tmp /opt/aiworker /opt/aiworker-readiness-fixture /dev/shm; do
                        mkdir -p "$root/.old"
                        echo stale > "$root/.old/file"
                    done
                    (trap '' TERM; exec sleep 120) </dev/null >/dev/null 2>&1 &
                    echo $!
                    """);
            assertThat(command.isSuccess()).as(command.stderr()).isTrue();
            String pid = command.stdout().strip();
            assertThat(pid).matches("[0-9]+");
            // The independent grading gate must refuse a live background process, even if a controller reports that it finished.
            var beforeCleanup = sandbox.exec(session, Duration.ofSeconds(5), SandboxFileTransfer.resetCommand(Set.of("/workspace", "/tmp")));
            assertThat(beforeCleanup.exitCode()).as(beforeCleanup.stderr()).isEqualTo(1);
            sandbox.resetSession(session);
            var current = docker.inspectContainerCmd(session).exec().getState();
            assertThat(current.getStartedAt()).isEqualTo(original.getStartedAt());
            assertThat(current.getPidLong()).isEqualTo(original.getPidLong());
            assertThat(sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", """
                    for root in /workspace /tmp /opt/aiworker /opt/aiworker-readiness-fixture /dev/shm; do
                        test ! -e "$root/.old" || exit 1
                    done
                    test ! -d "/proc/$1"
                    """, "check", pid).isSuccess()).isTrue();
        }
    }

    @Test
    void aFailedCleanupRemovesTheSessionAndNeverReplacesIt() {
        String session = sandbox.createSession();
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", "mkdir /tmp/locked && touch /tmp/locked/file && chmod 000 /tmp/locked").isSuccess()).isTrue();
        assertThatExceptionOfType(SandboxUnavailableException.class).isThrownBy(() -> sandbox.resetSession(session));
        assertThatExceptionOfType(NotFoundException.class).isThrownBy(() -> docker.inspectContainerCmd(session).exec());
        assertThat(sandbox.removePreviousSessions()).isZero();
    }

    @Test
    void workspaceReplacementKeepsEmptyDirectoriesAndHandlesLargeBinaryFilesAcrossAttachments() throws IOException {
        String session = sandbox.createSession();
        var original = docker.inspectContainerCmd(session).exec().getState();
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "touch", "/workspace/.stale", "/tmp/keep").isSuccess()).isTrue();
        var bytes = new ByteArrayOutputStream();
        byte[] content = new byte[512 * 1024];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) i;
        }
        try (var tar = new TarArchiveOutputStream(bytes)) {
            tar.putArchiveEntry(new TarArchiveEntry("empty/"));
            tar.closeArchiveEntry();
            var file = new TarArchiveEntry("-file with spaces");
            file.setSize(content.length);
            tar.putArchiveEntry(file);
            tar.write(content);
            tar.closeArchiveEntry();
        }
        for (int i = 0; i < 3; i++) {
            sandbox.replaceWorkspace(session, new ByteArrayInputStream(bytes.toByteArray()));
            try (var archive = sandbox.copyOut(session, "/workspace/-file with spaces")) {
                assertThat(archive.getNextEntry().getName()).isEqualTo("-file with spaces");
                assertThat(archive.readAllBytes()).isEqualTo(content);
            }
        }
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", "test ! -e /workspace/.stale && test -d /workspace/empty && test -f /tmp/keep").isSuccess()).isTrue();
        assertThat(docker.inspectContainerCmd(session).exec().getState().getStartedAt()).isEqualTo(original.getStartedAt());
    }

    @Test
    void copyPreservesBinaryContentAndExecutableMode() throws IOException {
        String session = sandbox.createSession();
        ByteArrayOutputStream archive = new ByteArrayOutputStream();
        byte[] content = { 0, -1, 42 };
        try (var tar = new TarArchiveOutputStream(archive)) {
            TarArchiveEntry entry = new TarArchiveEntry("wrapper");
            entry.setSize(content.length);
            entry.setMode(0755);
            tar.putArchiveEntry(entry);
            tar.write(content);
            tar.closeArchiveEntry();
        }
        sandbox.copyIn(session, "/workspace", new ByteArrayInputStream(archive.toByteArray()));
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", "test -x /workspace/wrapper").isSuccess()).isTrue();
        try (var tar = sandbox.copyOut(session, "/workspace/wrapper")) {
            assertThat(tar.getNextEntry().getName()).isEqualTo("wrapper");
            assertThat(tar.readAllBytes()).containsExactly(content);
        }
    }

    @Test
    void missingReportDoesNotDestroyWorkspace() {
        String session = sandbox.createSession();
        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "sh", "-c", "printf retained > /workspace/probe").isSuccess()).isTrue();

        assertThatExceptionOfType(UncheckedIOException.class).isThrownBy(() -> sandbox.copyOut(session, "/workspace/missing-report"))
                .withMessageContaining("Could not archive files");

        assertThat(sandbox.exec(session, Duration.ofSeconds(5), "cat", "/workspace/probe").stdout()).isEqualTo("retained");
    }

    @Test
    void timeoutRemovesTheSessionRatherThanReplayingAnUncertainCommand() {
        String session = sandbox.createSession();
        var result = sandbox.exec(session, Duration.ofMillis(100), "sh", "-c", "sleep 30");
        assertThat(result.timedOut()).isTrue();
        assertThat(result.isSuccess()).isFalse();
        assertThatExceptionOfType(NotFoundException.class).isThrownBy(() -> docker.inspectContainerCmd(session).exec());
        sandbox.destroySession(session);
    }

    @Test
    void executionCleanupLeavesOtherSlotsRunning() {
        DockerSandboxService first = sandbox.forExecution(UUID.randomUUID());
        DockerSandboxService second = sandbox.forExecution(UUID.randomUUID());
        String firstSession = first.createSession();
        String secondSession = second.createSession();
        try {
            first.destroyActiveSessions();
            assertThatExceptionOfType(NotFoundException.class).isThrownBy(() -> docker.inspectContainerCmd(firstSession).exec());
            assertThat(second.exec(secondSession, Duration.ofSeconds(5), "true").isSuccess()).isTrue();
        }
        finally {
            second.destroyActiveSessions();
        }
    }

    @Test
    void startupCleanupDoesNotTouchAnotherWorker() {
        String own = sandbox.createSession();
        DockerSandboxService other = sandbox("other-" + UUID.randomUUID());
        String theirs = other.createSession();
        try {
            assertThat(sandbox.removePreviousSessions()).isEqualTo(1);
            assertThatExceptionOfType(NotFoundException.class).isThrownBy(() -> docker.inspectContainerCmd(own).exec());
            assertThat(other.exec(theirs, Duration.ofSeconds(5), "true").isSuccess()).isTrue();
        }
        finally {
            other.destroyActiveSessions();
        }
    }

    @Test
    void finalCleanupFindsAnUnregisteredContainerFromALostCreateResponse() {
        String id = "lost-" + UUID.randomUUID();
        DockerSandboxService creator = sandbox(id);
        String session = creator.createSession();
        try {
            // A distinct registry models CREATE succeeding at Docker while its response never reaches the supervisor.
            sandbox(id).destroyActiveSessions();
            assertThatExceptionOfType(NotFoundException.class).isThrownBy(() -> docker.inspectContainerCmd(session).exec());
        }
        finally {
            creator.destroyActiveSessions();
        }
    }

    private DockerSandboxService sandbox(String id) {
        return new DockerSandboxService(docker, sandboxPolicy(id, System.getenv("AI_WORKER_TEST_IMAGE"), "runc", 128 * 1024 * 1024, 100_000, 32));
    }
}

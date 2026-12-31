package de.tum.cit.aet.artemis.aiworker.service.sandbox;

import static de.tum.cit.aet.artemis.aiworker.service.sandbox.SandboxTestPolicy.sandboxPolicy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.AttachContainerCmd;
import com.github.dockerjava.api.command.CreateContainerCmd;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.command.ExecCreateCmd;
import com.github.dockerjava.api.command.ExecCreateCmdResponse;
import com.github.dockerjava.api.command.ExecStartCmd;
import com.github.dockerjava.api.command.InspectExecCmd;
import com.github.dockerjava.api.command.InspectExecResponse;
import com.github.dockerjava.api.command.InspectImageCmd;
import com.github.dockerjava.api.command.InspectImageResponse;
import com.github.dockerjava.api.command.RemoveContainerCmd;
import com.github.dockerjava.api.command.StartContainerCmd;
import com.github.dockerjava.api.model.Capability;
import com.github.dockerjava.api.model.ContainerConfig;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.StreamType;

import de.tum.cit.aet.artemis.aiworker.api.SandboxUnavailableException;
import de.tum.cit.aet.artemis.aiworker.dto.SandboxExecResultDTO;

class DockerSandboxTest {

    private static final String IMAGE_ID = "sha256:" + "a".repeat(64);

    private DockerClient dockerClient;

    private CreateContainerCmd createContainerCmd;

    private StartContainerCmd startContainerCmd;

    private InspectImageCmd inspectImageCmd;

    private InspectImageResponse inspectImageResponse;

    private final ArgumentCaptor<HostConfig> hostConfigCaptor = ArgumentCaptor.forClass(HostConfig.class);

    @BeforeEach
    void setUp() {
        dockerClient = mock(DockerClient.class);
        createContainerCmd = mock(CreateContainerCmd.class, org.mockito.Mockito.RETURNS_SELF);
        CreateContainerResponse response = new CreateContainerResponse();
        response.setId("container-1");
        startContainerCmd = mock(StartContainerCmd.class);
        inspectImageCmd = mock(InspectImageCmd.class);
        inspectImageResponse = org.mockito.Mockito.spy(new InspectImageResponse().withConfig(new ContainerConfig()));
        org.mockito.Mockito.doReturn(IMAGE_ID).when(inspectImageResponse).getId();

        when(dockerClient.inspectImageCmd(IMAGE_ID)).thenReturn(inspectImageCmd);
        when(inspectImageCmd.exec()).thenReturn(inspectImageResponse);
        when(dockerClient.createContainerCmd(anyString())).thenReturn(createContainerCmd);
        when(createContainerCmd.withName(anyString())).thenReturn(createContainerCmd);
        when(createContainerCmd.withHostConfig(any())).thenReturn(createContainerCmd);
        when(createContainerCmd.withEntrypoint()).thenReturn(createContainerCmd);
        when(createContainerCmd.withCmd(any(String[].class))).thenReturn(createContainerCmd);
        when(createContainerCmd.exec()).thenReturn(response);
        when(dockerClient.startContainerCmd("container-1")).thenReturn(startContainerCmd);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", " ", "\t\n" })
    void createSessionRejectsMissingImageIdBeforeCreatingContainer(String imageId) {
        org.mockito.Mockito.doReturn(imageId).when(inspectImageResponse).getId();
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));

        assertThatExceptionOfType(SandboxUnavailableException.class).isThrownBy(service::createSession).withMessage("Interactive sandbox image inspection returned no image ID");

        verify(inspectImageCmd).close();
        verify(dockerClient, never()).createContainerCmd(any());
        verify(dockerClient, never()).startContainerCmd(any());
    }

    @Test
    void createSession_enforcesNoNetworkAndSandboxHardening() {
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));

        service.createSession();

        verify(createContainerCmd).withHostConfig(hostConfigCaptor.capture());
        HostConfig hostConfig = hostConfigCaptor.getValue();
        assertThat(hostConfig.getNetworkMode()).isEqualTo("none");
        assertThat(hostConfig.getSecurityOpts()).containsExactly("no-new-privileges");
        assertThat(hostConfig.getCapDrop()).containsExactly(Capability.ALL);
        assertThat(hostConfig.getAutoRemove()).isFalse();
        assertThat(hostConfig.getTmpFs()).containsEntry("/workspace", "rw,exec,nosuid,nodev,uid=1000,gid=1000,mode=0700,size=512m");
        assertThat(hostConfig.getTmpFs()).containsEntry("/tmp", "rw,exec,nosuid,nodev,uid=1000,gid=1000,mode=0700,size=512m");
        assertThat(hostConfig.getTmpFs()).containsEntry("/opt/aiworker", "rw,exec,nosuid,nodev,uid=1000,gid=1000,mode=0700,size=256m");
        assertThat(hostConfig.getTmpFs()).containsEntry("/opt/aiworker-readiness-fixture", "rw,exec,nosuid,nodev,uid=1000,gid=1000,mode=0700,size=64m");
        assertThat(hostConfig.getReadonlyRootfs()).isTrue();
    }

    @Test
    void createSessionRunsAnInitProcessAsPidOneSoTheContainerStopsOnSignal() {
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));

        service.createSession();

        verify(createContainerCmd).withHostConfig(hostConfigCaptor.capture());
        assertThat(hostConfigCaptor.getValue().getInit()).isTrue();
    }

    @Test
    void createSessionBoundsImageDeclaredVolumesWithTmpfs() {
        inspectImageResponse.withConfig(new ContainerConfig().withVolumes(Map.of("/var/cache/compiler", Map.of())));
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));

        service.createSession();

        verify(createContainerCmd).withHostConfig(hostConfigCaptor.capture());
        assertThat(hostConfigCaptor.getValue().getTmpFs()).containsEntry("/var/cache/compiler", "rw,exec,nosuid,nodev,uid=1000,gid=1000,mode=0700,size=256m");
    }

    @Test
    void createSession_removesContainerWhenStartFails() {
        RemoveContainerCmd removeContainerCmd = mock(RemoveContainerCmd.class);
        when(dockerClient.removeContainerCmd("container-1")).thenReturn(removeContainerCmd);
        when(removeContainerCmd.withForce(true)).thenReturn(removeContainerCmd);
        doThrow(new RuntimeException("start failed")).when(startContainerCmd).exec();
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));

        assertThatExceptionOfType(RuntimeException.class).isThrownBy(() -> service.createSession()).withMessage("start failed");

        verify(removeContainerCmd).withForce(true);
        verify(removeContainerCmd).withRemoveVolumes(true);
        verify(removeContainerCmd).exec();
    }

    @Test
    void createSessionReportsSurvivingContainerWhenStartAndCleanupFail() {
        RemoveContainerCmd removeContainerCmd = mock(RemoveContainerCmd.class);
        when(dockerClient.removeContainerCmd("container-1")).thenReturn(removeContainerCmd);
        when(removeContainerCmd.withForce(true)).thenReturn(removeContainerCmd);
        RuntimeException startFailure = new RuntimeException("start response lost");
        RuntimeException cleanupFailure = new RuntimeException("cleanup failed");
        doThrow(startFailure).when(startContainerCmd).exec();
        doThrow(cleanupFailure).when(removeContainerCmd).exec();
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));

        assertThatExceptionOfType(DockerSandboxService.SessionCreationException.class).isThrownBy(() -> service.createSession()).satisfies(failure -> {
            assertThat(failure.containerId).isEqualTo("container-1");
            assertThat(failure.getCause()).isSameAs(startFailure);
            assertThat(failure.getCause().getSuppressed()).containsExactly(cleanupFailure);
        });
    }

    @Test
    void capturedOutput_keepsTheLatestOutputWhenTheLimitIsExceeded() {
        DockerSandboxService.BoundedOutput output = new DockerSandboxService.BoundedOutput();

        output.append("a".repeat(80_000).getBytes(StandardCharsets.UTF_8));
        output.append("b".repeat(80_000).getBytes(StandardCharsets.UTF_8));
        output.append("final compiler error".getBytes(StandardCharsets.UTF_8));

        assertThat(output.snapshot()).endsWith("final compiler error");
    }

    @Test
    void capturedOutputPreservesOrderAcrossWrapsAndOversizedFrames() {
        DockerSandboxService.BoundedOutput output = new DockerSandboxService.BoundedOutput();
        StringBuilder expected = new StringBuilder();
        for (int frame = 0; frame < 4000; frame++) {
            String payload = "frame-" + frame + ":" + "x".repeat(73) + "\n";
            expected.append(payload);
            output.append(payload.getBytes(StandardCharsets.UTF_8));
        }
        assertThat(output.snapshot()).isEqualTo("[... output truncated, showing last 50000 characters ...]\n" + expected.substring(expected.length() - 50_000));
        output.append("z".repeat(250_000).getBytes(StandardCharsets.UTF_8));
        output.append("tail".getBytes(StandardCharsets.UTF_8));
        assertThat(output.snapshot()).isEqualTo("[... output truncated, showing last 50000 characters ...]\n" + "z".repeat(49_996) + "tail");
    }

    @Test
    void resettingAnUnknownSessionPreservesTheOwnershipDiagnostic() {
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        assertThatExceptionOfType(SandboxUnavailableException.class).isThrownBy(() -> service.resetSession("unknown"))
                .withMessage("Interactive sandbox session unknown is not active on this worker").withNoCause();
        verify(dockerClient, never()).restartContainerCmd(anyString());
    }

    @Test
    void destroySession_keepsTrackingAndReportsDockerRemovalFailure() {
        RemoveContainerCmd removeContainerCmd = mock(RemoveContainerCmd.class);
        when(dockerClient.removeContainerCmd("container-1")).thenReturn(removeContainerCmd);
        when(removeContainerCmd.withForce(true)).thenReturn(removeContainerCmd);
        doThrow(new RuntimeException("Docker daemon unavailable")).when(removeContainerCmd).exec();
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        service.markActive("container-1", Set.of("/workspace"));

        assertThatExceptionOfType(SandboxUnavailableException.class).isThrownBy(() -> service.destroySession("container-1")).withMessageContaining("container-1");
        assertThat(service.lastActivity("container-1")).isPresent();
    }

    @Test
    void oneUnloggedControllerHandlesRepeatedResetsWithoutRestartingDocker() {
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        String session = service.createSession();
        verify(createContainerCmd).withHostConfig(hostConfigCaptor.capture());
        assertThat(hostConfigCaptor.getValue().getLogConfig().getType()).isEqualTo(com.github.dockerjava.api.model.LogConfig.LoggingType.NONE);
        verify(createContainerCmd).withStdinOpen(true);
        verify(createContainerCmd).withStdInOnce(false);
        stubTransfer(session, "RESET", new byte[0], 0);
        var exec = stubCommand(new byte[0], 0L);
        service.resetSession(session);
        service.resetSession(session);
        verify(dockerClient, never()).restartContainerCmd(anyString());
        ArgumentCaptor<String[]> command = ArgumentCaptor.forClass(String[].class);
        verify(exec, org.mockito.Mockito.times(2)).withCmd(command.capture());
        assertThat(command.getValue()).contains("/workspace", "/tmp", "/opt/aiworker", "/opt/aiworker-readiness-fixture");
        assertThat(service.lastActivity(session)).isPresent();
    }

    @Test
    void transferAcknowledgementCannotOverrideAFailedIndependentReset() {
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        String session = service.createSession();
        stubTransfer(session, "RESET", new byte[0], 0);
        stubCommand(new byte[0], 1L);
        var removal = mock(RemoveContainerCmd.class, org.mockito.Mockito.RETURNS_SELF);
        when(dockerClient.removeContainerCmd(session)).thenReturn(removal);

        assertThatExceptionOfType(SandboxUnavailableException.class).isThrownBy(() -> service.resetSession(session)).withMessageContaining("reset");
        verify(removal).exec();
        verify(dockerClient, never()).restartContainerCmd(anyString());
        assertThat(service.lastActivity(session)).isEmpty();
    }

    private void stubTransfer(String session, String operation, byte[] payload, int status) {
        AttachContainerCmd attach = mock(AttachContainerCmd.class, org.mockito.Mockito.RETURNS_SELF);
        when(dockerClient.attachContainerCmd(session)).thenReturn(attach);
        ArgumentCaptor<InputStream> input = ArgumentCaptor.forClass(InputStream.class);
        when(attach.withStdIn(input.capture())).thenReturn(attach);
        doAnswer(invocation -> {
            var callback = invocation.<ResultCallback<Frame>>getArgument(0);
            String request = new String(input.getValue().readAllBytes(), StandardCharsets.UTF_8);
            String[] header = request.lines().findFirst().orElseThrow().split(" ");
            assertThat(header[0]).isEqualTo(operation);
            if (status == -1) {
                return callback;
            }
            callback.onNext(new Frame(StreamType.STDOUT, Base64.getEncoder().encode(payload)));
            callback.onNext(new Frame(StreamType.STDOUT, (":" + header[2]).getBytes(StandardCharsets.US_ASCII)));
            if (status == -2) {
                callback.onComplete();
            }
            else {
                callback.onNext(new Frame(StreamType.STDOUT, (":" + status + "\n").getBytes(StandardCharsets.US_ASCII)));
            }
            return callback;
        }).when(attach).exec(any());
    }

    @Test
    void copyOutStreamsTmpfsContentAcrossSplitFrames() throws Exception {
        byte[] content = new byte[] { 0, 1, 2, 3, (byte) 0xFF };
        byte[] tarBytes;
        try (ByteArrayOutputStream buffer = new ByteArrayOutputStream(); TarArchiveOutputStream tar = new TarArchiveOutputStream(buffer)) {
            TarArchiveEntry entry = new TarArchiveEntry("out/result.bin");
            entry.setSize(content.length);
            tar.putArchiveEntry(entry);
            tar.write(content);
            tar.closeArchiveEntry();
            tar.finish();
            tarBytes = buffer.toByteArray();
        }
        stubTransfer("container-1", "READ", tarBytes, 0);
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        service.markActive("container-1", Set.of("/workspace"));

        try (var archive = service.copyOut("container-1", "/workspace")) {
            assertThat(archive.getNextEntry().getName()).isEqualTo("out/result.bin");
            assertThat(archive.readAllBytes()).containsExactly(content);
        }

        verify(dockerClient, never()).execCreateCmd(anyString());
    }

    @ParameterizedTest
    @ValueSource(ints = { 1, -2 })
    void missingReportKeepsTheSessionButAnIncompleteReplyInvalidatesIt(int status) {
        stubTransfer("container-1", "READ", new byte[0], status);
        RemoveContainerCmd remove = mock(RemoveContainerCmd.class, org.mockito.Mockito.RETURNS_SELF);
        when(dockerClient.removeContainerCmd("container-1")).thenReturn(remove);
        var service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        service.markActive("container-1", Set.of("/workspace"));
        assertThatExceptionOfType(status == 1 ? UncheckedIOException.class : SandboxUnavailableException.class).isThrownBy(() -> service.copyOut("container-1", "/missing"));
        assertThat(service.lastActivity("container-1").isPresent()).isEqualTo(status == 1);
        verify(remove, org.mockito.Mockito.times(status == 1 ? 0 : 1)).exec();
    }

    @Test
    void interruptedCopyOutInvalidatesSessionAndKeepsInterruptStatus() {
        stubTransfer("container-1", "READ", new byte[0], -1);
        RemoveContainerCmd remove = mock(RemoveContainerCmd.class, org.mockito.Mockito.RETURNS_SELF);
        when(dockerClient.removeContainerCmd("container-1")).thenReturn(remove);
        var service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        service.markActive("container-1", Set.of("/workspace"));
        Thread.currentThread().interrupt();
        try {
            assertThatExceptionOfType(SandboxUnavailableException.class).isThrownBy(() -> service.copyOut("container-1", "/workspace")).withMessageContaining("Interrupted");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            assertThat(service.lastActivity("container-1")).isEmpty();
            verify(remove).exec();
        }
        finally {
            Thread.interrupted();
        }
    }

    @Test
    void oversizedCopyOutPreservesCompletedReadOnlySession() {
        stubTransfer("container-1", "READ", new byte[SandboxFileTransfer.MAX_ARCHIVE_BYTES + 1], 1);
        var service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        service.markActive("container-1", Set.of("/workspace"));
        assertThatExceptionOfType(SandboxUnavailableException.class).isThrownBy(() -> service.copyOut("container-1", "/large")).withMessageContaining("transfer limit");
        assertThat(service.lastActivity("container-1")).isPresent();
        verify(dockerClient, never()).removeContainerCmd(anyString());
    }

    @Test
    void execPreservesUtf8CharactersSplitAcrossDockerFrames() {
        byte[] encoded = "compiler says: ä".getBytes(StandardCharsets.UTF_8);
        stubCommand(encoded, 0L);
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        service.markActive("container-1", Set.of("/workspace"));

        var result = service.exec("container-1", Duration.ofSeconds(1), "echo");

        assertThat(result.stdout()).isEqualTo("compiler says: ä");
    }

    private ExecCreateCmd stubCommand(byte[] encoded, long exitCode) {
        ExecCreateCmd execCreateCmd = mock(ExecCreateCmd.class);
        ExecCreateCmdResponse execCreateResponse = mock(ExecCreateCmdResponse.class);
        ExecStartCmd execStartCmd = mock(ExecStartCmd.class);
        InspectExecCmd inspectExecCmd = mock(InspectExecCmd.class);
        InspectExecResponse inspectExecResponse = mock(InspectExecResponse.class);
        when(dockerClient.execCreateCmd("container-1")).thenReturn(execCreateCmd);
        when(execCreateCmd.withAttachStdout(true)).thenReturn(execCreateCmd);
        when(execCreateCmd.withAttachStderr(true)).thenReturn(execCreateCmd);
        when(execCreateCmd.withCmd(any(String[].class))).thenReturn(execCreateCmd);
        when(execCreateCmd.exec()).thenReturn(execCreateResponse);
        when(execCreateResponse.getId()).thenReturn("exec-1");
        when(dockerClient.execStartCmd("exec-1")).thenReturn(execStartCmd);
        when(execStartCmd.withDetach(false)).thenReturn(execStartCmd);
        doAnswer(invocation -> {
            ResultCallback<Frame> callback = invocation.getArgument(0);
            if (encoded.length > 0) {
                callback.onNext(new Frame(StreamType.STDOUT, java.util.Arrays.copyOf(encoded, encoded.length - 1)));
                callback.onNext(new Frame(StreamType.STDOUT, new byte[] { encoded[encoded.length - 1] }));
            }
            callback.onComplete();
            return callback;
        }).when(execStartCmd).exec(any());
        when(dockerClient.inspectExecCmd("exec-1")).thenReturn(inspectExecCmd);
        when(inspectExecCmd.exec()).thenReturn(inspectExecResponse);
        when(inspectExecResponse.getExitCodeLong()).thenReturn(exitCode);
        return execCreateCmd;
    }

    @Test
    void execCallbackFailureInvalidatesTheSession() {
        ExecCreateCmd execCreateCmd = mock(ExecCreateCmd.class);
        ExecCreateCmdResponse execCreateResponse = mock(ExecCreateCmdResponse.class);
        ExecStartCmd execStartCmd = mock(ExecStartCmd.class);
        RemoveContainerCmd removeContainerCmd = mock(RemoveContainerCmd.class);
        when(dockerClient.execCreateCmd("container-1")).thenReturn(execCreateCmd);
        when(execCreateCmd.withAttachStdout(true)).thenReturn(execCreateCmd);
        when(execCreateCmd.withAttachStderr(true)).thenReturn(execCreateCmd);
        when(execCreateCmd.withCmd(any(String[].class))).thenReturn(execCreateCmd);
        when(execCreateCmd.exec()).thenReturn(execCreateResponse);
        when(execCreateResponse.getId()).thenReturn("exec-1");
        when(dockerClient.execStartCmd("exec-1")).thenReturn(execStartCmd);
        when(execStartCmd.withDetach(false)).thenReturn(execStartCmd);
        doAnswer(invocation -> {
            ResultCallback<Frame> callback = invocation.getArgument(0);
            callback.onError(new IllegalStateException("stream failed"));
            return callback;
        }).when(execStartCmd).exec(any());
        when(dockerClient.removeContainerCmd("container-1")).thenReturn(removeContainerCmd);
        when(removeContainerCmd.withForce(true)).thenReturn(removeContainerCmd);
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        service.markActive("container-1", Set.of("/workspace"));

        assertThatExceptionOfType(SandboxUnavailableException.class).isThrownBy(() -> service.exec("container-1", Duration.ofSeconds(1), "build", "TOP_SECRET_SOURCE"))
                .withMessageContaining("Sandbox command failed").withMessageNotContaining("TOP_SECRET_SOURCE");

        verify(removeContainerCmd).exec();
        assertThat(service.lastActivity("container-1")).isEmpty();
    }

    @Test
    void reconciliationRequiresAnExactOwnerEvenWhenWorkerNamesCollide() {
        String execution = java.util.UUID.randomUUID().toString();
        String session = java.util.UUID.randomUUID().toString();
        String name = "/" + "aiworker-worker-1-" + execution + "-" + session;
        var own = mock(com.github.dockerjava.api.model.Container.class);
        when(own.getNames()).thenReturn(new String[] { name });
        when(own.getLabels()).thenReturn(Map.of("artemis.aiworker", "worker-1"));
        when(own.getId()).thenReturn("own");
        var other = mock(com.github.dockerjava.api.model.Container.class);
        when(other.getNames()).thenReturn(new String[] { name });
        when(other.getLabels()).thenReturn(Map.of("artemis.aiworker", "worker-1-" + execution));
        when(other.getId()).thenReturn("other");
        var unlabelled = mock(com.github.dockerjava.api.model.Container.class);
        when(unlabelled.getNames()).thenReturn(new String[] { name });
        when(unlabelled.getId()).thenReturn("unlabelled");
        var list = mock(com.github.dockerjava.api.command.ListContainersCmd.class, org.mockito.Answers.RETURNS_SELF);
        when(dockerClient.listContainersCmd()).thenReturn(list);
        when(list.exec()).thenReturn(java.util.List.of(own, other, unlabelled));
        var removal = mock(RemoveContainerCmd.class, org.mockito.Answers.RETURNS_SELF);
        when(dockerClient.removeContainerCmd("own")).thenReturn(removal);

        var sandbox = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        assertThat(sandbox.removePreviousSessions()).isEqualTo(1);

        verify(removal).exec();
        verify(dockerClient, never()).removeContainerCmd("other");
        verify(dockerClient, never()).removeContainerCmd("unlabelled");
    }

    @Test
    void reconciliationMatchesExecutionContainersWithoutMatchingAnotherWorker() {
        String worker = "aiworker-worker-1-";
        String execution = java.util.UUID.randomUUID().toString();
        String containerId = java.util.UUID.randomUUID().toString();
        var container = mock(com.github.dockerjava.api.model.Container.class);
        when(container.getNames()).thenReturn(new String[] { "/" + worker + execution + "-" + containerId });
        assertThat(DockerSandboxService.hasSandboxContainerName(container, worker)).isTrue();
        assertThat(DockerSandboxService.hasSandboxContainerName(container, worker + execution + "-")).isTrue();
        assertThat(DockerSandboxService.hasSandboxContainerName(container, "aiworker-worker-2-")).isFalse();
        assertThat(DockerSandboxService.hasSandboxContainerName(container, worker + java.util.UUID.randomUUID() + "-")).isFalse();
        when(container.getNames()).thenReturn(new String[] { "/" + worker + "not-an-execution-" + containerId });
        assertThat(DockerSandboxService.hasSandboxContainerName(container, worker)).isFalse();
    }

    @Test
    void simultaneousTimeoutsReleaseAllStreamConnectionsBeforeRemoval() throws Exception {
        int connections = 8;
        var pool = new java.util.concurrent.Semaphore(connections);
        var allStarted = new java.util.concurrent.CountDownLatch(connections);
        ExecCreateCmd create = mock(ExecCreateCmd.class, org.mockito.Mockito.RETURNS_SELF);
        ExecCreateCmdResponse created = mock(ExecCreateCmdResponse.class);
        ExecStartCmd start = mock(ExecStartCmd.class, org.mockito.Mockito.RETURNS_SELF);
        RemoveContainerCmd remove = mock(RemoveContainerCmd.class, org.mockito.Mockito.RETURNS_SELF);
        when(dockerClient.execCreateCmd(anyString())).thenReturn(create);
        when(create.exec()).thenReturn(created);
        when(created.getId()).thenReturn("exec");
        when(dockerClient.execStartCmd("exec")).thenReturn(start);
        doAnswer(invocation -> {
            assertThat(pool.tryAcquire()).isTrue();
            ResultCallback<Frame> callback = invocation.getArgument(0);
            callback.onStart(pool::release);
            allStarted.countDown();
            assertThat(allStarted.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            return callback;
        }).when(start).exec(any());
        when(dockerClient.removeContainerCmd(anyString())).thenReturn(remove);
        doAnswer(invocation -> {
            // A real exhausted HTTP pool blocks here. Fail immediately instead of hanging the regression test.
            assertThat(pool.tryAcquire()).as("stream connection released before container removal").isTrue();
            pool.release();
            return null;
        }).when(remove).exec();
        DockerSandboxService service = new DockerSandboxService(dockerClient, sandboxPolicy("worker-1", IMAGE_ID, "runc", 1024 * 1024 * 1024, 100_000, 128));
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(connections)) {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<SandboxExecResultDTO>>();
            for (int i = 0; i < connections; i++) {
                String session = "container-" + i;
                service.markActive(session, Set.of("/workspace"));
                futures.add(executor.submit(() -> service.exec(session, Duration.ZERO, "sleep", "10")));
            }
            for (var future : futures) {
                assertThat(future.get(10, java.util.concurrent.TimeUnit.SECONDS).timedOut()).isTrue();
            }
        }
        assertThat(pool.availablePermits()).isEqualTo(connections);
    }
}

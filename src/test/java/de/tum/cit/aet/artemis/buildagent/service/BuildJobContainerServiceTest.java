package de.tum.cit.aet.artemis.buildagent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.io.FileUtils;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.CopyArchiveToContainerCmd;
import com.github.dockerjava.api.command.CreateContainerCmd;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.command.ExecCreateCmd;
import com.github.dockerjava.api.command.ExecCreateCmdResponse;
import com.github.dockerjava.api.command.ExecStartCmd;
import com.github.dockerjava.api.command.InspectContainerCmd;
import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.command.InspectExecCmd;
import com.github.dockerjava.api.command.InspectExecResponse;
import com.github.dockerjava.api.command.InspectImageResponse;
import com.github.dockerjava.api.command.RenameContainerCmd;
import com.github.dockerjava.api.command.StopContainerCmd;
import com.github.dockerjava.api.model.Capability;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.ContainerConfig;
import com.github.dockerjava.api.model.ContainerNetwork;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.NetworkSettings;

import de.tum.cit.aet.artemis.buildagent.dto.BuildConfig;
import de.tum.cit.aet.artemis.buildagent.dto.DockerRunConfig;
import de.tum.cit.aet.artemis.localci.exception.ContainerNetworkNotAllowedException;
import de.tum.cit.aet.artemis.localci.exception.LocalCIException;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.shared.base.AbstractArtemisBuildAgentTest;

class BuildJobContainerServiceTest extends AbstractArtemisBuildAgentTest {

    private static final String CONTAINER_NAME = "containerName";

    private static final String IMAGE_NAME = "imageName";

    private static final String BUILD_SCRIPT = "Hello_World();";

    private static final int MAX_XXX_VALUE = 2;

    private static final String DUMMY_CONTAINER_ID = "1234567890";

    @TempDir
    private Path temporaryDirectory;

    @Autowired
    BuildJobContainerService buildJobContainerService;

    CreateContainerCmd createContainerCmd;

    ArgumentCaptor<HostConfig> hostConfigCaptor;

    private ExecCreateCmd execCreateCmd;

    private ExecStartCmd execStartCmd;

    @BeforeEach
    void setUp() {
        createContainerCmd = mock(CreateContainerCmd.class);
        hostConfigCaptor = ArgumentCaptor.forClass(HostConfig.class);
        ReflectionTestUtils.setField(buildJobContainerService, "buildAgentConfiguration", buildAgentConfiguration);
        ReflectionTestUtils.setField(buildJobContainerService, "maxCpuCount", MAX_XXX_VALUE);
        ReflectionTestUtils.setField(buildJobContainerService, "maxMemory", MAX_XXX_VALUE);
        ReflectionTestUtils.setField(buildJobContainerService, "maxMemorySwap", MAX_XXX_VALUE);

        when(buildAgentConfiguration.getDockerClient().createContainerCmd(anyString())).thenReturn(createContainerCmd);
        when(createContainerCmd.withName(anyString())).thenReturn(createContainerCmd);
        when(createContainerCmd.withHostConfig(any())).thenReturn(createContainerCmd);
        when(createContainerCmd.withEnv(anyList())).thenReturn(createContainerCmd);
        when(createContainerCmd.withEntrypoint()).thenReturn(createContainerCmd);
        when(createContainerCmd.withCmd(ArgumentMatchers.any(String[].class))).thenReturn(createContainerCmd);
        when(createContainerCmd.exec()).thenReturn(null);

        // Set up dedicated exec mocks so we can capture withDetach/withAttachStdout/withAttachStderr calls
        execCreateCmd = mock(ExecCreateCmd.class);
        ExecCreateCmdResponse execCreateCmdResponse = mock(ExecCreateCmdResponse.class);
        when(buildAgentConfiguration.getDockerClient().execCreateCmd(anyString())).thenReturn(execCreateCmd);
        when(execCreateCmd.withCmd(any(String[].class))).thenReturn(execCreateCmd);
        when(execCreateCmd.withUser(anyString())).thenReturn(execCreateCmd);
        when(execCreateCmd.withAttachStdout(anyBoolean())).thenReturn(execCreateCmd);
        when(execCreateCmd.withAttachStderr(anyBoolean())).thenReturn(execCreateCmd);
        when(execCreateCmd.exec()).thenReturn(execCreateCmdResponse);
        when(execCreateCmdResponse.getId()).thenReturn("exec-1234");

        execStartCmd = mock(ExecStartCmd.class);
        when(buildAgentConfiguration.getDockerClient().execStartCmd(anyString())).thenReturn(execStartCmd);
        when(execStartCmd.withDetach(anyBoolean())).thenReturn(execStartCmd);
        when(execStartCmd.exec(any())).thenAnswer(invocation -> {
            ResultCallback.Adapter<?> callback = invocation.getArgument(0);
            callback.onComplete();
            return null;
        });

        // Mock inspectExecCmd to return exit code 0 (success) by default
        InspectExecCmd inspectExecCmd = mock(InspectExecCmd.class);
        InspectExecResponse inspectExecResponse = mock(InspectExecResponse.class);
        when(buildAgentConfiguration.getDockerClient().inspectExecCmd(anyString())).thenReturn(inspectExecCmd);
        when(inspectExecCmd.exec()).thenReturn(inspectExecResponse);
        when(inspectExecResponse.getExitCodeLong()).thenReturn(0L);
    }

    private HostConfig captureHostConfig() {
        verify(createContainerCmd).withHostConfig(hostConfigCaptor.capture());
        return hostConfigCaptor.getValue();
    }

    @Test
    void gradleContainerMatchesEffectiveLimitsAndDefaultNetwork() {
        Object previous = ReflectionTestUtils.getField(buildJobContainerService, "allowedCustomNetworks");
        try {
            ReflectionTestUtils.setField(buildJobContainerService, "maxMemory", 2048);
            ReflectionTestUtils.setField(buildJobContainerService, "maxMemorySwap", 2048);
            assertThat(buildJobContainerService.matchesGradleContainerConfig(null)).isTrue();
            assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(null, null, 0, 0, 0))).isTrue();
            assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(List.of(), " bridge ", 2, 2048, 2048))).isTrue();
            assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(List.of(), "", 4, 4096, 4096))).isTrue();
            assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(null, null, 0, 0, 1024)))
                    .as("Docker's total memory and swap limit is raised to the default 2048 MB of memory").isTrue();
            ReflectionTestUtils.setField(buildJobContainerService, "maxMemorySwap", 4096);
            assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(null, null, 0, 0, 4096))).as("a job with additional swap needs its own container")
                    .isFalse();
            for (var config : List.of(new DockerRunConfig(null, "none", 0, 0, 0), new DockerRunConfig(null, "host", 0, 0, 0), new DockerRunConfig(null, "mirror", 0, 0, 0),
                    new DockerRunConfig(null, null, 1, 0, 0), new DockerRunConfig(null, null, 0, 1024, 0))) {
                assertThat(buildJobContainerService.matchesGradleContainerConfig(config)).as("custom flags %s", config).isFalse();
            }

            ReflectionTestUtils.setField(buildJobContainerService, "allowedCustomNetworks", List.of("mirror"));
            assertThat(buildJobContainerService.matchesGradleContainerConfig(null)).isFalse();
            assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(null, "bridge", 0, 0, 0))).isFalse();
        }
        finally {
            ReflectionTestUtils.setField(buildJobContainerService, "maxMemory", MAX_XXX_VALUE);
            ReflectionTestUtils.setField(buildJobContainerService, "maxMemorySwap", MAX_XXX_VALUE);
            ReflectionTestUtils.setField(buildJobContainerService, "allowedCustomNetworks", previous);
        }
    }

    @Test
    void gradleContainerAcceptsOnlyTheExactGradingJvmOptions() {
        String jvmOptions = "JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1 -XX:+UseSerialGC";
        assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(List.of(jvmOptions), null, 0, 0, 0))).isTrue();
        for (var env : List.of(List.of("JAVA_TOOL_OPTIONS="), List.of("JAVA_TOOL_OPTIONS=-Xmx128m"), List.of("SCRIPT=echo hello"), List.of(jvmOptions, "CI=true"),
                List.of(jvmOptions, jvmOptions))) {
            assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(env, null, 0, 0, 0))).isFalse();
        }
    }

    @Test
    void prewarmingNeverIncludesSystemProxySettings() {
        ReflectionTestUtils.setField(buildJobContainerService, "useSystemProxy", true);
        try {
            assertThat(buildJobContainerService.matchesGradleContainerConfig(null)).isFalse();
            assertThatThrownBy(
                    () -> buildJobContainerService.prepareGradleContainer(CONTAINER_NAME, GradleWarmup.initial(IMAGE_NAME), buildJobContainerService::stopUnresponsiveContainer))
                    .isInstanceOf(LocalCIException.class).hasMessageContaining("proxy");
            verify(createContainerCmd, never()).exec();
        }
        finally {
            ReflectionTestUtils.setField(buildJobContainerService, "useSystemProxy", false);
        }
    }

    @Test
    void prewarmsOnTheConfiguredOfflineNetworkOnly() {
        Object previous = ReflectionTestUtils.getField(buildJobContainerService, "defaultBuildNetwork");
        try {
            ReflectionTestUtils.setField(buildJobContainerService, "defaultBuildNetwork", " none ");
            assertThat(buildJobContainerService.matchesGradleContainerConfig(null)).isFalse();
            assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(null, null, 0, 0, 0))).isFalse();
            assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(null, "bridge", 0, 0, 0))).isFalse();
            assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(null, "none", 0, 0, 0))).isTrue();
            assertThat(buildJobContainerService.matchesGradleContainerConfig(new DockerRunConfig(null, "none", 1, 0, 0))).isFalse();
            CreateContainerResponse created = new CreateContainerResponse();
            created.setId(DUMMY_CONTAINER_ID);
            when(createContainerCmd.exec()).thenReturn(created);
            buildJobContainerService.prepareGradleContainer(CONTAINER_NAME, GradleWarmup.initial(IMAGE_NAME), buildJobContainerService::stopUnresponsiveContainer);
            assertThat(captureHostConfig().getNetworkMode()).isEqualTo("none");
        }
        finally {
            ReflectionTestUtils.setField(buildJobContainerService, "defaultBuildNetwork", previous);
        }
    }

    @Test
    void preparesOfflineWithTheImageUserAndCleansUpUnsuccessfulWarmup() {
        CreateContainerResponse created = new CreateContainerResponse();
        created.setId(DUMMY_CONTAINER_ID);
        when(createContainerCmd.exec()).thenReturn(created);
        var stop = mock(StopContainerCmd.class);
        when(dockerClient.stopContainerCmd(DUMMY_CONTAINER_ID)).thenReturn(stop);
        when(stop.withTimeout(15)).thenReturn(stop);
        var inspected = dockerClient.inspectExecCmd("exec-1234").exec();
        when(inspected.getExitCodeLong()).thenReturn(0L, 1L);
        ReflectionTestUtils.setField(buildJobContainerService, "imageCleanupDiskSpaceThresholdMb", 2000);

        assertThat(buildJobContainerService.prepareGradleContainer(CONTAINER_NAME, GradleWarmup.initial(IMAGE_NAME), buildJobContainerService::stopUnresponsiveContainer))
                .isEqualTo(DUMMY_CONTAINER_ID);
        verify(execCreateCmd, never()).withUser(anyString());
        var args = ArgumentCaptor.forClass(String[].class);
        verify(execCreateCmd).withCmd(args.capture());
        assertThat(args.getValue()[2]).contains("--offline --daemon help", "wrapper/dists", "mktemp -d");
        assertThat(args.getValue()[4]).matches("gradle-[0-9.]+-bin");
        assertThat(args.getValue()[6]).isEqualTo("2048000");
        assertThat(captureHostConfig()).isEqualTo(buildAgentConfiguration.hostConfig());

        assertThatThrownBy(
                () -> buildJobContainerService.prepareGradleContainer(CONTAINER_NAME, GradleWarmup.initial(IMAGE_NAME), buildJobContainerService::stopUnresponsiveContainer))
                .isInstanceOf(LocalCIException.class);
        verify(stop).exec();
    }

    @Test
    void adoptsOnlyRunningContainerWithCurrentImage() {
        var inspect = mock(InspectContainerCmd.class);
        var container = mock(InspectContainerResponse.class);
        var state = mock(InspectContainerResponse.ContainerState.class);
        var image = mock(InspectImageResponse.class);
        var config = mock(ContainerConfig.class);
        var rename = mock(RenameContainerCmd.class);
        when(dockerClient.inspectContainerCmd(DUMMY_CONTAINER_ID)).thenReturn(inspect);
        when(inspect.exec()).thenReturn(container);
        when(container.getState()).thenReturn(state);
        var settings = mock(NetworkSettings.class);
        when(container.getNetworkSettings()).thenReturn(settings);
        var networks = new HashMap<String, ContainerNetwork>();
        networks.put("bridge", null);
        networks.put("extra", null);
        when(settings.getNetworks()).thenReturn(networks);
        when(container.getConfig()).thenReturn(config);
        when(config.getImage()).thenReturn(null, IMAGE_NAME);
        when(container.getImageId()).thenReturn("sha256:original");
        when(dockerClient.inspectImageCmd(IMAGE_NAME).exec()).thenReturn(image);
        when(image.getId()).thenReturn("sha256:changed", "sha256:original");
        when(dockerClient.renameContainerCmd(DUMMY_CONTAINER_ID)).thenReturn(rename);
        when(rename.withName(CONTAINER_NAME)).thenReturn(rename);

        when(state.getRunning()).thenReturn(false, true, true);
        assertThatThrownBy(() -> buildJobContainerService.adoptGradleContainer(DUMMY_CONTAINER_ID, CONTAINER_NAME)).isInstanceOf(LocalCIException.class);
        assertThatThrownBy(() -> buildJobContainerService.adoptGradleContainer(DUMMY_CONTAINER_ID, CONTAINER_NAME)).isInstanceOf(LocalCIException.class)
                .hasMessageContaining("network");
        networks.remove("extra");
        assertThatThrownBy(() -> buildJobContainerService.adoptGradleContainer(DUMMY_CONTAINER_ID, CONTAINER_NAME)).isInstanceOf(LocalCIException.class);
        assertThatThrownBy(() -> buildJobContainerService.adoptGradleContainer(DUMMY_CONTAINER_ID, CONTAINER_NAME)).isInstanceOf(LocalCIException.class);
        verify(rename, never()).exec();
        buildJobContainerService.adoptGradleContainer(DUMMY_CONTAINER_ID, CONTAINER_NAME);
        verify(rename).exec();
    }

    @Test
    void adoptedJobKeepsScriptAndEnvironmentThroughSetupAndExecution(@TempDir Path repository) {
        String script = "printf '%s\\n' \"$SCRIPT\"\n";
        String jvmOptions = "JAVA_TOOL_OPTIONS=-XX:TieredStopAtLevel=1 -XX:+UseSerialGC";
        buildJobContainerService.populateBuildJobContainer(DUMMY_CONTAINER_ID, "job", repository, repository, null, new Path[0], new String[0], ProgrammingLanguage.JAVA, null,
                null, null, script);
        BuildConfig config = mock(BuildConfig.class);
        when(config.buildScript()).thenReturn(script);
        when(config.dockerRunConfig()).thenReturn(new DockerRunConfig(List.of(jvmOptions), null, 0, 0, 0));
        buildJobContainerService.runScriptInContainer(DUMMY_CONTAINER_ID, "job", config);
        verify(execCreateCmd).withEnv(List.of("SCRIPT=" + script));
        verify(execCreateCmd).withEnv(List.of("SCRIPT=" + script, jvmOptions));
        ArgumentCaptor<String[]> commands = ArgumentCaptor.forClass(String[].class);
        verify(execCreateCmd, times(2)).withCmd(commands.capture());
        var setup = commands.getAllValues().getFirst();
        assertThat(setup).startsWith("bash", "-ec").endsWith("/var/tmp/script.sh");
        assertThat(setup[2]).contains("cp -r", "$2/.", "$4/.", "$SCRIPT").doesNotContain(script);
        verify(execCreateCmd).withCmd("bash", "/var/tmp/script.sh");
    }

    @Test
    void testInvalidValuesReturnsDefaultConfig() {
        var runConfig = new DockerRunConfig(List.of(), "", 0, 0, 0);
        buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, runConfig);

        HostConfig hostConfig = captureHostConfig();
        assertThat(hostConfig).isEqualTo(buildAgentConfiguration.hostConfig());
    }

    @Test
    void testClipToMaxValues() {
        var runConfig = new DockerRunConfig(List.of(), "", MAX_XXX_VALUE + 1, MAX_XXX_VALUE + 1, MAX_XXX_VALUE + 1);
        buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, runConfig);

        HostConfig hostConfig = captureHostConfig();
        assertThat(hostConfig).isNotNull();
        assertThat(hostConfig.getCpuQuota()).isEqualTo(MAX_XXX_VALUE * buildAgentConfiguration.hostConfig().getCpuPeriod());
        assertThat(hostConfig.getMemory()).isEqualTo(MAX_XXX_VALUE * 1024L * 1024L);
        assertThat(hostConfig.getMemorySwap()).isEqualTo(MAX_XXX_VALUE * 1024L * 1024L);
    }

    @Test
    void testAMemoryLimitAboveTheDefaultSwapLimitRunsWithoutSwap() {
        // the instance default is 2g of memory and a 2g total; a job that sets only 4096 MB of memory would inherit a total below its memory, which Docker refuses
        ReflectionTestUtils.setField(buildJobContainerService, "maxMemory", 8096);
        ReflectionTestUtils.setField(buildJobContainerService, "maxMemorySwap", 8096);
        var runConfig = new DockerRunConfig(List.of(), "", 0, 4096, 0);
        buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, runConfig);

        HostConfig hostConfig = captureHostConfig();
        assertThat(hostConfig.getMemory()).isEqualTo(4096L * 1024L * 1024L);
        assertThat(hostConfig.getMemorySwap()).as("the total is raised to the memory, so the job runs without swap").isEqualTo(4096L * 1024L * 1024L);
    }

    @Test
    void testTheMaximumTotalLimitBoundsTheMemoryWhenItIsBelowTheMaximumMemory() {
        // the administrator allows 8096 MB of memory but a total of 2048 MB; a job asking for 4096/4096 MB keeps both maxima, so it gets 2048/2048 MB
        ReflectionTestUtils.setField(buildJobContainerService, "maxMemory", 8096);
        ReflectionTestUtils.setField(buildJobContainerService, "maxMemorySwap", 2048);
        var runConfig = new DockerRunConfig(List.of(), "", 0, 4096, 4096);
        buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, runConfig);

        HostConfig hostConfig = captureHostConfig();
        assertThat(hostConfig.getMemory()).as("the memory is lowered to the maximum total instead of the total being raised above it").isEqualTo(2048L * 1024L * 1024L);
        assertThat(hostConfig.getMemorySwap()).isEqualTo(2048L * 1024L * 1024L);
    }

    @Test
    void testNullNetworkIsIgnored() {
        var runConfig = new DockerRunConfig(List.of(), null, 1, 1, 1);
        buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, runConfig);

        HostConfig hostConfig = captureHostConfig();
        assertThat(hostConfig).isNotNull();
        assertThat(hostConfig.getNetworkMode()).isNull();
    }

    @Test
    void testEmptyNetworkIsIgnored() {
        var runConfig = new DockerRunConfig(List.of(), "", 1, 1, 1);
        buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, runConfig);

        HostConfig hostConfig = captureHostConfig();
        assertThat(hostConfig).isNotNull();
        assertThat(hostConfig.getNetworkMode()).isNull();
    }

    @Test
    void testNetworkOfTheHostOrAnotherContainerIsRejected() {
        for (String network : List.of("host", "HOST", " host ", "container:other", "Container:other")) {
            var runConfig = new DockerRunConfig(List.of(), network, 1, 1, 1);
            assertThatThrownBy(() -> buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, runConfig)).isInstanceOf(LocalCIException.class);
        }
    }

    @Test
    void testNetworkOutsideTheAllowedListOfTheAgentIsRejected() {
        Object previous = ReflectionTestUtils.getField(buildJobContainerService, "allowedCustomNetworks");
        ReflectionTestUtils.setField(buildJobContainerService, "allowedCustomNetworks", List.of("mirror-only"));
        try {
            var notListed = new DockerRunConfig(List.of(), "my-network-name", 1, 1, 1);
            assertThatThrownBy(() -> buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, notListed))
                    .isInstanceOf(ContainerNetworkNotAllowedException.class);

            buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, new DockerRunConfig(List.of(), "mirror-only", 1, 1, 1));
            buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, new DockerRunConfig(List.of(), "none", 1, 1, 1));
        }
        finally {
            ReflectionTestUtils.setField(buildJobContainerService, "allowedCustomNetworks", previous);
        }
    }

    @Test
    void testStorageLimitIsAppliedToTheDefaultAndTheAdjustedHostConfig() {
        ReflectionTestUtils.setField(buildAgentConfiguration, "storageLimitBytes", 1024L);
        try {
            Assertions.assertThat(buildAgentConfiguration.hostConfig().getStorageOpt()).containsEntry("size", "1024");

            buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, new DockerRunConfig(List.of(), "my-network-name", 1, 1, 1));
            Assertions.assertThat(captureHostConfig().getStorageOpt()).containsEntry("size", "1024");
        }
        finally {
            ReflectionTestUtils.setField(buildAgentConfiguration, "storageLimitBytes", null);
        }
    }

    @Test
    void testRestrictiveAgentListRefusesABuildWithoutNetworkExceptWhenItNamesTheDefaultNetwork() {
        Object previous = ReflectionTestUtils.getField(buildJobContainerService, "allowedCustomNetworks");
        try {
            ReflectionTestUtils.setField(buildJobContainerService, "allowedCustomNetworks", List.of("mirror-only"));
            for (String network : new String[] { null, "", "  " }) {
                var withoutNetwork = new DockerRunConfig(List.of(), network, 1, 1, 1);
                assertThatThrownBy(() -> buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, withoutNetwork))
                        .isInstanceOf(ContainerNetworkNotAllowedException.class);
            }
            buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, new DockerRunConfig(List.of(), "none", 1, 1, 1));
            buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, new DockerRunConfig(List.of(), "mirror-only", 1, 1, 1));

            // a list that names the default network of Docker allows a build without a network
            ReflectionTestUtils.setField(buildJobContainerService, "allowedCustomNetworks", List.of("mirror-only", "bridge"));
            buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, new DockerRunConfig(List.of(), null, 1, 1, 1));

            // without a list on the agent nothing changes
            ReflectionTestUtils.setField(buildJobContainerService, "allowedCustomNetworks", List.of());
            buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, new DockerRunConfig(List.of(), null, 1, 1, 1));
            buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, new DockerRunConfig(List.of(), "", 1, 1, 1));
        }
        finally {
            ReflectionTestUtils.setField(buildJobContainerService, "allowedCustomNetworks", previous);
        }
    }

    @Test
    void testAnAllowedNetworkListWithoutAnyNetworkIsAConfigurationError() {
        MockEnvironment environment = new MockEnvironment().withProperty("artemis.continuous-integration.container-flags-limit.allowed-custom-networks[0]", "  ");
        Object previous = ReflectionTestUtils.getField(buildJobContainerService, "allowedCustomNetworks");
        try {
            assertThatThrownBy(() -> buildJobContainerService.setEnvironment(environment)).isInstanceOf(LocalCIException.class).hasMessageContaining("names no network");

            // a list that is not set at all does not check the network, and a list with a network is trimmed
            buildJobContainerService.setEnvironment(new MockEnvironment());
            assertThat(ReflectionTestUtils.getField(buildJobContainerService, "allowedCustomNetworks")).isEqualTo(List.of());
            buildJobContainerService
                    .setEnvironment(new MockEnvironment().withProperty("artemis.continuous-integration.container-flags-limit.allowed-custom-networks[0]", " mirror-only "));
            assertThat(ReflectionTestUtils.getField(buildJobContainerService, "allowedCustomNetworks")).isEqualTo(List.of("mirror-only"));
        }
        finally {
            ReflectionTestUtils.setField(buildJobContainerService, "allowedCustomNetworks", previous);
        }
    }

    @Test
    void testNonEmptyNetworkIsTaken() {
        var runConfig = new DockerRunConfig(List.of(), "my-network-name", 1, 1, 1);
        buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, runConfig);

        HostConfig hostConfig = captureHostConfig();
        assertThat(hostConfig).isNotNull();
        assertThat(hostConfig.getNetworkMode()).isEqualTo("my-network-name");
    }

    @Test
    void testAdministratorCanAllowPrivilegeGainAndKeepsTheOtherRestrictions() {
        when(buildAgentConfiguration.isPrivilegeEscalationAllowed()).thenReturn(true);

        buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, new DockerRunConfig(List.of(), "my-network-name", 1, 1, 1));

        HostConfig hostConfig = captureHostConfig();
        assertThat(hostConfig.getSecurityOpts() == null || hostConfig.getSecurityOpts().isEmpty()).isTrue();
        assertThat(hostConfig.getCapDrop()).containsExactlyInAnyOrder(Capability.MKNOD, Capability.SYS_CHROOT, Capability.SETFCAP);
    }

    @Test
    void testBuildContainerDropsTheUnusualCapabilitiesAndCannotGainPrivilegesWhenRestricted() {
        when(buildAgentConfiguration.isPrivilegeEscalationAllowed()).thenReturn(false);
        buildJobContainerService.configureContainer(CONTAINER_NAME, IMAGE_NAME, BUILD_SCRIPT, new DockerRunConfig(List.of(), "my-network-name", 1, 1, 1));

        HostConfig hostConfig = captureHostConfig();
        assertThat(hostConfig.getCapDrop()).containsExactlyInAnyOrder(Capability.MKNOD, Capability.SYS_CHROOT, Capability.SETFCAP, Capability.AUDIT_WRITE);
        assertThat(hostConfig.getSecurityOpts()).isEqualTo(List.of("no-new-privileges"));
    }

    @Test
    void testRunScriptInContainerExecutesSynchronously() {
        int exitCode = buildJobContainerService.runScriptInContainer(DUMMY_CONTAINER_ID, "build-job-1");

        // Verify the exit code is returned from the mocked inspect response
        assertThat(exitCode).isZero();

        // Verify that the exec command attaches stdout and stderr for synchronous output capture
        verify(execCreateCmd).withAttachStdout(true);
        verify(execCreateCmd).withAttachStderr(true);

        // Verify that the exec start command runs in non-detached (synchronous) mode,
        // which ensures the command completes before control returns to the caller
        verify(execStartCmd).withDetach(false);
    }

    @Test
    void testStopContainerExecutesDetached() {
        // Set up a mock running container so stopContainer can find it
        var listContainersCmd = buildAgentConfiguration.getDockerClient().listContainersCmd().withShowAll(true);
        Container container = mock(Container.class);
        when(container.getNames()).thenReturn(new String[] { "/" + CONTAINER_NAME });
        when(container.getState()).thenReturn("running");
        when(container.getId()).thenReturn(DUMMY_CONTAINER_ID);
        when(listContainersCmd.exec()).thenReturn(List.of(container));

        buildJobContainerService.stopContainer(CONTAINER_NAME);

        // The stop signal (touch stop_container.txt) should be fire-and-forget (detached),
        // because the container's main process will detect the file and stop on its own
        verify(execStartCmd).withDetach(true);
    }

    @Test
    void testSynchronousExecNeverUsesDetachedMode() {
        int exitCode = buildJobContainerService.runScriptInContainer(DUMMY_CONTAINER_ID, "build-job-1");

        assertThat(exitCode).isZero();

        // Verify that withDetach(true) is never called for synchronous commands.
        // This guards against regression: previously, setup commands accidentally used detached mode.
        verify(execStartCmd, atLeastOnce()).withDetach(false);
        verify(execStartCmd, never()).withDetach(true);
    }

    @Test
    void testScopedContainerDoesNotReceiveTestRepository() throws IOException {
        // A container scoped to exclude the test repository (null test path) must never have the instructor's test files
        // copied into it. Every command the population issues is captured; none may reference the test checkout path.
        List<String[]> commands = populateContainerAndCaptureCommands(createRepository("assignment"), null);

        assertThat(referencesCheckoutPath(commands, "assignment_checkout")).as("the assignment repository is provisioned into the container").isTrue();
        assertThat(referencesCheckoutPath(commands, "instructor_tests_checkout")).as("a scoped container never receives the instructor's test repository").isFalse();
    }

    @Test
    void testUnscopedContainerReceivesTestRepository() throws IOException {
        // The counterpart: a container that is provided the test repository does have its files copied in.
        List<String[]> commands = populateContainerAndCaptureCommands(createRepository("assignment"), createRepository("tests"));

        assertThat(referencesCheckoutPath(commands, "assignment_checkout")).isTrue();
        assertThat(referencesCheckoutPath(commands, "instructor_tests_checkout")).as("an unscoped container receives the test repository").isTrue();
    }

    private Path createRepository(String name) throws IOException {
        Path repository = Files.createDirectories(temporaryDirectory.resolve(name));
        FileUtils.writeStringToFile(repository.resolve("file.txt").toFile(), "content", StandardCharsets.UTF_8);
        return repository;
    }

    private List<String[]> populateContainerAndCaptureCommands(Path assignmentRepositoryPath, Path testRepositoryPath) {
        CopyArchiveToContainerCmd copyCmd = mock(CopyArchiveToContainerCmd.class);
        when(buildAgentConfiguration.getDockerClient().copyArchiveToContainerCmd(anyString())).thenReturn(copyCmd);
        when(copyCmd.withRemotePath(anyString())).thenReturn(copyCmd);
        when(copyCmd.withTarInputStream(any())).thenReturn(copyCmd);

        buildJobContainerService.populateBuildJobContainer(DUMMY_CONTAINER_ID, "build-job-1", assignmentRepositoryPath, testRepositoryPath, null, new Path[0], new String[0],
                ProgrammingLanguage.JAVA, "assignment_checkout", "instructor_tests_checkout", "solution_checkout", null);

        ArgumentCaptor<String[]> commandCaptor = ArgumentCaptor.forClass(String[].class);
        verify(execCreateCmd, atLeastOnce()).withCmd(commandCaptor.capture());
        return commandCaptor.getAllValues();
    }

    private static boolean referencesCheckoutPath(List<String[]> commands, String checkoutPath) {
        return commands.stream().flatMap(Arrays::stream).anyMatch(argument -> argument.contains(checkoutPath));
    }

    @Test
    void testRepositoryArchiveIsStreamedFromDiskInsteadOfBeingHeldInMemory(@TempDir Path repository) throws Exception {
        FileUtils.writeStringToFile(repository.resolve("file.txt").toFile(), "content", StandardCharsets.UTF_8);
        CopyArchiveToContainerCmd copyCommand = mock(CopyArchiveToContainerCmd.class);
        when(buildAgentConfiguration.getDockerClient().copyArchiveToContainerCmd(anyString())).thenReturn(copyCommand);
        when(copyCommand.withRemotePath(anyString())).thenReturn(copyCommand);
        AtomicReference<InputStream> uploadedStream = new AtomicReference<>();
        when(copyCommand.withTarInputStream(any())).thenAnswer(invocation -> {
            uploadedStream.set(invocation.getArgument(0));
            return copyCommand;
        });
        List<String> uploadedEntries = new ArrayList<>();
        doAnswer(invocation -> {
            try (TarArchiveInputStream tar = new TarArchiveInputStream(uploadedStream.get())) {
                TarArchiveEntry entry;
                while ((entry = tar.getNextEntry()) != null) {
                    uploadedEntries.add(entry.getName());
                }
            }
            return null;
        }).when(copyCommand).exec();

        ReflectionTestUtils.invokeMethod(buildJobContainerService, "copyToContainer", repository, DUMMY_CONTAINER_ID, "build-job-1");

        assertThat(uploadedStream.get()).isNotInstanceOf(ByteArrayInputStream.class);
        assertThat(uploadedEntries).as("the archive holds the file of the repository").contains(repository.getFileName() + "/file.txt");
    }

    @Test
    void testTarArchiveDoesNotFollowSymbolicLinks(@TempDir Path workDir) throws Exception {
        Path repository = Files.createDirectories(workDir.resolve("repository"));
        Path outsideDirectory = Files.createDirectories(workDir.resolve("outside"));
        FileUtils.writeStringToFile(outsideDirectory.resolve("outside.txt").toFile(), "outside content", StandardCharsets.UTF_8);
        FileUtils.writeStringToFile(repository.resolve("file.txt").toFile(), "content", StandardCharsets.UTF_8);
        Files.createSymbolicLink(repository.resolve("inside-link"), Path.of("file.txt"));
        Files.createDirectories(repository.resolve("sub"));
        Files.createSymbolicLink(repository.resolve("sub/absolute-inside-link"), repository.resolve("file.txt").toAbsolutePath());
        Files.createSymbolicLink(repository.resolve("sub/self"), repository.resolve("sub").toAbsolutePath());
        Files.createSymbolicLink(repository.resolve("outside-file-link"), outsideDirectory.resolve("outside.txt"));
        Files.createSymbolicLink(repository.resolve("outside-directory-link"), outsideDirectory);
        Files.createSymbolicLink(repository.resolve("outside-relative-link"), repository.relativize(outsideDirectory.resolve("outside.txt")));
        Files.createSymbolicLink(repository.resolve("chained-link"), Path.of("outside-directory-link", "outside.txt"));

        Path archive = ReflectionTestUtils.invokeMethod(buildJobContainerService, "createTarArchive", repository);

        List<String> names = new ArrayList<>();
        String absoluteLinkTarget = null;
        String selfLinkTarget = null;
        try (TarArchiveInputStream tar = new TarArchiveInputStream(Files.newInputStream(archive))) {
            TarArchiveEntry entry;
            while ((entry = tar.getNextEntry()) != null) {
                names.add(entry.getName());
                if (entry.getName().endsWith("absolute-inside-link")) {
                    absoluteLinkTarget = entry.getLinkName();
                }
                if (entry.getName().endsWith("sub/self")) {
                    selfLinkTarget = entry.getLinkName();
                }
                if (entry.getName().equals("repository/chained-link")) {
                    // A chain may retain a symbolic link to the directory link, which is omitted below.
                    Assertions.assertThat(entry.isSymbolicLink()).isTrue();
                    Assertions.assertThat(entry.getLinkName()).isEqualTo("outside-directory-link/outside.txt");
                }
                Assertions.assertThat(new String(tar.readAllBytes(), StandardCharsets.UTF_8)).as("contents of archive entry %s", entry.getName()).doesNotContain("outside content");
            }
        }
        finally {
            Files.deleteIfExists(archive);
        }
        Assertions.assertThat(names).contains("repository/file.txt", "repository/inside-link");
        Assertions.assertThat(absoluteLinkTarget).as("an absolute target inside the repository is archived relative to the link").isEqualTo("../file.txt");
        Assertions.assertThat(selfLinkTarget).as("a link to its own directory has a target that is not empty").isEqualTo(".");
        Assertions.assertThat(names).doesNotContain("repository/outside-file-link", "repository/outside-relative-link")
                .noneMatch(name -> name.startsWith("repository/outside-directory-link"));
    }
}

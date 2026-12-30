package de.tum.cit.aet.artemis.sandbox.dto;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The content of an Ares policy file as the policy editor edits it. The components follow the fields of the policy file, see
 * {@code sandbox/ares-compatibility.yml} for the ones each Ares release reads.
 *
 * @param policyPath            the path of the policy file relative to the root of the tests repository
 * @param languageConfiguration {@code theFollowingProgrammingLanguageConfigurationIsUsed}
 * @param supervisedPackage     {@code theSupervisedCodeUsesTheFollowingPackage}
 * @param mainClass             {@code theMainClassInsideThisPackageIs}
 * @param testClasses           {@code theFollowingClassesAreTestClasses}
 * @param files                 {@code regardingFileSystemInteractions}
 * @param network               {@code regardingNetworkConnections}
 * @param commands              {@code regardingCommandExecutions}
 * @param threads               {@code regardingThreadCreations}
 * @param packages              {@code regardingPackageImports}
 * @param timeouts              {@code regardingTimeouts}, which the editor keeps but does not offer; each a decimal number of milliseconds as text, because a
 *                                  value up to {@link Long#MAX_VALUE} does not fit into a JavaScript number and would change on the way through the client
 * @param testBehavior          {@code theFollowingTestBehaviorIsConfigured}; absent if the policy configures none
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record SandboxPolicyDocumentDTO(String policyPath, String languageConfiguration, @Nullable String supervisedPackage, @Nullable String mainClass, List<String> testClasses,
        List<FilePermissionDTO> files, List<NetworkPermissionDTO> network, List<CommandPermissionDTO> commands, List<ThreadPermissionDTO> threads,
        List<PackagePermissionDTO> packages, List<String> timeouts, @Nullable SandboxTestBehaviorDTO testBehavior) {

    /**
     * Replaces lists that the client omitted, because they are empty, by empty lists.
     */
    public SandboxPolicyDocumentDTO {
        testClasses = Objects.requireNonNullElse(testClasses, List.of());
        files = Objects.requireNonNullElse(files, List.of());
        network = Objects.requireNonNullElse(network, List.of());
        commands = Objects.requireNonNullElse(commands, List.of());
        threads = Objects.requireNonNullElse(threads, List.of());
        packages = Objects.requireNonNullElse(packages, List.of());
        timeouts = Objects.requireNonNullElse(timeouts, List.of());
    }

    /**
     * One entry of {@code regardingFileSystemInteractions}.
     *
     * @param path      {@code onThisPathAndAllPathsBelow}
     * @param read      {@code readAllFiles}
     * @param overwrite {@code overwriteAllFiles}
     * @param create    {@code createAllFiles}
     * @param execute   {@code executeAllFiles}
     * @param delete    {@code deleteAllFiles}
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxFilePermissionDTO")
    public record FilePermissionDTO(String path, boolean read, boolean overwrite, boolean create, boolean execute, boolean delete) {
    }

    /**
     * One entry of {@code regardingNetworkConnections}.
     *
     * @param host    {@code onTheHost}
     * @param port    {@code onThePort}
     * @param open    {@code openConnections}
     * @param send    {@code sendData}
     * @param receive {@code receiveData}
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxNetworkPermissionDTO")
    public record NetworkPermissionDTO(String host, int port, boolean open, boolean send, boolean receive) {
    }

    /**
     * One entry of {@code regardingCommandExecutions}.
     *
     * @param command   {@code executeTheCommand}
     * @param arguments {@code withTheseArguments}, which must match exactly and in this order
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxCommandPermissionDTO")
    public record CommandPermissionDTO(String command, List<String> arguments) {

        /**
         * Replaces omitted arguments by an empty list.
         */
        public CommandPermissionDTO {
            arguments = Objects.requireNonNullElse(arguments, List.of());
        }
    }

    /**
     * One entry of {@code regardingThreadCreations}.
     *
     * @param threadClass {@code ofThisClass}
     * @param maxThreads  {@code createTheFollowingNumberOfThreads}
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxThreadPermissionDTO")
    public record ThreadPermissionDTO(String threadClass, int maxThreads) {
    }

    /**
     * One entry of {@code regardingPackageImports}.
     *
     * @param packageName {@code importTheFollowingPackage}
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Schema(name = "SandboxPackagePermissionDTO")
    public record PackagePermissionDTO(String packageName) {
    }
}

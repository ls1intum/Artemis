package de.tum.cit.aet.artemis.sandbox.dto;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import de.tum.cit.aet.artemis.sandbox.domain.FindingVerdict;

/**
 * What the language model answers when it is asked which resource accesses the tests of a programming exercise need. The answer is untrusted input: every
 * value is checked before it is used, see {@code PolicySuggestionAnswers}, and the security policies are built from it by Artemis, never by the model.
 *
 * @param tests    the resource accesses each test needs
 * @param findings the blocked accesses that the model does not permit
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PolicySuggestionAnswerDTO(@JsonPropertyDescription("The resource accesses each test needs. Leave out a test that needs none.") List<TestPermissionsDTO> tests,
        @JsonPropertyDescription("The blocked accesses that are not permitted, each with the reason.") List<AnswerFindingDTO> findings) {

    /**
     * Replaces omitted lists by empty ones.
     */
    public PolicySuggestionAnswerDTO {
        tests = Objects.requireNonNullElse(tests, List.of());
        findings = Objects.requireNonNullElse(findings, List.of());
    }

    /**
     * The resource accesses the supervised code needs while one test runs.
     *
     * @param test     the test: a test class for all of its test cases, or {@code Class#method} for a single test case
     * @param files    the files and directories it has to access
     * @param network  the network endpoints it has to connect to
     * @param commands the commands it has to execute
     * @param threads  the threads it has to create
     * @param packages the packages it has to import that are forbidden otherwise
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record TestPermissionsDTO(
            @JsonPropertyDescription("The fully qualified name of a test class for all of its test cases, or Class#method for a single test case, exactly as listed in the tests.") String test,
            List<FileAccessDTO> files, List<NetworkAccessDTO> network, List<CommandAccessDTO> commands, List<ThreadAccessDTO> threads, List<PackageAccessDTO> packages) {

        /**
         * Replaces omitted lists by empty ones.
         */
        public TestPermissionsDTO {
            files = Objects.requireNonNullElse(files, List.of());
            network = Objects.requireNonNullElse(network, List.of());
            commands = Objects.requireNonNullElse(commands, List.of());
            threads = Objects.requireNonNullElse(threads, List.of());
            packages = Objects.requireNonNullElse(packages, List.of());
        }
    }

    /**
     * An access to a file or to a directory and everything below it.
     *
     * @param path      the path
     * @param read      whether files are read
     * @param overwrite whether existing files are overwritten
     * @param create    whether files are created
     * @param execute   whether files are executed
     * @param delete    whether files are deleted
     * @param reason    why the test needs the access
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record FileAccessDTO(@JsonPropertyDescription("A file or a directory, which includes everything below it. Never a wildcard.") String path, boolean read,
            boolean overwrite, boolean create, boolean execute, boolean delete, @JsonPropertyDescription("One sentence: why the test needs this access.") @Nullable String reason) {
    }

    /**
     * A connection to a network endpoint.
     *
     * @param host    the host
     * @param port    the port
     * @param open    whether connections are opened
     * @param send    whether data is sent
     * @param receive whether data is received
     * @param reason  why the test needs the connection
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record NetworkAccessDTO(@JsonPropertyDescription("A host name or an IP address. Never a wildcard.") String host,
            @JsonPropertyDescription("The port, from 1 to 65535.") int port, boolean open, boolean send, boolean receive,
            @JsonPropertyDescription("One sentence: why the test needs this connection.") @Nullable String reason) {
    }

    /**
     * The execution of a command.
     *
     * @param command   the command
     * @param arguments its arguments, which must match exactly and in this order
     * @param reason    why the test needs the command
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CommandAccessDTO(@JsonPropertyDescription("The command without its arguments.") String command,
            @JsonPropertyDescription("The arguments, exactly and in this order.") List<String> arguments,
            @JsonPropertyDescription("One sentence: why the test needs this command.") @Nullable String reason) {

        /**
         * Replaces omitted arguments by an empty list.
         */
        public CommandAccessDTO {
            arguments = Objects.requireNonNullElse(arguments, List.of());
        }
    }

    /**
     * The creation of threads.
     *
     * @param threadClass the class of the threads
     * @param maxThreads  how many of them are created at most
     * @param reason      why the test needs the threads
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ThreadAccessDTO(@JsonPropertyDescription("The fully qualified class of the threads, as the blocked access names it.") String threadClass,
            @JsonPropertyDescription("How many threads of this class are created at most.") int maxThreads,
            @JsonPropertyDescription("One sentence: why the test needs these threads.") @Nullable String reason) {
    }

    /**
     * The import of a package that is forbidden otherwise.
     *
     * @param packageName the package
     * @param reason      why the test needs the package
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record PackageAccessDTO(@JsonPropertyDescription("The fully qualified package.") String packageName,
            @JsonPropertyDescription("One sentence: why the test needs this package.") @Nullable String reason) {
    }

    /**
     * A blocked access that the model does not permit.
     *
     * @param test        the test in which the access was blocked, like {@link TestPermissionsDTO#test()}; null if it concerns no single test
     * @param access      what was blocked, e.g. {@code read /etc/passwd}
     * @param verdict     why it is not permitted
     * @param explanation what the instructor should know or do about it
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record AnswerFindingDTO(@JsonPropertyDescription("The test in which the access was blocked, written like the tests above, or null.") @Nullable String test,
            @JsonPropertyDescription("What was blocked, e.g. \"read /etc/passwd\".") String access, FindingVerdict verdict,
            @JsonPropertyDescription("One or two sentences: what the instructor should know or do about it.") @Nullable String explanation) {
    }
}

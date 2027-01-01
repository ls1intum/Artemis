package de.tum.cit.aet.artemis.sandbox.util;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;

import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileProblem;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyReadOnlyReason;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.CommandPermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.FilePermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.NetworkPermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.PackagePermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.ThreadPermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestBehaviorDTO;

/**
 * Converts an Ares policy file into the {@link SandboxPolicyDocumentDTO} the policy editor edits, and renders such a document back into a policy file.
 * <p>
 * The editor rewrites the whole file, so a file is only offered for editing if nothing but its formatting and its comments would get lost: it is read like
 * Ares reads it ({@link SecurityPolicySchema#readTree(String)}), converted into a document, rendered again, and the rendered file must read back as the
 * same tree. Otherwise it is shown read-only with the reason. Rendering keeps the comments of the file as far as it still contains what they describe, see
 * {@link PolicyFileComments}.
 * <p>
 * Rendering is deterministic: the keys follow the order of the Ares documentation, strings are double-quoted and escaped, and empty lists are written as
 * {@code [ ]} like in the templates. Whether a pinned Ares version accepts the rendered file is decided by
 * {@link de.tum.cit.aet.artemis.sandbox.domain.AresCompatibilityManifest} and {@link SecurityPolicySchema}, not here.
 */
public final class PolicyDocuments {

    /**
     * The result of reading a policy file for the editor.
     *
     * @param document  the document; absent if the file is shown read-only
     * @param reason    why it is shown read-only; absent if it can be edited
     * @param errorLine the 1-based line of the YAML error, only for {@link PolicyReadOnlyReason#YAML_ERROR}
     */
    public record Parsed(@Nullable SandboxPolicyDocumentDTO document, @Nullable PolicyReadOnlyReason reason, @Nullable Integer errorLine) {

        private static Parsed readOnly(PolicyReadOnlyReason reason) {
            return new Parsed(null, reason, null);
        }
    }

    static final String VERSION_KEY = "thisPolicyFileCompliesToThePolicyVersion";

    private static final String SUPERVISED_CODE_KEY = "regardingTheSupervisedCode";

    private static final String LANGUAGE_KEY = "theFollowingProgrammingLanguageConfigurationIsUsed";

    private static final String PACKAGE_KEY = "theSupervisedCodeUsesTheFollowingPackage";

    private static final String MAIN_CLASS_KEY = "theMainClassInsideThisPackageIs";

    private static final String TEST_CLASSES_KEY = "theFollowingClassesAreTestClasses";

    private static final String RESOURCES_KEY = "theFollowingResourceAccessesArePermitted";

    private static final String FILES_KEY = "regardingFileSystemInteractions";

    private static final String NETWORK_KEY = "regardingNetworkConnections";

    private static final String COMMANDS_KEY = "regardingCommandExecutions";

    private static final String THREADS_KEY = "regardingThreadCreations";

    private static final String PACKAGES_KEY = "regardingPackageImports";

    private static final String TIMEOUTS_KEY = "regardingTimeouts";

    private static final String PATH_KEY = "onThisPathAndAllPathsBelow";

    private static final String READ_KEY = "readAllFiles";

    private static final String OVERWRITE_KEY = "overwriteAllFiles";

    private static final String CREATE_KEY = "createAllFiles";

    private static final String EXECUTE_KEY = "executeAllFiles";

    private static final String DELETE_KEY = "deleteAllFiles";

    private static final String HOST_KEY = "onTheHost";

    private static final String PORT_KEY = "onThePort";

    private static final String OPEN_KEY = "openConnections";

    private static final String SEND_KEY = "sendData";

    private static final String RECEIVE_KEY = "receiveData";

    private static final String COMMAND_KEY = "executeTheCommand";

    private static final String ARGUMENTS_KEY = "withTheseArguments";

    private static final String THREAD_COUNT_KEY = "createTheFollowingNumberOfThreads";

    private static final String THREAD_CLASS_KEY = "ofThisClass";

    private static final String PACKAGE_IMPORT_KEY = "importTheFollowingPackage";

    private static final String TIMEOUT_KEY = "timeout";

    private static final BigInteger MAX_PORT = BigInteger.valueOf(65535);

    private static final BigInteger MAX_INT = BigInteger.valueOf(Integer.MAX_VALUE);

    private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);

    private static final Pattern POSITIVE_DECIMAL = Pattern.compile("[1-9]\\d*");

    private static final String INDENT = "  ";

    private PolicyDocuments() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Reads a policy file for the editor.
     *
     * @param policyPath the path of the file relative to the repository root
     * @param content    the content of the file; null if it cannot be read
     * @param problem    why the file cannot be read, if it cannot
     * @return the document, or why the file is shown read-only
     */
    public static Parsed parse(String policyPath, @Nullable String content, @Nullable PolicyFileProblem problem) {
        if (content == null) {
            if (problem == PolicyFileProblem.TOO_LARGE) {
                return Parsed.readOnly(PolicyReadOnlyReason.TOO_LARGE);
            }
            return Parsed.readOnly(problem == PolicyFileProblem.INVALID_PATH ? PolicyReadOnlyReason.INVALID_PATH : PolicyReadOnlyReason.MISSING);
        }
        Optional<Object> tree = SecurityPolicySchema.readTree(content);
        if (tree.isEmpty()) {
            return content.length() > SecurityPolicyYaml.MAX_POLICY_SIZE ? Parsed.readOnly(PolicyReadOnlyReason.TOO_LARGE)
                    : new Parsed(null, PolicyReadOnlyReason.YAML_ERROR, errorLine(content));
        }
        Optional<SandboxPolicyDocumentDTO> document = toDocument(policyPath, tree.get());
        if (document.isEmpty()) {
            return Parsed.readOnly(PolicyReadOnlyReason.UNSUPPORTED_CONTENT);
        }
        // Rewriting must keep everything Ares reads; only formatting and comments may differ. The comments do not change what Ares reads, so the rendering without
        // them is compared: with them, a policy close to the size limit could seem unreadable although an edit that keeps its size can still be saved.
        Optional<Object> rendered = SecurityPolicySchema.readTree(renderWithoutComments(document.get()));
        if (rendered.isEmpty() || !normalized(rendered.get()).equals(normalized(tree.get()))) {
            return Parsed.readOnly(PolicyReadOnlyReason.UNSUPPORTED_CONTENT);
        }
        if (listsAResourceTwice(document.get())) {
            return Parsed.readOnly(PolicyReadOnlyReason.DUPLICATE_RESOURCE);
        }
        return new Parsed(document.get(), null, null);
    }

    /**
     * The document a new policy starts with, so that it supervises the code of the exercise like the policy of the template.
     *
     * @param buildFiles  the build files of the tests repository
     * @param packageName the package of the exercise; null or blank if it has none
     * @return the language configuration of the build tool and the package, without a path and without permissions; empty if the build tool cannot be detected
     */
    public static Optional<SandboxPolicyDocumentDTO> newPolicyTemplate(BuildFiles buildFiles, @Nullable String packageName) {
        return TestRepositoryFiles.detectBuildTool(buildFiles.gradleBuild(), buildFiles.mavenPom())
                .map(buildTool -> new SandboxPolicyDocumentDTO("", buildTool.aresLanguageConfiguration(), packageName == null || packageName.isBlank() ? null : packageName, null,
                        List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), null));
    }

    /**
     * @return whether the document lists a resource more than once, with the identity the editor gives a permission: the path of a file, the host and port
     *         of an endpoint, the command with its arguments, the thread class and the package
     */
    private static boolean listsAResourceTwice(SandboxPolicyDocumentDTO document) {
        return hasDuplicates(document.files().stream().map(FilePermissionDTO::path))
                || hasDuplicates(document.network().stream().map(endpoint -> Arrays.asList(endpoint.host(), endpoint.port())))
                || hasDuplicates(document.commands().stream().map(command -> Stream.concat(Stream.of(command.command()), command.arguments().stream()).toList()))
                || hasDuplicates(document.threads().stream().map(ThreadPermissionDTO::threadClass))
                || hasDuplicates(document.packages().stream().map(PackagePermissionDTO::packageName));
    }

    private static boolean hasDuplicates(Stream<?> keys) {
        Set<Object> seen = new HashSet<>();
        return keys.anyMatch(key -> !seen.add(key));
    }

    /**
     * @return the 1-based line on which SnakeYAML reports the first error of the content; null if it reports none, e.g. because the content contains several
     *         documents
     */
    private static @Nullable Integer errorLine(String content) {
        try {
            SecurityPolicyYaml.newYaml().load(content);
            return null;
        }
        catch (MarkedYAMLException e) {
            return e.getProblemMark() == null ? null : e.getProblemMark().getLine() + 1;
        }
        catch (YAMLException _) {
            return null;
        }
    }

    /**
     * Removes null values and empty mappings, which the rendering omits, and empty lists of hidden or public tests, which a policy may omit, so a tree can be
     * compared with the tree of its rendering.
     */
    private static @Nullable Object normalized(@Nullable Object value) {
        if (value instanceof Map<?, ?> mapping) {
            Map<Object, Object> result = new LinkedHashMap<>();
            mapping.forEach((key, entry) -> {
                Object normalizedEntry = normalized(entry);
                boolean omittable = normalizedEntry instanceof Map<?, ?> nested && nested.isEmpty()
                        || normalizedEntry instanceof List<?> list && list.isEmpty() && PolicyTestBehavior.OPTIONAL_LISTS.contains(key);
                if (normalizedEntry != null && !omittable) {
                    result.put(key, normalizedEntry);
                }
            });
            return result;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(PolicyDocuments::normalized).toList();
        }
        return value;
    }

    private static Optional<SandboxPolicyDocumentDTO> toDocument(String policyPath, Object tree) {
        try {
            Map<?, ?> root = mapping(tree, Set.of(VERSION_KEY, SUPERVISED_CODE_KEY));
            Map<?, ?> code = mapping(root.get(SUPERVISED_CODE_KEY),
                    Set.of(LANGUAGE_KEY, PACKAGE_KEY, MAIN_CLASS_KEY, TEST_CLASSES_KEY, RESOURCES_KEY, PolicyTestBehavior.BEHAVIOR_KEY));
            Map<?, ?> resources = mapping(code.get(RESOURCES_KEY), Set.of(FILES_KEY, NETWORK_KEY, COMMANDS_KEY, THREADS_KEY, PACKAGES_KEY, TIMEOUTS_KEY));
            SandboxTestBehaviorDTO testBehavior = PolicyTestBehavior.read(code.get(PolicyTestBehavior.BEHAVIOR_KEY));
            // The rendering writes the format version that the test behavior needs, so a file of the other version would change.
            if (!formatVersion(testBehavior != null).equals(root.get(VERSION_KEY))) {
                return Optional.empty();
            }
            return Optional.of(new SandboxPolicyDocumentDTO(policyPath, text(code.get(LANGUAGE_KEY)), optionalText(code.get(PACKAGE_KEY)), optionalText(code.get(MAIN_CLASS_KEY)),
                    texts(code.get(TEST_CLASSES_KEY)), entries(resources.get(FILES_KEY), PolicyDocuments::filePermission),
                    entries(resources.get(NETWORK_KEY), testBehavior == null ? PolicyDocuments::networkPermission : PolicyDocuments::networkConnection),
                    entries(resources.get(COMMANDS_KEY), PolicyDocuments::commandPermission), entries(resources.get(THREADS_KEY), PolicyDocuments::threadPermission),
                    entries(resources.get(PACKAGES_KEY), entry -> new PackagePermissionDTO(text(mapping(entry, Set.of(PACKAGE_IMPORT_KEY)).get(PACKAGE_IMPORT_KEY)))),
                    entries(resources.get(TIMEOUTS_KEY), entry -> integer(mapping(entry, Set.of(TIMEOUT_KEY)).get(TIMEOUT_KEY), MAX_LONG).toString()), testBehavior));
        }
        catch (UnsupportedContentException _) {
            return Optional.empty();
        }
    }

    private static FilePermissionDTO filePermission(Object entry) {
        Map<?, ?> permission = mapping(entry, Set.of(PATH_KEY, READ_KEY, OVERWRITE_KEY, CREATE_KEY, EXECUTE_KEY, DELETE_KEY));
        return new FilePermissionDTO(text(permission.get(PATH_KEY)), flag(permission.get(READ_KEY)), flag(permission.get(OVERWRITE_KEY)), flag(permission.get(CREATE_KEY)),
                flag(permission.get(EXECUTE_KEY)), flag(permission.get(DELETE_KEY)));
    }

    private static NetworkPermissionDTO networkPermission(Object entry) {
        Map<?, ?> permission = mapping(entry, Set.of(HOST_KEY, PORT_KEY, OPEN_KEY, SEND_KEY, RECEIVE_KEY));
        return new NetworkPermissionDTO(text(permission.get(HOST_KEY)), integer(permission.get(PORT_KEY), MAX_PORT).intValue(), flag(permission.get(OPEN_KEY)),
                flag(permission.get(SEND_KEY)), flag(permission.get(RECEIVE_KEY)));
    }

    /** An endpoint of format version 2, which has no flags: the code may connect to it, send to it and receive from it. */
    private static NetworkPermissionDTO networkConnection(Object entry) {
        Map<?, ?> permission = mapping(entry, Set.of(HOST_KEY, PORT_KEY));
        return new NetworkPermissionDTO(text(permission.get(HOST_KEY)), integer(permission.get(PORT_KEY), MAX_PORT).intValue(), true, true, true);
    }

    private static CommandPermissionDTO commandPermission(Object entry) {
        Map<?, ?> permission = mapping(entry, Set.of(COMMAND_KEY, ARGUMENTS_KEY));
        return new CommandPermissionDTO(text(permission.get(COMMAND_KEY)), texts(permission.get(ARGUMENTS_KEY)));
    }

    private static ThreadPermissionDTO threadPermission(Object entry) {
        Map<?, ?> permission = mapping(entry, Set.of(THREAD_COUNT_KEY, THREAD_CLASS_KEY));
        return new ThreadPermissionDTO(text(permission.get(THREAD_CLASS_KEY)), integer(permission.get(THREAD_COUNT_KEY), MAX_INT).intValue());
    }

    /** Only format version 2 has test behavior settings. A policy without them stays in version 1, which every supported Ares release reads. */
    private static BigInteger formatVersion(boolean withTestBehavior) {
        return withTestBehavior ? BigInteger.TWO : BigInteger.ONE;
    }

    /** Thrown while converting a tree that uses a field or value the editor cannot represent. */
    static final class UnsupportedContentException extends RuntimeException {

        UnsupportedContentException() {
            super(null, null, false, false);
        }
    }

    static Map<?, ?> mapping(@Nullable Object value, Set<String> allowedKeys) {
        if (!(value instanceof Map<?, ?> mapping) || !allowedKeys.containsAll(mapping.keySet())) {
            throw new UnsupportedContentException();
        }
        return mapping;
    }

    static String text(@Nullable Object value) {
        if (!(value instanceof String text)) {
            throw new UnsupportedContentException();
        }
        return text;
    }

    static @Nullable String optionalText(@Nullable Object value) {
        return value == null ? null : text(value);
    }

    static List<String> texts(@Nullable Object value) {
        return entries(value, PolicyDocuments::text);
    }

    static boolean flag(@Nullable Object value) {
        if (!(value instanceof Boolean flag)) {
            throw new UnsupportedContentException();
        }
        return flag;
    }

    static BigInteger integer(@Nullable Object value, BigInteger maximum) {
        if (!(value instanceof BigInteger integer) || integer.signum() < 0 || integer.compareTo(maximum) > 0) {
            throw new UnsupportedContentException();
        }
        return integer;
    }

    /**
     * Whether a timeout is a positive long in plain decimal digits, which the policy file takes as it is.
     */
    private static boolean isTimeout(@Nullable String timeout) {
        return timeout != null && POSITIVE_DECIMAL.matcher(timeout).matches() && new BigInteger(timeout).compareTo(MAX_LONG) <= 0;
    }

    private static <T> List<T> entries(@Nullable Object value, Function<Object, T> converter) {
        if (!(value instanceof List<?> list)) {
            throw new UnsupportedContentException();
        }
        List<T> result = new ArrayList<>();
        for (Object entry : list) {
            result.add(converter.apply(entry));
        }
        return result;
    }

    /**
     * Renders a document into a policy file.
     *
     * @param document        the document
     * @param previousContent the current content of the file, whose comments are kept as described in {@link PolicyFileComments}; null for a new file
     * @return the content of the policy file; the current content as it is if the document holds the same values, e.g. when only the assignments of its tests
     *         change, so that nothing of the file is lost, such as a comment behind a value
     */
    public static String render(SandboxPolicyDocumentDTO document, @Nullable String previousContent) {
        String written = renderWithoutComments(document);
        if (previousContent != null) {
            Optional<SandboxPolicyDocumentDTO> previous = Optional.ofNullable(parse(document.policyPath(), previousContent, null).document());
            if (previous.map(PolicyDocuments::renderWithoutComments).filter(written::equals).isPresent()) {
                return previousContent;
            }
        }
        return PolicyFileComments.keep(previousContent, written);
    }

    private static String renderWithoutComments(SandboxPolicyDocumentDTO document) {
        String testBehavior = PolicyTestBehavior.render(document.testBehavior(), INDENT);
        boolean withFlags = testBehavior.isEmpty();
        StringBuilder yaml = new StringBuilder();
        yaml.append(VERSION_KEY).append(": ").append(formatVersion(!testBehavior.isEmpty())).append('\n');
        yaml.append(SUPERVISED_CODE_KEY).append(":\n");
        String code = INDENT;
        yaml.append(code).append(LANGUAGE_KEY).append(": ").append(document.languageConfiguration()).append('\n');
        if (document.supervisedPackage() != null) {
            yaml.append(code).append(PACKAGE_KEY).append(": ").append(quote(document.supervisedPackage())).append('\n');
        }
        if (document.mainClass() != null) {
            yaml.append(code).append(MAIN_CLASS_KEY).append(": ").append(quote(document.mainClass())).append('\n');
        }
        appendList(yaml, code, TEST_CLASSES_KEY, document.testClasses(), (entry, indent) -> indent + "- " + quote(entry) + "\n");
        yaml.append(code).append(RESOURCES_KEY).append(":\n");
        String resources = code + INDENT;
        appendList(yaml, resources, FILES_KEY, document.files(),
                (file, indent) -> indent + "- " + PATH_KEY + ": " + quote(file.path()) + "\n"
                        + flags(indent + INDENT,
                                Map.of(READ_KEY, file.read(), OVERWRITE_KEY, file.overwrite(), CREATE_KEY, file.create(), EXECUTE_KEY, file.execute(), DELETE_KEY, file.delete()),
                                READ_KEY, OVERWRITE_KEY, CREATE_KEY, EXECUTE_KEY, DELETE_KEY));
        appendList(yaml, resources, NETWORK_KEY, document.network(), (endpoint, indent) -> indent + "- " + HOST_KEY + ": " + quote(endpoint.host()) + "\n" + indent + INDENT
                + PORT_KEY + ": " + endpoint.port() + "\n"
                + (withFlags
                        ? flags(indent + INDENT, Map.of(OPEN_KEY, endpoint.open(), SEND_KEY, endpoint.send(), RECEIVE_KEY, endpoint.receive()), OPEN_KEY, SEND_KEY, RECEIVE_KEY)
                        : ""));
        appendList(yaml, resources, COMMANDS_KEY, document.commands(), (command, indent) -> indent + "- " + COMMAND_KEY + ": " + quote(command.command()) + "\n" + indent + INDENT
                + ARGUMENTS_KEY + ": [" + command.arguments().stream().map(PolicyDocuments::quote).collect(Collectors.joining(", ")) + "]\n");
        appendList(yaml, resources, THREADS_KEY, document.threads(), (thread, indent) -> indent + "- " + THREAD_COUNT_KEY + ": " + thread.maxThreads() + "\n" + indent + INDENT
                + THREAD_CLASS_KEY + ": " + quote(thread.threadClass()) + "\n");
        appendList(yaml, resources, PACKAGES_KEY, document.packages(), (permission, indent) -> indent + "- " + PACKAGE_IMPORT_KEY + ": " + quote(permission.packageName()) + "\n");
        appendList(yaml, resources, TIMEOUTS_KEY, document.timeouts(), (timeout, indent) -> indent + "- " + TIMEOUT_KEY + ": " + timeout + "\n");
        return yaml.append(testBehavior).toString();
    }

    /** Renders one list entry, starting at the given indentation and ending with a line break. */
    @FunctionalInterface
    private interface EntryRenderer<T> {

        String render(T entry, String indent);
    }

    private static <T> void appendList(StringBuilder yaml, String indent, String key, List<T> entries, EntryRenderer<T> renderer) {
        if (entries.isEmpty()) {
            yaml.append(indent).append(key).append(": [ ]\n");
            return;
        }
        yaml.append(indent).append(key).append(":\n");
        entries.forEach(entry -> yaml.append(renderer.render(entry, indent + INDENT)));
    }

    private static String flags(String indent, Map<String, Boolean> values, String... order) {
        StringBuilder rendered = new StringBuilder();
        for (String key : order) {
            rendered.append(indent).append(key).append(": ").append(values.get(key)).append('\n');
        }
        return rendered.toString();
    }

    /**
     * Quotes a string for YAML: double quotes, with backslashes, quotes and control characters escaped, so every value reads back exactly.
     */
    static String quote(String value) {
        StringBuilder quoted = new StringBuilder("\"");
        value.codePoints().forEach(codePoint -> {
            switch (codePoint) {
                case '"' -> quoted.append("\\\"");
                case '\\' -> quoted.append("\\\\");
                case '\n' -> quoted.append("\\n");
                case '\r' -> quoted.append("\\r");
                case '\t' -> quoted.append("\\t");
                default -> {
                    if (Character.isISOControl(codePoint) || codePoint == 0x2028 || codePoint == 0x2029 || codePoint == 0xFEFF) {
                        quoted.append(String.format("\\u%04x", codePoint));
                    }
                    else {
                        quoted.appendCodePoint(codePoint);
                    }
                }
            }
        });
        return quoted.append('"').toString();
    }

    /**
     * Names the value Ares most likely rejects in a policy that the rules of {@link SecurityPolicySchema} refuse. The rules only tell whether a policy is
     * valid, so the common cases are named and the rest is described in general.
     *
     * @param content the content of the policy file
     * @return the description of the values
     */
    public static String describeInvalidValues(String content) {
        Optional<SandboxPolicyDocumentDTO> document = Optional.ofNullable(parse("", content, null).document());
        List<String> testCases = document.map(SandboxPolicyDocumentDTO::testClasses).orElse(List.of()).stream().filter(entry -> entry.contains("#")).toList();
        if (!testCases.isEmpty()) {
            return "single test cases (" + String.join(", ", testCases) + ") in theFollowingClassesAreTestClasses";
        }
        return "a value that the rules of Ares " + SecurityPolicySchema.VERIFIED_ARES_VERSION + " do not accept";
    }

    /**
     * The entries of the file system and network permissions that grant nothing and that the previous version of the policy does not have: the editor does
     * not add such an entry, but keeps one that the policy has, which Ares accepts, so that an edit of something else does not fail on it.
     *
     * @param previous the policy before the change; null for a new one
     * @return a problem for each such entry
     */
    static List<String> newEntriesWithoutPermission(SandboxPolicyDocumentDTO document, @Nullable SandboxPolicyDocumentDTO previous) {
        List<String> problems = new ArrayList<>();
        for (FilePermissionDTO file : document.files()) {
            if (file != null && !(file.read() || file.overwrite() || file.create() || file.execute() || file.delete()) && (previous == null || !previous.files().contains(file))) {
                problems.add("The path " + file.path() + " grants no permission.");
            }
        }
        for (NetworkPermissionDTO endpoint : document.network()) {
            if (endpoint != null && !(endpoint.open() || endpoint.send() || endpoint.receive()) && (previous == null || !previous.network().contains(endpoint))) {
                problems.add("The endpoint " + endpoint.host() + ":" + endpoint.port() + " grants no permission.");
            }
        }
        return problems;
    }

    /**
     * Checks the values of a document that no Ares version accepts, independently of the pinned version.
     *
     * @param document the document
     * @return one message per problem; empty if there is none
     */
    static List<String> validate(SandboxPolicyDocumentDTO document) {
        List<String> problems = new ArrayList<>();
        if (isBlank(document.languageConfiguration()) || !isPlainToken(document.languageConfiguration())) {
            problems.add("The programming language configuration is missing.");
        }
        else if (!readsAsText(document.languageConfiguration())) {
            // The value is written without quotes, so YAML would read e.g. true as a boolean or 123 as a number, and the saved policy would be read-only.
            problems.add("The programming language configuration " + document.languageConfiguration() + " is not a name, e.g. a boolean or a number in YAML.");
        }
        validateTestClasses(document.testClasses(), problems);
        // An omitted list is empty, but a list may still contain an empty entry, e.g. files: [null], which has no fields to check.
        if (Stream.of(document.files(), document.network(), document.commands(), document.threads(), document.packages())
                .anyMatch(entries -> entries.stream().anyMatch(Objects::isNull))) {
            problems.add("A permission entry is empty.");
            return problems;
        }
        validateFiles(document.files(), problems);
        validateNetwork(document.network(), problems);
        validateCommands(document.commands(), problems);
        validateThreads(document.threads(), problems);
        for (PackagePermissionDTO permission : document.packages()) {
            if (isBlank(permission.packageName()) || containsWhitespace(permission.packageName())) {
                problems.add("A package of the package imports is not valid.");
            }
        }
        if (!document.timeouts().stream().allMatch(PolicyDocuments::isTimeout)) {
            problems.add("A timeout must be a positive whole number of at most " + Long.MAX_VALUE + ".");
        }
        if (document.testBehavior() != null) {
            PolicyTestBehavior.validate(document.testBehavior(), problems);
            if (!document.network().stream().allMatch(endpoint -> endpoint.open() && endpoint.send() && endpoint.receive())) {
                // Format version 2 would permit all three, so writing the endpoint would widen what the student code may do.
                problems.add("With test behavior settings, every network endpoint must permit opening connections, sending and receiving.");
            }
        }
        if (listsAResourceTwice(document)) {
            problems.add("A resource is listed more than once; the editor could not tell the entries apart afterwards.");
        }
        return problems;
    }

    private static void validateTestClasses(List<String> testClasses, List<String> problems) {
        Set<String> seenTestClasses = new HashSet<>();
        for (String testClass : testClasses) {
            if (isBlank(testClass) || containsWhitespace(testClass)) {
                problems.add("The test class entry \"" + testClass + "\" is not a valid name.");
            }
            else if (!seenTestClasses.add(testClass)) {
                problems.add("The test class " + testClass + " is listed twice.");
            }
        }
    }

    private static void validateFiles(List<FilePermissionDTO> files, List<String> problems) {
        for (FilePermissionDTO file : files) {
            if (isBlank(file.path()) || containsLineBreak(file.path())) {
                problems.add("A path of the file system permissions is empty.");
            }
        }
    }

    private static void validateNetwork(List<NetworkPermissionDTO> network, List<String> problems) {
        for (NetworkPermissionDTO endpoint : network) {
            if (isBlank(endpoint.host()) || containsWhitespace(endpoint.host())) {
                problems.add("A host of the network permissions is not valid.");
            }
            if (endpoint.port() < 0 || endpoint.port() > MAX_PORT.intValue()) {
                problems.add("The port " + endpoint.port() + " is not between 0 and 65535.");
            }
        }
    }

    private static void validateCommands(List<CommandPermissionDTO> commands, List<String> problems) {
        for (CommandPermissionDTO command : commands) {
            if (isBlank(command.command()) || containsLineBreak(command.command())
                    || command.arguments().stream().anyMatch(argument -> argument == null || containsLineBreak(argument))) {
                problems.add("A command of the command permissions is not valid.");
            }
        }
    }

    private static void validateThreads(List<ThreadPermissionDTO> threads, List<String> problems) {
        for (ThreadPermissionDTO thread : threads) {
            if (isBlank(thread.threadClass()) || containsWhitespace(thread.threadClass())) {
                problems.add("A class of the thread permissions is not valid.");
            }
            // Like the schema of Ares, which accepts 0, e.g. for a class whose threads the policy names without allowing any.
            if (thread.maxThreads() < 0) {
                problems.add("The number of threads of the class " + thread.threadClass() + " must not be negative.");
            }
        }
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.isBlank();
    }

    /** @return whether YAML reads the value, written without quotes, back as the same text */
    private static boolean readsAsText(String value) {
        try {
            return value.equals(SecurityPolicyYaml.newYaml().load(value));
        }
        catch (YAMLException _) {
            return false;
        }
    }

    private static boolean isPlainToken(String value) {
        return value.chars().allMatch(character -> Character.isLetterOrDigit(character) || character == '_');
    }

    private static boolean containsWhitespace(String value) {
        return value.chars().anyMatch(Character::isWhitespace);
    }

    private static boolean containsLineBreak(String value) {
        return value.chars().anyMatch(character -> character == '\n' || character == '\r' || character == 0);
    }
}

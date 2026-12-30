package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.AnswerFindingDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.CommandAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.FileAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.NetworkAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.PackageAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.TestPermissionsDTO;
import de.tum.cit.aet.artemis.sandbox.dto.PolicySuggestionAnswerDTO.ThreadAccessDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

/**
 * Checks the answer of the language model before anything is built from it. The answer is untrusted input: it may name tests that do not exist, hold values
 * no policy accepts, or grant far more than a test needs, by mistake or because a text in the repositories told the model to.
 * <p>
 * A checked answer names only tests of the tests repository that can use a policy, holds each test once and each resource of a test once, and grants nothing
 * with a wildcard: Ares reads {@code *} as every path, host, command, thread class or package and the port {@code 0} as every port, which an instructor can
 * still write into a policy by hand. Everything that is refused is reported as a problem, so that the model can be asked again with the problems.
 * <p>
 * A suggestion may not permit Ares itself, nor more threads of a class than {@link #MAX_THREADS}, which an instructor can still write into a policy by hand.
 * Accesses that a test may genuinely need but that are rarely meant, a shell or the internals of the JDK, are accepted with a warning that the instructor
 * reads before saving the suggestion.
 */
public final class PolicySuggestionAnswers {

    /** More tests, resources or findings than these are refused instead of cut, because a part of an answer is not what the model meant. */
    static final int MAX_TESTS = 200;

    static final int MAX_ACCESSES_PER_KIND = 30;

    static final int MAX_FINDINGS = 100;

    /** The longest name of a resource, e.g. a path or a command. */
    static final int MAX_NAME_LENGTH = 500;

    /** Longer reasons and explanations are cut: they are shown to the instructor and change nothing. */
    static final int MAX_REASON_LENGTH = 600;

    /** The most threads of one class a suggestion may permit; more are hardly needed by a test and let the student code exhaust the machine. */
    static final int MAX_THREADS = 100;

    /** How a problem with a path starts, e.g. {@code The path "/tmp/" must not ...}. */
    private static final String THE_PATH = "The path ";

    /** The package of Ares itself: permitting it, or a package that contains it, lets the student code reach the API of the sandbox. */
    private static final String ARES_PACKAGE = "de.tum.cit.ase.ares";

    /** How a problem names a test class, e.g. {@code The test class de.example.SortingTest}. */
    private static final String TEST_CLASS = "The test class ";

    /** Packages of the internals of the JDK and of reflection, through which the student code can get around the checks of the sandbox. */
    private static final List<String> INTERNAL_PACKAGES = List.of("sun", "com.sun", "jdk.internal", "java.lang.reflect", "java.lang.invoke");

    /**
     * Shells, which can start every other command, by their file name without {@code .exe}. A command counts as a shell if its executable or one of its
     * arguments, or a word of one, is one, so that a shell started through a launcher, e.g. {@code env sh}, {@code busybox sh} or {@code env -S "bash -c make"}, is
     * reported as well. This is a hint for the review, not a proof: a command without a warning can still start a shell, e.g. through an interpreter.
     */
    private static final List<String> SHELLS = List.of("sh", "ash", "bash", "zsh", "dash", "ksh", "csh", "tcsh", "fish", "cmd", "powershell", "pwsh");

    /** The problems reported at most, so that the next request to the model and the error shown to the instructor stay short. */
    static final int MAX_PROBLEMS = 20;

    private static final String WILDCARD = "*";

    private static final String NOT_A_WILDCARD = " must not be the wildcard *, which permits everything.";

    /**
     * A part of a path that Ares replaces by a directory of the machine that runs the tests, e.g. <code>${PROJECT_ROOT}</code>, <code>${user.home}</code> or
     * <code>${java.io.tmpdir}</code>. A path that consists of such parts alone permits the directory as a whole. Every part of this form counts, whether the
     * Ares version of the exercise replaces it or not.
     */
    private static final Pattern DIRECTORY_PLACEHOLDER = Pattern.compile("\\$\\{[^}]*}");

    /** A language configuration that is valid for every policy, to check the permissions of a test with the rules of a whole document. */
    private static final String ANY_LANGUAGE_CONFIGURATION = "JAVA";

    private PolicySuggestionAnswers() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * An answer after the check.
     *
     * @param answer   the answer in the form the policies are built from: without the parts that were refused
     * @param problems what was refused, one sentence each; empty if the whole answer can be used
     * @param warnings what the answer permits that the instructor should look at before saving it, one sentence each
     */
    public record Checked(PolicySuggestionAnswerDTO answer, List<String> problems, List<String> warnings) {

        /**
         * @return whether the whole answer can be used
         */
        public boolean isValid() {
            return problems.isEmpty();
        }
    }

    /**
     * Checks an answer against the tests of the repository and the rules for the values of a policy.
     *
     * @param answer    the answer of the model
     * @param structure the classes of the tests repository with their test cases
     * @return the checked answer with the problems
     */
    public static Checked check(PolicySuggestionAnswerDTO answer, SandboxTestStructureDTO structure) {
        List<String> problems = new ArrayList<>();
        Map<String, SandboxTestStructureDTO.TestClassDTO> classes = new LinkedHashMap<>();
        structure.testClasses().forEach(testClass -> classes.put(testClass.qualifiedName(), testClass));
        if (answer.tests().size() > MAX_TESTS) {
            problems.add("The answer lists " + answer.tests().size() + " tests; at most " + MAX_TESTS + " are accepted. Use a test class for all of its test cases.");
        }
        // A test the answer lists twice is checked once, with all of its accesses.
        Map<String, TestPermissionsDTO> listed = new LinkedHashMap<>();
        for (TestPermissionsDTO test : answer.tests().stream().limit(MAX_TESTS).toList()) {
            if (test == null || test.test() == null) {
                problems.add("An entry of tests names no test.");
                continue;
            }
            String entry = test.test().strip();
            entryProblem(classes, entry).ifPresentOrElse(problems::add, () -> listed.merge(entry, test, PolicySuggestionAnswers::joined));
        }
        List<TestPermissionsDTO> tests = new ArrayList<>();
        listed.forEach((entry, test) -> tests.add(checkedPermissions(entry, test, problems)));
        tests.removeIf(PolicySuggestionAnswers::grantsNothing);
        List<AnswerFindingDTO> findings = checkedFindings(answer.findings(), classes, problems);
        return new Checked(new PolicySuggestionAnswerDTO(List.copyOf(tests), findings), problems.stream().limit(MAX_PROBLEMS).toList(), warnings(tests));
    }

    /**
     * @param entry a test class or {@code Class#method}
     * @return why no policy can be assigned to the entry; empty if one can
     */
    private static Optional<String> entryProblem(Map<String, SandboxTestStructureDTO.TestClassDTO> classes, String entry) {
        SandboxTestStructureDTO.TestClassDTO testClass = classes.get(PolicyAssignments.testClassOf(entry));
        if (testClass == null || !testClass.testClass()) {
            return Optional.of("The tests repository has no test " + quoted(entry) + ". Use only the tests that are listed.");
        }
        if (testClass.switchedOff()) {
            return Optional.of(TEST_CLASS + testClass.qualifiedName() + " runs without the sandbox, so its tests cannot use a policy.");
        }
        int separator = entry.indexOf(PolicyAssignments.METHOD_SEPARATOR);
        if (separator < 0) {
            // A test class whose tests all lie in nested classes, e.g. jqwik groups, lists no test case of its own but is assigned as a whole.
            boolean noneAssignable = !testClass.testCases().isEmpty() && assignableCases(testClass).isEmpty();
            if (noneAssignable && testClass.nestedTests()) {
                // The policy of the class annotation, which the nested tests use, is no entry of a policy, since the own test methods all run without the
                // sandbox, so it cannot be changed with what the nested tests have.
                return Optional.of(TEST_CLASS + entry + " runs its own test methods without the sandbox, and its tests in nested classes, e.g. jqwik groups, "
                        + "use the policy of its class annotation, which cannot be changed here. Change that policy in the policy editor.");
            }
            return noneAssignable ? Optional.of(TEST_CLASS + entry + " has no test case that can use a policy.") : Optional.empty();
        }
        String testCase = entry.substring(separator + 1);
        if (!testClass.testCases().contains(testCase) && !testClass.inheritedCases().contains(testCase)) {
            return Optional.of("The tests repository has no test " + quoted(entry) + ". Use only the tests that are listed.");
        }
        if (testClass.fixedCases().contains(testCase)) {
            return Optional.of("The test " + entry + " runs without the sandbox, so it cannot use a policy.");
        }
        return Optional.empty();
    }

    /**
     * @param testClass a test class of the repository
     * @return the test cases of the class a policy can be assigned to, the inherited ones included, in their order
     */
    static List<String> assignableCases(SandboxTestStructureDTO.TestClassDTO testClass) {
        List<String> cases = new ArrayList<>(testClass.testCases());
        cases.removeAll(testClass.fixedCases());
        testClass.inheritedCases().stream().filter(inherited -> !cases.contains(inherited)).forEach(cases::add);
        return cases;
    }

    private static TestPermissionsDTO checkedPermissions(String entry, TestPermissionsDTO test, List<String> problems) {
        List<FileAccessDTO> files = checkedAccesses(entry, "files", test.files(), problems, PolicySuggestionAnswers::checkedFile, FileAccessDTO::path,
                PolicySuggestionAnswers::merged);
        List<NetworkAccessDTO> network = checkedAccesses(entry, "network connections", test.network(), problems, PolicySuggestionAnswers::checkedEndpoint,
                endpoint -> endpoint.host() + ":" + endpoint.port(), PolicySuggestionAnswers::merged);
        List<CommandAccessDTO> commands = checkedAccesses(entry, "commands", test.commands(), problems, PolicySuggestionAnswers::checkedCommand,
                command -> List.of(command.command(), command.arguments()), (first, _) -> first);
        List<ThreadAccessDTO> threads = checkedAccesses(entry, "thread classes", test.threads(), problems, PolicySuggestionAnswers::checkedThread, ThreadAccessDTO::threadClass,
                (first, second) -> new ThreadAccessDTO(first.threadClass(), Math.max(first.maxThreads(), second.maxThreads()), first.reason()));
        List<PackageAccessDTO> packages = checkedAccesses(entry, "packages", test.packages(), problems, PolicySuggestionAnswers::checkedPackage, PackageAccessDTO::packageName,
                (first, _) -> first);
        TestPermissionsDTO checked = new TestPermissionsDTO(entry, files, network, commands, threads, packages);
        // The rules of a policy document check what the checks above leave open, e.g. a host with a blank. A suggested access is new to the policy, so one that
        // grants nothing is refused like a new entry of the editor.
        SandboxPolicyDocumentDTO document = PolicySuggestionChanges.documentOf(ANY_LANGUAGE_CONFIGURATION, checked);
        PolicyDocuments.validate(document).forEach(problem -> problems.add(entry + ": " + problem));
        PolicyDocuments.newEntriesWithoutPermission(document, null).forEach(problem -> problems.add(entry + ": " + problem));
        return checked;
    }

    /**
     * Checks one access of a test.
     *
     * @param <T> the kind of access
     */
    @FunctionalInterface
    private interface AccessCheck<T> {

        /**
         * @param problems takes what is wrong with the access, as sentences that follow the name of the test
         * @return the access in its normalized form; empty if it is refused
         */
        Optional<T> check(T access, List<String> problems);
    }

    /**
     * Checks the accesses of one kind and keeps each resource once.
     *
     * @param identity what makes two accesses name the same resource
     * @param merge    joins two accesses to the same resource
     */
    private static <T> List<T> checkedAccesses(String entry, String kind, List<T> accesses, List<String> problems, AccessCheck<T> check, Function<T, Object> identity,
            BinaryOperator<T> merge) {
        if (accesses.size() > MAX_ACCESSES_PER_KIND) {
            problems.add(entry + ": " + accesses.size() + " " + kind + " are listed; at most " + MAX_ACCESSES_PER_KIND + " are accepted. Name a directory instead of its files.");
            return List.of();
        }
        Map<Object, T> byResource = new LinkedHashMap<>();
        for (T access : accesses) {
            if (access == null) {
                problems.add(entry + ": An entry of the " + kind + " is empty.");
                continue;
            }
            List<String> accessProblems = new ArrayList<>();
            check.check(access, accessProblems).ifPresent(valid -> byResource.merge(identity.apply(valid), valid, merge));
            accessProblems.forEach(problem -> problems.add(entry + ": " + problem));
        }
        return List.copyOf(byResource.values());
    }

    private static Optional<FileAccessDTO> checkedFile(FileAccessDTO file, List<String> problems) {
        Optional<String> path = name(file.path(), "A path", problems).flatMap(name -> normalizedPath(name, problems));
        return path.map(valid -> new FileAccessDTO(valid, file.read(), file.overwrite(), file.create(), file.execute(), file.delete(), reason(file.reason())));
    }

    /**
     * Brings a path into one form, so that the same file is not listed twice, and refuses the paths that permit far more than a test needs.
     *
     * @return the path without {@code .} segments, repeated or trailing separators; empty if it is refused
     */
    private static Optional<String> normalizedPath(String path, List<String> problems) {
        // Ares takes the path * for every path. It is refused wherever it stands, because "./*" or "*/" would be brought into that form below.
        if (path.contains(WILDCARD)) {
            problems.add("A path" + NOT_A_WILDCARD);
            return Optional.empty();
        }
        boolean absolute = path.startsWith("/");
        List<String> segments = Arrays.stream(path.split("/")).filter(segment -> !segment.isEmpty() && !segment.equals(".")).toList();
        if (segments.contains("..")) {
            problems.add(THE_PATH + quoted(path) + " must not contain \"..\".");
            return Optional.empty();
        }
        if (segments.isEmpty()) {
            problems.add(THE_PATH + quoted(path) + " names the whole " + (absolute ? "file system" : "project directory") + ". Name the files or a directory below it.");
            return Optional.empty();
        }
        if (segments.stream().allMatch(segment -> DIRECTORY_PLACEHOLDER.matcher(segment).matches())) {
            problems.add(THE_PATH + quoted(path) + " names a whole directory, e.g. the project directory. Name the files or a directory below it.");
            return Optional.empty();
        }
        return Optional.of((absolute ? "/" : "") + String.join("/", segments));
    }

    private static Optional<NetworkAccessDTO> checkedEndpoint(NetworkAccessDTO endpoint, List<String> problems) {
        Optional<String> host = name(endpoint.host(), "A host", problems);
        if (host.isPresent() && host.get().equals(WILDCARD)) {
            problems.add("A host" + NOT_A_WILDCARD);
            return Optional.empty();
        }
        if (endpoint.port() == 0) {
            problems.add("The port 0 of the host " + quoted(host.orElse("")) + " permits every port. Name the port.");
            return Optional.empty();
        }
        return host.map(valid -> new NetworkAccessDTO(valid, endpoint.port(), endpoint.open(), endpoint.send(), endpoint.receive(), reason(endpoint.reason())));
    }

    private static Optional<CommandAccessDTO> checkedCommand(CommandAccessDTO command, List<String> problems) {
        Optional<String> name = name(command.command(), "A command", problems);
        boolean wildcard = name.isPresent() && name.get().equals(WILDCARD) || command.arguments().contains(WILDCARD);
        if (wildcard) {
            problems.add("A command and its arguments" + NOT_A_WILDCARD);
            return Optional.empty();
        }
        if (command.arguments().stream().anyMatch(argument -> argument == null || argument.length() > MAX_NAME_LENGTH)) {
            problems.add("An argument of the command " + quoted(name.orElse("")) + " is missing or longer than " + MAX_NAME_LENGTH + " characters.");
            return Optional.empty();
        }
        return name.map(valid -> new CommandAccessDTO(valid, List.copyOf(command.arguments()), reason(command.reason())));
    }

    private static Optional<ThreadAccessDTO> checkedThread(ThreadAccessDTO thread, List<String> problems) {
        Optional<String> threadClass = name(thread.threadClass(), "A thread class", problems);
        if (threadClass.isPresent() && threadClass.get().equals(WILDCARD)) {
            problems.add("A thread class" + NOT_A_WILDCARD);
            return Optional.empty();
        }
        if (thread.maxThreads() > MAX_THREADS) {
            problems.add("The thread class " + quoted(threadClass.orElse("")) + " permits " + thread.maxThreads() + " threads; at most " + MAX_THREADS + " are accepted.");
            return Optional.empty();
        }
        return threadClass.map(valid -> new ThreadAccessDTO(valid, thread.maxThreads(), reason(thread.reason())));
    }

    private static Optional<PackageAccessDTO> checkedPackage(PackageAccessDTO permission, List<String> problems) {
        Optional<String> packageName = name(permission.packageName(), "A package", problems);
        if (packageName.isPresent() && packageName.get().equals(WILDCARD)) {
            problems.add("A package" + NOT_A_WILDCARD);
            return Optional.empty();
        }
        if (packageName.isPresent() && (isWithin(packageName.get(), ARES_PACKAGE) || isWithin(ARES_PACKAGE, packageName.get()))) {
            problems.add("The package " + quoted(packageName.get()) + " is or contains the package " + ARES_PACKAGE + " of Ares, which no policy may permit.");
            return Optional.empty();
        }
        return packageName.map(valid -> new PackageAccessDTO(valid, reason(permission.reason())));
    }

    /**
     * @param what what the value names, e.g. {@code A path}, to start the sentence of a problem
     * @return the value without surrounding blanks; empty if it is missing or too long
     */
    private static Optional<String> name(@Nullable String value, String what, List<String> problems) {
        if (value == null || value.isBlank()) {
            problems.add(what + " is missing.");
            return Optional.empty();
        }
        if (value.length() > MAX_NAME_LENGTH) {
            problems.add(what + " is longer than " + MAX_NAME_LENGTH + " characters.");
            return Optional.empty();
        }
        return Optional.of(value.strip());
    }

    private static @Nullable String reason(@Nullable String reason) {
        if (reason == null || reason.isBlank()) {
            return null;
        }
        String stripped = reason.strip();
        return stripped.length() > MAX_REASON_LENGTH ? stripped.substring(0, MAX_REASON_LENGTH) : stripped;
    }

    private static FileAccessDTO merged(FileAccessDTO first, FileAccessDTO second) {
        return new FileAccessDTO(first.path(), first.read() || second.read(), first.overwrite() || second.overwrite(), first.create() || second.create(),
                first.execute() || second.execute(), first.delete() || second.delete(), first.reason());
    }

    private static NetworkAccessDTO merged(NetworkAccessDTO first, NetworkAccessDTO second) {
        return new NetworkAccessDTO(first.host(), first.port(), first.open() || second.open(), first.send() || second.send(), first.receive() || second.receive(), first.reason());
    }

    /**
     * Joins the accesses of a test that the answer lists twice, before they are checked.
     */
    private static TestPermissionsDTO joined(TestPermissionsDTO first, TestPermissionsDTO second) {
        return new TestPermissionsDTO(first.test(), joined(first.files(), second.files()), joined(first.network(), second.network()), joined(first.commands(), second.commands()),
                joined(first.threads(), second.threads()), joined(first.packages(), second.packages()));
    }

    private static <T> List<T> joined(List<T> first, List<T> second) {
        List<T> joined = new ArrayList<>(first);
        joined.addAll(second);
        return joined;
    }

    /**
     * @return whether the package is the other one or lies below it, e.g. {@code java.lang.reflect} within {@code java.lang}, but not {@code java.langx}
     */
    private static boolean isWithin(String packageName, String other) {
        return packageName.equals(other) || packageName.startsWith(other + ".");
    }

    /**
     * @param tests the checked accesses of the tests
     * @return a sentence for each shell and each internal package of the JDK a test may access
     */
    private static List<String> warnings(List<TestPermissionsDTO> tests) {
        List<String> warnings = new ArrayList<>();
        for (TestPermissionsDTO test : tests) {
            test.commands().stream()
                    .filter(command -> isShell(command.command())
                            || command.arguments().stream().flatMap(argument -> Arrays.stream(argument.strip().split("\\s+"))).anyMatch(PolicySuggestionAnswers::isShell))
                    .forEach(command -> warnings.add(test.test() + ": The command " + quoted(command.command())
                            + " starts a shell, which can run every other command. Check that the test needs it and that its arguments run only what the test needs."));
            // A package that contains an internal one, e.g. jdk or java.lang, permits it as well.
            test.packages().stream().map(PackageAccessDTO::packageName)
                    .filter(packageName -> INTERNAL_PACKAGES.stream().anyMatch(internal -> isWithin(packageName, internal) || isWithin(internal, packageName)))
                    .forEach(packageName -> warnings.add(test.test() + ": The package " + quoted(packageName)
                            + " is or contains internals of the JDK or reflection, through which code can get around the sandbox."));
        }
        return List.copyOf(warnings);
    }

    /**
     * @return whether the executable or argument names a shell, by its file name without the directory and without {@code .exe}, in any case
     */
    private static boolean isShell(String command) {
        String fileName = command.substring(Math.max(command.lastIndexOf('/'), command.lastIndexOf('\\')) + 1).toLowerCase(Locale.ROOT);
        return SHELLS.contains(fileName.endsWith(".exe") ? fileName.substring(0, fileName.length() - ".exe".length()) : fileName);
    }

    private static boolean grantsNothing(TestPermissionsDTO test) {
        return test.files().isEmpty() && test.network().isEmpty() && test.commands().isEmpty() && test.threads().isEmpty() && test.packages().isEmpty();
    }

    private static List<AnswerFindingDTO> checkedFindings(List<AnswerFindingDTO> findings, Map<String, SandboxTestStructureDTO.TestClassDTO> classes, List<String> problems) {
        if (findings.size() > MAX_FINDINGS) {
            problems.add("The answer lists " + findings.size() + " findings; at most " + MAX_FINDINGS + " are accepted.");
        }
        List<AnswerFindingDTO> checked = new ArrayList<>();
        for (AnswerFindingDTO finding : findings.stream().limit(MAX_FINDINGS).filter(Objects::nonNull).toList()) {
            String test = finding.test() == null || finding.test().isBlank() ? null : finding.test().strip();
            if (test != null && !isKnownTest(classes, test)) {
                problems.add("A finding names the test " + quoted(test) + ", which the tests repository does not have. Use only the tests that are listed, or no test.");
            }
            else if (finding.verdict() == null || finding.access() == null || finding.access().isBlank()) {
                problems.add("A finding does not say what was blocked or why it is not permitted.");
            }
            else {
                checked.add(new AnswerFindingDTO(test, shortened(finding.access()), finding.verdict(), reason(finding.explanation())));
            }
        }
        return List.copyOf(checked);
    }

    /** A finding may also name a test that cannot use a policy, e.g. one that runs without the sandbox. */
    private static boolean isKnownTest(Map<String, SandboxTestStructureDTO.TestClassDTO> classes, String entry) {
        SandboxTestStructureDTO.TestClassDTO testClass = classes.get(PolicyAssignments.testClassOf(entry));
        int separator = entry.indexOf(PolicyAssignments.METHOD_SEPARATOR);
        if (testClass == null || separator < 0) {
            return testClass != null;
        }
        String testCase = entry.substring(separator + 1);
        return testClass.testCases().contains(testCase) || testClass.inheritedCases().contains(testCase);
    }

    private static String shortened(String text) {
        String stripped = text.strip();
        return stripped.length() > MAX_NAME_LENGTH ? stripped.substring(0, MAX_NAME_LENGTH) : stripped;
    }

    /** Quotes a value of the model in a problem and cuts it, so that a huge value does not fill the next request. */
    private static String quoted(String value) {
        return "\"" + (value.length() > 120 ? value.substring(0, 120) + "…" : value) + "\"";
    }
}

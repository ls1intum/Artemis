package de.tum.cit.aet.artemis.sandbox.util;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ErrorConstants;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFile;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileContent;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;

/**
 * The rules a change of the {@code SandboxPolicyService} has to follow: valid policy paths and documents, assignments that Ares can express with its
 * {@code @Policy} annotations, and the errors that refuse a change.
 */
public final class PolicyChangeRules {

    /** The entity name of the errors of the sandbox module, like {@code SandboxConfigurationService.ENTITY_NAME}. */
    static final String ENTITY_NAME = "sandbox";

    private static final Set<String> POLICY_FILE_EXTENSIONS = Set.of(".yaml", ".yml");

    /** The parameter of a refusal that lists its problems. */
    private static final String DETAILS_PARAMETER = "details";

    static final String THE_POLICY = "The policy ";

    private static final String THE_TEST_CLASS = "The test class ";

    private static final String THE_TEST = "The test ";

    /** The parameter of an error message that names a test class. */
    private static final String TEST_CLASS = "testClass";

    private PolicyChangeRules() {
    }

    /**
     * Checks the parts of a change that do not depend on the tests repository: every policy has valid values and a valid path, no path is listed twice, and
     * no policy file would be the directory of another one.
     *
     * @param change the change
     * @throws BadRequestAlertException if the change is not valid
     */
    public static void requireValidChange(SandboxPolicyChangeDTO change) {
        Set<String> paths = new HashSet<>();
        for (SandboxPolicyChangeDTO.PolicyChangeDTO policy : change.policies()) {
            String path = requireValidPolicy(policy);
            if (!paths.add(path)) {
                throw listedTwice(path);
            }
        }
        Set<String> removed = new HashSet<>();
        for (String removedPath : change.removedPolicyPaths()) {
            String path = requireValidPolicyPath(removedPath);
            // Also a path listed twice for removal, e.g. as P.yaml and ./P.yaml, which the preview would show as two deletions of one file.
            if (paths.contains(path) || !removed.add(path)) {
                throw listedTwice(path);
            }
        }
        // A policy file cannot be the directory of another one, e.g. policies.yaml and policies.yaml/Stress.yaml.
        for (String path : paths) {
            if (paths.stream().anyMatch(other -> other.startsWith(path + "/"))) {
                throw invalidPath(path, "is also the directory of another policy.");
            }
        }
    }

    /**
     * @return the valid path of the changed policy
     */
    private static String requireValidPolicy(SandboxPolicyChangeDTO.PolicyChangeDTO policy) {
        if (policy == null || policy.document() == null) {
            throw new BadRequestAlertException("A changed policy has no content.", ENTITY_NAME, "sandboxPolicyNoChange");
        }
        if (policy.assignedTests().stream().anyMatch(Objects::isNull)) {
            throw new BadRequestAlertException("A changed policy lists a test without a name.", ENTITY_NAME, "sandboxPolicyNoChange");
        }
        String path = requireValidPolicyPath(policy.document().policyPath());
        // A file name that starts or ends with a space looks like another file in every list. A policy that already has such a name keeps it until it is
        // renamed, so only a new or a renamed policy is refused.
        if (!path.equals(policy.previousPolicyPath() == null ? null : requireValidPolicyPath(policy.previousPolicyPath())) && hasPaddedName(path)) {
            throw invalidPath(path, "has a folder or file name that starts or ends with a space.");
        }
        List<String> problems = PolicyDocuments.validate(policy.document());
        if (!problems.isEmpty()) {
            throw invalidPolicy(path, problems);
        }
        return path;
    }

    /**
     * Refuses a permission entry that grants nothing and that the policy did not have before, see {@link PolicyDocuments#newEntriesWithoutPermission}.
     *
     * @param path            the validated path of the policy
     * @param document        the policy as the change writes it
     * @param previousContent the content of the policy before the change; null for a new one or one that cannot be read
     */
    public static void requireNoNewEntriesWithoutPermission(String path, SandboxPolicyDocumentDTO document, @Nullable String previousContent) {
        SandboxPolicyDocumentDTO previous = previousContent == null ? null : PolicyDocuments.parse(path, previousContent, null).document();
        List<String> problems = PolicyDocuments.newEntriesWithoutPermission(document, previous);
        if (!problems.isEmpty()) {
            throw invalidPolicy(path, problems);
        }
    }

    /**
     * A policy path must be valid for Ares, end with {@code .yaml} or {@code .yml}, and be writable as a plain string literal into a {@code @Policy}
     * annotation.
     *
     * @param policyPath the policy path as the client sent it
     * @return the normalized policy path
     * @throws BadRequestAlertException if the path is not valid
     */
    public static String requireValidPolicyPath(@Nullable String policyPath) {
        Optional<String> path = Optional.ofNullable(policyPath).flatMap(TestRepositoryFiles::validatePolicyPath)
                .filter(validPath -> POLICY_FILE_EXTENSIONS.stream().anyMatch(validPath::endsWith))
                .filter(validPath -> validPath.indexOf('"') < 0 && validPath.indexOf('\\') < 0 && validPath.chars().noneMatch(Character::isISOControl));
        return path.orElseThrow(() -> invalidPath(String.valueOf(policyPath), "is not valid."));
    }

    private static boolean hasPaddedName(String path) {
        return Arrays.stream(path.split("/"))
                .anyMatch(name -> !name.isEmpty() && (Character.isWhitespace(name.charAt(0)) || Character.isWhitespace(name.charAt(name.length() - 1))));
    }

    static String requireExistingPolicy(Map<String, PolicyFile> existing, String path) {
        if (!existing.containsKey(path)) {
            throw refused("No test uses the policy " + path + " in the tests repository.", "sandboxPolicyNotFound", Map.of("path", path));
        }
        return path;
    }

    /**
     * @param deleted the policy files the change deletes, which no longer block a path below them
     * @return whether a directory of the path is a file of the checkout instead, e.g. {@code notes.txt} in {@code notes.txt/SecurityPolicy.yaml}
     */
    static boolean liesBelowAFile(Path root, String path, Set<String> deleted) {
        for (Path parent = root.resolve(path).getParent(); parent != null && parent.startsWith(root) && !parent.equals(root); parent = parent.getParent()) {
            String relative = root.relativize(parent).toString().replace('\\', '/');
            if (Files.exists(parent, LinkOption.NOFOLLOW_LINKS) && !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS) && !deleted.contains(relative)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param path    the path of a rendered policy
     * @param content the rendered policy
     * @return the policy, if Ares and Artemis read it: at most {@link SecurityPolicyYaml#MAX_POLICY_SIZE} bytes in UTF-8, which text outside ASCII takes more of
     * @throws BadRequestAlertException if it is larger
     */
    public static String requireReadableSize(String path, String content) {
        if (content.getBytes(StandardCharsets.UTF_8).length > SecurityPolicyYaml.MAX_POLICY_SIZE) {
            throw refused(THE_POLICY + path + " would be larger than " + SecurityPolicyYaml.MAX_POLICY_SIZE / 1024 + " KiB, which is not read. Split it into several policies.",
                    "sandboxPolicyTooLarge", Map.of("path", path));
        }
        return content;
    }

    /**
     * @param testClass the test class whose test cases would get policies of their own
     * @return the refusal of a split whose method annotations cannot copy the {@code withinPath} of the class annotation, because it is no string literal
     */
    static BadRequestAlertException withinPathNotCopyable(String testClass) {
        return refused("The test cases of " + testClass + " cannot get policies of their own, because the withinPath of its @Policy annotation is no string literal."
                + " Write it as a literal first.", "sandboxPolicyWithinPathNotLiteral", Map.of(TEST_CLASS, testClass));
    }

    static BadRequestAlertException aresPackageShadowed(String testClass) {
        return refused("The test cases of " + testClass + " cannot get policies of their own, because a type named de shadows the package of the Ares @Policy"
                + " annotation that they would get. Rename that type first.", "sandboxPolicyAresPackageShadowed", Map.of(TEST_CLASS, testClass));
    }

    /** @return the refusal of a policy whose content is not valid, naming the problems */
    private static BadRequestAlertException invalidPolicy(String path, List<String> problems) {
        String details = String.join(" ", problems);
        return refused(THE_POLICY + path + " is not valid: " + details, "sandboxPolicyInvalid", Map.of("path", path, DETAILS_PARAMETER, details));
    }

    public static BadRequestAlertException fileExists(String path) {
        return refused("The file " + path + " already exists in the tests repository.", "sandboxPolicyFileExists", Map.of("path", path));
    }

    public static boolean holdsPolicy(PolicyFileContent content) {
        return content.problem() == null && content.content() != null && SecurityPolicyYaml.isPolicyShaped(content.content());
    }

    /**
     * The policy of every assigned test after the change: the policies the change does not touch keep their tests, and each listed policy gets the tests it
     * lists. A test can only use one policy, and a whole test class cannot be assigned together with one of its test cases.
     *
     * @param touched the paths in the repository of the policies the change rewrites, renames or deletes
     * @return the policy path by entry, see {@link PolicyAssignments}
     */
    static Map<String, String> requestedEntries(SandboxPolicyChangeDTO change, Map<String, PolicyAssignments.TestClass> testClasses, Set<String> touched) {
        Map<String, String> requested = new LinkedHashMap<>();
        for (PolicyAssignments.TestClass testClass : testClasses.values()) {
            testClass.entries().forEach((entry, path) -> {
                if (!touched.contains(path)) {
                    requested.put(entry, path);
                }
            });
        }
        for (SandboxPolicyChangeDTO.PolicyChangeDTO policy : change.policies()) {
            String path = requireValidPolicyPath(policy.document().policyPath());
            Set<String> declared = new HashSet<>(policy.document().testClasses());
            for (String entry : policy.assignedTests()) {
                requireAssignable(testClasses, entry, path, declared);
                String other = requested.put(entry, path);
                if (other != null && !other.equals(path)) {
                    throw assignedTwice(entry, other, path);
                }
            }
        }
        requireNoTestCaseOfAnAssignedClass(requested);
        return requested;
    }

    /**
     * @param path     the policy the test is assigned to
     * @param declared the test classes the policy declares
     */
    private static void requireAssignable(Map<String, PolicyAssignments.TestClass> testClasses, String entry, String path, Set<String> declared) {
        PolicyAssignments.TestClass testClass = testClasses.get(PolicyAssignments.testClassOf(entry));
        if (testClass == null || !PolicyAssignments.isValidEntry(testClass, entry)) {
            throw refused("The tests repository has no test " + entry + ".", "sandboxPolicyUnknownTest", Map.of("test", entry));
        }
        if (!testClass.active()) {
            throw refused(THE_TEST_CLASS + testClass.qualifiedName() + " runs without the sandbox, so its tests cannot use a policy.", "sandboxPolicyTestSwitchedOff",
                    Map.of(TEST_CLASS, testClass.qualifiedName()));
        }
        if (PolicyAssignments.isSwitchedOffEntry(testClass, entry)) {
            throw refused(THE_TEST + entry + " runs without the sandbox, so it cannot use a policy.", "sandboxPolicyTestCaseSwitchedOff", Map.of("test", entry));
        }
        if (!declared.contains(testClass.qualifiedName())) {
            throw refused(THE_POLICY + path + " does not declare the test class " + testClass.qualifiedName() + " of its test " + entry + ".", "sandboxPolicyTestClassNotDeclared",
                    Map.of("path", path, TEST_CLASS, testClass.qualifiedName()));
        }
    }

    /**
     * A whole test class cannot be assigned together with one of its test cases.
     */
    private static void requireNoTestCaseOfAnAssignedClass(Map<String, String> requested) {
        Map<String, String> wholeClasses = new HashMap<>();
        requested.forEach((entry, path) -> {
            if (entry.indexOf(PolicyAssignments.METHOD_SEPARATOR) < 0) {
                wholeClasses.put(entry, path);
            }
        });
        requested.forEach((entry, path) -> {
            String wholeClass = wholeClasses.get(PolicyAssignments.testClassOf(entry));
            if (wholeClass != null && !entry.equals(PolicyAssignments.testClassOf(entry))) {
                throw assignedTwice(entry, wholeClass, path);
            }
        });
    }

    /**
     * The test classes whose assignments change, with their new assignments. A class annotation that points to a renamed or deleted file changes too, even if
     * none of the test cases used it. Refuses a change that would drop a policy of test methods the editor cannot assign one by one.
     *
     * @param requested the policy path of every assigned test after the change, by entry, see {@link #requestedEntries}
     * @param vacated   the paths the change frees: deleted policies and the old paths of renamed ones
     */
    static List<PolicyAssignments.TestClass> reassignedTestClasses(Map<String, PolicyAssignments.TestClass> testClasses, Map<String, String> requested, Set<String> vacated) {
        List<PolicyAssignments.TestClass> reassigned = new ArrayList<>();
        for (PolicyAssignments.TestClass testClass : testClasses.values()) {
            Map<String, String> entries = new LinkedHashMap<>();
            requested.forEach((entry, path) -> {
                if (PolicyAssignments.testClassOf(entry).equals(testClass.qualifiedName())) {
                    entries.put(entry, path);
                }
            });
            boolean pointsToVacated = testClass.classPolicyPath() != null && vacated.contains(testClass.classPolicyPath());
            if (testClass.active() && (pointsToVacated || !entries.equals(testClass.entries()))) {
                requireClassBoundTestsTogether(testClass, entries);
                PolicyAssignments.TestClass assigned = testClass.with(entries);
                requireNoTestCaseFallsBackToTheClassPolicy(testClass, entries, assigned);
                requireKeptOverloadPolicy(testClass, assigned);
                requireKeptInheritedPolicy(testClass, assigned);
                requireKeptPolicyOfSubclasses(testClass, assigned);
                reassigned.add(assigned);
            }
        }
        return reassigned;
    }

    /**
     * The inherited test methods of a class and its test methods that share a name cannot have an annotation of their own, so they all use the policy of the
     * class annotation: unless the whole class is assigned, they are assigned to one policy together, or none of them is.
     *
     * @param entries the requested entries of the class
     */
    private static void requireClassBoundTestsTogether(PolicyAssignments.TestClass testClass, Map<String, String> entries) {
        if (entries.containsKey(testClass.qualifiedName())) {
            return;
        }
        Set<String> classBound = new TreeSet<>(testClass.overloaded());
        classBound.addAll(testClass.inheritedTests());
        Set<String> paths = new HashSet<>();
        int requested = 0;
        for (String testCase : classBound) {
            String path = entries.get(testClass.qualifiedName() + PolicyAssignments.METHOD_SEPARATOR + testCase);
            if (path != null) {
                paths.add(path);
                requested++;
            }
        }
        if (requested > 0 && (requested < classBound.size() || paths.size() > 1)) {
            throw refused(THE_TEST_CLASS + testClass.qualifiedName() + " runs inherited test methods or test methods that share a name, which all use the policy of"
                    + " its class annotation. Assign them to one policy together.", "sandboxPolicyClassBoundTestsSplit", Map.of(TEST_CLASS, testClass.qualifiedName()));
        }
    }

    /**
     * A class annotation that keeps a policy for the class-bound test cases, see {@link PolicyAssignments.TestClass#isClassBound(String)}, gives it to every
     * test case without an annotation of its own as well, so each of them has to be assigned: a test case the change releases would silently keep that
     * policy instead of the strict default one.
     *
     * @param entries the requested entries of the class
     */
    private static void requireNoTestCaseFallsBackToTheClassPolicy(PolicyAssignments.TestClass testClass, Map<String, String> entries, PolicyAssignments.TestClass assigned) {
        String classPolicyPath = assigned.classPolicyPath();
        if (classPolicyPath == null || entries.containsKey(testClass.qualifiedName())) {
            return;
        }
        for (String testCase : testClass.testCases()) {
            String entry = testClass.qualifiedName() + PolicyAssignments.METHOD_SEPARATOR + testCase;
            if (!testClass.isClassBound(testCase) && !testClass.switchedOff().contains(testCase) && !assigned.defaultMethods().contains(testCase) && !entries.containsKey(entry)) {
                throw refused(
                        THE_TEST + entry + " would keep the policy " + classPolicyPath + " of its class annotation, which its inherited test methods or test"
                                + " methods that share a name use. Assign it to a policy, or change the annotations in the repository.",
                        "sandboxPolicyTestKeepsClassPolicy", Map.of("test", entry, "path", classPolicyPath, TEST_CLASS, testClass.qualifiedName()));
            }
        }
    }

    /**
     * The test methods a class inherits from another test class are not among its test cases, so they cannot be assigned one by one; they follow its class
     * annotation, which therefore must not lose its policy file unnoticed. Only a class the editor shows as assigned as a whole may be released completely;
     * releasing some of its test cases, or the last one the editor shows of a class assigned case by case, would release the inherited ones as well.
     */
    private static void requireKeptInheritedPolicy(PolicyAssignments.TestClass testClass, PolicyAssignments.TestClass assigned) {
        String classPolicyPath = testClass.classPolicyPath();
        boolean releasedAsAWhole = testClass.entries().containsKey(testClass.qualifiedName()) && assigned.methodPolicyPaths().isEmpty();
        if (testClass.inheritedTests().isEmpty() || classPolicyPath == null || assigned.classPolicyPath() != null || releasedAsAWhole) {
            return;
        }
        throw refused(
                THE_TEST_CLASS + testClass.qualifiedName() + " inherits test methods that use the policy " + classPolicyPath
                        + " through its class annotation, which would lose it. Keep them assigned to a policy, assign the whole class, or release it completely.",
                "sandboxPolicyInheritedTestsLosePolicy", Map.of(TEST_CLASS, testClass.qualifiedName(), "path", classPolicyPath));
    }

    /**
     * Ares applies the annotation of a test method also when a subclass runs the method it inherits, before the annotation of the subclass. Changing the
     * annotation of a test method that another test class runs without an override would therefore also change the policy of that subclass, which the
     * editor shows as assigned on its own. A method every subclass overrides runs with the annotations of the override, so its own may change, e.g. lose a
     * redundant policy path when the class is renamed as a whole.
     */
    private static void requireKeptPolicyOfSubclasses(PolicyAssignments.TestClass testClass, PolicyAssignments.TestClass assigned) {
        boolean keptForSubclasses = testClass.runBySubclasses().stream()
                .allMatch(method -> Objects.equals(assigned.methodPolicyPaths().get(method), testClass.methodPolicyPaths().get(method))
                        && assigned.defaultMethods().contains(method) == testClass.defaultMethods().contains(method));
        if (keptForSubclasses) {
            return;
        }
        throw refused("Other test classes extend " + testClass.qualifiedName() + " and run its test methods with their policy. Assign its whole test class to a policy instead.",
                "sandboxPolicyTestsOfSubclassesChange", Map.of(TEST_CLASS, testClass.qualifiedName()));
    }

    /**
     * Test methods that share a name cannot be assigned one by one; they follow the class annotation, which therefore must not lose its policy file under
     * them unnoticed, e.g. when the file is renamed while the class is assigned case by case.
     */
    private static void requireKeptOverloadPolicy(PolicyAssignments.TestClass testClass, PolicyAssignments.TestClass assigned) {
        String classPolicyPath = testClass.classPolicyPath();
        // A class assigned as a whole shows the overloads as part of it, so releasing it completely is what the instructor asked for; keeping only some of its
        // test cases would release the overloads as well, which the editor cannot show one by one.
        boolean releasedAsAWhole = testClass.entries().containsKey(testClass.qualifiedName()) && assigned.methodPolicyPaths().isEmpty();
        // The annotations are read by the name of the method, so whether every overload has one of its own is unknown; any of them may use the class policy.
        if (classPolicyPath == null || assigned.classPolicyPath() != null || releasedAsAWhole || testClass.overloaded().isEmpty()) {
            return;
        }
        String overload = testClass.overloaded().stream().sorted().findFirst().orElseThrow();
        throw refused(
                THE_TEST_CLASS + testClass.qualifiedName() + " has several test methods called " + overload + ", which can use the policy " + classPolicyPath
                        + " of the class only through the class annotation, which would lose it. Keep them assigned to a policy, assign the whole class, or change these"
                        + " annotations in the repository.",
                "sandboxPolicyOverloadsLosePolicy", Map.of(TEST_CLASS, testClass.qualifiedName(), "test", overload, "path", classPolicyPath));
    }

    private static BadRequestAlertException assignedTwice(String test, String first, String second) {
        return refused(THE_TEST + test + " is assigned to the policies " + first + " and " + second + ".", "sandboxPolicyTestAssignedTwice",
                Map.of("test", test, "first", first, "second", second));
    }

    public static BadRequestAlertException versionIncompatible(@Nullable String frameworkVersion, List<String> problems) {
        return refused("The pinned Ares version " + frameworkVersion + " does not accept the policy: " + String.join("; ", problems), "sandboxPolicyVersionIncompatible",
                Map.of("version", Objects.requireNonNullElse(frameworkVersion, ""), DETAILS_PARAMETER, String.join("; ", problems)));
    }

    /**
     * @return the error that refuses a request; the client shows its translation with the parameters, so the message names the translation
     */
    static BadRequestAlertException listedTwice(String path) {
        return refused(THE_POLICY + path + " is listed twice.", "sandboxPolicyDuplicate", Map.of("path", path));
    }

    /**
     * @param languageConfiguration the language configuration of a policy, e.g. {@code JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION}
     * @return whether Ares enforces the policy through instrumentation, which also checks the calls of the student code into libraries and needs the Ares
     *         agent
     */
    static boolean usesInstrumentation(@Nullable String languageConfiguration) {
        return languageConfiguration != null && languageConfiguration.endsWith("_INSTRUMENTATION");
    }

    /**
     * @param path    the policy path
     * @param problem what is wrong with the path, a sentence that follows it
     * @return the error that refuses the path
     */
    public static BadRequestAlertException invalidPath(String path, String problem) {
        return refused("The policy path " + path + " " + problem, "sandboxPolicyInvalidPath", Map.of("path", path));
    }

    static BadRequestAlertException refused(String defaultMessage, String errorKey, Map<String, Object> params) {
        return new BadRequestAlertException(ErrorConstants.PARAMETERIZED_TYPE, defaultMessage, ENTITY_NAME, errorKey, Map.of("message", "error." + errorKey, "params", params));
    }
}

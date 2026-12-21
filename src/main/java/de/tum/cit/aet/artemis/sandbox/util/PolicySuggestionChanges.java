package de.tum.cit.aet.artemis.sandbox.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.domain.BuildTool;
import de.tum.cit.aet.artemis.sandbox.domain.PolicySuggestionAnswer.TestPermissions;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.CommandPermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.FilePermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.NetworkPermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.PackagePermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO.ThreadPermissionDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

/**
 * Builds the change of the security policies that gives each test the resource accesses a checked answer of the language model names. The model only says
 * what a test needs; which policy files are written and which tests use them is decided here, the same way for every answer:
 * <ul>
 * <li>A test keeps everything its policy permits and gets what it needs in addition. A test whose policy already permits what it needs is not changed.</li>
 * <li>Tests that use the same policy and need the same end up in one policy. If these are all tests of their policy, the policy itself is changed; otherwise a
 * new policy is written next to it and the tests are moved to it, so that no other test gets more than before.</li>
 * <li>The test cases of a class that cannot have a {@code @Policy} annotation of their own, see {@link PolicyAssignments}, follow the class annotation, so
 * they all get what any of them needs.</li>
 * </ul>
 * Whether the tests repository accepts the change, e.g. the rules of {@link PolicyChangeRules} for inherited test methods, is checked like for a change of the
 * policy editor.
 */
public final class PolicySuggestionChanges {

    private static final String NEW_POLICY_NAME = "SecurityPolicy";

    private static final String NEW_POLICY_EXTENSION = ".yaml";

    /** How a problem names a test class, e.g. {@code The test class de.example.SortingTest}. */
    private static final String TEST_CLASS = "The test class ";

    /** The highest number of a new policy file, so that a repository that ignores every name ends the search, see {@link #newPath}. */
    private static final int MAX_NEW_POLICY_NUMBER = 1000;

    private PolicySuggestionChanges() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * A test that a change assigns to a policy or releases from one.
     *
     * @param entry      a test class for all of its test cases, or {@code Class#method} for a single test case
     * @param policyPath the path of the policy
     * @param assigned   whether the test uses the policy after the change; otherwise it no longer does
     */
    public record AssignmentChange(String entry, String policyPath, boolean assigned) {
    }

    /**
     * What is built from an answer.
     *
     * @param change            the change of the policies; null if the policies already permit everything the answer names, or if there are problems
     * @param policyPathsByTest the policies that the test cases of each test of the answer use after the change, by the test as the answer names it
     * @param assignmentChanges the tests the change assigns to another policy
     * @param problems          why no change can be built, one sentence each
     */
    public record Built(@Nullable SandboxPolicyChangeDTO change, Map<String, List<String>> policyPathsByTest, List<AssignmentChange> assignmentChanges, List<String> problems) {
    }

    /**
     * The resource accesses of a policy or of a test, each resource once. Two of them are equal if they permit the same, in any order.
     */
    private record Access(Map<String, FilePermissionDTO> files, Map<String, NetworkPermissionDTO> network, Map<List<String>, CommandPermissionDTO> commands,
            Map<String, ThreadPermissionDTO> threads, Map<String, PackagePermissionDTO> packages) {

        private static final Access NONE = of(List.of(), List.of(), List.of(), List.of(), List.of());

        private static Access of(SandboxPolicyDocumentDTO document) {
            return of(document.files(), document.network(), document.commands(), document.threads(), document.packages());
        }

        private static Access of(List<FilePermissionDTO> files, List<NetworkPermissionDTO> network, List<CommandPermissionDTO> commands, List<ThreadPermissionDTO> threads,
                List<PackagePermissionDTO> packages) {
            Access access = new Access(new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>(), new LinkedHashMap<>());
            files.forEach(file -> access.files.merge(file.path(), file, Access::both));
            network.forEach(endpoint -> access.network.merge(endpoint.host() + " " + endpoint.port(), endpoint, Access::both));
            commands.forEach(command -> {
                List<String> key = new ArrayList<>(List.of(command.command()));
                key.addAll(command.arguments());
                access.commands.putIfAbsent(key, command);
            });
            threads.forEach(thread -> access.threads.merge(thread.threadClass(), thread,
                    (first, second) -> new ThreadPermissionDTO(first.threadClass(), Math.max(first.maxThreads(), second.maxThreads()))));
            packages.forEach(permission -> access.packages.putIfAbsent(permission.packageName(), permission));
            return access;
        }

        /**
         * @return everything this and the other access permit, in the order of this one, followed by what only the other one permits
         */
        private Access plus(Access other) {
            return of(joined(files.values(), other.files.values()), joined(network.values(), other.network.values()), joined(commands.values(), other.commands.values()),
                    joined(threads.values(), other.threads.values()), joined(packages.values(), other.packages.values()));
        }

        private static <T> List<T> joined(Iterable<T> first, Iterable<T> second) {
            List<T> joined = new ArrayList<>();
            first.forEach(joined::add);
            second.forEach(joined::add);
            return joined;
        }

        private static FilePermissionDTO both(FilePermissionDTO first, FilePermissionDTO second) {
            return new FilePermissionDTO(first.path(), first.read() || second.read(), first.overwrite() || second.overwrite(), first.create() || second.create(),
                    first.execute() || second.execute(), first.delete() || second.delete());
        }

        private static NetworkPermissionDTO both(NetworkPermissionDTO first, NetworkPermissionDTO second) {
            return new NetworkPermissionDTO(first.host(), first.port(), first.open() || second.open(), first.send() || second.send(), first.receive() || second.receive());
        }

        private SandboxPolicyDocumentDTO in(SandboxPolicyDocumentDTO document, String policyPath, List<String> testClasses) {
            return new SandboxPolicyDocumentDTO(policyPath, document.languageConfiguration(), document.supervisedPackage(), document.mainClass(), testClasses,
                    List.copyOf(files.values()), List.copyOf(network.values()), List.copyOf(commands.values()), List.copyOf(threads.values()), List.copyOf(packages.values()),
                    document.timeouts());
        }
    }

    /**
     * The test cases that use one policy and end up with the same accesses.
     *
     * @param basePath the policy they use; null if they use the strict default policy of Ares, without a policy file
     * @param target   what their policy permits after the change
     */
    private record Group(@Nullable String basePath, Access target) {
    }

    /**
     * @param languageConfiguration the language configuration of the document
     * @param test                  the accesses of a test
     * @return a policy document that permits the accesses, without a path and without test classes, e.g. to check its values
     */
    static SandboxPolicyDocumentDTO documentOf(String languageConfiguration, TestPermissions test) {
        return new SandboxPolicyDocumentDTO("", languageConfiguration, null, null, List.of(),
                test.files().stream().map(file -> new FilePermissionDTO(file.path(), file.read(), file.overwrite(), file.create(), file.execute(), file.delete())).toList(),
                test.network().stream().map(endpoint -> new NetworkPermissionDTO(endpoint.host(), endpoint.port(), endpoint.open(), endpoint.send(), endpoint.receive())).toList(),
                test.commands().stream().map(command -> new CommandPermissionDTO(command.command(), command.arguments())).toList(),
                test.threads().stream().map(thread -> new ThreadPermissionDTO(thread.threadClass(), thread.maxThreads())).toList(),
                test.packages().stream().map(permission -> new PackagePermissionDTO(permission.packageName())).toList(), List.of());
    }

    /**
     * Builds the change that gives the tests of a checked answer what they need.
     *
     * @param policies  the policies of the commit the change is based on
     * @param structure the test classes of that commit
     * @param tests     the accesses each test needs, checked by {@link PolicySuggestionAnswers#check}
     * @param pathTaken whether a file of the tests repository already has a path, so that no new policy is written over it
     * @return the change with the policies the tests use afterwards, or the problems
     */
    public static Built build(SandboxPoliciesDTO policies, SandboxTestStructureDTO structure, List<TestPermissions> tests, Predicate<String> pathTaken) {
        Assignments assignments = new Assignments(policies, structure);
        List<String> problems = new ArrayList<>();
        addNestedTestsProblems(assignments, tests, problems);
        Map<Group, List<String>> groups = groups(assignments, needsByTestCase(assignments, tests), problems);
        if (!problems.isEmpty()) {
            return new Built(null, Map.of(), List.of(), List.copyOf(problems));
        }
        Map<Group, String> paths;
        try {
            paths = paths(assignments, groups, pathTaken);
        }
        catch (NoFreePathException e) {
            return new Built(null, Map.of(), List.of(), List.of(e.getMessage()));
        }
        // The test cases that move to another policy than the one they use.
        Map<String, String> moved = new LinkedHashMap<>();
        groups.forEach((group, testCases) -> {
            if (!paths.get(group).equals(group.basePath())) {
                testCases.forEach(testCase -> moved.put(testCase, paths.get(group)));
            }
        });
        List<String> splitProblems = new ArrayList<>();
        Map<String, List<String>> entries = entriesAfter(assignments, moved, splitProblems);
        if (!splitProblems.isEmpty()) {
            return new Built(null, Map.of(), List.of(), List.copyOf(splitProblems));
        }
        List<SandboxPolicyChangeDTO.PolicyChangeDTO> changed = new ArrayList<>();
        List<AssignmentChange> assignmentChanges = new ArrayList<>();
        for (SandboxPoliciesDTO.PolicyDTO policy : policies.policies()) {
            Group inPlace = groups.keySet().stream().filter(group -> policy.policyPath().equals(group.basePath()) && policy.policyPath().equals(paths.get(group))).findFirst()
                    .orElse(null);
            changeExisting(policy, inPlace, entries, changed, assignmentChanges);
        }
        paths.forEach((group, path) -> {
            if (!path.equals(group.basePath())) {
                addNew(assignments, policies, group, path, entries.getOrDefault(path, List.of()), changed, assignmentChanges);
            }
        });
        SandboxPolicyChangeDTO change = changed.isEmpty() ? null : new SandboxPolicyChangeDTO(policies.baseCommitHash(), null, List.copyOf(changed), List.of());
        return new Built(change, policyPathsByTest(assignments, tests, moved), List.copyOf(assignmentChanges), List.of());
    }

    /**
     * Changes an existing policy: its access if its group stays in it, and its entries if the change reassigns them.
     *
     * @param inPlace the group that stays in the policy and changes its access; null if none does
     * @param entries the entries of each policy after the change
     */
    private static void changeExisting(SandboxPoliciesDTO.PolicyDTO policy, @Nullable Group inPlace, Map<String, List<String>> entries,
            List<SandboxPolicyChangeDTO.PolicyChangeDTO> changed, List<AssignmentChange> assignmentChanges) {
        Optional<List<String>> reassigned = reassignedTests(policy, entries);
        if (policy.document() == null || (inPlace == null && reassigned.isEmpty())) {
            return;
        }
        List<String> assigned = reassigned.orElse(policy.assignedTests());
        Access access = inPlace != null ? inPlace.target() : Access.of(policy.document());
        List<String> testClasses = declaredTestClasses(policy.document().testClasses(), assigned, extraClasses(policy));
        changed.add(new SandboxPolicyChangeDTO.PolicyChangeDTO(policy.policyPath(), access.in(policy.document(), policy.policyPath(), testClasses), assigned));
        policy.assignedTests().stream().filter(entry -> !assigned.contains(entry)).forEach(entry -> assignmentChanges.add(new AssignmentChange(entry, policy.policyPath(), false)));
        assigned.stream().filter(entry -> !policy.assignedTests().contains(entry)).forEach(entry -> assignmentChanges.add(new AssignmentChange(entry, policy.policyPath(), true)));
    }

    /**
     * A policy of an exercise whose tests repository changed its build tool, e.g. from Gradle to Maven, may keep its language configuration where it is
     * edited, but a new policy has to name the build tool the repository uses now, so a policy split off from it names that one, with the same analysis and
     * enforcement, e.g. {@code JAVA_USING_MAVEN_ARCHUNIT_AND_INSTRUMENTATION} for {@code JAVA_USING_GRADLE_ARCHUNIT_AND_INSTRUMENTATION}.
     *
     * @param newPolicyTemplate the template for new policies, which names the build tool of the repository; null if it is not recognized
     */
    private static SandboxPolicyDocumentDTO withCurrentBuildTool(SandboxPolicyDocumentDTO document, @Nullable SandboxPolicyDocumentDTO newPolicyTemplate) {
        Optional<String> current = newPolicyTemplate == null ? Optional.empty() : buildToolPrefix(newPolicyTemplate.languageConfiguration());
        Optional<String> named = buildToolPrefix(document.languageConfiguration());
        if (current.isEmpty() || named.isEmpty() || current.equals(named)) {
            return document;
        }
        String languageConfiguration = current.get() + document.languageConfiguration().substring(named.get().length());
        return new SandboxPolicyDocumentDTO(document.policyPath(), languageConfiguration, document.supervisedPackage(), document.mainClass(), document.testClasses(),
                document.files(), document.network(), document.commands(), document.threads(), document.packages(), document.timeouts());
    }

    /** @return the part of a Java language configuration that names the build tool, e.g. {@code JAVA_USING_GRADLE_}; empty for another one */
    private static Optional<String> buildToolPrefix(@Nullable String languageConfiguration) {
        return Arrays.stream(BuildTool.values()).map(tool -> "JAVA_USING_" + tool.name() + "_")
                .filter(prefix -> languageConfiguration != null && languageConfiguration.startsWith(prefix)).findFirst();
    }

    /**
     * Adds a new policy for a group that moves out of its policy, based on that policy, or on the template for new policies if the group used none.
     *
     * @param path     the path of the new policy
     * @param assigned the entries the new policy assigns
     */
    private static void addNew(Assignments assignments, SandboxPoliciesDTO policies, Group group, String path, List<String> assigned,
            List<SandboxPolicyChangeDTO.PolicyChangeDTO> changed, List<AssignmentChange> assignmentChanges) {
        SandboxPoliciesDTO.PolicyDTO base = group.basePath() == null ? null : assignments.policy(group.basePath());
        SandboxPolicyDocumentDTO template = base != null ? withCurrentBuildTool(base.document(), policies.newPolicyTemplate()) : policies.newPolicyTemplate();
        List<String> testClasses = declaredTestClasses(template.testClasses(), assigned, base == null ? List.of() : extraClasses(base));
        changed.add(new SandboxPolicyChangeDTO.PolicyChangeDTO(null, group.target().in(template, path, testClasses), assigned));
        assigned.forEach(entry -> assignmentChanges.add(new AssignmentChange(entry, path, true)));
    }

    /**
     * @param entries the entries of the policies after the change, see {@link #entriesAfter}
     * @return the tests the policy lists after the change, if they are other tests than before; the same tests in another order are no change
     */
    private static Optional<List<String>> reassignedTests(SandboxPoliciesDTO.PolicyDTO policy, Map<String, List<String>> entries) {
        return Optional.ofNullable(entries.get(policy.policyPath())).filter(after -> !new HashSet<>(after).equals(new HashSet<>(policy.assignedTests())));
    }

    /**
     * Which policy each test case uses in the commit the change is based on.
     */
    private static final class Assignments {

        private final Map<String, SandboxTestStructureDTO.TestClassDTO> classes = new TreeMap<>();

        private final Map<String, SandboxPoliciesDTO.PolicyDTO> policies = new LinkedHashMap<>();

        /** The policy of each entry, see {@link PolicyAssignments}. */
        private final Map<String, String> pathsByEntry = new LinkedHashMap<>();

        private final boolean canCreatePolicies;

        private Assignments(SandboxPoliciesDTO policies, SandboxTestStructureDTO structure) {
            structure.testClasses().stream().filter(testClass -> testClass.testClass() && !testClass.switchedOff())
                    .forEach(testClass -> classes.put(testClass.qualifiedName(), testClass));
            policies.policies().forEach(policy -> {
                this.policies.put(policy.policyPath(), policy);
                policy.assignedTests().forEach(entry -> pathsByEntry.put(entry, policy.policyPath()));
            });
            canCreatePolicies = policies.newPolicyTemplate() != null;
        }

        private SandboxPoliciesDTO.PolicyDTO policy(String path) {
            return policies.get(path);
        }

        /**
         * @param testCase a test case as {@code Class#method}
         * @return the path of the policy it uses; null if it uses none
         */
        private @Nullable String pathOf(String testCase) {
            String ofClass = pathsByEntry.get(PolicyAssignments.testClassOf(testCase));
            return ofClass != null ? ofClass : pathsByEntry.get(testCase);
        }

        /**
         * @param entry a test class or {@code Class#method}
         * @return the test cases of the entry a policy can be assigned to, each as {@code Class#method}; for a test class whose tests all lie in nested
         *         classes, e.g. jqwik groups, the class itself, which is assigned as a whole
         */
        private List<String> testCasesOf(String entry) {
            SandboxTestStructureDTO.TestClassDTO testClass = classes.get(PolicyAssignments.testClassOf(entry));
            if (testClass == null) {
                return List.of();
            }
            if (entry.indexOf(PolicyAssignments.METHOD_SEPARATOR) >= 0) {
                return List.of(entry);
            }
            if (testClass.testCases().isEmpty() && testClass.inheritedCases().isEmpty()) {
                return List.of(entry);
            }
            return PolicySuggestionAnswers.assignableCases(testClass).stream().map(testCase -> entry + PolicyAssignments.METHOD_SEPARATOR + testCase).toList();
        }

        /**
         * @return the test cases that use a policy, each as {@code Class#method}
         */
        private Set<String> testCasesUsing(String policyPath) {
            Set<String> testCases = new LinkedHashSet<>();
            policies.get(policyPath).assignedTests().forEach(entry -> {
                List<String> ofEntry = testCasesOf(entry);
                // A test of a class that the structure does not list still uses the policy, so the policy is never taken to be free of other tests.
                testCases.addAll(ofEntry.isEmpty() ? List.of(entry) : ofEntry);
            });
            // The tests in nested classes use the policy of their class annotation, which no entry shows where the test methods of the class have policies of
            // their own, so they count as one more test of it, which no group of changing test cases contains.
            classes.values().stream().filter(testClass -> testClass.nestedTests() && policyPath.equals(testClass.nestedPolicyPath()))
                    .forEach(testClass -> testCases.add(nestedTestsOf(testClass.qualifiedName())));
            return testCases;
        }
    }

    /**
     * What each test case needs. A test class of the answer stands for all of its test cases, and the test cases that follow the class annotation, also those
     * a subclass runs or those of a class with tests in nested classes, get what any of them needs.
     *
     * @return the accesses by test case, as {@code Class#method}, in the order of the answer
     */
    private static Map<String, Access> needsByTestCase(Assignments assignments, List<TestPermissions> tests) {
        Map<String, Access> needs = new LinkedHashMap<>();
        for (TestPermissions test : tests) {
            Access access = Access.of(documentOf("", test));
            assignments.testCasesOf(test.test()).forEach(testCase -> needs.merge(testCase, access, Access::plus));
        }
        for (SandboxTestStructureDTO.TestClassDTO testClass : assignments.classes.values()) {
            Set<String> classBound = new LinkedHashSet<>(testClass.overloadedCases());
            classBound.addAll(testClass.inheritedCases());
            // A subclass runs some test methods with their annotations, which therefore must not change, so the class can only change as a whole, see
            // PolicyChangeRules. Tests of nested classes, e.g. jqwik groups, follow the class annotation, which a test method that moves would take with it.
            if (!testClass.subclassCases().isEmpty() || testClass.nestedTests()) {
                classBound.addAll(testClass.testCases());
            }
            classBound.removeAll(testClass.fixedCases());
            List<String> bound = classBound.stream().map(testCase -> testClass.qualifiedName() + PolicyAssignments.METHOD_SEPARATOR + testCase).toList();
            bound.stream().map(needs::get).filter(Objects::nonNull).reduce(Access::plus).ifPresent(shared -> bound.forEach(testCase -> needs.put(testCase, shared)));
        }
        return needs;
    }

    /**
     * A request for a test class as a whole is also one for its tests in nested classes, e.g. jqwik groups, which use the policy of its class annotation. That
     * policy changes with the test methods of the class only where they all use it as well; where they use other policies, a request that the nested
     * policy does not permit cannot be met here, also if the policies of the test methods permit it already.
     *
     * @param problems takes the classes whose nested tests would stay without what the request asks for
     */
    private static void addNestedTestsProblems(Assignments assignments, List<TestPermissions> tests, List<String> problems) {
        Map<String, Access> wholeClassNeeds = new LinkedHashMap<>();
        tests.stream().filter(test -> test.test().indexOf(PolicyAssignments.METHOD_SEPARATOR) < 0)
                .forEach(test -> wholeClassNeeds.merge(test.test(), Access.of(documentOf("", test)), Access::plus));
        wholeClassNeeds.forEach((testClass, need) -> {
            SandboxTestStructureDTO.TestClassDTO structure = assignments.classes.get(testClass);
            if (structure == null || !structure.nestedTests()) {
                return;
            }
            String nestedPolicy = structure.nestedPolicyPath();
            SandboxPoliciesDTO.PolicyDTO policy = nestedPolicy == null ? null : assignments.policy(nestedPolicy);
            Access base = policy == null || policy.document() == null ? Access.NONE : Access.of(policy.document());
            boolean followedByTestMethods = assignments.testCasesOf(testClass).stream().allMatch(testCase -> Objects.equals(assignments.pathOf(testCase), nestedPolicy));
            if (!followedByTestMethods && !base.plus(need).equals(base)) {
                problems.add(TEST_CLASS + testClass + " has tests in nested classes, e.g. jqwik groups, which use the policy "
                        + (nestedPolicy == null ? "of its class annotation" : nestedPolicy + " of its class annotation")
                        + ", and its test methods use other policies, so that policy cannot be changed here for what its tests need. Change it in the policy editor.");
            }
        });
    }

    /**
     * Groups the test cases whose policy has to change by their policy and what it has to permit afterwards.
     *
     * @param problems takes the reasons why a test case cannot get what it needs
     * @return the test cases of each group, in the order of the answer
     */
    private static Map<Group, List<String>> groups(Assignments assignments, Map<String, Access> needs, List<String> problems) {
        Map<Group, List<String>> groups = new LinkedHashMap<>();
        needs.forEach((testCase, need) -> {
            String basePath = assignments.pathOf(testCase);
            SandboxPolicyDocumentDTO document = basePath == null ? null : assignments.policy(basePath).document();
            if (basePath != null && document == null) {
                problems.add("The policy " + basePath + " of the test " + testCase
                        + " cannot be changed here, because the policy editor shows it read-only. Change it in the repository.");
                return;
            }
            Access base = document == null ? Access.NONE : Access.of(document);
            Access target = base.plus(need);
            if (target.equals(base)) {
                return;
            }
            if (basePath == null && !assignments.canCreatePolicies) {
                problems.add("The test " + testCase + " uses no policy file, and a new one cannot be created, because the build tool of the tests repository is not recognized.");
                return;
            }
            groups.computeIfAbsent(new Group(basePath, target), _ -> new ArrayList<>()).add(testCase);
        });
        return groups;
    }

    /**
     * Chooses the policy file of each group. If every test case of a policy changes, the largest of its groups keeps the file, so that the file does not stay
     * behind without a test; every other group gets a new file next to it.
     *
     * @return the path of the policy of each group
     */
    private static Map<Group, String> paths(Assignments assignments, Map<Group, List<String>> groups, Predicate<String> pathTaken) {
        Map<Group, String> paths = new LinkedHashMap<>();
        Set<String> taken = new HashSet<>(assignments.policies.keySet());
        String firstPolicy = assignments.policies.keySet().stream().findFirst().orElse("");
        for (String basePath : assignments.policies.keySet()) {
            List<Group> ofBase = groups.keySet().stream().filter(group -> basePath.equals(group.basePath())).toList();
            Set<String> changing = new HashSet<>();
            ofBase.forEach(group -> changing.addAll(groups.get(group)));
            // The tests in nested classes move with their class annotation, so they change where all test methods of their class do.
            assignments.classes.values().stream().filter(testClass -> testClass.nestedTests() && basePath.equals(testClass.nestedPolicyPath()))
                    .filter(testClass -> movesWhole(changing, assignments.testCasesOf(testClass.qualifiedName())))
                    .forEach(testClass -> changing.add(nestedTestsOf(testClass.qualifiedName())));
            if (!ofBase.isEmpty() && changing.containsAll(assignments.testCasesUsing(basePath))) {
                // Of several groups of the same size, the first one in the order of the answer.
                Group largest = ofBase.stream().max(Comparator.comparingInt(group -> groups.get(group).size())).orElseThrow();
                paths.put(largest, basePath);
            }
        }
        for (Group group : groups.keySet()) {
            if (!paths.containsKey(group)) {
                String sibling = group.basePath() != null ? group.basePath() : firstPolicy;
                String path = newPath(sibling.substring(0, sibling.lastIndexOf('/') + 1), taken, pathTaken);
                taken.add(path);
                paths.put(group, path);
            }
        }
        // The groups in the order of the answer, whichever of them kept its file.
        Map<Group, String> ordered = new LinkedHashMap<>();
        groups.keySet().forEach(group -> ordered.put(group, paths.get(group)));
        return ordered;
    }

    /**
     * @param classTargets the test cases of a class a policy can be assigned to; empty if none can, e.g. where all of its test methods switch the sandbox off
     * @return whether all of them change, so that the tests in nested classes change with their class annotation; never for a class without such test cases,
     *         whose nested tests nothing asked a change for
     */
    private static boolean movesWhole(Set<String> changing, List<String> classTargets) {
        return !classTargets.isEmpty() && changing.containsAll(classTargets);
    }

    /** @return the name of the tests in the nested classes of a test class as one test of its policy, see {@link Assignments#testCasesUsing}; no test case has it */
    private static String nestedTestsOf(String testClass) {
        return testClass + "#<nested>";
    }

    /**
     * @param directory the directory of the new policy with its trailing separator; empty for the root of the repository
     * @return the first free path of {@code SecurityPolicy2.yaml}, {@code SecurityPolicy3.yaml}, ..., the file names the policy editor gives its new policies
     * @throws NoFreePathException if none up to {@link #MAX_NEW_POLICY_NUMBER} is free
     */
    private static String newPath(String directory, Set<String> taken, Predicate<String> pathTaken) {
        for (int number = 2; number <= MAX_NEW_POLICY_NUMBER; number++) {
            String path = directory + NEW_POLICY_NAME + number + NEW_POLICY_EXTENSION;
            if (!taken.contains(path) && !pathTaken.test(path)) {
                return path;
            }
        }
        throw new NoFreePathException(directory);
    }

    /** No new policy file can be added next to the policy whose tests are split, e.g. because Git ignores every candidate name there. */
    private static final class NoFreePathException extends RuntimeException {

        private NoFreePathException(String directory) {
            super("No new policy file can be added in " + (directory.isEmpty() ? "the root of the tests repository" : directory) + ": " + NEW_POLICY_NAME + "2"
                    + NEW_POLICY_EXTENSION + " to " + NEW_POLICY_NAME + MAX_NEW_POLICY_NUMBER + NEW_POLICY_EXTENSION
                    + " exist or are ignored by Git, e.g. by an entry in .gitignore. Allow one of them and suggest again.");
        }
    }

    /**
     * The tests each policy lists after the test cases moved. Only the classes with a moved test case are listed anew: a class that was assigned as a whole
     * and moves as a whole stays one entry, so that test cases added to it later use its policy, and every other class is listed by its test cases.
     *
     * @param moved    the new policy of each moved test case
     * @param problems takes the classes that cannot be listed anew without a loss, e.g. one with tests in nested classes whose test methods split
     * @return the entries by the path of their policy, for every policy whose entries change and for the new ones
     */
    private static Map<String, List<String>> entriesAfter(Assignments assignments, Map<String, String> moved, List<String> problems) {
        Set<String> affected = new LinkedHashSet<>();
        moved.keySet().forEach(testCase -> affected.add(PolicyAssignments.testClassOf(testCase)));
        Map<String, List<String>> entries = new LinkedHashMap<>();
        assignments.policies.forEach((path, policy) -> {
            List<String> kept = policy.assignedTests().stream().filter(entry -> !affected.contains(PolicyAssignments.testClassOf(entry))).toList();
            if (kept.size() < policy.assignedTests().size()) {
                entries.put(path, new ArrayList<>(kept));
            }
        });
        for (String testClass : affected) {
            addEntriesOf(assignments, moved, testClass, entries, problems);
        }
        return entries;
    }

    /**
     * Lists the tests of one class with a moved test case: as one entry of the class if all of its tests end up with one policy and it is to be kept whole,
     * otherwise by its test cases.
     */
    private static void addEntriesOf(Assignments assignments, Map<String, String> moved, String testClass, Map<String, List<String>> entries, List<String> problems) {
        List<String> testCases = assignments.testCasesOf(testClass);
        Map<String, String> pathsAfter = new LinkedHashMap<>();
        for (String testCase : testCases) {
            String path = moved.getOrDefault(testCase, assignments.pathOf(testCase));
            if (path != null) {
                pathsAfter.put(testCase, path);
            }
        }
        Set<String> distinct = new HashSet<>(pathsAfter.values());
        // A class whose test methods a subclass runs keeps their annotations only as a whole, also if it named no policy file before, and so does one with
        // tests in nested classes, which use the policy of the class annotation.
        SandboxTestStructureDTO.TestClassDTO structure = assignments.classes.get(testClass);
        boolean runBySubclasses = structure != null && !structure.subclassCases().isEmpty();
        boolean nestedTests = structure != null && structure.nestedTests();
        boolean classEntry = assignments.pathsByEntry.containsKey(testClass);
        boolean wholeClass = (classEntry || runBySubclasses || nestedTests) && distinct.size() == 1 && pathsAfter.size() == testCases.size();
        if (nestedTests) {
            Optional<String> problem = nestedTestsProblem(assignments, testClass, structure.nestedPolicyPath(), wholeClass);
            if (problem.isPresent()) {
                problems.add(problem.get());
                return;
            }
        }
        if (wholeClass) {
            entries.computeIfAbsent(distinct.iterator().next(), _ -> new ArrayList<>()).add(testClass);
        }
        else {
            pathsAfter.forEach((testCase, path) -> entries.computeIfAbsent(path, _ -> new ArrayList<>()).add(testCase));
        }
    }

    /**
     * The class annotation gives its policy to the tests in nested classes, which moves with the class as a whole. That keeps what they may do only if each
     * test method of the class used that policy before, so that the moved policy is based on it, e.g. not where a test method has an annotation of its own,
     * also one without a policy file.
     *
     * @return why the class cannot be listed anew without taking the policy from its nested tests; empty if it can
     */
    private static Optional<String> nestedTestsProblem(Assignments assignments, String testClass, @Nullable String nestedPolicy, boolean wholeClass) {
        if (assignments.testCasesOf(testClass).stream().anyMatch(testCase -> !Objects.equals(assignments.pathOf(testCase), nestedPolicy))) {
            return Optional.of(TEST_CLASS + testClass + " has tests in nested classes, e.g. jqwik groups, which use the policy of its class annotation, and its "
                    + "test methods use other policies, so that policy would not be kept for the nested tests. Change the class in the policy editor.");
        }
        if (!wholeClass) {
            return Optional.of(TEST_CLASS + testClass + " has tests in nested classes, e.g. jqwik groups, which use the policy of its class annotation, and its "
                    + "test methods would end up with different policies, so it cannot be changed without taking that policy from the nested tests. Name the test "
                    + "class as a whole, with what all of its tests need.");
        }
        return Optional.empty();
    }

    /**
     * The test classes a policy declares that are no classes of its tests, e.g. a helper class of the tests. They stay declared when the tests change.
     */
    private static List<String> extraClasses(SandboxPoliciesDTO.PolicyDTO policy) {
        Set<String> classesOfTests = new HashSet<>();
        policy.assignedTests().forEach(entry -> classesOfTests.add(PolicyAssignments.testClassOf(entry)));
        return policy.document().testClasses().stream().filter(testClass -> testClass.indexOf(PolicyAssignments.METHOD_SEPARATOR) < 0 && !classesOfTests.contains(testClass))
                .toList();
    }

    /**
     * The test classes a policy declares, like the policy editor decides it: the classes of its tests and its extra classes. The classes the committed
     * document lists keep their position, so that an unchanged list renders unchanged, and new ones follow in alphabetical order.
     *
     * @param previous     the classes the document lists
     * @param tests        the tests the policy lists after the change
     * @param extraClasses the classes that stay declared without a test, see {@link #extraClasses}
     */
    private static List<String> declaredTestClasses(List<String> previous, List<String> tests, List<String> extraClasses) {
        Set<String> declared = new LinkedHashSet<>();
        tests.forEach(entry -> declared.add(PolicyAssignments.testClassOf(entry)));
        declared.addAll(extraClasses);
        // A declaration of single test cases, e.g. pkg.Test#first, stays as it is while its class is still declared.
        List<String> kept = previous.stream().filter(testClass -> declared.contains(PolicyAssignments.testClassOf(testClass))).toList();
        List<String> result = new ArrayList<>(kept);
        declared.stream().filter(testClass -> !kept.contains(testClass)).sorted().forEach(result::add);
        return List.copyOf(result);
    }

    /**
     * @return the policies that the test cases of each test of the answer use after the change, by the test as the answer names it; a test whose test cases
     *         use no policy file has none
     */
    private static Map<String, List<String>> policyPathsByTest(Assignments assignments, List<TestPermissions> tests, Map<String, String> moved) {
        Map<String, List<String>> paths = new LinkedHashMap<>();
        for (TestPermissions test : tests) {
            Set<String> ofTest = new LinkedHashSet<>();
            for (String testCase : assignments.testCasesOf(test.test())) {
                String path = moved.getOrDefault(testCase, assignments.pathOf(testCase));
                if (path != null) {
                    ofTest.add(path);
                }
            }
            paths.put(test.test(), List.copyOf(ofTest));
        }
        return paths;
    }
}

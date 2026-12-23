package de.tum.cit.aet.artemis.sandbox.util;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;

/**
 * Which security policy each test case uses, as the {@code @Policy} annotations of the tests repository decide it (Objective 2). Ares applies the annotation
 * of a test method instead of the one of its class, and a class annotation without a policy file makes Ares apply its strict default policy.
 * <p>
 * The policy editor shows the assignment of a policy as entries: the fully qualified name of a test class if the class annotation points to the policy and no
 * method annotation overrides it, so that test cases added to the class later use the policy too, and otherwise {@code Class#method} for each test case. Test
 * methods that share a name and test methods the class inherits from another test class cannot have an annotation of their own, so they always use the policy
 * of the class annotation; among the entries of a class whose other test cases use other policies, they are listed by name, too.
 * <p>
 * A method annotation without a policy file, which gives the test case the strict default policy, and a switched-off method annotation are explicit
 * overrides too: the test case uses no policy file, and rewriting the assignments of its class keeps the annotation unless the test case is assigned.
 */
public final class PolicyAssignments {

    /** Separates the test class from the test case in an entry. */
    static final char METHOD_SEPARATOR = '#';

    private PolicyAssignments() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * The {@code @Policy} annotations of one test class.
     *
     * @param qualifiedName     the fully qualified name of the class
     * @param sourcePath        the path of its source file relative to the repository root
     * @param active            whether its annotation enforces a policy; the test cases of a switched-off class use none, so they are not assigned
     * @param classPolicyPath   the policy file the class annotation points to; null for the strict default policy
     * @param methodPolicyPaths the policy files the annotations of its test methods point to, by the name of the method
     * @param defaultMethods    the test methods whose annotation gives them the strict default policy, without a policy file
     * @param switchedOff       the test methods whose annotation switches the sandbox off or cannot be evaluated; they cannot be assigned
     * @param overloaded        the test cases that more than one test method has, see {@link AresTestCases#overloadedTestCases(String, String)}, also with an
     *                              inherited one; they use the policy of the class annotation and cannot be assigned one by one
     * @param testCases         the names of its test methods, in their order in the source
     * @param inheritedTests    the names of the test methods it runs that it inherits from another test class of the repository without overriding them, see
     *                              {@link AresTestInheritance#inheritance(List, Map, AresTestInheritance.MemberTypes)}; they are not among its test cases and use the policy of its
     *                              class
     *                              annotation
     * @param runBySubclasses   the test methods that another test class of the repository runs with their annotations, because it extends this class
     *                              without overriding them, see {@link AresTestInheritance#inheritance(List, Map, AresTestInheritance.MemberTypes)}
     */
    record TestClass(String qualifiedName, String sourcePath, boolean active, @Nullable String classPolicyPath, Map<String, String> methodPolicyPaths, Set<String> defaultMethods,
            Set<String> switchedOff, Set<String> overloaded, List<String> testCases, Set<String> inheritedTests, Set<String> runBySubclasses) {

        /**
         * @return the test methods whose annotation stays as it is when the assignments of the class are rewritten, unless the method is assigned
         */
        Set<String> keptMethods() {
            Set<String> kept = new LinkedHashSet<>(defaultMethods);
            kept.addAll(switchedOff);
            return kept;
        }

        /**
         * @return the policy file of each entry of the class, see {@link PolicyAssignments}
         */
        Map<String, String> entries() {
            Map<String, String> entries = new LinkedHashMap<>();
            if (!active) {
                return entries;
            }
            Set<String> kept = keptMethods();
            boolean overridden = !kept.isEmpty() || methodPolicyPaths.values().stream().anyMatch(path -> !path.equals(classPolicyPath));
            if (classPolicyPath != null && !overridden) {
                entries.put(qualifiedName, classPolicyPath);
                return entries;
            }
            for (String testCase : testCases) {
                // Test methods that share a name follow the class annotation, see overloaded.
                String path = overloaded.contains(testCase) ? classPolicyPath : methodPolicyPaths.getOrDefault(testCase, classPolicyPath);
                if (path != null && (overloaded.contains(testCase) || !kept.contains(testCase))) {
                    entries.put(qualifiedName + METHOD_SEPARATOR + testCase, path);
                }
            }
            if (classPolicyPath != null) {
                inheritedTests.stream().sorted().forEach(testCase -> entries.put(qualifiedName + METHOD_SEPARATOR + testCase, classPolicyPath));
            }
            return entries;
        }

        /**
         * @param testCase the name of a test case of the class or of a test method it inherits
         * @return whether the test case cannot have an annotation of its own and uses the policy of the class annotation: an inherited test method or one that
         *         shares its name with another
         */
        boolean isClassBound(String testCase) {
            return overloaded.contains(testCase) || inheritedTests.contains(testCase);
        }

        /**
         * The annotations that give the class the requested entries: an entry of the whole class points the class annotation to its policy and removes the
         * overrides without a policy file of its test cases. Otherwise the class annotation points to the policy of the requested class-bound test cases, see
         * {@link #isClassBound(String)}, or to no policy if none is requested, and each other assigned test case with another policy gets an annotation of its
         * own. The explicit overrides of test cases that are not assigned stay, so that no test case gets more permissions than before, and so do switched-off
         * ones.
         *
         * @param requested the policy file of each requested entry of this class; the class-bound test cases share one, see
         *                      {@link PolicyChangeRules#reassignedTestClasses}
         * @return the class with the requested annotations
         */
        TestClass with(Map<String, String> requested) {
            Map<String, String> methods = new LinkedHashMap<>();
            String classBoundPath = null;
            for (Map.Entry<String, String> entry : requested.entrySet()) {
                int separator = entry.getKey().indexOf(METHOD_SEPARATOR);
                if (separator < 0) {
                    continue;
                }
                String testCase = entry.getKey().substring(separator + 1);
                if (isClassBound(testCase)) {
                    classBoundPath = entry.getValue();
                }
                else {
                    methods.put(testCase, entry.getValue());
                }
            }
            String requestedClassPolicyPath = requested.containsKey(qualifiedName) ? requested.get(qualifiedName) : classBoundPath;
            if (classBoundPath != null) {
                // The class annotation gives its policy to the test cases assigned to it, which need no annotation of their own.
                String classPath = classBoundPath;
                methods.values().removeIf(classPath::equals);
            }
            // An assigned test case loses its override without a policy file; assigning the whole class assigns every test case, while a switched-off one stays.
            Set<String> defaults = requested.containsKey(qualifiedName) ? new LinkedHashSet<>() : new LinkedHashSet<>(defaultMethods);
            defaults.removeAll(methods.keySet());
            requested.keySet().stream().filter(entry -> entry.indexOf(METHOD_SEPARATOR) >= 0).map(entry -> entry.substring(entry.indexOf(METHOD_SEPARATOR) + 1))
                    .forEach(defaults::remove);
            return new TestClass(qualifiedName, sourcePath, active, requestedClassPolicyPath, methods, defaults, switchedOff, overloaded, testCases, inheritedTests,
                    runBySubclasses);
        }
    }

    /**
     * @param javaSources the Java sources of the repository by their path relative to its root
     * @return the policy files that an active annotation names, also the one of a class annotation that every test method overrides, which no entry shows
     */
    public static Set<String> namedPolicyPaths(Map<String, String> javaSources) {
        Set<String> paths = new TreeSet<>();
        read(javaSources).values().stream().filter(TestClass::active).forEach(testClass -> {
            if (testClass.classPolicyPath() != null) {
                paths.add(testClass.classPolicyPath());
            }
            paths.addAll(testClass.methodPolicyPaths().values());
        });
        return paths;
    }

    /**
     * @param javaSources the Java sources of the repository by their path relative to its root
     * @return the tests that use each policy file, by the path of the file: a test class for all of its test cases, or {@code Class#method} for a single test
     *         case, sorted
     */
    public static Map<String, List<String>> assignedTestsByPolicy(Map<String, String> javaSources) {
        return entriesByPolicy(read(javaSources).values());
    }

    /**
     * @param javaSources the Java sources of the repository by their path relative to its root
     * @return the test classes with their test cases, and the other top-level classes of the sources as candidates for test code, sorted by name
     */
    public static SandboxTestStructureDTO testStructure(Map<String, String> javaSources) {
        List<AresTestSources.Summary> summaries = summaries(javaSources);
        List<AresTestSources.TypeDeclaration> testClassTypes = TestRepositoryFiles.testClasses(summaries);
        Map<String, TestClass> testClasses = read(javaSources, summaries, testClassTypes);
        Set<String> testClassNames = testClassTypes.stream().map(AresTestSources.TypeDeclaration::qualifiedName).collect(Collectors.toSet());
        AresTestSources.RepositoryTypes repositoryTypes = AresTestSources.RepositoryTypes.of(javaSources.values());
        Map<String, SandboxTestStructureDTO.TestClassDTO> classes = new TreeMap<>();
        for (AresTestSources.Summary summary : summaries) {
            for (AresTestSources.TypeDeclaration type : summary.topLevelTypes()) {
                String name = type.qualifiedName();
                TestClass testClass = testClasses.get(name);
                if (testClass != null) {
                    boolean nestedTests = AresTestCases.hasNestedTests(javaSources.get(summary.path()), type.simpleName(), repositoryTypes);
                    classes.put(name, new SandboxTestStructureDTO.TestClassDTO(name, testClass.testCases(), true, !testClass.active(),
                            testClass.testCases().stream().filter(testClass.switchedOff()::contains).toList(),
                            testClass.testCases().stream().filter(testClass.overloaded()::contains).toList(), testClass.inheritedTests().stream().sorted().toList(),
                            testClass.testCases().stream().filter(testClass.runBySubclasses()::contains).toList(), nestedTests, nestedTests ? testClass.classPolicyPath() : null));
                }
                else if (!testClassNames.contains(name)) {
                    classes.putIfAbsent(name, new SandboxTestStructureDTO.TestClassDTO(name, List.of(), false, false, List.of(), List.of(), List.of()));
                }
                else {
                    // A test class whose annotations the Security Framework cannot assign, e.g. one without a @Policy yet, is listed with its tests all the same,
                    // as a class that cannot be assigned.
                    List<String> testCases = AresTestCases.testCases(javaSources.get(summary.path()), type.simpleName(), repositoryTypes);
                    classes.putIfAbsent(name, new SandboxTestStructureDTO.TestClassDTO(name, testCases, false, false, List.of(), List.of(), List.of()));
                }
            }
        }
        return new SandboxTestStructureDTO(List.copyOf(classes.values()));
    }

    /**
     * Reads the annotations of the test classes. A class whose annotations the Security Framework cannot evaluate is left out; the repository is then
     * unsupported and not edited anyway.
     *
     * @param javaSources the Java sources of the repository by their path relative to its root
     * @return the test classes, by their fully qualified name, sorted
     */
    static Map<String, TestClass> read(Map<String, String> javaSources) {
        List<AresTestSources.Summary> summaries = summaries(javaSources);
        return read(javaSources, summaries, TestRepositoryFiles.testClasses(summaries));
    }

    /**
     * @param javaSources    the Java sources of the repository by their path relative to its root
     * @param summaries      the analysis of each of the sources, which is made once for all that is read from them
     * @param testClassTypes the test classes among the top-level types of the sources, see {@link TestRepositoryFiles#testClasses(List)}
     * @return the test classes, by their fully qualified name, sorted
     */
    private static Map<String, TestClass> read(Map<String, String> javaSources, List<AresTestSources.Summary> summaries, List<AresTestSources.TypeDeclaration> testClassTypes) {
        Map<String, TestClass> testClasses = new TreeMap<>();
        Map<String, AresTestSources.Summary> summariesByPath = new HashMap<>();
        Map<String, AresTestSources.TypeDeclaration> typesByName = new HashMap<>();
        summaries.forEach(summary -> {
            summariesByPath.put(summary.path(), summary);
            summary.topLevelTypes().forEach(type -> typesByName.putIfAbsent(type.qualifiedName(), type));
        });
        Map<String, String> testClassPaths = testClassPaths(summaries, testClassTypes);
        // A method that an annotation type of the repository makes a test is a test case, too, see ComposedTestAnnotations.
        AresTestSources.RepositoryTypes repositoryTypes = AresTestSources.RepositoryTypes.of(javaSources.values());
        AresTestInheritance.Inheritance inheritance = AresTestInheritance.inheritance(testClassTypes, typesByName, new AresTestInheritance.MemberTypes(typesByName));
        Map<String, AresTestSources.TypeDeclaration> types = new TreeMap<>();
        for (Map.Entry<String, String> testClassPath : testClassPaths.entrySet()) {
            Optional<AresTestSources.TypeDeclaration> type = AresTestSources.relevantType(summariesByPath.get(testClassPath.getValue()));
            type.filter(candidate -> candidate.qualifiedName().equals(testClassPath.getKey())).ifPresent(candidate -> types.put(testClassPath.getKey(), candidate));
        }
        types.forEach((qualifiedName, type) -> {
            if (type.policies().size() != 1 || !type.policies().getFirst().isEvaluable()) {
                return;
            }
            String sourcePath = testClassPaths.get(qualifiedName);
            String source = javaSources.get(sourcePath);
            AresPolicyAnnotations.Annotation annotation = type.policies().getFirst();
            Map<String, String> methodPolicyPaths = new LinkedHashMap<>();
            Set<String> defaultMethods = new LinkedHashSet<>();
            Set<String> switchedOff = new LinkedHashSet<>();
            type.methodPolicies().forEach((method, methodAnnotation) -> {
                if (!methodAnnotation.isEvaluable() || !methodAnnotation.isActivated()) {
                    switchedOff.add(method);
                }
                else {
                    methodAnnotation.policyPath().filter(path -> !path.isBlank()).ifPresentOrElse(path -> methodPolicyPaths.put(method, path), () -> defaultMethods.add(method));
                }
            });
            // Like an annotation of a method, an empty path, e.g. @Policy(value = ""), names no policy file: the class uses the strict default policy.
            String classPolicyPath = annotation.policyPath().filter(path -> !path.isBlank()).orElse(null);
            // Only the test methods of the class itself: another top-level type of the file, e.g. a helper with jqwik examples, has its own.
            List<String> testCases = AresTestCases.testCases(source, type.simpleName(), repositoryTypes);
            Set<String> overloaded = new LinkedHashSet<>(AresTestCases.overloadedTestCases(source, type.simpleName(), repositoryTypes));
            Set<String> inheritedTests = new LinkedHashSet<>(inheritance.runInherited().getOrDefault(qualifiedName, Set.of()));
            // A test method of the class that shares the name of an inherited one, e.g. with other parameters, cannot be told apart from it by name either. An
            // annotation of its own on it makes the repository unsupported, see TestRepositoryFiles.
            testCases.stream().filter(inheritedTests::contains).forEach(overloaded::add);
            inheritedTests.removeAll(testCases);
            TestClass testClass = new TestClass(qualifiedName, sourcePath, annotation.isActivated(), classPolicyPath, Map.copyOf(methodPolicyPaths), Set.copyOf(defaultMethods),
                    Set.copyOf(switchedOff), Set.copyOf(overloaded), testCases, Set.copyOf(inheritedTests),
                    Set.copyOf(inheritance.runBySubclasses().getOrDefault(qualifiedName, Set.of())));
            testClasses.put(qualifiedName, testClass);
        });
        return testClasses;
    }

    /**
     * @param testClasses the test classes
     * @return the entries of each policy file, sorted by the path of the file and the entry
     */
    static Map<String, List<String>> entriesByPolicy(Collection<TestClass> testClasses) {
        Map<String, List<String>> entries = new TreeMap<>();
        testClasses.forEach(testClass -> testClass.entries().forEach((entry, path) -> entries.computeIfAbsent(path, _ -> new ArrayList<>()).add(entry)));
        entries.values().forEach(list -> list.sort(String::compareTo));
        return entries;
    }

    /**
     * @param entries   entries of a policy, see {@link PolicyAssignments}
     * @param structure the test classes of the repository
     * @return the test cases the entries name, each as {@code Class#method}, a class standing for its test cases and the test methods it inherits, or for
     *         itself if it lists none, e.g. one whose tests all lie in nested classes
     */
    public static Set<String> testCasesOf(List<String> entries, SandboxTestStructureDTO structure) {
        Map<String, SandboxTestStructureDTO.TestClassDTO> classes = structure.testClasses().stream()
                .collect(Collectors.toMap(SandboxTestStructureDTO.TestClassDTO::qualifiedName, Function.identity()));
        Set<String> testCases = new TreeSet<>();
        for (String entry : entries) {
            SandboxTestStructureDTO.TestClassDTO testClass = entry.indexOf(METHOD_SEPARATOR) < 0 ? classes.get(entry) : null;
            // A class whose test cases are known stands for them only, so that it equals the same test cases listed one by one, as the save may write them.
            if (testClass == null || testClass.testCases().isEmpty() && testClass.inheritedCases().isEmpty()) {
                testCases.add(entry);
            }
            if (testClass != null) {
                testClass.testCases().stream().filter(testCase -> !testClass.fixedCases().contains(testCase))
                        .forEach(testCase -> testCases.add(entry + METHOD_SEPARATOR + testCase));
                testClass.inheritedCases().forEach(testCase -> testCases.add(entry + METHOD_SEPARATOR + testCase));
            }
        }
        return testCases;
    }

    /**
     * Whether the class annotations of the sources assign whole test classes like a save of the requested entries does, so that a test method added later uses
     * the same policy: the class annotation of a class requested as a whole names its policy, and one of a class whose test cases are requested one by one
     * gives its policy to the whole class only if one of them follows the class annotation, see {@link TestClass#isClassBound(String)}, which the save then
     * writes as the class annotation. The test cases themselves are compared with {@link #testCasesOf}.
     *
     * @param javaSources the Java sources of the repository by their path relative to its root
     * @param requested   the requested entries of each policy of a change, by the path of its file
     * @return whether the sources keep the whole-class assignments of the requested entries
     */
    public static boolean assignsWholeClassesAsRequested(Map<String, String> javaSources, Map<String, List<String>> requested) {
        Map<String, TestClass> testClasses = read(javaSources);
        for (Map.Entry<String, List<String>> policy : requested.entrySet()) {
            Map<String, List<String>> entriesByClass = policy.getValue().stream().collect(Collectors.groupingBy(PolicyAssignments::testClassOf));
            for (Map.Entry<String, List<String>> classEntries : entriesByClass.entrySet()) {
                String name = classEntries.getKey();
                TestClass testClass = testClasses.get(name);
                if (testClass == null) {
                    return false;
                }
                boolean wholeRequested = classEntries.getValue().contains(name);
                boolean kept = wholeRequested ? policy.getKey().equals(testClass.classPolicyPath())
                        : !testClass.entries().containsKey(name) || classEntries.getValue().stream().anyMatch(entry -> testClass.isClassBound(entry.substring(name.length() + 1)));
                if (!kept) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * @param entry an entry, see {@link PolicyAssignments}
     * @return the fully qualified name of its test class
     */
    static String testClassOf(String entry) {
        int separator = entry.indexOf(METHOD_SEPARATOR);
        return separator < 0 ? entry : entry.substring(0, separator);
    }

    /**
     * @param testClass a test class
     * @param entry     an entry of the class
     * @return whether the entry names one of its test cases whose annotation switches the sandbox off
     */
    static boolean isSwitchedOffEntry(TestClass testClass, String entry) {
        return isMethodEntryIn(testClass.switchedOff(), entry);
    }

    private static boolean isMethodEntryIn(Set<String> testCases, String entry) {
        int separator = entry.indexOf(METHOD_SEPARATOR);
        return separator >= 0 && testCases.contains(entry.substring(separator + 1));
    }

    /**
     * @param testClass a test class
     * @param entry     an entry of the class
     * @return whether the entry names the class, one of its test cases or a test method it inherits
     */
    static boolean isValidEntry(TestClass testClass, String entry) {
        int separator = entry.indexOf(METHOD_SEPARATOR);
        if (separator < 0) {
            return Objects.equals(entry, testClass.qualifiedName());
        }
        String testCase = entry.substring(separator + 1);
        return testClass.testCases().contains(testCase) || testClass.inheritedTests().contains(testCase);
    }

    /**
     * @param javaSources the Java sources of the repository by their path relative to its root, see
     *                        {@link TestRepositoryFiles#isJavaSourcePath(String, java.util.function.Predicate)}
     * @return the analysis of each source
     */
    private static List<AresTestSources.Summary> summaries(Map<String, String> javaSources) {
        // The same analysis as the evaluation of the configuration, so that a Policy type of the own package declared in another file is no Ares annotation here
        // either.
        return TestRepositoryFiles.summaries(javaSources);
    }

    /**
     * @return the path of the source file of each test class, by the fully qualified name of the class, sorted by name
     */
    private static Map<String, String> testClassPaths(List<AresTestSources.Summary> summaries, List<AresTestSources.TypeDeclaration> testClassTypes) {
        Set<String> testClassNames = testClassTypes.stream().map(AresTestSources.TypeDeclaration::qualifiedName).collect(Collectors.toSet());
        Map<String, String> paths = new TreeMap<>();
        for (AresTestSources.Summary summary : summaries) {
            summary.topLevelTypes().stream().filter(type -> testClassNames.contains(type.qualifiedName())).forEach(type -> paths.put(type.qualifiedName(), summary.path()));
        }
        return paths;
    }

    /**
     * Rewrites the {@code @Policy} annotations of test classes so that their test cases use the given policy files, see
     * {@link AresPolicyAnnotations#assign(String, String, String, Map, Set)}.
     *
     * @param repositoryRoot root of the checked-out exercise-tests repository
     * @param testClasses    the test classes with the annotations they should have
     * @return the number of files that changed
     * @throws de.tum.cit.aet.artemis.core.exception.BadRequestAlertException if the source of a test class is no regular file of the repository
     */
    static int assignTestCases(Path repositoryRoot, Collection<TestClass> testClasses) {
        Path root = repositoryRoot.toAbsolutePath().normalize();
        AresTestSources.RepositoryTypes repositoryTypes = TestRepositoryFiles.repositoryTypes(TestRepositoryCheckout.javaSources(root));
        int changedFiles = 0;
        for (TestClass testClass : testClasses) {
            Path javaFile = root.resolve(testClass.sourcePath()).normalize();
            // A source that cannot be rewritten would keep the policy it names, so the change is refused instead of committed without it.
            if (!javaFile.startsWith(root) || !Files.isRegularFile(javaFile, LinkOption.NOFOLLOW_LINKS)) {
                throw PolicyChangeRules.refused("The test source " + testClass.sourcePath() + " of " + testClass.qualifiedName() + " cannot be rewritten.",
                        "sandboxPolicyTestSourceNotRewritable", Map.of("path", testClass.sourcePath()));
            }
            String content = TestRepositoryCheckout.readFile(javaFile);
            if (TestRepositoryCheckout.writeIfChanged(javaFile, content, assigned(testClass, content, repositoryTypes))) {
                changedFiles++;
            }
        }
        return changedFiles;
    }

    /**
     * The source of a test class with the annotations it should have, see {@link AresPolicyAnnotations#assign}.
     *
     * @throws de.tum.cit.aet.artemis.core.exception.BadRequestAlertException naming the test class, if its {@code withinPath} cannot be copied to a method, if a
     *                                                                            type named {@code de} shadows the package of a new method annotation, or
     *                                                                            if the rewritten source would be larger than the readers read
     */
    static String assigned(TestClass testClass, String content, AresTestSources.RepositoryTypes repositoryTypes) {
        String rewritten;
        try {
            rewritten = AresPolicyAnnotations.assign(testClass.sourcePath(), content, testClass.classPolicyPath(), testClass.methodPolicyPaths(), testClass.keptMethods(),
                    repositoryTypes);
        }
        catch (AresPolicyAnnotations.UncopyableWithinPathException _) {
            throw PolicyChangeRules.withinPathNotCopyable(testClass.qualifiedName());
        }
        catch (AresPolicyAnnotations.ShadowedAresPackageException _) {
            throw PolicyChangeRules.aresPackageShadowed(testClass.qualifiedName());
        }
        // A source above the limit would be skipped by the readers, so the policy it uses would seem unused and the source could no longer be rewritten.
        if (!rewritten.equals(content) && rewritten.getBytes(StandardCharsets.UTF_8).length > TestRepositoryFiles.MAX_SOURCE_SIZE) {
            throw PolicyChangeRules.refused("The rewritten test source " + testClass.sourcePath() + " would be larger than 1 MiB, which the sandbox does not read.",
                    "sandboxSourceTooLarge", Map.of("path", testClass.sourcePath()));
        }
        return rewritten;
    }
}

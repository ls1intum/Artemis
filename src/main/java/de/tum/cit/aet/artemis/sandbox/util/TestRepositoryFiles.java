package de.tum.cit.aet.artemis.sandbox.util;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.sandbox.domain.AresApiUse;
import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.BuildTool;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFile;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileContent;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileProblem;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxState;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.domain.UnsupportedReason;
import de.tum.cit.aet.artemis.sandbox.domain.UnsupportedReasonType;

/**
 * Reads the Ares 2 security setup of an exercise-tests repository from the content of its files, wherever they come from.
 * <p>
 * The Java templates ship Ares 2 already enabled: the test classes carry {@code @de.tum.cit.ase.ares.api.Policy(value = "SecurityPolicy.yaml")}, the
 * repository root contains {@code SecurityPolicy.yaml}, and the build file pins the Ares version ({@code aresVersion} in Gradle, {@code ares.version} in
 * Maven). This class is the single place that knows that layout: the state of the sandbox is what Ares applies when the tests run, see
 * {@link #evaluate(Map, Function, BuildFiles)}. {@link TestRepositoryCommitFiles} applies it to a commit of the repository.
 * <p>
 * The Ares library itself stays on the test classpath, because the template tests also use its non-security APIs (structural tests, reflection helpers,
 * timeouts). All methods are side-effect free.
 */
public final class TestRepositoryFiles {

    /** Name of the policy file at the root of the exercise-tests repository, as referenced by the template test classes. */
    public static final String POLICY_FILE_NAME = "SecurityPolicy.yaml";

    /**
     * The largest Java source or build file Artemis reads, in bytes. No test class or build file of an exercise comes close to it, and the limit keeps a
     * request from loading an arbitrary amount of data. A larger Java source is not read, and a larger build file counts as missing.
     */
    static final long MAX_SOURCE_SIZE = 1024L * 1024L;

    static final String GRADLE_BUILD_FILE = "build.gradle";

    static final String MAVEN_BUILD_FILE = "pom.xml";

    private static final Pattern WINDOWS_DRIVE = Pattern.compile("[A-Za-z]:");

    /** Directories that never contain test sources of the exercise, wherever they appear. */
    static final Set<String> IGNORED_DIRECTORIES = Set.of(".git", ".gradle", ".idea", "node_modules");

    /**
     * Build output directories. They are only skipped next to a build file, i.e. at the root of a (sub)project, so a source package that happens to be
     * called {@code build} or {@code target} is still scanned.
     */
    static final Set<String> BUILD_OUTPUT_DIRECTORIES = Set.of("build", "target");

    private static final Set<String> BUILD_FILES = Set.of(GRADLE_BUILD_FILE, "build.gradle.kts", MAVEN_BUILD_FILE);

    private TestRepositoryFiles() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * @param javaSources the Java sources of the repository by their path relative to its root
     * @return the analysis of each source; a type of the same package shadows an Ares or JUnit annotation that a wildcard import provides, also when another
     *         file declares it, so the names are resolved across the whole repository
     */
    static List<AresTestSources.Summary> summaries(Map<String, String> javaSources) {
        AresTestSources.RepositoryTypes repositoryTypes = repositoryTypes(javaSources);
        return javaSources.entrySet().stream().map(source -> AresTestSources.analyze(source.getKey(), source.getValue(), repositoryTypes)).toList();
    }

    /**
     * @param javaSources the Java sources of the repository by their path relative to its root
     * @return the types of the repository that change how the annotations of its files are read, see {@link AresTestSources.RepositoryTypes}
     */
    static AresTestSources.RepositoryTypes repositoryTypes(Map<String, String> javaSources) {
        return AresTestSources.RepositoryTypes.of(javaSources.values());
    }

    /**
     * Determines the Security Framework state of a tests repository, as Ares applies it when the tests run. This is the single rule for the state:
     * <ul>
     * <li>{@code UNSUPPORTED} if the repository uses Ares in a way the Security Framework cannot manage reliably, see
     * {@link UnsupportedReasonType};</li>
     * <li>{@code MISCONFIGURED} if an active {@code @Policy} annotation points to a policy file that is missing, invalid or unreadable, because Ares then fails
     * the tests. A repository that pins the Ares version {@link SecurityPolicySchema} was verified against has its policy files checked against the rules of
     * that version; for any other version a file only has to be a YAML mapping, so {@code CONFIGURED} does not establish that this Ares version accepts it;</li>
     * <li>{@code CONFIGURED} if at least one test class has an active {@code @Policy} annotation;</li>
     * <li>{@code INACTIVE} otherwise.</li>
     * </ul>
     * Only the policy files of active annotations are read, because Ares does not read the others either.
     *
     * @param javaSources the Java sources of the repository by their path relative to its root, see {@link #isJavaSourcePath(String, Predicate)}
     * @param reader      reads a policy file of the repository by its validated path, see {@link #validatePolicyPath(String)}; a checkout and a committed tree
     *                        read differently, but both reject everything that is not a regular file and check the size before reading
     * @param buildFiles  the build files at the root of the repository
     * @return the state
     */
    public static SandboxState evaluate(Map<String, String> javaSources, Function<String, PolicyFileContent> reader, BuildFiles buildFiles) {
        return evaluate(javaSources, Set.of(), reader, buildFiles);
    }

    /**
     * Determines the Security Framework state like {@link #evaluate(Map, Function, BuildFiles)}, for a repository with Java sources that were too large to
     * read. Their tests and policies are unknown, so the repository is {@code UNSUPPORTED}, see {@link UnsupportedReasonType#SOURCE_TOO_LARGE}, rather than
     * judged by the other sources alone.
     *
     * @param javaSources the Java sources of the repository that were read, by their path relative to its root
     * @param oversized   the paths of the Java sources above {@link #MAX_SOURCE_SIZE}, which were not read
     * @param reader      reads a policy file of the repository by its validated path
     * @param buildFiles  the build files at the root of the repository
     * @return the state
     */
    public static SandboxState evaluate(Map<String, String> javaSources, Set<String> oversized, Function<String, PolicyFileContent> reader, BuildFiles buildFiles) {
        List<AresTestSources.Summary> summaries = summaries(javaSources);
        List<AresApiUse> aresApiUses = summaries.stream().flatMap(summary -> summary.aresApis().stream().map(api -> new AresApiUse(summary.path(), api)))
                .sorted(Comparator.comparing(AresApiUse::location).thenComparing(AresApiUse::api)).toList();
        List<AresTestSources.TypeDeclaration> testClasses = testClasses(summaries);
        List<UnsupportedReason> reasons = new ArrayList<>(unsupportedReasons(summaries, testClasses, buildFiles));
        oversized.stream().sorted().forEach(path -> reasons.add(new UnsupportedReason(path, UnsupportedReasonType.SOURCE_TOO_LARGE)));
        if (!reasons.isEmpty()) {
            return new SandboxState(SandboxStatus.UNSUPPORTED, List.of(), List.of(), List.copyOf(reasons), aresApiUses);
        }

        List<String> disabledTestClasses = new ArrayList<>();
        Map<String, List<String>> classesByPolicyPath = new TreeMap<>();
        boolean anyActive = false;
        for (AresTestSources.TypeDeclaration testClass : testClasses) {
            AresPolicyAnnotations.Annotation annotation = testClass.policies().getFirst();
            if (!annotation.isActivated()) {
                disabledTestClasses.add(testClass.qualifiedName());
                continue;
            }
            anyActive = true;
            annotation.policyPath().filter(path -> !path.isBlank())
                    .ifPresent(path -> classesByPolicyPath.computeIfAbsent(path, _ -> new ArrayList<>()).add(testClass.qualifiedName()));
            // Ares applies the annotation of a test method instead of the one of the class, so the method's policy file is read as well.
            testClass.methodPolicies().forEach((method, methodAnnotation) -> {
                if (methodAnnotation.isEvaluable() && methodAnnotation.isActivated()) {
                    methodAnnotation.policyPath().filter(path -> !path.isBlank()).ifPresent(
                            path -> classesByPolicyPath.computeIfAbsent(path, _ -> new ArrayList<>()).add(testClass.qualifiedName() + PolicyAssignments.METHOD_SEPARATOR + method));
                }
            });
        }
        boolean verifiedAresVersion = parseAresVersion(buildFiles.gradleBuild(), buildFiles.mavenPom()).filter(SecurityPolicySchema.VERIFIED_ARES_VERSION::equals).isPresent();
        List<PolicyFile> policyFiles = new ArrayList<>();
        classesByPolicyPath.forEach((path, referencedBy) -> policyFiles.add(policyFile(path, referencedBy.stream().sorted().toList(), reader, verifiedAresVersion)));

        SandboxStatus status;
        if (policyFiles.stream().anyMatch(policyFile -> policyFile.problem() != null && policyFile.problem().breaksTheSandbox())) {
            status = SandboxStatus.MISCONFIGURED;
        }
        else {
            status = anyActive ? SandboxStatus.CONFIGURED : SandboxStatus.INACTIVE;
        }
        disabledTestClasses.sort(String::compareTo);
        return new SandboxState(status, List.copyOf(disabledTestClasses), List.copyOf(policyFiles), List.of(), aresApiUses);
    }

    /**
     * @return why the Security Framework cannot manage the repository, in this order: Ares 1, no pinned Ares version or one in a Maven profile, the problems of
     *         each source file, and the problems of the test classes; empty if it can manage it
     */
    private static List<UnsupportedReason> unsupportedReasons(List<AresTestSources.Summary> summaries, List<AresTestSources.TypeDeclaration> testClasses, BuildFiles buildFiles) {
        List<UnsupportedReason> reasons = new ArrayList<>();
        // Each build file that declares Ares 1 is named, so that the reason points at the file to change.
        BuildFileSyntax.Ares1Dependencies ares1 = BuildFileSyntax.ares1Dependencies(buildFiles);
        boolean usesAres1 = ares1.any() || summaries.stream().anyMatch(AresTestSources.Summary::usesAres1);
        if (ares1.gradleBuild()) {
            reasons.add(new UnsupportedReason(GRADLE_BUILD_FILE, UnsupportedReasonType.ARES_1));
        }
        if (ares1.mavenPom()) {
            reasons.add(new UnsupportedReason(MAVEN_BUILD_FILE, UnsupportedReasonType.ARES_1));
        }
        if (!ares1.any() && usesAres1) {
            // A source file uses the Ares 1 API, which no build file points at, so the reason names the build file of the repository.
            reasons.add(new UnsupportedReason(buildFiles.gradleBuild() != null ? GRADLE_BUILD_FILE : MAVEN_BUILD_FILE, UnsupportedReasonType.ARES_1));
        }
        Optional<BuildTool> buildTool = detectBuildTool(buildFiles.gradleBuild(), buildFiles.mavenPom());
        // A Gradle build that assigns the Ares version decides it, so a pin of the POM next to it, also one in a profile, does not matter.
        boolean gradleDecides = gradleAssignsAresVersion(buildFiles.gradleBuild());
        boolean pinsInProfile = !gradleDecides && buildFiles.mavenPom() != null && BuildFileSyntax.pinsInMavenProfile(buildFiles.mavenPom());
        if (pinsInProfile) {
            reasons.add(new UnsupportedReason(MAVEN_BUILD_FILE, UnsupportedReasonType.ARES_VERSION_IN_MAVEN_PROFILE));
        }
        else if (buildTool.isEmpty()) {
            reasons.add(
                    new UnsupportedReason(buildFiles.mavenPom() != null && !gradleDecides ? MAVEN_BUILD_FILE : GRADLE_BUILD_FILE, UnsupportedReasonType.NO_ARES_VERSION_PINNED));
        }
        summaries.forEach(summary -> summary.problems().forEach(problem -> reasons.add(new UnsupportedReason(summary.path(), problem))));
        if (!usesAres1) {
            reasons.addAll(testClassReasons(testClasses, summaries));
        }
        return reasons;
    }

    /**
     * The test classes are the relevant top-level types of the sources, see {@link AresTestSources.TypeDeclaration#isRelevant()}, and every class that
     * extends one of them, because it inherits its tests. Such a subclass must then carry its own annotation as well.
     */
    static List<AresTestSources.TypeDeclaration> testClasses(List<AresTestSources.Summary> summaries) {
        List<AresTestSources.TypeDeclaration> allTypes = summaries.stream().flatMap(summary -> summary.topLevelTypes().stream()).toList();
        Set<String> allTypeNames = allTypes.stream().map(AresTestSources.TypeDeclaration::qualifiedName).collect(Collectors.toSet());
        Set<String> testClassNames = new HashSet<>();
        allTypes.stream().filter(AresTestSources.TypeDeclaration::isRelevant).forEach(type -> testClassNames.add(type.qualifiedName()));
        // Each type is visited once from its superclass, so a long chain of subclasses is not read again for every class in it.
        Map<String, List<AresTestSources.TypeDeclaration>> subclasses = new HashMap<>();
        for (AresTestSources.TypeDeclaration type : allTypes) {
            AresTestInheritance.superclassOf(type, allTypeNames).ifPresent(superclass -> subclasses.computeIfAbsent(superclass, _ -> new ArrayList<>()).add(type));
        }
        Deque<String> pending = new ArrayDeque<>(testClassNames);
        while (!pending.isEmpty()) {
            for (AresTestSources.TypeDeclaration subclass : subclasses.getOrDefault(pending.poll(), List.of())) {
                if (testClassNames.add(subclass.qualifiedName())) {
                    pending.add(subclass.qualifiedName());
                }
            }
        }
        return allTypes.stream().filter(type -> testClassNames.contains(type.qualifiedName())).sorted(Comparator.comparing(AresTestSources.TypeDeclaration::qualifiedName))
                .toList();
    }

    private static List<UnsupportedReason> testClassReasons(List<AresTestSources.TypeDeclaration> testClasses, List<AresTestSources.Summary> summaries) {
        if (!testClasses.isEmpty() && testClasses.stream().noneMatch(testClass -> testClass.registersSandbox() || !testClass.policies().isEmpty())) {
            return List.of(new UnsupportedReason(testClasses.getFirst().qualifiedName(), UnsupportedReasonType.NO_ARES_2));
        }
        List<UnsupportedReason> reasons = new ArrayList<>();
        Map<String, AresTestSources.TypeDeclaration> testClassesByName = new HashMap<>();
        testClasses.forEach(testClass -> testClassesByName.put(testClass.qualifiedName(), testClass));
        Map<String, AresTestSources.TypeDeclaration> typesByName = new HashMap<>();
        summaries.forEach(summary -> summary.topLevelTypes().forEach(type -> typesByName.putIfAbsent(type.qualifiedName(), type)));
        // Read once for the whole repository, so a type that many test classes extend is not read again for each of them.
        AresTestInheritance.MemberTypes memberTypes = new AresTestInheritance.MemberTypes(typesByName);
        Map<String, Set<String>> runInherited = AresTestInheritance.inheritance(testClasses, typesByName, memberTypes).runInherited();
        AresTestInheritance.extendingNestedClasses(typesByName, memberTypes)
                .forEach(type -> reasons.add(new UnsupportedReason(type, UnsupportedReasonType.NESTED_SUPERCLASS)));
        for (AresTestSources.TypeDeclaration testClass : testClasses) {
            if (testClass.interfaceType()) {
                // Its file already names it as an interface with tests or Ares annotations; the reasons of a test class would only repeat that.
                continue;
            }
            if (AresTestInheritance.extendsTooManyTestClasses(testClass, testClassesByName, typesByName)) {
                reasons.add(new UnsupportedReason(testClass.qualifiedName(), UnsupportedReasonType.TEST_CLASS_HIERARCHY_TOO_DEEP));
            }
            addReasons(reasons, testClass, AresTestInheritance.methodPoliciesInEffect(testClass, testClassesByName, typesByName, memberTypes));
            // A test method with an annotation of its own that shares the name of an inherited test, e.g. with other parameters, runs next to it under the
            // same name, so an entry could not tell which of the two uses which policy, like for annotated test methods of one class with the same name.
            Set<String> inheritedNames = runInherited.getOrDefault(testClass.qualifiedName(), Set.of());
            if (testClass.methodPolicies().keySet().stream().anyMatch(inheritedNames::contains)) {
                reasons.add(new UnsupportedReason(testClass.qualifiedName(), UnsupportedReasonType.POLICY_NOT_ON_TOP_LEVEL_TYPE));
            }
        }
        return reasons;
    }

    private static void addReasons(List<UnsupportedReason> reasons, AresTestSources.TypeDeclaration testClass, List<AresTestInheritance.MethodPolicyInEffect> methodPolicies) {
        if (testClass.policies().size() != 1) {
            reasons.add(new UnsupportedReason(testClass.qualifiedName(),
                    testClass.policies().isEmpty() ? UnsupportedReasonType.TEST_CLASS_WITHOUT_POLICY : UnsupportedReasonType.UNEVALUABLE_ARGUMENTS));
        }
        if (!testClass.registersSandbox()) {
            reasons.add(new UnsupportedReason(testClass.qualifiedName(), UnsupportedReasonType.TEST_CLASS_WITHOUT_ARES));
        }
        boolean switchedOff = testClass.policies().size() == 1 && testClass.policies().getFirst().isEvaluable() && !testClass.policies().getFirst().isActivated();
        if (switchedOff && methodPolicies.stream().anyMatch(policy -> policy.annotation().isEvaluable() && policy.annotation().isActivated())) {
            reasons.add(new UnsupportedReason(testClass.qualifiedName(), UnsupportedReasonType.ACTIVE_POLICY_IN_SWITCHED_OFF_CLASS));
        }
        else if (methodPolicies.stream().anyMatch(AresTestInheritance.MethodPolicyInEffect::inherited)) {
            reasons.add(new UnsupportedReason(testClass.qualifiedName(), UnsupportedReasonType.INHERITED_METHOD_POLICY));
        }
    }

    private static PolicyFile policyFile(String path, List<String> referencedBy, Function<String, PolicyFileContent> reader, boolean verifiedAresVersion) {
        Optional<String> validPath = validatePolicyPath(path);
        if (validPath.isEmpty()) {
            return new PolicyFile(path, referencedBy, PolicyFileProblem.INVALID_PATH, List.of());
        }
        PolicyFileContent content = reader.apply(validPath.get());
        if (content.problem() != null || content.content() == null) {
            return new PolicyFile(path, referencedBy, content.problem(), List.of());
        }
        SecurityPolicyYaml.ReadPolicy policy = verifiedAresVersion ? SecurityPolicySchema.read(content.content()) : SecurityPolicyYaml.read(content.content());
        if (!policy.valid()) {
            return new PolicyFile(path, referencedBy, PolicyFileProblem.UNPARSEABLE, List.of());
        }
        if (policy.testClasses().isEmpty()) {
            return new PolicyFile(path, referencedBy, PolicyFileProblem.TEST_CLASS_LIST_NOT_FOUND, List.of());
        }
        List<String> missing = referencedBy.stream().map(PolicyAssignments::testClassOf).distinct().filter(testClass -> !policy.testClasses().get().contains(testClass)).toList();
        return new PolicyFile(path, referencedBy, null, missing);
    }

    /**
     * The boundary for every policy path that comes from an annotation: only a relative path that stays inside the repository and does not point into its
     * {@code .git} directory is ever read, restored or written.
     *
     * @param path a policy path as an annotation names it
     * @return the normalized path relative to the repository root with forward slashes; empty if the path is not acceptable
     */
    public static Optional<String> validatePolicyPath(String path) {
        if (path.isBlank() || path.indexOf('\0') >= 0 || path.startsWith("/") || path.startsWith("\\") || WINDOWS_DRIVE.matcher(path).lookingAt()) {
            return Optional.empty();
        }
        String normalized;
        try {
            // A backslash separates names as on Windows, so a .. behind it is resolved here, before the checks below, and not only by the checkout.
            normalized = Path.of(path.replace('\\', '/')).normalize().toString().replace('\\', '/');
        }
        catch (InvalidPathException _) {
            return Optional.empty();
        }
        // A file system that ignores the case, e.g. on macOS or Windows, also resolves .GIT to the Git directory.
        String lowerCase = normalized.toLowerCase(Locale.ROOT);
        if (normalized.isEmpty() || normalized.equals("..") || normalized.startsWith("../") || lowerCase.equals(".git") || lowerCase.startsWith(".git/")) {
            return Optional.empty();
        }
        return Optional.of(normalized);
    }

    /**
     * Decides whether an Ares {@code @Policy} annotation enforces its policy.
     */
    @FunctionalInterface
    public interface AnnotationDecision {

        /**
         * @param testClass the fully qualified name of the test class of the Java file; null if the file has none
         * @param method    the signature of the test method the annotation is on, see {@link TestRepositoryFiles#methodSignatures}, e.g.
         *                      {@code sorts(int)}; null for the annotation of the class
         * @return whether the annotation should enforce its policy
         */
        boolean isActive(@Nullable String testClass, @Nullable String method);
    }

    /**
     * The signature by which an annotation of a test method is restored, e.g. {@code sorts(int)}: a method of the same name with other parameters, e.g. one
     * that replaced it, is another method, which keeps the state of its own annotation rather than taking over the one the earlier method had. The parameter
     * types are named in a canonical form, see {@link RestorationKeys#of}, so writing such a type differently, e.g.
     * {@code java.lang.String} for {@code String}, keeps the state, while a type of another package, e.g. {@code java.sql.Date} for {@code java.util.Date},
     * makes another method.
     *
     * @param type  the test class
     * @param types the types of the repository that shadow the types of {@code java.lang} and of wildcard imports
     * @return for the name of each test method of the class with a {@code @Policy} annotation, which no other test method of the class has, its signature;
     *         its name if the class declares no test method of that name. The signatures are indexed by name once, so a class of very many annotated methods
     *         is read in as many steps.
     */
    static Map<String, String> methodSignatures(AresTestSources.TypeDeclaration type, RestorationTypes types) {
        Map<String, AresTestCases.TestSignature> firstByName = new HashMap<>();
        type.testSignatures().forEach(signature -> firstByName.putIfAbsent(signature.name(), signature));
        RestorationKeys.RepositoryNames names = types.names(type);
        Map<String, String> signatures = new HashMap<>();
        type.methodPolicies().keySet()
                .forEach(method -> signatures.put(method, Optional.ofNullable(firstByName.get(method)).map(signature -> RestorationKeys.of(signature, names)).orElse(method)));
        return signatures;
    }

    /**
     * The types of a repository that shadow a type of {@code java.lang} or of a wildcard import in a test class, so that a simple name there does not name
     * the type of the JDK, see {@link #methodSignatures}: the top-level types of its package and the member types in scope of the class, its own and those it
     * inherits.
     *
     * @param topLevelTypes the qualified names of the top-level types of the repository
     * @param memberTypes   the member types in scope of each top-level type of the repository
     */
    record RestorationTypes(Set<String> topLevelTypes, AresTestInheritance.MemberTypes memberTypes) {

        /**
         * @param summaries the analyzed Java sources of a repository
         * @return the types of the repository that shadow types of the JDK
         */
        static RestorationTypes of(Collection<AresTestSources.Summary> summaries) {
            Map<String, AresTestSources.TypeDeclaration> typesByName = new HashMap<>();
            summaries.forEach(summary -> summary.topLevelTypes().forEach(type -> typesByName.putIfAbsent(type.qualifiedName(), type)));
            return new RestorationTypes(Set.copyOf(typesByName.keySet()), new AresTestInheritance.MemberTypes(typesByName));
        }

        /**
         * @return how the repository resolves simple names in the body of the class: the top-level types of its package, and the member types in scope,
         *         also an unknown one of a supertype outside the repository
         */
        RestorationKeys.RepositoryNames names(AresTestSources.TypeDeclaration type) {
            String packagePrefix = type.packageName().isEmpty() ? "" : type.packageName() + ".";
            Optional<Set<String>> inScope = memberTypes.inScope(type);
            Optional<Map<String, String>> qualifiedInScope = memberTypes.qualifiedInScope(type);
            return new RestorationKeys.RepositoryNames() {

                @Override
                public boolean isMemberType(String simpleName) {
                    return inScope.map(names -> names.contains(simpleName)).orElse(true);
                }

                @Override
                public Optional<String> memberType(String simpleName) {
                    // A member type the class declares itself hides any of its supertypes, also of one whose member types are unknown.
                    if (memberTypes.declaresMember(type, simpleName)) {
                        return Optional.of(type.qualifiedName() + "." + simpleName);
                    }
                    return qualifiedInScope.map(names -> names.get(simpleName));
                }

                @Override
                public Optional<String> memberOf(String qualifiedType, String simpleName) {
                    return memberTypes.qualifiedMember(qualifiedType, simpleName);
                }

                @Override
                public Optional<Set<String>> staticallyImported(String qualifiedType, String simpleName) {
                    return memberTypes.staticallyImported(qualifiedType, simpleName, type.packageName());
                }

                @Override
                public Optional<Set<String>> importedOnDemand(String qualifiedType, String simpleName) {
                    return memberTypes.importedOnDemand(qualifiedType, simpleName, type.packageName());
                }

                @Override
                public String enclosingType() {
                    return type.qualifiedName();
                }

                @Override
                public String ancestry(String qualifiedType) {
                    return memberTypes.ancestry(qualifiedType);
                }

                @Override
                public boolean knowsMember(String qualifiedType, String simpleName) {
                    return memberTypes.knowsMember(qualifiedType, simpleName);
                }

                @Override
                public boolean isTopLevelType(String qualifiedName) {
                    return topLevelTypes.contains(qualifiedName);
                }

                @Override
                public Optional<String> packageType(String simpleName) {
                    return topLevelTypes.contains(packagePrefix + simpleName) ? Optional.of(packagePrefix + simpleName) : Optional.empty();
                }
            };
        }
    }

    /**
     * @param testClass the fully qualified name of a test class
     * @param method    the signature of the test method of an annotation, see {@link #methodSignatures}; null for the annotation of the class
     * @return the key of the annotation in {@link #annotationStates(Map)}
     */
    public static String annotationKey(String testClass, @Nullable String method) {
        return method == null ? testClass : testClass + PolicyAssignments.METHOD_SEPARATOR + method;
    }

    /**
     * @param javaSources the Java sources of a repository by their path relative to its root
     * @return for every evaluable {@code @Policy} annotation of a test class or of one of its test methods whether it is switched on, by
     *         {@link #annotationKey(String, String)}
     */
    public static Map<String, Boolean> annotationStates(Map<String, String> javaSources) {
        Map<String, Boolean> states = new TreeMap<>();
        List<AresTestSources.Summary> summaries = summaries(javaSources);
        RestorationTypes restorationTypes = RestorationTypes.of(summaries);
        // The simple name Policy is resolved like the evaluation and the rewriting resolve it: a type of the same package in another file shadows Ares.
        summaries.forEach(
                summary -> AresTestSources.relevantType(summary).filter(type -> type.policies().size() == 1 && type.policies().getFirst().isEvaluable()).ifPresent(type -> {
                    states.put(annotationKey(type.qualifiedName(), null), type.policies().getFirst().isActivated());
                    Map<String, String> signatures = methodSignatures(type, restorationTypes);
                    type.methodPolicies().forEach((method, annotation) -> {
                        if (annotation.isEvaluable()) {
                            states.put(annotationKey(type.qualifiedName(), signatures.get(method)), annotation.isActivated());
                        }
                    });
                }));
        return states;
    }

    /**
     * Decides which files are scanned as Java sources. Both the scan of a checkout and the scan of a committed tree use it, so both see the same sources.
     *
     * @param path   a regular file of the repository, relative to its root, with forward slashes
     * @param isFile whether a path, relative to the root, is a regular file of the repository
     * @return whether the path is a Java file outside the tool and build output directories, i.e. one that {@link TestRepositoryCheckout#setPolicyAnnotationsActive} would also
     *         rewrite
     */
    public static boolean isJavaSourcePath(String path, Predicate<String> isFile) {
        if (!path.endsWith(".java")) {
            return false;
        }
        String[] segments = path.split("/");
        StringBuilder directory = new StringBuilder();
        // The last segment is the file itself; only the directories above it can hold tool or build output.
        for (int index = 0; index < segments.length - 1; index++) {
            String name = segments[index];
            if (name.isEmpty()) {
                continue;
            }
            if (IGNORED_DIRECTORIES.contains(name) || (BUILD_OUTPUT_DIRECTORIES.contains(name) && containsBuildFile(directory.toString(), isFile))) {
                return false;
            }
            directory.append(name).append('/');
        }
        return true;
    }

    /**
     * @param directory a directory of the repository, relative to its root, empty or ending with a slash
     * @return whether the directory is the root of a (sub)project, i.e. it contains a build file
     */
    private static boolean containsBuildFile(String directory, Predicate<String> isFile) {
        return BUILD_FILES.stream().anyMatch(buildFile -> isFile.test(directory + buildFile));
    }

    /**
     * @param buildFiles the build files of the tests repository, e.g. only those its project type runs, see {@link BuildFiles#ranBy}
     * @return the build tool whose build file pins an Ares version, see {@link #detectBuildTool(String, String)}
     */
    public static Optional<BuildTool> detectBuildTool(BuildFiles buildFiles) {
        return detectBuildTool(buildFiles.gradleBuild(), buildFiles.mavenPom());
    }

    /**
     * @param gradleBuild content of {@code build.gradle}, if the repository has one
     * @param mavenPom    content of {@code pom.xml}, if the repository has one
     * @return the build tool whose build file pins an Ares version; a Gradle build that assigns the version decides it, so if Artemis cannot read its pins,
     *         e.g. pins of different versions, there is none, as the pin of a POM next to it neither tells nor changes the version the Gradle build uses
     */
    static Optional<BuildTool> detectBuildTool(@Nullable String gradleBuild, @Nullable String mavenPom) {
        if (gradleAssignsAresVersion(gradleBuild)) {
            return BuildFileSyntax.aresVersionPins(gradleBuild, BuildTool.GRADLE).isEmpty() ? Optional.empty() : Optional.of(BuildTool.GRADLE);
        }
        if (mavenPom != null && !BuildFileSyntax.aresVersionPins(mavenPom, BuildTool.MAVEN).isEmpty()) {
            return Optional.of(BuildTool.MAVEN);
        }
        return Optional.empty();
    }

    private static boolean gradleAssignsAresVersion(@Nullable String gradleBuild) {
        return gradleBuild != null && BuildFileSyntax.assignsGradleAresVersion(gradleBuild);
    }

    /**
     * Reads the Ares version from build file contents, e.g. as stored in a commit, without needing a working copy.
     *
     * @param gradleBuild content of {@code build.gradle}, if the repository has one
     * @param mavenPom    content of {@code pom.xml}, if the repository has one
     * @return the Ares version pinned in the build file, if any
     */
    public static Optional<String> parseAresVersion(@Nullable String gradleBuild, @Nullable String mavenPom) {
        return detectBuildTool(gradleBuild, mavenPom).map(buildTool -> {
            String content = buildTool == BuildTool.GRADLE ? gradleBuild : mavenPom;
            return BuildFileSyntax.aresVersionPins(content, buildTool).getFirst().group(2).trim();
        });
    }
}

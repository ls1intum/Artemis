package de.tum.cit.aet.artemis.sandbox.util;

import static de.tum.cit.aet.artemis.sandbox.util.PolicyChangeRules.ENTITY_NAME;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.jgit.errors.IncorrectObjectTypeException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.revwalk.RevWalk;
import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFile;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxState;

/**
 * The checks that a change of the policy editor is still based on the policies in the tests repository: the change rewrites the policy files and the
 * {@code @Policy} annotations from the state the editor loaded, so a commit that changed them since makes it a conflict.
 */
public final class PolicyConflicts {

    private PolicyConflicts() {
    }

    /**
     * A retry only succeeds while the policies are still as the commit of the change left them. A later commit that reverts or changes them supersedes the
     * change, e.g. another instructor's, so the retry fails as a conflict instead of reporting that commit as the result; a commit that changes something
     * else, e.g. the body of a test, keeps it. Like a first attempt, see {@link #requireUnchangedSince(Repository, String)}, it fails if another Ares version
     * was pinned since.
     *
     * @param repository    the checkout of the tests repository
     * @param appliedCommit the commit of the change
     */
    public static void requireStillApplied(Repository repository, String appliedCommit) {
        try {
            requireUnchangedSince(repository, appliedCommit);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Refuses a change if a policy changed in the repository since the editor loaded the policies: a policy file, which test classes point to which file, an
     * annotation of a test class or test method, e.g. a new override without a policy file, or the entries of a policy, e.g. a test added to a class assigned
     * case by case, because the change rewrites the annotations from the state it was loaded with, or the pinned Ares version, because the review checked the
     * policies against the version of the loaded commit. Commits that change something else, e.g. the body of a test, do not conflict. An id that names no
     * commit, e.g. a file of the repository, conflicts like a commit that no longer exists.
     *
     * @param repository     the checkout of the tests repository
     * @param baseCommitHash the commit the editor loaded the policies from
     * @throws IOException if a commit cannot be read
     */
    public static void requireUnchangedSince(Repository repository, String baseCommitHash) throws IOException {
        requireUnchangedSince(repository, repository.resolve(Constants.HEAD), baseCommitHash);
    }

    /**
     * Like {@link #requireUnchangedSince(Repository, String)}, for a commit that need not be the head of the repository, e.g. the head of a branch of a
     * bare repository.
     *
     * @param repository     the checkout or bare repository of the tests
     * @param head           the commit the change is applied to; null for a repository without a commit
     * @param baseCommitHash the commit the editor loaded the policies from
     * @throws IOException if a commit cannot be read
     */
    public static void requireUnchangedSince(Repository repository, @Nullable ObjectId head, String baseCommitHash) throws IOException {
        if (head != null && head.name().equals(baseCommitHash)) {
            return;
        }
        ObjectId base = repository.resolve(baseCommitHash);
        try (RevWalk revWalk = new RevWalk(repository)) {
            if (base == null || head == null || !repository.getObjectDatabase().has(base)) {
                throw policiesChanged();
            }
            RevTree baseTree = parseCommit(revWalk, base).getTree();
            RevTree headTree = revWalk.parseCommit(head).getTree();
            SandboxState baseState = TestRepositoryCommitFiles.evaluate(repository, baseTree);
            SandboxState headState = TestRepositoryCommitFiles.evaluate(repository, headTree);
            if (!policyReferences(baseState).equals(policyReferences(headState)) || !assignmentState(repository, baseTree).equals(assignmentState(repository, headTree))) {
                throw policiesChanged();
            }
            // The review checked the policies against the version of the loaded commit and showed the pins a version change rewrites, so neither the version
            // nor its pins may have changed since; other edits of the build file may.
            if (!TestRepositoryCommitFiles.aresPins(repository, baseTree).equals(TestRepositoryCommitFiles.aresPins(repository, headTree))) {
                throw policiesChanged();
            }
            for (PolicyFile policyFile : headState.policyFiles()) {
                Optional<String> path = TestRepositoryFiles.validatePolicyPath(policyFile.policyPath());
                if (path.isPresent() && !Objects.equals(TestRepositoryCommitFiles.readPolicyFile(repository, baseTree, path.get()).content(),
                        TestRepositoryCommitFiles.readPolicyFile(repository, headTree, path.get()).content())) {
                    throw policiesChanged();
                }
            }
        }
    }

    /**
     * Refuses a change that assigns test cases of a class one by one if the class got test cases since the editor loaded the policies, also ones that replace
     * a loaded test under the same name. In a class assigned as a whole, they use the policy of the class, and splitting the class would release them; in a
     * class already assigned case by case, the change would assign or release a test the editor never showed. A test added to a class that stays assigned as
     * a whole, or that is released as a whole, keeps following the class and does not conflict, and neither does a changed body.
     */
    static void requireKnownTestCasesOfSplitClasses(Repository repository, String baseCommitHash, Map<String, PolicyAssignments.TestClass> testClasses,
            Map<String, String> requested, Collection<PolicyAssignments.TestClass> reassigned) throws IOException {
        List<PolicyAssignments.TestClass> split = splitClasses(testClasses, requested, reassigned);
        ObjectId head = repository.resolve(Constants.HEAD);
        if (split.isEmpty() || (head != null && head.name().equals(baseCommitHash))) {
            return;
        }
        ObjectId base = repository.resolve(baseCommitHash);
        if (base == null) {
            throw policiesChanged();
        }
        try (RevWalk revWalk = new RevWalk(repository)) {
            Map<String, String> baseSources = TestRepositoryCommitFiles.javaSources(repository, parseCommit(revWalk, base).getTree());
            Map<String, String> headSources = head == null ? Map.of() : TestRepositoryCommitFiles.javaSources(repository, revWalk.parseCommit(head).getTree());
            Map<String, PolicyAssignments.TestClass> loaded = PolicyAssignments.read(baseSources);
            Map<String, AresTestSources.TypeDeclaration> baseTypes = typesByName(baseSources);
            Map<String, AresTestSources.TypeDeclaration> headTypes = typesByName(headSources);
            for (PolicyAssignments.TestClass testClass : split) {
                PolicyAssignments.TestClass loadedClass = loaded.get(testClass.qualifiedName());
                // A test that replaces a loaded one under the same name, e.g. runs() by runs(RepetitionInfo), was not shown either, also one the class
                // inherits from its superclass; a changed body was.
                if (loadedClass == null || !testSignatures(baseTypes, loadedClass.qualifiedName()).containsAll(testSignatures(headTypes, testClass.qualifiedName()))) {
                    throw policiesChanged();
                }
            }
        }
    }

    /**
     * @param requested  the requested assignments by their entry, e.g. {@code pkg.T#runs}
     * @param reassigned the classes whose annotations the change rewrites
     * @return the classes whose test cases the change assigns or releases one by one: those it assigns case by case, and the rewritten ones that are
     *         assigned case by case now
     */
    private static List<PolicyAssignments.TestClass> splitClasses(Map<String, PolicyAssignments.TestClass> testClasses, Map<String, String> requested,
            Collection<PolicyAssignments.TestClass> reassigned) {
        Set<String> caseByCase = requested.keySet().stream().filter(PolicyConflicts::isTestCaseEntry).map(PolicyAssignments::testClassOf)
                .collect(Collectors.toCollection(HashSet::new));
        // The reassigned classes hold the entries after the change; whether a class is assigned case by case now tells its state before it.
        reassigned.stream().map(testClass -> testClasses.get(testClass.qualifiedName()))
                .filter(testClass -> testClass != null && testClass.entries().keySet().stream().anyMatch(PolicyConflicts::isTestCaseEntry))
                .forEach(testClass -> caseByCase.add(testClass.qualifiedName()));
        return testClasses.values().stream().filter(testClass -> caseByCase.contains(testClass.qualifiedName())).toList();
    }

    private static boolean isTestCaseEntry(String entry) {
        return entry.indexOf(PolicyAssignments.METHOD_SEPARATOR) >= 0;
    }

    /** @return the top-level types of the sources, by their qualified name */
    private static Map<String, AresTestSources.TypeDeclaration> typesByName(Map<String, String> javaSources) {
        Map<String, AresTestSources.TypeDeclaration> types = new HashMap<>();
        TestRepositoryFiles.summaries(javaSources).forEach(summary -> summary.topLevelTypes().forEach(type -> types.putIfAbsent(type.qualifiedName(), type)));
        return types;
    }

    /**
     * @param qualifiedName the test class whose test methods are read; another type of the same file, e.g. a helper with a test method of the same signature,
     *                          does not count
     * @return the signatures of the test methods the test class runs, e.g. {@code runs(int)}, its own and those of its superclasses in the repository, each
     *         with the class that declares it, so a replaced inherited test counts as a change, too; none if there is no source. A test method of a
     *         superclass that a subclass overrides, see {@link AresTestInheritance#isOverridden(AresTestSources.TypeDeclaration, AresTestCases.TestSignature,
     *         List, AresTestInheritance.MemberTypes)}, is not run as it is written, so a change of it changes no test the class runs.
     */
    private static Set<String> testSignatures(Map<String, AresTestSources.TypeDeclaration> types, String qualifiedName) {
        Set<String> signatures = new HashSet<>();
        Set<String> visited = new HashSet<>();
        List<AresTestSources.TypeDeclaration> subclasses = new ArrayList<>();
        AresTestInheritance.MemberTypes memberTypes = new AresTestInheritance.MemberTypes(types);
        AresTestSources.TypeDeclaration type = types.get(qualifiedName);
        while (type != null && visited.add(type.qualifiedName())) {
            String declaringClass = type.qualifiedName();
            AresTestSources.TypeDeclaration superclass = type;
            type.testSignatures().stream().filter(signature -> !AresTestInheritance.isOverridden(superclass, signature, subclasses, memberTypes))
                    .forEach(signature -> signatures.add(declaringClass + PolicyAssignments.METHOD_SEPARATOR + identity(signature, superclass, memberTypes)));
            subclasses.add(type);
            type = type.superclass().stream().map(types::get).filter(Objects::nonNull).findFirst().orElse(null);
        }
        return signatures;
    }

    /**
     * @param type        the class that declares the test method
     * @param memberTypes the member types in scope of the types of the repository
     * @return the text of the signature, which names a parameter type that the file does not resolve itself only by its simple name, e.g.
     *         {@code runs(?Date)}, followed by the wildcard imports of the file, which may provide that type, e.g. {@code runs(?Date) with java.sql.*}, and
     *         by the imported names that a member type in scope of the class may shadow, e.g. {@code runs(java.util.Date) shadowing Date} once a superclass
     *         declares a member type {@code Date}: a change of these imports or member types alone may replace the test by another one
     */
    private static String identity(AresTestCases.TestSignature signature, AresTestSources.TypeDeclaration type, AresTestInheritance.MemberTypes memberTypes) {
        String identity = signature.text();
        if (signature.dependsOnPackage() && !signature.wildcardImports().isEmpty()) {
            identity += " with " + signature.wildcardImports().stream().map(imported -> imported + ".*").collect(Collectors.joining(", "));
        }
        if (signature.importedNames().isEmpty()) {
            return identity;
        }
        // Where the member types are unknown, e.g. of a supertype outside the repository, any imported name may be shadowed.
        Set<String> inScope = memberTypes.inScope(type).orElse(signature.importedNames());
        List<String> shadowed = signature.importedNames().stream().filter(inScope::contains).sorted().toList();
        return shadowed.isEmpty() ? identity : identity + " shadowing " + String.join(", ", shadowed);
    }

    /**
     * The {@code @Policy} annotations of a test class, without its test cases, which a change of the tests may change without changing a policy.
     *
     * @param active            whether its annotation enforces a policy
     * @param classPolicyPath   the policy file of its annotation
     * @param methodPolicyPaths the policy files of the annotations of its test methods
     * @param defaultMethods    the test methods whose annotation gives them the strict default policy
     * @param switchedOff       the test methods whose annotation switches the sandbox off
     * @param otherArguments    the other arguments of the annotations, e.g. {@code withinPath}, by the test method they are on and the empty string for the class
     */
    private record Annotations(boolean active, @Nullable String classPolicyPath, Map<String, String> methodPolicyPaths, Set<String> defaultMethods, Set<String> switchedOff,
            Map<String, Map<String, String>> otherArguments) {
    }

    /**
     * The state of the {@code @Policy} annotations of a commit that a change is based on: the annotations of each test class and the entries they give each
     * policy. A test added to a class assigned case by case changes the entries, because the change would assign the class without it; a test added to a
     * class assigned as a whole does not, and neither does the body of a test.
     */
    private record AssignmentState(Map<String, Annotations> annotations, Map<String, List<String>> entries) {
    }

    private static AssignmentState assignmentState(Repository repository, RevTree tree) throws IOException {
        Map<String, String> javaSources = TestRepositoryCommitFiles.javaSources(repository, tree);
        Map<String, PolicyAssignments.TestClass> testClasses = PolicyAssignments.read(javaSources);
        Map<String, Annotations> annotations = new HashMap<>();
        AresTestSources.RepositoryTypes repositoryTypes = TestRepositoryFiles.repositoryTypes(javaSources);
        for (PolicyAssignments.TestClass testClass : testClasses.values()) {
            Map<String, Map<String, String>> arguments = otherArguments(testClass.sourcePath(), javaSources.get(testClass.sourcePath()), repositoryTypes);
            Annotations classAnnotations = new Annotations(testClass.active(), testClass.classPolicyPath(), testClass.methodPolicyPaths(), testClass.defaultMethods(),
                    testClass.switchedOff(), arguments);
            annotations.put(testClass.qualifiedName(), classAnnotations);
        }
        return new AssignmentState(annotations, PolicyAssignments.entriesByPolicy(testClasses.values()));
    }

    /**
     * @return the arguments of the {@code @Policy} annotations of the test class in the file other than its policy file and switch, e.g. {@code withinPath},
     *         by the test method they are on and the empty string for the class
     */
    private static Map<String, Map<String, String>> otherArguments(String path, String source, AresTestSources.RepositoryTypes repositoryTypes) {
        Map<String, Map<String, String>> arguments = new HashMap<>();
        AresTestSources.relevantType(AresTestSources.analyze(path, source, repositoryTypes)).ifPresent(type -> {
            type.policies().forEach(annotation -> arguments.put("", AresPolicyAnnotations.otherArguments(annotation)));
            type.methodPolicies().forEach((method, annotation) -> arguments.put(method, AresPolicyAnnotations.otherArguments(annotation)));
        });
        return arguments;
    }

    private static Map<String, List<String>> policyReferences(SandboxState state) {
        return state.policyFiles().stream().collect(Collectors.toMap(PolicyFile::policyPath, PolicyFile::referencedBy));
    }

    /**
     * @param revWalk the walk to parse the commit with
     * @param id      the id of the commit the editor loaded the policies from
     * @return the commit the editor loaded the policies from
     * @throws IOException       if the commit cannot be read
     * @throws ConflictException if the id names another object of the repository, e.g. a file, so the editor cannot have loaded it
     */
    public static RevCommit parseCommit(RevWalk revWalk, ObjectId id) throws IOException {
        try {
            return revWalk.parseCommit(id);
        }
        catch (IncorrectObjectTypeException _) {
            throw policiesChanged();
        }
    }

    /**
     * Requires that the tests repository still has a commit as its head commit. A change that was made for everything the commit holds, like a suggested one
     * for what its tests do, is refused once anything was pushed, whereas {@link #requireUnchangedSince(Repository, String)} only looks at the policies.
     *
     * @param repository the checked-out exercise-tests repository
     * @param commitHash the commit the change was made for
     * @throws IOException       if the repository cannot be read
     * @throws ConflictException if the head commit is another one
     */
    public static void requireHead(Repository repository, String commitHash) throws IOException {
        ObjectId head = repository.resolve(Constants.HEAD);
        if (head == null || !head.name().equals(commitHash)) {
            throw repositoryChanged();
        }
    }

    /**
     * @return the refusal of a change that was made for another commit than the head commit of the tests repository
     */
    public static ConflictException repositoryChanged() {
        return new ConflictException("The tests repository changed after this change was made for it. Suggest the policies again.", ENTITY_NAME, "sandboxRepositoryChanged");
    }

    private static ConflictException policiesChanged() {
        return new ConflictException("The security policies changed in the tests repository after the editor loaded them. Reload them and try again.", ENTITY_NAME,
                "sandboxPolicyChanged");
    }
}

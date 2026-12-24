package de.tum.cit.aet.artemis.sandbox.util;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.eclipse.jgit.lib.ObjectId;
import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.sandbox.domain.BuildTool;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFile;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileContent;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxState;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyDocumentDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyPreviewDTO;

/**
 * Applies a change of the policy editor to a checkout of the tests repository: writes, renames and deletes the policy files and rewrites the {@code @Policy}
 * annotations so that each assigned test uses its policy. The checks of {@link PolicyChangeRules} and {@link PolicyConflicts} decide whether a change may be
 * applied at all.
 */
public final class PolicyChanges {

    private PolicyChanges() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * The paths of the existing policies a change affects.
     *
     * @param vacated the paths the change frees: deleted policies and the old paths of renamed ones
     * @param touched the policies the change rewrites, renames or deletes
     * @param deleted the vacated files that hold a policy; only they are deleted, so only they make room for a new policy at or below their path
     */
    public record ChangedPaths(Set<String> vacated, Set<String> touched, Set<String> deleted) {
    }

    /**
     * @param root     the root of the checkout
     * @param change   the change
     * @param existing the policy files that active annotations point to, by their path
     * @return the paths of the existing policies the change affects
     */
    public static ChangedPaths changedPaths(Path root, SandboxPolicyChangeDTO change, Map<String, PolicyFile> existing) {
        return changedPaths(path -> TestRepositoryCheckout.readPolicyFile(root, path), change, existing);
    }

    /**
     * Like {@link #changedPaths(Path, SandboxPolicyChangeDTO, Map)}, reading the policy files with the reader, e.g. from a commit for the preview, so that
     * the preview checks the paths of a change exactly like the commit does.
     *
     * @param reader   reads a policy file by its validated path
     * @param change   the change
     * @param existing the policy files that active annotations point to, by their path
     * @return the paths of the existing policies the change affects
     */
    public static ChangedPaths changedPaths(Function<String, PolicyFileContent> reader, SandboxPolicyChangeDTO change, Map<String, PolicyFile> existing) {
        Set<String> removed = new LinkedHashSet<>();
        for (String removedPath : change.removedPolicyPaths()) {
            removed.add(PolicyChangeRules.requireExistingPolicy(existing, PolicyChangeRules.requireValidPolicyPath(removedPath)));
        }
        Set<String> vacated = new HashSet<>(removed);
        Set<String> touched = new HashSet<>(removed);
        for (SandboxPolicyChangeDTO.PolicyChangeDTO policy : change.policies()) {
            if (policy.previousPolicyPath() != null) {
                String previousPath = PolicyChangeRules.requireExistingPolicy(existing, PolicyChangeRules.requireValidPolicyPath(policy.previousPolicyPath()));
                if (!touched.add(previousPath)) {
                    throw PolicyChangeRules.listedTwice(previousPath);
                }
                if (!previousPath.equals(PolicyChangeRules.requireValidPolicyPath(policy.document().policyPath()))) {
                    vacated.add(previousPath);
                }
            }
        }
        Set<String> deleted = vacated.stream().filter(path -> PolicyChangeRules.holdsPolicy(reader.apply(path))).collect(Collectors.toSet());
        return new ChangedPaths(vacated, touched, deleted);
    }

    /**
     * Renders a changed policy after checking that its file can be written: a new path must not take the place of another file, a rewritten policy must be
     * one the editor can rewrite without losing content, and a policy may only start scanning the libraries students use if the build attaches the Ares
     * agent, which Ares needs for it.
     *
     * @param root              the root of the checkout
     * @param policy            the changed policy
     * @param existing          the policy files that active annotations point to, by their path
     * @param deleted           the policy files the change deletes, which make room for the policy
     * @param attachesAresAgent whether the build of the checkout attaches the Ares agent, see {@link AresAgentDetection#attachesAresAgent}
     * @param buildTool         the build tool the tests repository is built with; null if it cannot be detected
     * @return the content of the policy file
     */
    public static String render(Path root, SandboxPolicyChangeDTO.PolicyChangeDTO policy, Map<String, PolicyFile> existing, Set<String> deleted, boolean attachesAresAgent,
            @Nullable BuildTool buildTool) {
        String path = PolicyChangeRules.requireValidPolicyPath(policy.document().policyPath());
        @Nullable
        String previousPath = policy.previousPolicyPath() == null ? null : PolicyChangeRules.requireValidPolicyPath(policy.previousPolicyPath());
        @Nullable
        String previous = previousPath == null ? null : TestRepositoryCheckout.readPolicyFile(root, previousPath).content();
        @Nullable
        String previousLanguageConfiguration = previousPath == null ? null : requireEditable(previousPath, previous, existing).languageConfiguration();
        requireMatchingBuildTool(path, policy.document().languageConfiguration(), previousLanguageConfiguration, buildTool);
        if (!path.equals(previousPath) && !deleted.contains(path) && Files.exists(root.resolve(path), LinkOption.NOFOLLOW_LINKS)) {
            throw PolicyChangeRules.fileExists(path);
        }
        if (PolicyChangeRules.liesBelowAFile(root, path, deleted)) {
            throw PolicyChangeRules.invalidPath(path, "lies below a file of the tests repository.");
        }
        requireAgentToStartScanning(path, policy.document().languageConfiguration(), previousLanguageConfiguration, attachesAresAgent);
        PolicyChangeRules.requireNoNewEntriesWithoutPermission(path, policy.document(), previous);
        return PolicyChangeRules.requireReadableSize(path, PolicyDocuments.render(policy.document(), previous));
    }

    /**
     * A policy that already scans the libraries may keep doing so, so that the editor can still change it; only starting to scan needs the agent. The save and
     * its preview check this alike, so the review never shows a change that the save refuses.
     *
     * @param path                          the validated path of the policy
     * @param languageConfiguration         the language configuration the policy is saved with
     * @param previousLanguageConfiguration the language configuration of the policy before; null for a new policy
     * @param attachesAresAgent             whether the build attaches the Ares agent, see {@link AresAgentDetection#attachesAresAgent}
     */
    public static void requireAgentToStartScanning(String path, @Nullable String languageConfiguration, @Nullable String previousLanguageConfiguration, boolean attachesAresAgent) {
        if (PolicyChangeRules.usesInstrumentation(languageConfiguration) && !attachesAresAgent && !PolicyChangeRules.usesInstrumentation(previousLanguageConfiguration)) {
            throw PolicyChangeRules.refused("The build of the tests repository does not attach the Ares agent, which scanning the libraries students use needs.",
                    "sandboxPolicyAgentMissing", Map.of("path", path));
        }
    }

    /**
     * A policy that the editor shows read-only is never rewritten, because the editor cannot keep all of its content.
     *
     * @param path     the validated path of the policy
     * @param content  the content of the policy file; null if it cannot be read
     * @param existing the policy files that active annotations point to, by their path, which include the policy
     * @return the document of the policy as committed
     */
    public static SandboxPolicyDocumentDTO requireEditable(String path, @Nullable String content, Map<String, PolicyFile> existing) {
        SandboxPolicyDocumentDTO document = PolicyDocuments.parse(path, content, existing.get(path).problem()).document();
        if (document == null) {
            throw PolicyChangeRules.refused(PolicyChangeRules.THE_POLICY + path + " can only be changed in the repository, because the editor cannot keep all of its content.",
                    "sandboxPolicyReadOnly", Map.of("path", path));
        }
        return document;
    }

    /**
     * Ares refuses to run a policy whose language configuration names another build tool than the one the tests repository is built with, so every test it
     * guards fails. A policy that already names the other build tool may keep it, so that the editor can still change the rest of it; only switching to it,
     * or a new policy with it, is refused. A name that Ares does not know fails the tests as well and is refused in the same way, also for
     * a version whose rules Artemis does not know. The save and its preview check this alike, so the review never shows a change that the save refuses.
     *
     * @param path                          the validated path of the policy
     * @param languageConfiguration         the language configuration the policy is saved with
     * @param previousLanguageConfiguration the language configuration of the policy before; null for a new policy
     * @param buildTool                     the build tool the tests repository is built with; null if it cannot be detected, then it is not compared
     */
    public static void requireMatchingBuildTool(String path, @Nullable String languageConfiguration, @Nullable String previousLanguageConfiguration,
            @Nullable BuildTool buildTool) {
        if (languageConfiguration != null && !Objects.equals(languageConfiguration, previousLanguageConfiguration)
                && !SecurityPolicySchema.isLanguageConfiguration(languageConfiguration)) {
            throw PolicyChangeRules.invalidPolicy(path, List.of("Ares does not know the programming language configuration " + languageConfiguration + "."));
        }
        Optional<BuildTool> named = buildToolOf(languageConfiguration);
        if (buildTool == null || named.isEmpty() || named.get() == buildTool || named.equals(buildToolOf(previousLanguageConfiguration))) {
            return;
        }
        throw PolicyChangeRules.refused(
                PolicyChangeRules.THE_POLICY + path + " names the build tool " + named.get() + ", but the tests repository is built with " + buildTool + ".",
                "sandboxPolicyBuildToolMismatch", Map.of("path", path, "buildTool", buildTool.name()));
    }

    /**
     * @return the build tool a Java language configuration names, e.g. {@code MAVEN} for {@code JAVA_USING_MAVEN_ARCHUNIT_AND_ASPECTJ}; empty for another one
     */
    private static Optional<BuildTool> buildToolOf(@Nullable String languageConfiguration) {
        if (languageConfiguration == null) {
            return Optional.empty();
        }
        return Arrays.stream(BuildTool.values()).filter(tool -> languageConfiguration.startsWith("JAVA_USING_" + tool.name() + "_")).findFirst();
    }

    /**
     * Applies a checked change to the checkout: deletes the vacated policy files, writes the rendered ones and rewrites the annotations of the test classes
     * whose assignment changes. Refuses a change that leaves a written policy without a test or the sandbox in another state than configured.
     *
     * @param repository     the checkout
     * @param baseCommitHash the commit the editor loaded the policies from
     * @param change         the change
     * @param changedPaths   the paths of the existing policies the change affects, see {@link #changedPaths}
     * @param rendered       the content of each written policy, by its path
     * @param existingPaths  the paths of the policy files that active annotations pointed to before the change
     * @throws IOException if the history of the checkout cannot be read
     */
    public static void apply(Repository repository, String baseCommitHash, SandboxPolicyChangeDTO change, ChangedPaths changedPaths, Map<String, String> rendered,
            Set<String> existingPaths) throws IOException {
        Path root = repository.getLocalPath();
        // A source the readers skip for its size may use a policy the change renames or deletes, which neither the rewrite nor the final check would see.
        List<String> unreadable = TestRepositoryCheckout.oversizedPolicySources(root);
        if (!unreadable.isEmpty()) {
            throw PolicyChangeRules.refused("These test sources are larger than 1 MiB and are not read, so the policies cannot be changed: " + String.join(", ", unreadable),
                    "sandboxSourceTooLarge", Map.of("path", unreadable.getFirst()));
        }
        Map<String, PolicyAssignments.TestClass> testClasses = PolicyAssignments.read(TestRepositoryCheckout.javaSources(root));
        // A policy that no test used before the change, e.g. one that only a class annotation names whose test cases all override it, may stay unused.
        Map<String, List<String>> assignedBefore = PolicyAssignments.entriesByPolicy(testClasses.values());
        Set<String> unusedBefore = existingPaths.stream().filter(path -> assignedBefore.getOrDefault(path, List.of()).isEmpty()).collect(Collectors.toSet());
        Map<String, String> requested = PolicyChangeRules.requestedEntries(change, testClasses, changedPaths.touched());
        List<PolicyAssignments.TestClass> reassigned = PolicyChangeRules.reassignedTestClasses(testClasses, requested, changedPaths.vacated());
        PolicyConflicts.requireKnownTestCasesOfSplitClasses(repository, baseCommitHash, testClasses, requested, reassigned);

        // A vacated path that holds no policy, e.g. a directory or an unrelated YAML file that an annotation named by mistake, keeps what it holds.
        changedPaths.deleted().forEach(path -> TestRepositoryCheckout.deletePolicyFileIfPolicy(root, path));
        rendered.forEach((path, content) -> TestRepositoryCheckout.writePolicy(root, path, content));
        PolicyAssignments.assignTestCases(root, reassigned);
        requireUsedPoliciesAndConfiguration(root, rendered.keySet(), unusedBefore);
    }

    /**
     * Refuses a change that leaves a written policy without a test that uses it, or that leaves the sandbox in another state than configured. A policy that no
     * test case used before the change may keep having none.
     *
     * @param unusedBefore the existing policies that no test case used before the change
     */
    private static void requireUsedPoliciesAndConfiguration(Path root, Set<String> writtenPolicies, Set<String> unusedBefore) {
        SandboxState after = TestRepositoryCheckout.evaluate(root);
        Set<String> referencedPolicies = after.policyFiles().stream().map(PolicyFile::policyPath).collect(Collectors.toSet());
        // A class annotation can still point to a policy whose test cases all override it, so each policy needs a test case that uses it, too.
        Map<String, List<String>> assignedAfter = PolicyAssignments.entriesByPolicy(PolicyAssignments.read(TestRepositoryCheckout.javaSources(root)).values());
        for (String path : writtenPolicies) {
            if (!referencedPolicies.contains(path) || (assignedAfter.getOrDefault(path, List.of()).isEmpty() && !unusedBefore.contains(path))) {
                throw PolicyChangeRules.refused("No test uses the policy " + path + ". Assign at least one test case to it.", "sandboxPolicyUnused", Map.of("path", path));
            }
        }
        if (after.status() != SandboxStatus.CONFIGURED) {
            throw PolicyChangeRules.refused("The change would leave the sandbox " + after.status() + ", so it was not saved.", "sandboxPolicyBreaksConfiguration",
                    Map.of("status", after.status().name()));
        }
    }

    /**
     * Refuses a change whose written policies no test would use after the rewrite of the annotations, like a commit of it does, so the review never shows a
     * change that the save refuses for an unused policy. A policy that no test case used before the change may keep having none.
     *
     * @param javaSources   the Java sources of the commit the change is based on, by their path
     * @param rewritten     the test classes the change rewrites, see {@link #rewrittenTestClasses}
     * @param change        the change
     * @param existingPaths the paths of the policy files that active annotations point to before the change
     */
    public static void requireUsedPolicies(Map<String, String> javaSources, List<SandboxPolicyPreviewDTO.FileDTO> rewritten, SandboxPolicyChangeDTO change,
            Set<String> existingPaths) {
        Map<String, List<String>> assignedBefore = PolicyAssignments.entriesByPolicy(PolicyAssignments.read(javaSources).values());
        Map<String, String> after = new HashMap<>(javaSources);
        rewritten.forEach(file -> after.put(file.path(), file.after()));
        Map<String, List<String>> assignedAfter = PolicyAssignments.entriesByPolicy(PolicyAssignments.read(after).values());
        for (SandboxPolicyChangeDTO.PolicyChangeDTO policy : change.policies()) {
            String path = PolicyChangeRules.requireValidPolicyPath(policy.document().policyPath());
            boolean unusedBefore = existingPaths.contains(path) && assignedBefore.getOrDefault(path, List.of()).isEmpty();
            if (assignedAfter.getOrDefault(path, List.of()).isEmpty() && !unusedBefore) {
                throw PolicyChangeRules.refused("No test uses the policy " + path + ". Assign at least one test case to it.", "sandboxPolicyUnused", Map.of("path", path));
            }
        }
    }

    /**
     * The test classes whose {@code @Policy} annotations a commit of the change rewrites, before and after, computed like the commit does, so the review shows
     * them.
     *
     * @param javaSources the Java sources of the commit the change is based on, by their path
     * @param change      the change
     * @return the rewritten test classes
     * @throws de.tum.cit.aet.artemis.core.exception.BadRequestAlertException if the change assigns the tests in a way a commit refuses
     */
    public static List<SandboxPolicyPreviewDTO.FileDTO> rewrittenTestClasses(Map<String, String> javaSources, SandboxPolicyChangeDTO change) {
        try {
            return rewrite(javaSources, change, null, null);
        }
        catch (IOException e) {
            // Without a repository, nothing is read from the history.
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Like {@link #rewrittenTestClasses(Map, SandboxPolicyChangeDTO)}, also refusing a split of a class that got test cases since the commit the editor
     * loaded the policies from, like the commit of the change does, see {@link PolicyConflicts#requireKnownTestCasesOfSplitClasses}.
     *
     * @param javaSources the Java sources of the commit, by their path
     * @param change      the change
     * @param repository  the tests repository
     * @param commit      the commit whose sources are given
     * @return the rewritten test classes
     * @throws de.tum.cit.aet.artemis.core.exception.ConflictException if the change splits a class that got test cases since its base commit
     * @throws IOException                                             if the history of the repository cannot be read
     */
    public static List<SandboxPolicyPreviewDTO.FileDTO> rewrittenTestClasses(Map<String, String> javaSources, SandboxPolicyChangeDTO change, Repository repository, ObjectId commit)
            throws IOException {
        return rewrite(javaSources, change, repository, commit);
    }

    private static List<SandboxPolicyPreviewDTO.FileDTO> rewrite(Map<String, String> javaSources, SandboxPolicyChangeDTO change, @Nullable Repository repository,
            @Nullable ObjectId commit) throws IOException {
        Map<String, PolicyAssignments.TestClass> testClasses = PolicyAssignments.read(javaSources);
        Set<String> touched = new HashSet<>();
        Set<String> vacated = new HashSet<>();
        for (String removedPath : change.removedPolicyPaths()) {
            String path = PolicyChangeRules.requireValidPolicyPath(removedPath);
            touched.add(path);
            vacated.add(path);
        }
        for (SandboxPolicyChangeDTO.PolicyChangeDTO policy : change.policies()) {
            if (policy.previousPolicyPath() != null) {
                String previousPath = PolicyChangeRules.requireValidPolicyPath(policy.previousPolicyPath());
                touched.add(previousPath);
                if (!previousPath.equals(PolicyChangeRules.requireValidPolicyPath(policy.document().policyPath()))) {
                    vacated.add(previousPath);
                }
            }
        }
        Map<String, String> requested = PolicyChangeRules.requestedEntries(change, testClasses, touched);
        List<PolicyAssignments.TestClass> reassigned = PolicyChangeRules.reassignedTestClasses(testClasses, requested, vacated);
        if (repository != null && commit != null) {
            PolicyConflicts.requireKnownTestCasesOfSplitClasses(repository, commit, change.baseCommitHash(), testClasses, requested, reassigned);
        }
        List<SandboxPolicyPreviewDTO.FileDTO> files = new ArrayList<>();
        AresTestSources.RepositoryTypes repositoryTypes = TestRepositoryFiles.repositoryTypes(javaSources);
        for (PolicyAssignments.TestClass testClass : reassigned) {
            String path = testClass.sourcePath();
            String before = javaSources.get(path);
            String after = PolicyAssignments.assigned(testClass, before, repositoryTypes);
            if (!after.equals(before)) {
                files.add(new SandboxPolicyPreviewDTO.FileDTO(path, path, before, after));
            }
        }
        return files;
    }
}

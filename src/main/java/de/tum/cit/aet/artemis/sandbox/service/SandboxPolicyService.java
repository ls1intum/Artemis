package de.tum.cit.aet.artemis.sandbox.service;

import static de.tum.cit.aet.artemis.sandbox.service.SandboxConfigurationService.ENTITY_NAME;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.eclipse.jgit.errors.IncorrectObjectTypeException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevTree;
import org.eclipse.jgit.revwalk.RevWalk;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorAlertException;
import de.tum.cit.aet.artemis.localvc.service.BareGitRepositoryService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.sandbox.config.SandboxEnabled;
import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.BuildTool;
import de.tum.cit.aet.artemis.sandbox.domain.CompatibilityVerdict;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFile;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileContent;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileProblem;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxState;
import de.tum.cit.aet.artemis.sandbox.domain.SandboxStatus;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxConfigurationDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyChangeDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicyPreviewDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPolicySaveResultDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;
import de.tum.cit.aet.artemis.sandbox.util.AresAgentDetection;
import de.tum.cit.aet.artemis.sandbox.util.PolicyAssignments;
import de.tum.cit.aet.artemis.sandbox.util.PolicyChangeRules;
import de.tum.cit.aet.artemis.sandbox.util.PolicyChanges;
import de.tum.cit.aet.artemis.sandbox.util.PolicyDocuments;
import de.tum.cit.aet.artemis.sandbox.util.SecurityPolicySchema;
import de.tum.cit.aet.artemis.sandbox.util.TestRepositoryCheckout;
import de.tum.cit.aet.artemis.sandbox.util.TestRepositoryCommitFiles;
import de.tum.cit.aet.artemis.sandbox.util.TestRepositoryFiles;

/**
 * Reads the security policies of a programming exercise and the test cases they can be assigned to, for the policy editor.
 * <p>
 * The tests repository is the single source of truth: the editor shows the policy files that active {@code @Policy} annotations point to and which test
 * cases each of them covers, as the annotations decide it. Everything is read from one commit of the bare repository, so the policies and the test cases
 * never mix two states, and a working copy is never touched.
 */
@Conditional(SandboxEnabled.class)
@Lazy
@Service
public class SandboxPolicyService {

    private static final Logger log = LoggerFactory.getLogger(SandboxPolicyService.class);

    /** The action recorded in the commits of the editor, see {@link SandboxTestRepositoryService#ACTION_TRAILER_KEY}. */
    private static final String POLICY_ACTION = "policy";

    /** The refusals of rewriting a test class that depend on its source, which the editor cannot resolve by assigning the tests otherwise. */
    private static final Set<String> REFUSALS_OF_THE_REWRITE = Set.of("sandboxPolicyWithinPathNotLiteral", "sandboxSourceTooLarge");

    private static final String DEFAULT_COMMIT_MESSAGE = "Update the Ares security policy";

    private static final int MAX_COMMIT_MESSAGE_LENGTH = 1000;

    private final SandboxConfigurationService configurationService;

    private final SandboxTestRepositoryService testRepositoryService;

    private final BareGitRepositoryService bareGitRepositoryService;

    public SandboxPolicyService(SandboxConfigurationService configurationService, SandboxTestRepositoryService testRepositoryService,
            BareGitRepositoryService bareGitRepositoryService) {
        this.configurationService = configurationService;
        this.testRepositoryService = testRepositoryService;
        this.bareGitRepositoryService = bareGitRepositoryService;
    }

    /**
     * Reads the security policies of an exercise from the head commit of its tests repository.
     *
     * @param exercise the programming exercise
     * @return the policies, with the commit they were read from
     */
    public SandboxPoliciesDTO getPolicies(ProgrammingExercise exercise) {
        validateJavaExercise(exercise);
        return readTestRepository(exercise, (repository, commit) -> policiesAt(repository, commit, exercise.getPackageName(), exercise.getProjectType()));
    }

    /**
     * Lists the classes of a commit of the tests repository with their test cases, so that the editor shows the test cases of the commit it loaded the
     * policies from, even if the tests changed since.
     *
     * @param exercise   the programming exercise
     * @param commitHash the commit to read; null for the head commit
     * @return the test structure
     * @throws ConflictException if the tests repository has no such commit
     */
    public SandboxTestStructureDTO getTestStructure(ProgrammingExercise exercise, @Nullable String commitHash) {
        validateJavaExercise(exercise);
        return readTestRepository(exercise, (repository, head) -> {
            RevCommit commit = commitHash == null || commitHash.equals(head.name()) ? head : requireCommit(repository, commitHash);
            return PolicyAssignments.testStructure(TestRepositoryCommitFiles.javaSources(repository, commit.getTree()));
        });
    }

    /**
     * Renders the changed files without committing them, and checks the policies against the Ares version the tests repository pins.
     *
     * @param exercise the programming exercise
     * @param change   the changes
     * @return the files before and after the change, including the test classes whose annotations it rewrites, and whether the pinned version accepts the policies
     */
    public SandboxPolicyPreviewDTO preview(ProgrammingExercise exercise, SandboxPolicyChangeDTO change) {
        validateJavaExercise(exercise);
        PolicyChangeRules.requireValidChange(change);
        return readTestRepository(exercise, (repository, commit) -> {
            // Like the save, so the review never shows a change that the save refuses.
            if (change.baseCommitHash() != null) {
                requireUnchangedSince(change.baseCommitHash(), commit, SandboxPolicyService::policiesChanged);
            }
            return previewAt(repository, commit, change, false, exercise.getProjectType());
        });
    }

    /**
     * Renders a change like {@link #preview(ProgrammingExercise, SandboxPolicyChangeDTO)}, but only while the commit the change is based on is still the head
     * commit of the tests repository. A suggested change is made for everything that commit holds, e.g. for what its tests do, so it is not shown for
     * another one. Unlike the preview of the editor, it refuses invalid test case assignments as the save does, so that it never shows less than a save writes.
     *
     * @param exercise the programming exercise
     * @param change   the changes, with the commit they were made for
     * @return the files before and after the change, and whether the pinned version accepts the policies
     * @throws ConflictException        if the tests repository has another head commit
     * @throws BadRequestAlertException if a test case assignment of the change is invalid, e.g. names a test that does not exist
     */
    public SandboxPolicyPreviewDTO previewAtUnchangedHead(ProgrammingExercise exercise, SandboxPolicyChangeDTO change) {
        validateJavaExercise(exercise);
        PolicyChangeRules.requireValidChange(change);
        return readTestRepository(exercise, (repository, commit) -> {
            if (!commit.name().equals(change.baseCommitHash())) {
                throw repositoryChanged();
            }
            return previewAt(repository, commit, change, true, exercise.getProjectType());
        });
    }

    /**
     * Renders a change like {@link #preview(ProgrammingExercise, SandboxPolicyChangeDTO)}, but against the commit the change is based on instead of the head
     * commit, so that a change built from a snapshot is checked against that snapshot even if someone pushed since.
     *
     * @param exercise the programming exercise
     * @param change   the changes, with the commit they are based on
     * @return the files before and after the change, and whether the version pinned in that commit accepts the policies
     * @throws ConflictException if the tests repository has no such commit
     */
    public SandboxPolicyPreviewDTO previewAtBaseCommit(ProgrammingExercise exercise, SandboxPolicyChangeDTO change) {
        validateJavaExercise(exercise);
        PolicyChangeRules.requireValidChange(change);
        return readTestRepository(exercise,
                (repository, _) -> previewAt(repository, requireCommit(repository, String.valueOf(change.baseCommitHash())), change, false, exercise.getProjectType()));
    }

    /**
     * What a commit of the tests repository holds for the sandbox, read at once, so that its parts never mix two states.
     *
     * @param status             whether the sandbox is active and configured in the commit
     * @param policies           the policies as the editor shows them, with the hash of the commit
     * @param structure          the test classes with their test cases
     * @param javaSources        the Java sources, by their path
     * @param buildFiles         the build files at the root of the repository
     * @param tooLargeBuildFiles the build files that are not read because they are too large
     * @param takenPaths         the paths of all files and directories of the commit
     * @param ignoredPaths       whether Git would ignore a new file of a path, e.g. through an entry in a {@code .gitignore} file of the commit, so that it would not
     *                               be committed
     */
    public record Snapshot(SandboxStatus status, SandboxPoliciesDTO policies, SandboxTestStructureDTO structure, Map<String, String> javaSources, BuildFiles buildFiles,
            Set<String> tooLargeBuildFiles, Set<String> takenPaths, Predicate<String> ignoredPaths) {
    }

    /**
     * Reads the head commit of the tests repository for a policy suggestion.
     *
     * @param exercise the programming exercise
     * @return the policies, the test cases and the files of the head commit
     */
    public Snapshot getSnapshot(ProgrammingExercise exercise) {
        validateJavaExercise(exercise);
        return readTestRepository(exercise, (repository, commit) -> {
            RevTree tree = commit.getTree();
            Map<String, String> javaSources = TestRepositoryCommitFiles.javaSources(repository, tree);
            return new Snapshot(TestRepositoryCommitFiles.evaluate(repository, tree).status(), policiesAt(repository, commit, exercise.getPackageName(), exercise.getProjectType()),
                    PolicyAssignments.testStructure(javaSources), javaSources, TestRepositoryCommitFiles.buildFiles(repository, tree),
                    TestRepositoryCommitFiles.tooLargeBuildFiles(repository, tree), TestRepositoryCommitFiles.takenPaths(repository, tree),
                    TestRepositoryCommitFiles.ignoredPaths(repository, tree));
        });
    }

    /**
     * @param strictAssignments whether invalid test case assignments refuse the preview, as they refuse the save; otherwise the preview shows no rewritten
     *                              test class for them
     */
    private SandboxPolicyPreviewDTO previewAt(Repository repository, RevCommit commit, SandboxPolicyChangeDTO change, boolean strictAssignments, @Nullable ProjectType projectType)
            throws IOException {
        RevTree tree = commit.getTree();
        @Nullable
        String frameworkVersion = TestRepositoryCommitFiles.aresVersion(repository, tree).orElse(null);
        SandboxState state = TestRepositoryCommitFiles.evaluate(repository, tree);
        Map<String, PolicyFile> existing = state.policyFiles().stream().collect(Collectors.toMap(PolicyFile::policyPath, Function.identity()));
        Set<String> existingPaths = new TreeSet<>(existing.keySet());
        List<SandboxPolicyPreviewDTO.FileDTO> files = new ArrayList<>();
        // While the sandbox is configured, the same checks of the paths as the commit, so the review never shows a change that the commit refuses, e.g. a
        // removal of a policy no test uses. In any other state, the commit refuses the change for the state, and the preview still shows the policies.
        boolean configured = state.status() == SandboxStatus.CONFIGURED;
        Set<String> deleted = configured ? PolicyChanges.changedPaths(path -> TestRepositoryCommitFiles.readPolicyFile(repository, tree, path), change, existing).deleted()
                : deletedPolicyFiles(repository, tree, change);
        BuildFiles buildFiles = TestRepositoryCommitFiles.buildFiles(repository, tree).ranBy(projectType);
        boolean attachesAresAgent = AresAgentDetection.attachesAresAgent(buildFiles);
        @Nullable
        BuildTool buildTool = TestRepositoryFiles.detectBuildTool(buildFiles).orElse(null);
        for (SandboxPolicyChangeDTO.PolicyChangeDTO policy : change.policies()) {
            files.add(previewOfChangedPolicy(repository, tree, policy, existing, deleted, configured, attachesAresAgent, buildTool));
        }
        for (String removedPath : change.removedPolicyPaths()) {
            previewOfRemovedPolicy(repository, tree, PolicyChangeRules.requireValidPolicyPath(removedPath), existingPaths).ifPresent(files::add);
        }
        List<VersionCheck> checks = files.stream().filter(file -> file.after() != null).map(file -> checkAgainstVersion(file.path(), file.after(), frameworkVersion)).toList();
        @Nullable
        String assignmentProblem = null;
        if (strictAssignments) {
            // Every invalid assignment is refused, and, as by the ordinary preview and the commit, a policy that no test would use, also if no test class
            // needs a rewrite.
            Map<String, String> javaSources = TestRepositoryCommitFiles.javaSources(repository, tree);
            List<SandboxPolicyPreviewDTO.FileDTO> rewritten = PolicyChanges.rewrittenTestClasses(javaSources, change);
            if (configured) {
                PolicyChanges.requireUsedPolicies(javaSources, rewritten, change, existingPaths);
            }
            files.addAll(rewritten);
        }
        else {
            RewrittenTestClasses rewritten = rewrittenTestClasses(repository, commit, change, configured, existingPaths);
            files.addAll(rewritten.files());
            assignmentProblem = rewritten.problem();
        }
        VersionCheck combined = combined(checks);
        return new SandboxPolicyPreviewDTO(files, frameworkVersion, combined.verdict(), combined.problems(), assignmentProblem);
    }

    /**
     * The policy files the change deletes, which make room for the policies it writes, like {@link PolicyChanges#changedPaths} of a commit: the removed ones and
     * those it renames, if they hold a policy.
     */
    private static Set<String> deletedPolicyFiles(Repository repository, RevTree tree, SandboxPolicyChangeDTO change) {
        Set<String> vacated = new HashSet<>();
        change.removedPolicyPaths().forEach(removedPath -> vacated.add(PolicyChangeRules.requireValidPolicyPath(removedPath)));
        for (SandboxPolicyChangeDTO.PolicyChangeDTO policy : change.policies()) {
            if (policy.previousPolicyPath() != null && !policy.previousPolicyPath().equals(policy.document().policyPath())) {
                vacated.add(PolicyChangeRules.requireValidPolicyPath(policy.previousPolicyPath()));
            }
        }
        return vacated.stream().filter(path -> PolicyChangeRules.holdsPolicy(TestRepositoryCommitFiles.readPolicyFile(repository, tree, path))).collect(Collectors.toSet());
    }

    /**
     * Like a commit, the preview refuses a policy at a path that another file already takes, unless the change deletes that file, so the review never shows a
     * file that the commit would refuse to write.
     */
    private static SandboxPolicyPreviewDTO.FileDTO previewOfChangedPolicy(Repository repository, RevTree tree, SandboxPolicyChangeDTO.PolicyChangeDTO policy,
            Map<String, PolicyFile> existing, Set<String> deleted, boolean configured, boolean attachesAresAgent, @Nullable BuildTool buildTool) throws IOException {
        String path = PolicyChangeRules.requireValidPolicyPath(policy.document().policyPath());
        @Nullable
        String previousPath = policy.previousPolicyPath() == null ? null : PolicyChangeRules.requireValidPolicyPath(policy.previousPolicyPath());
        @Nullable
        String before = previousPath != null && existing.containsKey(previousPath) ? TestRepositoryCommitFiles.readPolicyFile(repository, tree, previousPath).content() : null;
        @Nullable
        String previousLanguageConfiguration = null;
        if (configured && previousPath != null) {
            // Like the commit, the preview refuses to rewrite a policy the editor shows read-only, instead of showing a rewrite that drops part of it.
            previousLanguageConfiguration = PolicyChanges.requireEditable(previousPath, before, existing).languageConfiguration();
        }
        if (configured) {
            PolicyChanges.requireAgentToStartScanning(path, policy.document().languageConfiguration(), previousLanguageConfiguration, attachesAresAgent);
            PolicyChanges.requireMatchingBuildTool(path, policy.document().languageConfiguration(), previousLanguageConfiguration, buildTool);
        }
        if (!path.equals(previousPath) && !deleted.contains(path) && TestRepositoryCommitFiles.exists(repository, tree, path)) {
            throw PolicyChangeRules.fileExists(path);
        }
        if (TestRepositoryCommitFiles.liesBelowAFile(repository, tree, path, deleted)) {
            throw PolicyChangeRules.invalidPath(path, "lies below a file of the tests repository.");
        }
        PolicyChangeRules.requireNoNewEntriesWithoutPermission(path, policy.document(), before);
        return new SandboxPolicyPreviewDTO.FileDTO(path, previousPath, before, PolicyChangeRules.requireReadableSize(path, PolicyDocuments.render(policy.document(), before)));
    }

    /**
     * Only a policy file is deleted; for another path, e.g. a directory or an unrelated YAML file, the change removes the reference only.
     */
    private static Optional<SandboxPolicyPreviewDTO.FileDTO> previewOfRemovedPolicy(Repository repository, RevTree tree, String path, Set<String> existingPaths) {
        @Nullable
        String before = existingPaths.contains(path) ? TestRepositoryCommitFiles.readPolicyFile(repository, tree, path).content() : null;
        return before != null && PolicyChangeRules.holdsPolicy(PolicyFileContent.of(before)) ? Optional.of(new SandboxPolicyPreviewDTO.FileDTO(path, path, before, null))
                : Optional.empty();
    }

    /**
     * The test classes a change rewrites, see {@link #rewrittenTestClasses}.
     *
     * @param files   the test classes before and after
     * @param problem why the commit would refuse to rewrite them; null if it would not
     */
    private record RewrittenTestClasses(List<SandboxPolicyPreviewDTO.FileDTO> files, @Nullable String problem) {
    }

    /**
     * The test classes whose {@code @Policy} annotations a commit of the change rewrites, before and after, computed like the commit does, so the review shows
     * them. While the sandbox is configured, the preview refuses a rewrite the commit refuses for the source itself, see {@link #REFUSALS_OF_THE_REWRITE}, and
     * a policy no test would use; for any other invalid assignment, the commit reports why, so the preview shows no rewritten classes and names the problem,
     * which the review shows instead of saving the change.
     */
    private static RewrittenTestClasses rewrittenTestClasses(Repository repository, RevCommit commit, SandboxPolicyChangeDTO change, boolean configured, Set<String> existingPaths)
            throws IOException {
        Map<String, String> javaSources = TestRepositoryCommitFiles.javaSources(repository, commit.getTree());
        List<SandboxPolicyPreviewDTO.FileDTO> rewritten;
        try {
            rewritten = PolicyChanges.rewrittenTestClasses(javaSources, change);
        }
        catch (BadRequestAlertException e) {
            // A refusal that no other edit in the editor resolves, e.g. a withinPath a method annotation cannot copy, is the answer while the sandbox is
            // configured; an assignment that the editor is still completing, e.g. while it previews a single policy, shows the policy without the classes.
            if (configured && REFUSALS_OF_THE_REWRITE.contains(e.getErrorKey())) {
                throw e;
            }
            return new RewrittenTestClasses(List.of(), e.getMessage());
        }
        if (configured) {
            PolicyChanges.requireUsedPolicies(javaSources, rewritten, change, existingPaths);
        }
        return new RewrittenTestClasses(rewritten, null);
    }

    /**
     * Applies the changes to the tests repository in one commit and pushes it: writes, renames and deletes policy files and rewrites the {@code @Policy}
     * annotations so the assigned tests use their policy.
     *
     * @param exercise the programming exercise
     * @param change   the changes, with the commit the editor loaded the policies from
     * @param user     the acting user, who authors the commit
     * @return the policies and the sandbox configuration after the commit
     */
    public SandboxPolicySaveResultDTO save(ProgrammingExercise exercise, SandboxPolicyChangeDTO change, User user) {
        requireSavable(exercise, change);
        SandboxConfigurationDTO configuration = testRepositoryService.changeTestRepository(exercise, user, commitMessage(change.commitMessage()), POLICY_ACTION,
                repository -> applyChange(repository, change, exercise.getProjectType(), SandboxPolicyService::policiesChanged));
        logSave(exercise, change, user);
        return new SandboxPolicySaveResultDTO(getPolicies(exercise), configuration);
    }

    /**
     * Saves a suggested change like {@link #save(ProgrammingExercise, SandboxPolicyChangeDTO, User)}.
     *
     * @param exercise the programming exercise
     * @param change   the changes, with the commit they were made for
     * @param user     the acting user, who authors the commit
     * @return the hash of the commit that holds the change; the commit it was made for if the files held it already
     * @throws ConflictException if the tests repository has another head commit than the one the change was made for
     */
    public String saveAtUnchangedHead(ProgrammingExercise exercise, SandboxPolicyChangeDTO change, User user) {
        requireSavable(exercise, change);
        String commit = testRepositoryService.commitToTestRepository(exercise, user, commitMessage(change.commitMessage()), POLICY_ACTION,
                repository -> applyChange(repository, change, exercise.getProjectType(), SandboxPolicyService::repositoryChanged));
        logSave(exercise, change, user);
        return commit;
    }

    private static void requireSavable(ProgrammingExercise exercise, SandboxPolicyChangeDTO change) {
        validateJavaExercise(exercise);
        PolicyChangeRules.requireValidChange(change);
        if (change.policies().isEmpty() && change.removedPolicyPaths().isEmpty()) {
            throw new BadRequestAlertException("The change contains nothing to save.", ENTITY_NAME, "sandboxPolicyNoChange");
        }
        if (change.baseCommitHash() == null) {
            throw new BadRequestAlertException("The change does not name the commit the policies were loaded from.", ENTITY_NAME, "sandboxPolicyNoBaseCommit");
        }
    }

    private static void logSave(ProgrammingExercise exercise, SandboxPolicyChangeDTO change, User user) {
        log.info("User {} changed the security policies {} and removed {} of programming exercise {}", user.getLogin(),
                change.policies().stream().map(policy -> policy.document().policyPath()).toList(), change.removedPolicyPaths(), exercise.getId());
    }

    /**
     * Refuses a change if the tests repository changed since the editor loaded the policies, because the change rewrites the policy files and the annotations
     * from the state it was loaded with.
     */
    private static void requireUnchangedSince(String baseCommitHash, @Nullable ObjectId head, Supplier<ConflictException> refusal) {
        if (head == null || !head.name().equals(baseCommitHash)) {
            throw refusal.get();
        }
    }

    private static ConflictException policiesChanged() {
        return new ConflictException("The tests repository changed after the editor loaded the security policies. Reload them and try again.", ENTITY_NAME, "sandboxPolicyChanged");
    }

    /**
     * @return the refusal of a suggested change that was made for another commit than the head commit of the tests repository
     */
    private static ConflictException repositoryChanged() {
        return new ConflictException("The tests repository changed after this change was made for it. Suggest the policies again.", ENTITY_NAME, "sandboxRepositoryChanged");
    }

    /**
     * Applies a change to the checkout: checks that the tests repository did not change since the editor loaded them, writes, renames and deletes the policy files and
     * rewrites the {@code @Policy} annotations of the test classes whose assignment changes.
     *
     * @param refusal the refusal if the tests repository changed
     */
    private void applyChange(Repository repository, SandboxPolicyChangeDTO change, @Nullable ProjectType projectType, Supplier<ConflictException> refusal) {
        Path root = repository.getLocalPath();
        try {
            requireUnchangedSince(change.baseCommitHash(), repository.resolve(Constants.HEAD), refusal);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        SandboxState state = SandboxActivationService.requireSupported(TestRepositoryCheckout.evaluate(root));
        if (state.status() != SandboxStatus.CONFIGURED) {
            throw new BadRequestAlertException("The security policies can only be edited while the sandbox is active and configured.", ENTITY_NAME, "sandboxPolicyNotConfigured");
        }
        Map<String, PolicyFile> existing = state.policyFiles().stream().collect(Collectors.toMap(PolicyFile::policyPath, Function.identity()));
        @Nullable
        String frameworkVersion = TestRepositoryCheckout.readAresVersion(root).orElse(null);
        PolicyChanges.ChangedPaths changedPaths = PolicyChanges.changedPaths(root, change, existing);
        BuildFiles buildFiles = TestRepositoryCheckout.buildFiles(root).ranBy(projectType);
        boolean attachesAresAgent = AresAgentDetection.attachesAresAgent(buildFiles);
        @Nullable
        BuildTool buildTool = TestRepositoryFiles.detectBuildTool(buildFiles).orElse(null);
        Map<String, String> rendered = new LinkedHashMap<>();
        for (SandboxPolicyChangeDTO.PolicyChangeDTO policy : change.policies()) {
            String path = PolicyChangeRules.requireValidPolicyPath(policy.document().policyPath());
            String content = PolicyChanges.render(root, policy, existing, changedPaths.deleted(), attachesAresAgent, buildTool);
            requireAccepted(path, content, frameworkVersion);
            rendered.put(path, content);
        }
        PolicyChanges.apply(root, change, changedPaths, rendered, existing.keySet());
    }

    private void requireAccepted(String path, String content, @Nullable String frameworkVersion) {
        VersionCheck check = checkAgainstVersion(path, content, frameworkVersion);
        if (check.verdict() == CompatibilityVerdict.INCOMPATIBLE) {
            throw PolicyChangeRules.versionIncompatible(frameworkVersion, check.problems());
        }
    }

    /**
     * Whether a pinned Ares version accepts a rendered policy.
     *
     * @param verdict  the verdict
     * @param problems why the version does not accept it; empty unless {@code INCOMPATIBLE}
     */
    private record VersionCheck(CompatibilityVerdict verdict, List<String> problems) {
    }

    /**
     * Checks a rendered policy against the compatibility manifest of the pinned version and, for the version the rules of {@link SecurityPolicySchema} were
     * copied from, against those rules as well, which also check the values.
     */
    private VersionCheck checkAgainstVersion(String policyPath, String content, @Nullable String frameworkVersion) {
        if (frameworkVersion == null) {
            return new VersionCheck(CompatibilityVerdict.UNVERIFIED, List.of());
        }
        SandboxConfigurationDTO.SandboxVersionCompatibilityDTO compatibility = configurationService.checkCompatibility(frameworkVersion, Map.of(policyPath, content), false);
        List<String> problems = new ArrayList<>(compatibility.incompatibilities());
        if (problems.isEmpty() && SecurityPolicySchema.VERIFIED_ARES_VERSION.equals(frameworkVersion) && !SecurityPolicySchema.isValid(content)) {
            problems.add(policyPath + ": " + PolicyDocuments.describeInvalidValues(content));
        }
        if (!problems.isEmpty()) {
            return new VersionCheck(CompatibilityVerdict.INCOMPATIBLE, problems);
        }
        return new VersionCheck(compatibility.verdict(), List.of());
    }

    /**
     * @return the worst verdict and all problems of the checks; compatible if there are none
     */
    private static VersionCheck combined(List<VersionCheck> checks) {
        CompatibilityVerdict verdict = checks.stream().map(VersionCheck::verdict).reduce(CompatibilityVerdict.COMPATIBLE, SandboxPolicyService::worse);
        return new VersionCheck(verdict, checks.stream().flatMap(check -> check.problems().stream()).toList());
    }

    /**
     * @return the verdict that restricts more: incompatible over not verified over compatible
     */
    private static CompatibilityVerdict worse(CompatibilityVerdict first, CompatibilityVerdict second) {
        return severity(first) >= severity(second) ? first : second;
    }

    private static int severity(CompatibilityVerdict verdict) {
        return switch (verdict) {
            case COMPATIBLE -> 0;
            case UNVERIFIED -> 1;
            case INCOMPATIBLE -> 2;
        };
    }

    private static String commitMessage(@Nullable String commitMessage) {
        if (commitMessage == null || commitMessage.isBlank()) {
            return DEFAULT_COMMIT_MESSAGE;
        }
        String message = commitMessage.strip();
        return message.length() > MAX_COMMIT_MESSAGE_LENGTH ? message.substring(0, MAX_COMMIT_MESSAGE_LENGTH) : message;
    }

    private static RevCommit requireCommit(Repository repository, String commitHash) throws IOException {
        String message = "The tests repository has no commit " + commitHash + ". Reload the policies and try again.";
        ObjectId id = ObjectId.isId(commitHash) ? ObjectId.fromString(commitHash) : null;
        if (id == null || !repository.getObjectDatabase().has(id)) {
            throw new ConflictException(message, ENTITY_NAME, "sandboxPolicyChanged");
        }
        try (RevWalk revWalk = new RevWalk(repository)) {
            return revWalk.parseCommit(id);
        }
        catch (IncorrectObjectTypeException _) {
            // The id names another object of the repository, e.g. a file, so it is no commit the editor could have loaded.
            throw new ConflictException(message, ENTITY_NAME, "sandboxPolicyChanged");
        }
    }

    private SandboxPoliciesDTO policiesAt(Repository repository, RevCommit commit, @Nullable String packageName, @Nullable ProjectType projectType) throws IOException {
        RevTree tree = commit.getTree();
        Map<String, List<String>> assignedTests = PolicyAssignments.assignedTestsByPolicy(TestRepositoryCommitFiles.javaSources(repository, tree));
        List<SandboxPoliciesDTO.PolicyDTO> policies = new ArrayList<>();
        for (PolicyFile policyFile : TestRepositoryCommitFiles.evaluate(repository, tree).policyFiles()) {
            Optional<String> path = TestRepositoryFiles.validatePolicyPath(policyFile.policyPath());
            PolicyFileContent content = path.isPresent() ? TestRepositoryCommitFiles.readPolicyFile(repository, tree, path.get())
                    : PolicyFileContent.failed(PolicyFileProblem.INVALID_PATH);
            PolicyDocuments.Parsed parsed = PolicyDocuments.parse(policyFile.policyPath(), content.content(), content.problem());
            policies.add(new SandboxPoliciesDTO.PolicyDTO(policyFile.policyPath(), content.content(), parsed.document(), parsed.reason(), parsed.errorLine(),
                    assignedTests.getOrDefault(policyFile.policyPath(), List.of())));
        }
        PersonIdent author = commit.getAuthorIdent();
        SandboxPoliciesDTO.CommitDTO lastCommit = new SandboxPoliciesDTO.CommitDTO(commit.name(), author.getName(),
                ZonedDateTime.ofInstant(author.getWhenAsInstant(), author.getZoneId()));
        BuildFiles buildFiles = TestRepositoryCommitFiles.buildFiles(repository, tree);
        return new SandboxPoliciesDTO(commit.name(), lastCommit, TestRepositoryFiles.parseAresVersion(buildFiles.gradleBuild(), buildFiles.mavenPom()).orElse(null),
                AresAgentDetection.attachesAresAgent(buildFiles.ranBy(projectType)), policies,
                PolicyDocuments.newPolicyTemplate(buildFiles.ranBy(projectType), packageName).orElse(null));
    }

    /** Reads something from a commit of the tests repository. */
    @FunctionalInterface
    private interface CommitReader<T> {

        T read(Repository repository, RevCommit commit) throws IOException;
    }

    /**
     * Reads from the head commit of the bare tests repository.
     *
     * @throws BadRequestAlertException if the tests repository has no commit yet
     */
    private <T> T readTestRepository(ProgrammingExercise exercise, CommitReader<T> reader) {
        LocalVCRepositoryUri testRepositoryUri = configurationService.testRepositoryUri(exercise);
        String branch = configurationService.repositoryBranch(exercise);
        try (Repository repository = bareGitRepositoryService.getBareRepository(testRepositoryUri, branch, false); RevWalk revWalk = new RevWalk(repository)) {
            ObjectId head = repository.resolve(Constants.R_HEADS + branch);
            if (head == null) {
                throw new BadRequestAlertException("The tests repository has no commit yet.", ENTITY_NAME, "sandboxPolicyEmptyRepository");
            }
            return reader.read(repository, revWalk.parseCommit(head));
        }
        catch (IOException e) {
            log.error("Could not read the tests repository of exercise {}", exercise.getId(), e);
            throw new InternalServerErrorAlertException("Could not read the tests repository.", ENTITY_NAME, "sandboxReadFailed");
        }
    }

    /**
     * The policy editor only targets Java exercises, the sole language whose templates integrate Ares.
     */
    private static void validateJavaExercise(ProgrammingExercise exercise) {
        if (exercise.getProgrammingLanguage() != ProgrammingLanguage.JAVA) {
            throw new BadRequestAlertException("The sandbox is only supported for Java programming exercises.", ENTITY_NAME, "onlyJavaSupported");
        }
    }
}

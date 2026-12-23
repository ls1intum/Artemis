package de.tum.cit.aet.artemis.sandbox.service;

import static de.tum.cit.aet.artemis.sandbox.service.SandboxConfigurationService.ENTITY_NAME;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Predicate;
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

import tools.jackson.databind.json.JsonMapper;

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
import de.tum.cit.aet.artemis.programming.exception.GitException;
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
import de.tum.cit.aet.artemis.sandbox.util.PolicyConflicts;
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
    private static final Set<String> REFUSALS_OF_THE_REWRITE = Set.of("sandboxPolicyWithinPathNotLiteral", "sandboxPolicyAresPackageShadowed", "sandboxSourceTooLarge");

    /** The trailer of a policy commit that identifies its change, see {@link #fingerprint(SandboxPolicyChangeDTO)}. */
    private static final String CHANGE_TRAILER_KEY = "Sandbox-Policy-Change";

    private static final String CHANGE_TRAILER = CHANGE_TRAILER_KEY + ": ";

    private static final String DEFAULT_COMMIT_MESSAGE = "Update the Ares security policy";

    private static final int MAX_COMMIT_MESSAGE_LENGTH = 1000;

    private final SandboxConfigurationService configurationService;

    private final SandboxTestRepositoryService testRepositoryService;

    private final BareGitRepositoryService bareGitRepositoryService;

    private final JsonMapper jsonMapper;

    public SandboxPolicyService(SandboxConfigurationService configurationService, SandboxTestRepositoryService testRepositoryService,
            BareGitRepositoryService bareGitRepositoryService, JsonMapper jsonMapper) {
        this.configurationService = configurationService;
        this.testRepositoryService = testRepositoryService;
        this.bareGitRepositoryService = bareGitRepositoryService;
        this.jsonMapper = jsonMapper;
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
            // Like the save, which applies the change only while the policies are as the editor loaded them, so the review shows what the save writes: a
            // policy that someone changed in between and changed back is then rendered alike by both.
            if (change.baseCommitHash() != null && ObjectId.isId(change.baseCommitHash())) {
                PolicyConflicts.requireUnchangedSince(repository, commit, change.baseCommitHash());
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
                throw PolicyConflicts.repositoryChanged();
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
            List<SandboxPolicyPreviewDTO.FileDTO> rewritten = PolicyChanges.rewrittenTestClasses(javaSources, change, repository, commit);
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
            // Like the commit, a split of a class that got test cases since the policies were loaded is refused, with a conflict the editor reloads for.
            rewritten = PolicyChanges.rewrittenTestClasses(javaSources, change, repository, commit);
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
        Committed committed = commit(exercise, change, user, false);
        // The policies and the configuration are read from the commit of this change, also on a retry, so that a commit someone pushed right after it, e.g. one
        // that reverts the policy, is not reported as what was saved. A change that wrote nothing new has no commit of its own and is read from the commit it
        // was checked against. The change is pushed and processed at this point, so a failed read names that: the editor then reads the saved policies again
        // instead of reporting a failed save.
        return readTestRepository(exercise, (repository, head) -> {
            RevCommit commit = head;
            ObjectId read = ObjectId.fromString(savedCommit(repository, head, committed, change, false));
            if (!read.equals(head)) {
                try (RevWalk revWalk = new RevWalk(repository)) {
                    commit = revWalk.parseCommit(read);
                }
            }
            return new SandboxPolicySaveResultDTO(policiesAt(repository, commit, exercise.getPackageName(), exercise.getProjectType()),
                    configurationService.getConfiguration(repository, commit.getTree()));
        }, "sandboxPolicySavedButNotRead");
    }

    /**
     * Saves a change like {@link #save(ProgrammingExercise, SandboxPolicyChangeDTO, User)}, but only while the commit the change is based on is still the
     * head commit of the tests repository. The editor merges its change into a repository that changed elsewhere; a suggested change was made for everything
     * the commit holds, e.g. for what its tests do, so it is refused once anything was pushed.
     *
     * @param exercise the programming exercise
     * @param change   the changes, with the commit they were made for
     * @param user     the acting user, who authors the commit
     * @return the hash of the commit that holds the change; if the same request was saved before, that is the commit of then, whatever was pushed since
     * @throws ConflictException if the tests repository has another head commit than the one the change was made for, unless the change is saved already
     */
    public String saveAtUnchangedHead(ProgrammingExercise exercise, SandboxPolicyChangeDTO change, User user) {
        // A change that an earlier request of it was accepted without, since it wrote nothing new, carries no commit that a retry could recognize it by.
        PolicyChangeRules.requireValidChange(change);
        Optional<String> accepted = testRepositoryService.acceptedWithoutCommit(exercise, fingerprint(change));
        if (accepted.isPresent()) {
            return accepted.get();
        }
        Committed committed = commit(exercise, change, user, true);
        if (committed.wroteNothing() && committed.validated() != null) {
            // The commit it was checked against holds the change, so it is recorded before anything else can fail and a retry gets the same answer.
            String validated = committed.validated().name();
            testRepositoryService.recordAcceptedWithoutCommit(exercise, committed.fingerprint(), validated);
            return validated;
        }
        String saved = readTestRepository(exercise, (repository, head) -> savedCommit(repository, head, committed, change, true), "sandboxPolicySavedButNotRead");
        if (committed.wroteNothing()) {
            testRepositoryService.recordAcceptedWithoutCommit(exercise, committed.fingerprint(), saved);
        }
        return saved;
    }

    /**
     * Finds the commit that holds a saved change: the commit this request pushed or recognized, or else the commit that carries its fingerprint, also if
     * someone pushed since. A change that wrote what the files
     * held already created no commit, so the commit it was checked against holds it. That is only so for a change that was confirmed to write nothing: if the
     * commit of the change is missing, e.g. because someone replaced the history after the push, the commit the change was checked against never held it.
     *
     * @param inHistory whether the commit has to be in the history of the branch, so that it is found by its fingerprint rather than by its id
     * @throws IOException if the commit of the change is not in the tests repository
     */
    private static String savedCommit(Repository repository, ObjectId head, Committed committed, SandboxPolicyChangeDTO change, boolean inHistory) throws IOException {
        // The exact commit of the change, kept by its id, so a push or a rewrite of the branch after it does not hide what was saved. A commit that has to be
        // built, e.g. by an automatic application, has to be in the history of the branch, though, since nothing else builds it.
        if (committed.commit() != null && !inHistory) {
            if (!repository.getObjectDatabase().has(ObjectId.fromString(committed.commit()))) {
                throw new IOException("The commit of the saved change is not in the tests repository");
            }
            return committed.commit();
        }
        Optional<String> applied = appliedCommit(repository, head, committed.fingerprint(), String.valueOf(change.baseCommitHash()), change);
        if (applied.isPresent()) {
            return applied.get();
        }
        if (committed.wroteNothing() && committed.validated() != null) {
            return committed.validated().name();
        }
        throw new IOException("The commit of the saved change is not in the tests repository");
    }

    /**
     * The commit of the tests repository that holds this very change, found by the fingerprint its commit carries, e.g. for a save that pushed its change but
     * could not confirm it. A push after it does not count: only the commit of the change itself is named.
     *
     * @param exercise the programming exercise
     * @param change   the change as it was sent to {@link #saveAtUnchangedHead}
     * @return the hash of the commit; empty if the tests repository holds no commit of this change or could not be read
     */
    public Optional<String> commitOfChange(ProgrammingExercise exercise, SandboxPolicyChangeDTO change) {
        return Optional.ofNullable(lookUpCommitOfChange(exercise, change).commit());
    }

    /**
     * Looks for the commit of a change like {@link #commitOfChange}, but tells a commit that is not there from a tests repository that could not be read, after
     * which the change may or may not be there.
     *
     * @param exercise the programming exercise
     * @param change   the change as it was sent
     * @return the commit, if it is there, and whether the tests repository could be read
     */
    public ChangeLookup lookUpCommitOfChange(ProgrammingExercise exercise, SandboxPolicyChangeDTO change) {
        if (change.baseCommitHash() == null || !ObjectId.isId(change.baseCommitHash())) {
            return new ChangeLookup(null, true);
        }
        String fingerprint = fingerprint(change);
        try {
            return new ChangeLookup(
                    readTestRepository(exercise, (repository, head) -> appliedCommit(repository, head, fingerprint, String.valueOf(change.baseCommitHash()), change)).orElse(null),
                    true);
        }
        catch (RuntimeException e) {
            log.warn("Could not look for the commit of a saved change in the tests repository of exercise {}: {}", exercise.getId(), e.getMessage());
            return new ChangeLookup(null, false);
        }
    }

    /**
     * Replays the discovery of test cases that build results skipped while a caller held a lease of the exercise, e.g. an automatic application around its save,
     * whose retry of a change that was processed already takes no boundary of its own.
     *
     * @param exercise the programming exercise
     */
    public void replaySkippedTestCaseDiscovery(ProgrammingExercise exercise) {
        testRepositoryService.replaySkippedTestCaseDiscovery(exercise);
    }

    /**
     * Whether a change is in the tests repository, as far as it could be read.
     *
     * @param commit   the commit that carries the change; null if none does or the tests repository could not be read
     * @param readable whether the tests repository could be read, so that no commit means the change is not there
     */
    public record ChangeLookup(@Nullable String commit, boolean readable) {
    }

    /**
     * Applies a change to the tests repository in one commit and pushes it, unless the commit of this very request is there already.
     *
     * @param atUnchangedHead whether the change is refused if the tests repository has another head commit than the one the change is based on
     * @return the fingerprint of the change, which its commit carries, and the commit it was checked against
     */
    private Committed commit(ProgrammingExercise exercise, SandboxPolicyChangeDTO change, User user, boolean atUnchangedHead) {
        validateJavaExercise(exercise);
        PolicyChangeRules.requireValidChange(change);
        if (change.policies().isEmpty() && change.removedPolicyPaths().isEmpty()) {
            throw new BadRequestAlertException("The change contains nothing to save.", ENTITY_NAME, "sandboxPolicyNoChange");
        }
        String baseCommitHash = change.baseCommitHash();
        if (baseCommitHash == null || !ObjectId.isId(baseCommitHash)) {
            throw new BadRequestAlertException("The change does not name the commit the policies were loaded from.", ENTITY_NAME, "sandboxPolicyNoBaseCommit");
        }
        String fingerprint = fingerprint(change);
        Committed committed;
        try {
            committed = applyInCommit(exercise, change, user, atUnchangedHead, fingerprint);
        }
        catch (ConflictException e) {
            if (!atUnchangedHead || !SandboxTestRepositoryService.CONCURRENT_CHANGE_ERROR_KEY.equals(e.getErrorKey())) {
                throw e;
            }
            // The push was refused because the head moved while the change was prepared. That can be an earlier send of this very request, e.g. one that
            // timed out in the client and pushed only after this retry checked out the repository. Reading the repository again tells: it either holds the
            // commit of this request, which then counts as saved, or another head, which refuses the change as made for an older repository.
            committed = applyInCommit(exercise, change, user, atUnchangedHead, fingerprint);
        }
        log.info("User {} changed the security policies {} and removed {} of programming exercise {}", user.getLogin(),
                change.policies().stream().map(policy -> policy.document().policyPath()).toList(), change.removedPolicyPaths(), exercise.getId());
        return committed;
    }

    /**
     * A change that {@link #commit} saved.
     *
     * @param fingerprint  the fingerprint of the change, which its commit carries
     * @param validated    the commit the change was checked against; null for an empty repository
     * @param wroteNothing whether the change wrote only what the files held already, so that it created no commit and was not saved by an earlier request
     * @param commit       the hash of the commit of the change: the one this request pushed or the one an earlier request pushed, which this one recognized;
     *                         null if the change wrote nothing
     */
    private record Committed(String fingerprint, @Nullable ObjectId validated, boolean wroteNothing, @Nullable String commit) {
    }

    /**
     * @return the change as it was saved, with the commit it was checked against, so a change that wrote nothing new answers with what it validated, not with
     *         a commit pushed after it
     */
    private Committed applyInCommit(ProgrammingExercise exercise, SandboxPolicyChangeDTO change, User user, boolean atUnchangedHead, String fingerprint) {
        String baseCommitHash = change.baseCommitHash();
        AtomicReference<ObjectId> validated = new AtomicReference<>();
        AtomicReference<String> savedBefore = new AtomicReference<>();
        String message = commitMessage(change.commitMessage());
        String created = testRepositoryService.commitToTestRepository(exercise, user, message, POLICY_ACTION, CHANGE_TRAILER + fingerprint + "\n", repository -> {
            try {
                ObjectId head = repository.resolve(Constants.HEAD);
                validated.set(head);
                Optional<String> appliedCommit = head == null ? Optional.empty() : appliedCommit(repository, head, fingerprint, baseCommitHash, change);
                if (appliedCommit.isPresent()) {
                    PolicyConflicts.requireStillApplied(repository, appliedCommit.get());
                    savedBefore.set(appliedCommit.get());
                    return;
                }
                if (atUnchangedHead) {
                    PolicyConflicts.requireHead(repository, baseCommitHash);
                }
            }
            catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            applyChange(repository, change, baseCommitHash, exercise.getProjectType());
        });
        return new Committed(fingerprint, validated.get(), created == null && savedBefore.get() == null, created != null ? created : savedBefore.get());
    }

    /**
     * Identifies a change, so that a retry of the same request is recognized, see {@link #appliedCommit}.
     *
     * @return the SHA-256 hash of the change in JSON, as hexadecimal digits
     */
    private String fingerprint(SandboxPolicyChangeDTO change) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jsonMapper.writeValueAsBytes(change)));
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * The commit since the one the editor loaded that is the commit of this very change, if there is one. That is the case when a retry follows a request
     * whose push succeeded but whose processing failed: the change must not be applied again, which would fail as a conflict with itself. The fingerprint
     * covers the whole request, including the commit the editor loaded, so a different change, even of the same base commit, has another fingerprint and still
     * fails as a conflict. Anyone who can push to the repository can write the trailer, so a commit counts only if it holds what the change requests, see
     * {@link #holdsRequestedOutcome}; otherwise the change is applied, which then conflicts with that commit.
     *
     * @param head the commit to search back from
     */
    private static Optional<String> appliedCommit(Repository repository, ObjectId head, String fingerprint, String baseCommitHash, SandboxPolicyChangeDTO change)
            throws IOException {
        try (RevWalk revWalk = new RevWalk(repository)) {
            revWalk.markStart(revWalk.parseCommit(head));
            ObjectId base = repository.resolve(baseCommitHash);
            if (base != null && repository.getObjectDatabase().has(base)) {
                revWalk.markUninteresting(PolicyConflicts.parseCommit(revWalk, base));
            }
            for (RevCommit commit : revWalk) {
                if (commit.getFooterLines(CHANGE_TRAILER_KEY).contains(fingerprint) && holdsRequestedOutcome(repository, commit, change)) {
                    return Optional.of(commit.name());
                }
            }
            return Optional.empty();
        }
    }

    /**
     * Whether a commit holds what a change requests: each policy of the change with the requested content, as far as the editor reads it, and assigned to the
     * requested tests, compared by the test cases the entries stand for, since the save may write the entries of a class as one, and by whether they stay
     * assigned as a whole class, and none of the removed policies or of the old paths of renamed ones.
     */
    private static boolean holdsRequestedOutcome(Repository repository, RevCommit commit, SandboxPolicyChangeDTO change) throws IOException {
        RevTree tree = commit.getTree();
        Map<String, String> javaSources = TestRepositoryCommitFiles.javaSources(repository, tree);
        Map<String, List<String>> assigned = PolicyAssignments.assignedTestsByPolicy(javaSources);
        // Like the save, which deletes a removed file only if it holds a policy and keeps another one, e.g. an unrelated YAML file an annotation named by
        // mistake, see PolicyChanges#changedPaths: no active annotation names a removed path any more, also no class annotation that every test method
        // overrides, and no policy is left there.
        Set<String> named = PolicyAssignments.namedPolicyPaths(javaSources);
        // A renamed policy vacates its old path like a removed one, unless another policy of the change is written there.
        Set<String> written = change.policies().stream().map(policy -> PolicyChangeRules.requireValidPolicyPath(policy.document().policyPath())).collect(Collectors.toSet());
        Set<String> vacated = new TreeSet<>();
        change.removedPolicyPaths().forEach(removed -> vacated.add(PolicyChangeRules.requireValidPolicyPath(removed)));
        change.policies().stream().filter(policy -> policy.previousPolicyPath() != null)
                .forEach(policy -> vacated.add(PolicyChangeRules.requireValidPolicyPath(policy.previousPolicyPath())));
        vacated.removeAll(written);
        for (String path : vacated) {
            if (named.contains(path) || PolicyChangeRules.holdsPolicy(TestRepositoryCommitFiles.readPolicyFile(repository, tree, path))) {
                return false;
            }
        }
        SandboxTestStructureDTO structure = PolicyAssignments.testStructure(javaSources);
        Map<String, List<String>> requestedTests = new HashMap<>();
        for (SandboxPolicyChangeDTO.PolicyChangeDTO policy : change.policies()) {
            String path = PolicyChangeRules.requireValidPolicyPath(policy.document().policyPath());
            String content = TestRepositoryCommitFiles.readPolicyFile(repository, tree, path).content();
            if (content == null) {
                return false;
            }
            var saved = PolicyDocuments.parse(path, content, null).document();
            var requested = PolicyDocuments.parse(path, PolicyDocuments.render(policy.document(), null), null).document();
            if (saved == null || !saved.equals(requested)
                    || !PolicyAssignments.testCasesOf(assigned.getOrDefault(path, List.of()), structure).equals(PolicyAssignments.testCasesOf(policy.assignedTests(), structure))) {
                return false;
            }
            requestedTests.put(path, policy.assignedTests());
        }
        // The same test cases may be assigned as a class or one by one, which differs for the test methods added to the class later.
        return PolicyAssignments.assignsWholeClassesAsRequested(javaSources, requestedTests);
    }

    /**
     * Applies a change to the checkout: checks that the policies did not change since the editor loaded them, writes, renames and deletes the policy files and
     * rewrites the {@code @Policy} annotations of the test classes whose assignment changes.
     */
    private void applyChange(Repository repository, SandboxPolicyChangeDTO change, String baseCommitHash, @Nullable ProjectType projectType) {
        Path root = repository.getLocalPath();
        try {
            PolicyConflicts.requireUnchangedSince(repository, baseCommitHash);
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
        try {
            PolicyChanges.apply(repository, baseCommitHash, change, changedPaths, rendered, existing.keySet());
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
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
        return readTestRepository(exercise, reader, "sandboxReadFailed");
    }

    private <T> T readTestRepository(ProgrammingExercise exercise, CommitReader<T> reader, String errorKey) {
        LocalVCRepositoryUri testRepositoryUri = configurationService.testRepositoryUri(exercise);
        String branch = configurationService.repositoryBranch(exercise);
        try (Repository repository = bareGitRepositoryService.getBareRepository(testRepositoryUri, branch, false); RevWalk revWalk = new RevWalk(repository)) {
            ObjectId head = repository.resolve(Constants.R_HEADS + branch);
            if (head == null) {
                throw new BadRequestAlertException("The tests repository has no commit yet.", ENTITY_NAME, "sandboxPolicyEmptyRepository");
            }
            return reader.read(repository, revWalk.parseCommit(head));
        }
        catch (IOException | GitException | UncheckedIOException e) {
            // Opening the repository wraps its I/O errors in a GitException.
            log.error("Could not read the tests repository of exercise {}", exercise.getId(), e);
            throw new InternalServerErrorAlertException("Could not read the tests repository.", ENTITY_NAME, errorKey);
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

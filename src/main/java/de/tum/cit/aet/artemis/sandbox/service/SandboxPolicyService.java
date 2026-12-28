package de.tum.cit.aet.artemis.sandbox.service;

import static de.tum.cit.aet.artemis.sandbox.service.SandboxConfigurationService.ENTITY_NAME;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorAlertException;
import de.tum.cit.aet.artemis.localvc.service.BareGitRepositoryService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.sandbox.config.SandboxEnabled;
import de.tum.cit.aet.artemis.sandbox.domain.BuildFiles;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFile;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileContent;
import de.tum.cit.aet.artemis.sandbox.domain.PolicyFileProblem;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxPoliciesDTO;
import de.tum.cit.aet.artemis.sandbox.dto.SandboxTestStructureDTO;
import de.tum.cit.aet.artemis.sandbox.util.PolicyAssignments;
import de.tum.cit.aet.artemis.sandbox.util.PolicyDocuments;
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

    private final SandboxConfigurationService configurationService;

    private final BareGitRepositoryService bareGitRepositoryService;

    public SandboxPolicyService(SandboxConfigurationService configurationService, BareGitRepositoryService bareGitRepositoryService) {
        this.configurationService = configurationService;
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
        return readTestRepository(exercise, (repository, commit) -> policiesAt(repository, commit, exercise.getPackageName()));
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

    private SandboxPoliciesDTO policiesAt(Repository repository, RevCommit commit, @Nullable String packageName) throws IOException {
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
        return new SandboxPoliciesDTO(commit.name(), lastCommit, TestRepositoryFiles.parseAresVersion(buildFiles.gradleBuild(), buildFiles.mavenPom()).orElse(null), policies,
                PolicyDocuments.newPolicyTemplate(buildFiles, packageName).orElse(null));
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

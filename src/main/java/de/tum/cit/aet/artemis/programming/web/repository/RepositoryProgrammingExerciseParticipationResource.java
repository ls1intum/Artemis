package de.tum.cit.aet.artemis.programming.web.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

import jakarta.servlet.http.HttpServletRequest;

import org.eclipse.jgit.api.errors.CheckoutConflictException;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.WrongRepositoryStateException;
import org.eclipse.jgit.lib.ObjectId;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.exception.RateLimitExceededException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.allowedTools.AllowedTools;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggle;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationAuthorizationCheckService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCPushProcessingService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.AbstractBaseProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.FileType;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.build.BuildLogLine;
import de.tum.cit.aet.artemis.programming.dto.BuildLogEntryDTO;
import de.tum.cit.aet.artemis.programming.dto.FileMove;
import de.tum.cit.aet.artemis.programming.dto.RepositoryStatusDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository.SubmissionOfResult;
import de.tum.cit.aet.artemis.programming.service.BuildLogEntryService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseMutationGuardService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseParticipationService;
import de.tum.cit.aet.artemis.programming.service.RepositoryAccessService;
import de.tum.cit.aet.artemis.programming.service.RepositoryParticipationService;
import de.tum.cit.aet.artemis.programming.service.RepositoryService;

/**
 * Executes repository actions on repositories related to the participation id transmitted. Available to the owner of the participation, TAs/Instructors of the exercise and Admins.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.PROGRAMMING_ONLINE_EDITOR)
@RestController
@RequestMapping("api/programming/")
public class RepositoryProgrammingExerciseParticipationResource extends RepositoryResource {

    private final ParticipationAuthorizationCheckService participationAuthCheckService;

    private final ProgrammingExerciseParticipationService participationService;

    private final BuildLogEntryService buildLogService;

    private final ProgrammingSubmissionRepository programmingSubmissionRepository;

    private final ParticipationRepository participationRepository;

    private final RepositoryParticipationService repositoryParticipationService;

    public RepositoryProgrammingExerciseParticipationResource(UserRepository userRepository, AuthorizationCheckService authCheckService,
            ParticipationAuthorizationCheckService participationAuthCheckService, GitService gitService, RepositoryService repositoryService,
            ProgrammingExerciseParticipationService participationService, ProgrammingExerciseRepository programmingExerciseRepository,
            ParticipationRepository participationRepository, BuildLogEntryService buildLogService, ProgrammingSubmissionRepository programmingSubmissionRepository,
            RepositoryAccessService repositoryAccessService, Optional<LocalVCPushProcessingService> localVCPushProcessingService,
            RepositoryParticipationService repositoryParticipationService, ProgrammingExerciseMutationGuardService programmingExerciseMutationGuard) {
        super(userRepository, authCheckService, gitService, repositoryService, programmingExerciseRepository, repositoryAccessService, localVCPushProcessingService,
                programmingExerciseMutationGuard);
        this.participationAuthCheckService = participationAuthCheckService;
        this.participationService = participationService;
        this.buildLogService = buildLogService;
        this.programmingSubmissionRepository = programmingSubmissionRepository;
        this.participationRepository = participationRepository;
        this.repositoryParticipationService = repositoryParticipationService;
    }

    /**
     * Get the repository for the given participation.
     *
     * @param participationId      that serves as an abstract identifier for retrieving the repository.
     * @param repositoryActionType the type of action that the user wants to perform on the repository (i.e. WRITE, READ or RESET).
     * @param pullOnGet            whether to pull the repository before returning it
     * @return the repository for the given participation
     * @throws GitAPIException          if the repository could not be accessed
     * @throws AccessForbiddenException if the user does not have access to the repository
     */
    @Override
    Repository getRepository(Long participationId, RepositoryActionType repositoryActionType, boolean pullOnGet, boolean writeAccess)
            throws GitAPIException, AccessForbiddenException {
        Participation participation = participationRepository.findByIdElseThrow(participationId);

        if (!(participation instanceof ProgrammingExerciseParticipation programmingParticipation)) {
            throw new IllegalArgumentException();
        }

        ProgrammingExercise programmingExercise = programmingExerciseRepository.getProgrammingExerciseFromParticipation(programmingParticipation);
        if (programmingExercise == null) {
            throw new IllegalArgumentException();
        }

        repositoryAccessService.checkAccessRepositoryElseThrow(programmingParticipation, userRepository.getUserWithAuthorities(), programmingExercise, repositoryActionType);
        if (repositoryActionType == RepositoryActionType.WRITE) {
            gitService.requireUnarchivedRepository(programmingParticipation.getVcsRepositoryUri());
        }

        return repositoryParticipationService.getRepositoryFromGitService(pullOnGet, programmingParticipation);
    }

    @Override
    LocalVCRepositoryUri getRepositoryUri(Long participationId) throws IllegalArgumentException {
        return getProgrammingExerciseParticipation(participationId).getVcsRepositoryUri();
    }

    /**
     * Gets a programming exercise participation with the given id from the database.
     *
     * @param participationId the id of the participation to retrieve
     * @return a programming exercise participation with the given id
     * @throws IllegalArgumentException if the participation is not a programming exercise participation
     */
    private ProgrammingExerciseParticipation getProgrammingExerciseParticipation(long participationId) {
        Participation participation = participationRepository.findByIdElseThrow(participationId);

        if (!(participation instanceof ProgrammingExerciseParticipation)) {
            throw new IllegalArgumentException();
        }
        return (ProgrammingExerciseParticipation) participation;
    }

    @Override
    boolean canAccessRepository(Long participationId) throws IllegalArgumentException {
        Participation participation = participationRepository.findByIdElseThrow(participationId);
        if (participation instanceof ProgrammingExerciseParticipation programmingExerciseParticipation) {
            return participationAuthCheckService.canAccessParticipation(programmingExerciseParticipation);
        }
        else {
            throw new IllegalArgumentException();
        }
    }

    @Override
    String getOrRetrieveBranchOfDomainObject(Long participationID) {
        Participation participation = participationRepository.findByIdElseThrow(participationID);
        if (!(participation instanceof ProgrammingExerciseParticipation)) {
            throw new IllegalArgumentException();
        }
        else if (participation instanceof ProgrammingExerciseStudentParticipation studentParticipation) {
            return studentParticipation.getBranch();
        }
        else {
            return programmingExerciseRepository.findBranchByExerciseId(participation.getExercise().getId());
        }
    }

    @Override
    OptionalLong getExerciseIdForMutation(Long participationId, RepositoryActionType repositoryAction) {
        Participation participation = participationRepository.findByIdElseThrow(participationId);
        if (!(participation instanceof TemplateProgrammingExerciseParticipation) && !(participation instanceof SolutionProgrammingExerciseParticipation)) {
            return OptionalLong.empty();
        }
        var programmingParticipation = (AbstractBaseProgrammingExerciseParticipation) participation;
        ProgrammingExercise exercise = programmingExerciseRepository.getProgrammingExerciseFromParticipation(programmingParticipation);
        if (exercise == null) {
            throw new IllegalArgumentException();
        }
        repositoryAccessService.checkAccessRepositoryElseThrow(programmingParticipation, userRepository.getUserWithAuthorities(), exercise, repositoryAction);
        return OptionalLong.of(exercise.getId());
    }

    @Override
    @GetMapping(value = "participations/{participationId}/repository/files", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    public ResponseEntity<Map<String, FileType>> getFiles(@PathVariable Long participationId) {
        return super.getFiles(participationId);
    }

    /**
     * GET /participations/{participationId}/repository/files-plagiarism-view : Gets the files of the repository with the given participationId for the plagiarism view.
     *
     * @param participationId        the participationId of the repository we want to get the files from
     * @param plagiarismSubmissionId the compared submission the student looks at, so that the state of that comparison is shown; optional for older clients
     * @return a map with the file path as key and the file type as value
     */
    @FeatureUsage(UserFeature.PLAGIARISM_CHECKS)
    @GetMapping(value = "participations/{participationId}/repository/files-plagiarism-view", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    public ResponseEntity<Map<String, FileType>> getFilesForPlagiarismView(@PathVariable Long participationId,
            @RequestParam(value = "plagiarismSubmissionId", required = false) @Nullable Long plagiarismSubmissionId) {
        log.debug("REST request to files for plagiarism view for domainId : {}", participationId);

        return executeAndCheckForExceptions(() -> {
            var target = repositoryParticipationService.resolvePlagiarismViewTarget(participationId, plagiarismSubmissionId);
            if (target.commitHash() != null) {
                return new ResponseEntity<>(repositoryService.getFilesAtCommit(target.participation(), target.commitHash()), HttpStatus.OK);
            }
            Repository repository = repositoryParticipationService.getRepositoryFromGitService(true, target.participation());
            Map<String, FileType> fileList = repositoryService.getFiles(repository);
            return new ResponseEntity<>(fileList, HttpStatus.OK);
        });
    }

    /**
     * GET /repository-files-content : Gets the files of the repository with the given participationId at the given commitId.
     * Reading the participation repository requires read access to that participation. Editor repository selectors use the explicit editor content operation.
     *
     * @param participationId the participationId of the repository we want to get the files from
     * @param commitId        the commitId of the repository we want to get the files from
     * @param repositoryType  legacy selector, rejected in favor of the explicit editor content operation
     * @return a map with the file path as key and the file content as value
     */
    @FeatureUsage(UserFeature.PROGRAMMING_REPOSITORY_HISTORY)
    @GetMapping(value = "repository-files-content", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    public ResponseEntity<Map<String, String>> getFilesAtCommit(@RequestParam(name = "commitId") String commitId, @RequestParam(required = false) Long participationId,
            @RequestParam(required = false) RepositoryType repositoryType) {
        if (participationId == null) {
            throw new BadRequestAlertException("A participationId must be provided", "repository", "participationIdMissing");
        }
        log.debug("REST request to files for domainId {} at commitId {}", participationId, commitId);
        var participation = getProgrammingExerciseParticipation(participationId);
        var programmingExercise = programmingExerciseRepository.getProgrammingExerciseFromParticipationElseThrow(participation);
        User user = userRepository.getUserWithAuthorities();
        repositoryAccessService.checkAccessRepositoryElseThrow(participation, user, programmingExercise, RepositoryActionType.READ);
        if (repositoryType != null) {
            throw new AccessForbiddenException("Editor repositories require the explicit editor content operation");
        }

        return executeAndCheckForExceptions(() -> ResponseEntity.ok(repositoryService.getFilesContentAtCommit(programmingExercise, commitId, repositoryType, participation, null)));
    }

    /**
     * Reads an editor repository while retaining access to the source participation required by the repository history workflow.
     *
     * @param exerciseId      the owning exercise
     * @param participationId the source participation, whose repository must be accessible
     * @param repositoryType  the editor repository kind
     * @param commitId        the requested commit
     * @return repository text files at the requested commit
     */
    @GetMapping("programming-exercises/{exerciseId}/repository-files-content/{repositoryType}")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<Map<String, String>> getEditorFilesAtCommit(@PathVariable long exerciseId, @RequestParam long participationId,
            @PathVariable RepositoryType repositoryType, @RequestParam String commitId) {
        var source = getProgrammingExerciseParticipation(participationId);
        var exercise = programmingExerciseRepository.getProgrammingExerciseFromParticipationElseThrow(source);
        if (!exercise.getId().equals(exerciseId)) {
            throw new AccessForbiddenException("The source participation does not belong to the requested exercise");
        }
        repositoryAccessService.checkAccessRepositoryElseThrow(source, userRepository.getUserWithAuthorities(), exercise, RepositoryActionType.READ);
        if (repositoryType != RepositoryType.TEMPLATE && repositoryType != RepositoryType.SOLUTION && repositoryType != RepositoryType.TESTS) {
            throw new BadRequestAlertException("Select a template, solution or tests repository", "repository", "invalidRepositoryType");
        }
        var loadedExercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesElseThrow(exerciseId);
        var target = repositoryType == RepositoryType.TEMPLATE ? loadedExercise.getTemplateParticipation() : loadedExercise.getSolutionParticipation();
        return executeAndCheckForExceptions(() -> ResponseEntity.ok(repositoryService.getFilesContentAtCommit(loadedExercise, commitId, repositoryType, target, null)));
    }

    /**
     * GET /participations/{participationId}/repository/files-change
     * <p>
     * Gets the files of the repository and checks whether they were changed during a student participation with respect to the initial template
     *
     * @param participationId participation of the student
     * @return the ResponseEntity with status 200 (OK) and a map of files with the information if they were changed/are new.
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping(value = "participations/{participationId}/repository/files-change", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Map<String, Boolean>> getFilesWithInformationAboutChange(@PathVariable Long participationId) {
        return super.executeAndCheckForExceptions(() -> {
            Repository repository = getRepository(participationId, RepositoryActionType.READ, true, false);
            var participation = participationRepository.findByIdElseThrow(participationId);
            var exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(participation.getExercise().getId());

            Repository templateRepository = getRepository(exercise.getTemplateParticipation().getId(), RepositoryActionType.READ, true, false);
            var filesWithInformationAboutChange = super.repositoryService.getFilesWithInformationAboutChange(repository, templateRepository);
            return new ResponseEntity<>(filesWithInformationAboutChange, HttpStatus.OK);
        });
    }

    /**
     * GET /participations/{participationId}/repository/commits/{commitId}/files : Gets the files of the repository exactly as they are in the given commit.
     * <p>
     * In contrast to {@link #getFiles(Long)}, this neither checks out nor pulls the server-side working copy, which the online editor shares with the student and which can contain
     * uncommitted or locally committed edits. It is meant for views that must show a submitted commit and nothing else, e.g. the manual assessment.
     *
     * @param participationId the participationId of the repository we want to get the files from
     * @param commitId        the full hash of the commit
     * @return a map with the file path as key and the file type as value
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping(value = "participations/{participationId}/repository/commits/{commitId}/files", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    public ResponseEntity<Map<String, FileType>> getFilesAtCommitOfParticipation(@PathVariable Long participationId, @PathVariable String commitId) {
        log.debug("REST request to files for domainId {} at commitId {}", participationId, commitId);
        var participation = getParticipationForCommitRead(participationId, commitId);
        return executeAndCheckForExceptions(() -> ResponseEntity.ok(repositoryService.getFilesAtCommit(participation, commitId)));
    }

    /**
     * GET /participations/{participationId}/repository/commits/{commitId}/file : Gets one file of the repository exactly as it is in the given commit, see
     * {@link #getFilesAtCommitOfParticipation}.
     *
     * @param participationId the participationId of the repository we want to get the file from
     * @param commitId        the full hash of the commit
     * @param filename        the name of the file to retrieve
     * @return the file with the given filename
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping(value = "participations/{participationId}/repository/commits/{commitId}/file", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getFileAtCommitOfParticipation(@PathVariable Long participationId, @PathVariable String commitId, @RequestParam("file") String filename) {
        log.debug("REST request to file {} for domainId {} at commitId {}", filename, participationId, commitId);
        var participation = getParticipationForCommitRead(participationId, commitId);
        return executeAndCheckForExceptions(() -> repositoryService.getFileAtCommit(participation, commitId, filename));
    }

    /**
     * GET /participations/{participationId}/repository/commits/{commitId}/files-change : Like {@link #getFilesWithInformationAboutChange(Long)}, but for the files as they are in
     * the given commit, see {@link #getFilesAtCommitOfParticipation}.
     *
     * @param participationId participation of the student
     * @param commitId        the full hash of the commit
     * @return the ResponseEntity with status 200 (OK) and a map of files with the information if they were changed/are new.
     */
    @FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
    @GetMapping(value = "participations/{participationId}/repository/commits/{commitId}/files-change", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Map<String, Boolean>> getFilesWithInformationAboutChangeAtCommit(@PathVariable Long participationId, @PathVariable String commitId) {
        var participation = getParticipationForCommitRead(participationId, commitId);
        return executeAndCheckForExceptions(() -> {
            var exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(participation.getExercise().getId());
            // The check above also lets the owner of the participation through, but the template repository is only for staff
            authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.TEACHING_ASSISTANT, exercise, null);
            return ResponseEntity.ok(repositoryService.getFilesWithInformationAboutChangeAtCommit(participation, commitId, exercise.getTemplateParticipation()));
        });
    }

    /**
     * Loads the participation and checks that the user may read its repository.
     *
     * @param participationId the id of the participation
     * @param commitId        the commit hash taken from the request path, which must be a full object id
     * @return the participation
     */
    private ProgrammingExerciseParticipation getParticipationForCommitRead(Long participationId, String commitId) {
        if (!ObjectId.isId(commitId)) {
            throw new BadRequestAlertException("The commit must be given as a full commit hash", "repository", "commitIdInvalid");
        }
        var participation = getProgrammingExerciseParticipation(participationId);
        var programmingExercise = programmingExerciseRepository.getProgrammingExerciseFromParticipationElseThrow(participation);
        var user = userRepository.getUserWithAuthorities();
        if (programmingSubmissionRepository.existsByParticipationIdAndCommitHash(participationId, commitId)) {
            repositoryAccessService.checkAccessRepositoryForAssessmentElseThrow(participation, user, programmingExercise);
        }
        else {
            repositoryAccessService.checkAccessRepositoryElseThrow(participation, user, programmingExercise, RepositoryActionType.READ);
        }
        return participation;
    }

    @Override
    @GetMapping(value = "participations/{participationId}/repository/file", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getFile(@PathVariable Long participationId, @RequestParam("file") String filename) {
        return super.getFile(participationId, filename);
    }

    /**
     * GET /participations/{participationId}/repository/file-plagiarism-view : Gets the file of the repository with the given participationId for the plagiarism view.
     *
     * @param participationId        the participationId of the repository we want to get the file from
     * @param filename               the name of the file to retrieve
     * @param plagiarismSubmissionId the compared submission the student looks at, so that the state of that comparison is shown; optional for older clients
     * @return the file with the given filename
     */
    @FeatureUsage(UserFeature.PLAGIARISM_CHECKS)
    @GetMapping(value = "participations/{participationId}/repository/file-plagiarism-view", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    @EnforceAtLeastStudent
    public ResponseEntity<byte[]> getFileForPlagiarismView(@PathVariable Long participationId, @RequestParam("file") String filename,
            @RequestParam(value = "plagiarismSubmissionId", required = false) @Nullable Long plagiarismSubmissionId) {
        log.debug("REST request to file {} for plagiarism view for domainId : {}", filename, participationId);

        return executeAndCheckForExceptions(() -> {
            var target = repositoryParticipationService.resolvePlagiarismViewTarget(participationId, plagiarismSubmissionId);
            if (target.commitHash() != null) {
                return repositoryService.getFileAtCommit(target.participation(), target.commitHash(), filename);
            }
            Repository repository = repositoryParticipationService.getRepositoryFromGitService(true, target.participation());
            return repositoryService.getFileFromRepository(filename, repository);
        });
    }

    /**
     * GET /participations/{participationId}/repository/files-content
     * <p>
     * Gets the files of the repository with content
     *
     * @param participationId participation of the student/template/solution
     * @param omitBinaries    do not send binaries to reduce payload size
     * @return the ResponseEntity with status 200 (OK) and a map of files with their content
     */
    @GetMapping(value = "participations/{participationId}/repository/files-content", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Map<String, String>> getFilesWithContent(@PathVariable Long participationId,
            @RequestParam(value = "omitBinaries", required = false, defaultValue = "false") boolean omitBinaries) {
        return super.executeAndCheckForExceptions(() -> {
            // The repository check below also lets the owner of the participation through, but this endpoint is for staff
            var participation = getProgrammingExerciseParticipation(participationId);
            var exercise = programmingExerciseRepository.getProgrammingExerciseFromParticipationElseThrow(participation);
            authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.TEACHING_ASSISTANT, exercise, null);
            Repository repository = getRepository(participationId, RepositoryActionType.READ, true, false);
            var filesWithContent = super.repositoryService.getFilesContentFromWorkingCopy(repository, omitBinaries);
            return new ResponseEntity<>(filesWithContent, HttpStatus.OK);
        });
    }

    @Override
    @PostMapping(value = { "participations/{participationId}/repository/file", "repository/{participationId}/file" }, produces = MediaType.APPLICATION_JSON_VALUE)
    @FeatureToggle(Feature.ProgrammingExercises)
    @EnforceAtLeastStudent
    public ResponseEntity<Void> createFile(@PathVariable Long participationId, @RequestParam("file") String filePath, HttpServletRequest request) {
        return super.createFile(participationId, filePath, request);
    }

    @Override
    @PostMapping(value = "participations/{participationId}/repository/folder", produces = MediaType.APPLICATION_JSON_VALUE)
    @FeatureToggle(Feature.ProgrammingExercises)
    @EnforceAtLeastStudent
    public ResponseEntity<Void> createFolder(@PathVariable Long participationId, @RequestParam("folder") String folderPath, HttpServletRequest request) {
        return super.createFolder(participationId, folderPath, request);
    }

    @Override
    @PostMapping(value = "participations/{participationId}/repository/rename-file", produces = MediaType.APPLICATION_JSON_VALUE)
    @FeatureToggle(Feature.ProgrammingExercises)
    @EnforceAtLeastStudent
    public ResponseEntity<Void> renameFile(@PathVariable Long participationId, @RequestBody FileMove fileMove) {
        return super.renameFile(participationId, fileMove);
    }

    @Override
    @DeleteMapping(value = "participations/{participationId}/repository/file", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    public ResponseEntity<Void> deleteFile(@PathVariable Long participationId, @RequestParam("file") String filename) {
        return super.deleteFile(participationId, filename);
    }

    @Override
    // POST rather than GET, even though nothing is submitted: a pull mutates the server-side working copy, and
    // SameSite=Lax - the only thing standing in for CSRF tokens here - still sends the auth cookie on a cross-site
    // top-level GET navigation. See the comment on csrf(...) in SecurityConfiguration.
    @PostMapping(value = "participations/{participationId}/repository/pull", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    public ResponseEntity<Void> pullChanges(@PathVariable Long participationId) {
        return super.pullChanges(participationId);
    }

    /**
     * Checks the commit budget of the user. Beyond the budget the files are still saved, only the commit has to wait.
     */
    private void checkCommitBudgetOrSaveOnlyElseThrow(Long participationId, List<FileSubmission> submissions) {
        try {
            repositoryParticipationService.checkCommitBudgetElseThrow(participationId);
        }
        catch (RateLimitExceededException e) {
            var results = saveFilesAndCommitChanges(participationId, submissions, false, () -> getRepositoryForFileUpdate(participationId)).getBody();
            // The editor treats a commit budget error as confirmation that all files were saved.
            if (results != null) {
                for (var entry : results.entrySet()) {
                    if (FILE_LINE_LIMIT_ERROR.equals(entry.getValue())) {
                        throw fileLineLimitException(entry.getKey());
                    }
                }
            }
            throw e;
        }
    }

    /**
     * Update a list of files based on the submission's content.
     *
     * @param participationId id of participation to which the files belong
     * @param submissions     information about the file updates
     * @param commit          whether to commit after updating the files
     * @return {@code Map<String, String>} file submissions or the appropriate http error
     */
    @PutMapping({ "participations/{participationId}/repository/files", "repository/{participationId}/files" })
    @EnforceAtLeastStudent
    public ResponseEntity<Map<String, String>> updateParticipationFiles(@PathVariable("participationId") Long participationId, @RequestBody List<FileSubmission> submissions,
            @RequestParam(defaultValue = "false") boolean commit) {
        try {
            if (commit) {
                checkCommitBudgetOrSaveOnlyElseThrow(participationId, submissions);
            }
            return saveFilesAndCommitChanges(participationId, submissions, commit, () -> getRepositoryForFileUpdate(participationId));
        }
        catch (EntityNotFoundException e) {
            FileSubmissionError error = new FileSubmissionError(participationId, "participationNotFound");
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, error.getMessage(), error);
        }
        catch (IllegalArgumentException e) {
            FileSubmissionError error = new FileSubmissionError(participationId, "notAProgrammingExerciseParticipation");
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage(), error);
        }
        catch (AccessForbiddenException e) {
            FileSubmissionError error = new FileSubmissionError(participationId, e.getMessage());
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, error.getMessage(), error);
        }
    }

    private Repository getRepositoryForFileUpdate(Long participationId) {
        try {
            return getRepository(participationId, RepositoryActionType.WRITE, true, false);
        }
        catch (EntityNotFoundException e) {
            FileSubmissionError error = new FileSubmissionError(participationId, "participationNotFound");
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, error.getMessage(), error);
        }
        catch (IllegalArgumentException e) {
            FileSubmissionError error = new FileSubmissionError(participationId, "notAProgrammingExerciseParticipation");
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage(), error);
        }
        catch (CheckoutConflictException | WrongRepositoryStateException ex) {
            FileSubmissionError error = new FileSubmissionError(participationId, "checkoutConflict");
            throw new ResponseStatusException(HttpStatus.CONFLICT, error.getMessage(), error);
        }
        catch (GitAPIException ex) {
            FileSubmissionError error = new FileSubmissionError(participationId, "checkoutFailed");
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, error.getMessage(), error);
        }
        catch (AccessForbiddenException e) {
            FileSubmissionError error = new FileSubmissionError(participationId, e.getMessage());
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, error.getMessage(), error);
        }
    }

    /**
     * Commit and push the changes to the remote VCS repo.
     * Won't allow a commit if the repository is locked!
     *
     * @param participationId identifier for the repository.
     * @return ok (200) if the push was successful, notFound (404) if the participation does not exist and forbidden (403) if the user does not have permissions to access the
     *         participation OR the buildAndTestAfterDueDate is set and the repository is now locked.
     */
    @Override
    @PostMapping(value = "participations/{participationId}/repository/commit", produces = MediaType.APPLICATION_JSON_VALUE)
    @FeatureToggle(Feature.ProgrammingExercises)
    @EnforceAtLeastStudent
    public ResponseEntity<Void> commitChanges(@PathVariable Long participationId) {
        repositoryParticipationService.checkCommitBudgetElseThrow(participationId);
        return super.commitChanges(participationId);
    }

    @Override
    @PostMapping(value = "participations/{participationId}/repository/reset", produces = MediaType.APPLICATION_JSON_VALUE)
    @FeatureToggle(Feature.ProgrammingExercises)
    @EnforceAtLeastStudent
    public ResponseEntity<Void> resetToLastCommit(@PathVariable Long participationId) {
        return super.resetToLastCommit(participationId);
    }

    @Override
    @GetMapping(value = "participations/{participationId}/repository", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    public ResponseEntity<RepositoryStatusDTO> getStatus(@PathVariable Long participationId) throws GitAPIException {
        return super.getStatus(participationId);
    }

    /**
     * GET /participations/:participationId/buildlogs : get the build log for the "participationId" repository.
     *
     * @param participationId to identify the repository with.
     * @param resultId        an optional result ID to get the build logs for the submission that the result belongs to. If the result ID is not specified, the latest submission is
     *                            used.
     * @return the ResponseEntity with status 200 (OK) and with body the result, or with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.PROGRAMMING_RESULTS)
    @GetMapping(value = "participations/{participationId}/buildlogs", produces = MediaType.APPLICATION_JSON_VALUE)
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<List<BuildLogEntryDTO>> getBuildLogs(@PathVariable Long participationId, @RequestParam(name = "resultId") Optional<Long> resultId) {
        log.debug("REST request to get build logs for participation {}", participationId);

        ProgrammingExerciseParticipation participation = participationService.findProgrammingExerciseParticipationWithLatestSubmissionAndResult(participationId);
        participationAuthCheckService.checkCanAccessParticipationElseThrow(participation);

        ProgrammingSubmission programmingSubmission = (ProgrammingSubmission) participation.getSubmissions().stream().findFirst().orElse(null);
        // If a resultId is specified and the ID does not belong to the latest result, find the corresponding submission. Otherwise use the latest submission.
        if (resultId.isPresent() && (programmingSubmission == null || programmingSubmission.getResults().stream().noneMatch(r -> resultId.get().equals(r.getId())))) {
            // Note: if the submission was null, this will fail with a good message.
            SubmissionOfResult submissionOfResult = programmingSubmissionRepository.findSubmissionOfResult(resultId.get())
                    .orElseThrow(() -> new EntityNotFoundException("ProgrammingSubmission"));
            if (!Objects.equals(participation.getId(), submissionOfResult.participationId())) {
                // The result of the given ID must belong to the participation
                log.warn("Participation ID {} tried to access the build logs of another participation's submission with ID {}.", participation.getId(), submissionOfResult.id());
                throw new AccessForbiddenException("No permission to access the build log of another participation's submission");
            }
            return ResponseEntity.ok(toBuildLogEntries(buildLogService.getBuildLogs(submissionOfResult, resultId.get()), participation));
        }
        else if (programmingSubmission == null) {
            // Can't return build logs if a submission doesn't exist yet
            return ResponseEntity.ok(List.of());
        }

        // Without a specific result, the submission's current build state decides whether latest failed-build logs are relevant. A result-specific request must not use that
        // flag: a later successful rebuild sets it to false while the deliberately retained logs of an earlier failed result remain available.
        if (resultId.isEmpty() && !programmingSubmission.isBuildFailed()) {
            return ResponseEntity.ok(List.of());
        }

        List<BuildLogLine> buildLogs = resultId.map(id -> buildLogService.getBuildLogs(programmingSubmission, id))
                .orElseGet(() -> buildLogService.getLatestBuildLogs(programmingSubmission));
        return ResponseEntity.ok(toBuildLogEntries(buildLogs, participation));
    }

    private List<BuildLogEntryDTO> toBuildLogEntries(List<BuildLogLine> buildLogs, ProgrammingExerciseParticipation participation) {
        // Owners can read their logs, but only course staff may see the internal build plan. Single-container logs need no extra role check.
        boolean includeContainerNames = buildLogs.stream().anyMatch(line -> line.containerName() != null)
                && authCheckService.isAtLeastTeachingAssistantInExercise(programmingExerciseRepository.getProgrammingExerciseFromParticipationElseThrow(participation).getId());
        return buildLogs.stream().map(line -> BuildLogEntryDTO.of(line, includeContainerNames)).toList();
    }
}

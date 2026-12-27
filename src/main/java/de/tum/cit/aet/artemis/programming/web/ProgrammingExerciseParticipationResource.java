package de.tum.cit.aet.artemis.programming.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.config.Constants.SIZE_OF_UNSIGNED_TINYINT;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.errors.CorruptObjectException;
import org.eclipse.jgit.lib.ObjectChecker;
import org.eclipse.jgit.lib.ObjectId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorAlertException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.allowedTools.AllowedTools;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionDTO;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationAuthorizationCheckService;
import de.tum.cit.aet.artemis.localci.service.SharedQueueManagementService;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationTriggerService;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.AbstractVcsAccessLogEntry;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.RepositoryType;
import de.tum.cit.aet.artemis.programming.domain.VcsAccessLog;
import de.tum.cit.aet.artemis.programming.dto.CommitHistoryDTO;
import de.tum.cit.aet.artemis.programming.dto.CommitInfoDTO;
import de.tum.cit.aet.artemis.programming.dto.PendingProgrammingSubmissionDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseResponseDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseStudentParticipationDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingParticipationLatestResultDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionWithResultsDTO;
import de.tum.cit.aet.artemis.programming.dto.RepoNameProgrammingStudentParticipationDTO;
import de.tum.cit.aet.artemis.programming.dto.ResultResponseDTO;
import de.tum.cit.aet.artemis.programming.dto.VcsAccessLogDTO;
import de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository.CommitResult;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository.VisibleTestCount;
import de.tum.cit.aet.artemis.programming.repository.VcsAccessLogRepository;
import de.tum.cit.aet.artemis.programming.repository.VcsStaffRepositoryAccessLogRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseParticipationService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingSubmissionService;
import de.tum.cit.aet.artemis.programming.service.RepositoryAccessService;
import de.tum.cit.aet.artemis.programming.service.RepositoryService;
import de.tum.cit.aet.artemis.programming.service.VcsAccessLogOperations;
import de.tum.cit.aet.artemis.programming.web.repository.RepositoryActionType;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.PROGRAMMING_REPOSITORY_HISTORY)
@RestController
@RequestMapping("api/programming/")
public class ProgrammingExerciseParticipationResource {

    private static final Logger log = LoggerFactory.getLogger(ProgrammingExerciseParticipationResource.class);

    private static final String ENTITY_NAME = "programmingExerciseParticipation";

    private static final int MAX_SELECTED_FILE_PATHS = 100;

    @Value("${artemis.version-control.url}")
    private URI localVCBaseUri;

    private final ParticipationRepository participationRepository;

    private final ProgrammingExerciseParticipationService programmingExerciseParticipationService;

    private final ProgrammingExerciseStudentParticipationRepository programmingExerciseStudentParticipationRepository;

    private final ResultRepository resultRepository;

    private final ProgrammingSubmissionService submissionService;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final AuthorizationCheckService authCheckService;

    private final RepositoryAccessService repositoryAccessService;

    private final UserRepository userRepository;

    private final ParticipationAuthorizationCheckService participationAuthCheckService;

    private final ResultService resultService;

    private final RepositoryService repositoryService;

    private final Optional<VcsAccessLogRepository> vcsAccessLogRepository;

    private final Optional<VcsStaffRepositoryAccessLogRepository> vcsStaffRepositoryAccessLogRepository;

    private final AuxiliaryRepositoryRepository auxiliaryRepositoryRepository;

    private final Optional<SharedQueueManagementService> sharedQueueManagementService;

    private final Optional<ContinuousIntegrationTriggerService> continuousIntegrationTriggerService;

    private final ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    public ProgrammingExerciseParticipationResource(ProgrammingExerciseParticipationService programmingExerciseParticipationService, ResultRepository resultRepository,
            ParticipationRepository participationRepository, ProgrammingExerciseStudentParticipationRepository programmingExerciseStudentParticipationRepository,
            ProgrammingSubmissionService submissionService, ProgrammingExerciseRepository programmingExerciseRepository, AuthorizationCheckService authCheckService,
            ResultService resultService, ParticipationAuthorizationCheckService participationAuthCheckService, RepositoryService repositoryService,
            Optional<VcsAccessLogRepository> vcsAccessLogRepository, Optional<VcsStaffRepositoryAccessLogRepository> vcsStaffRepositoryAccessLogRepository,
            AuxiliaryRepositoryRepository auxiliaryRepositoryRepository, Optional<SharedQueueManagementService> sharedQueueManagementService,
            Optional<ContinuousIntegrationTriggerService> continuousIntegrationTriggerService, RepositoryAccessService repositoryAccessService, UserRepository userRepository,
            ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository) {
        this.programmingExerciseBuildConfigRepository = programmingExerciseBuildConfigRepository;
        this.programmingExerciseParticipationService = programmingExerciseParticipationService;
        this.participationRepository = participationRepository;
        this.programmingExerciseStudentParticipationRepository = programmingExerciseStudentParticipationRepository;
        this.resultRepository = resultRepository;
        this.submissionService = submissionService;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.authCheckService = authCheckService;
        this.resultService = resultService;
        this.participationAuthCheckService = participationAuthCheckService;
        this.repositoryService = repositoryService;
        this.auxiliaryRepositoryRepository = auxiliaryRepositoryRepository;
        this.vcsAccessLogRepository = vcsAccessLogRepository;
        this.vcsStaffRepositoryAccessLogRepository = vcsStaffRepositoryAccessLogRepository;
        this.sharedQueueManagementService = sharedQueueManagementService;
        this.continuousIntegrationTriggerService = continuousIntegrationTriggerService;
        this.repositoryAccessService = repositoryAccessService;
        this.userRepository = userRepository;
    }

    /**
     * Get the given student participation with its latest result and feedbacks.
     *
     * @param participationId for which to retrieve the student participation with latest result and feedbacks.
     * @return the ResponseEntity with status 200 (OK) and the participation with its latest result in the body.
     */
    @FeatureUsage(UserFeature.PROGRAMMING_RESULTS)
    @GetMapping("programming-exercise-participations/{participationId}/student-participation-with-latest-result-and-feedbacks")
    @EnforceAtLeastStudent
    public ResponseEntity<ProgrammingExerciseStudentParticipationDTO> getParticipationWithLatestResultForStudentParticipation(@PathVariable long participationId) {
        ProgrammingExerciseStudentParticipation participation = programmingExerciseParticipationService
                .findStudentParticipationWithLatestSubmissionResultAndFeedbacksElseThrow(participationId);
        var viewer = hasAccessToParticipationElseThrow(participation);

        boolean hideResults = participationAuthCheckService.shouldHideExamExerciseResults(participation);
        ProgrammingSubmission submission = participation.getSubmissions().isEmpty() ? null : (ProgrammingSubmission) participation.getSubmissions().iterator().next();
        // hide details that should not be shown to the students; masking happens by mapping fewer DTOs, never by mutating the loaded (possibly managed) submission
        Collection<Result> results = submission == null || hideResults ? List.of() : submission.getResults();
        // the automatic test-case and SCA feedback lives in the compact typed tables and has to be attached as legacy views before filtering
        boolean teachesExercise = resultService.attachAutomaticFeedbackAndFilterSensitiveInformation(participation, results, viewer);

        List<ProgrammingSubmissionWithResultsDTO> submissionDTOs = submission == null ? List.of()
                : List.of(ProgrammingSubmissionWithResultsDTO.of(submission, mapResults(results)));
        // the editor tells the student why a push is not built, which needs the build time window of the exercise
        ProgrammingExerciseResponseDTO exerciseDTO = ProgrammingExerciseResponseDTO.ofForStudent(participation.getProgrammingExercise(),
                programmingExerciseBuildConfigRepository.getBuildTimeWindowByProgrammingExerciseId(participation.getProgrammingExercise().getId()));
        var response = ProgrammingExerciseStudentParticipationDTO.of(participation, exerciseDTO, submissionDTOs);
        if (!teachesExercise) {
            response = response.withoutStaffContentOfExercise();
        }
        return ResponseEntity.ok(canSeeParticipantInformation(participation) ? response : response.withoutParticipantInformation());
    }

    private static List<ResultResponseDTO> mapResults(Collection<Result> results) {
        return results.stream().filter(Objects::nonNull).map(ResultResponseDTO::ofNested).toList();
    }

    /**
     * Get the given student participation with all results and feedbacks.
     *
     * @param participationId for which to retrieve the student participation with all results and feedbacks.
     * @return the ResponseEntity with status 200 (OK) and the participation with all results and feedbacks in the body.
     */
    @FeatureUsage(UserFeature.PROGRAMMING_RESULTS)
    @GetMapping("programming-exercise-participations/{participationId}/student-participation-with-all-results")
    @EnforceAtLeastStudent
    public ResponseEntity<ProgrammingExerciseStudentParticipationDTO> getParticipationWithAllResultsForStudentParticipation(@PathVariable Long participationId) {
        ProgrammingExerciseStudentParticipation participation = programmingExerciseStudentParticipationRepository.findByIdWithAllResultsAndRelatedSubmissions(participationId)
                .orElseThrow(() -> new EntityNotFoundException("Participation", participationId));

        // TODO: improve access checks to avoid fetching the user multiple times
        var viewer = hasAccessToParticipationElseThrow(participation);
        boolean hideResults = participationAuthCheckService.shouldHideExamExerciseResults(participation);

        List<ProgrammingSubmission> submissions = participation.getSubmissions().stream().filter(ProgrammingSubmission.class::isInstance).map(ProgrammingSubmission.class::cast)
                .toList();

        Set<Result> results = hideResults ? Set.of()
                : submissions.stream().flatMap(submission -> submission.getResults().stream().filter(Objects::nonNull)).collect(Collectors.toSet());
        boolean teachesExercise = resultService.attachAutomaticFeedbackAndFilterSensitiveInformation(participation, results, viewer);

        List<ProgrammingSubmissionWithResultsDTO> submissionDTOs = submissions.stream()
                // the result of a build that is still running holds only part of its feedback, so it is left out like on the other student endpoints
                .map(submission -> ProgrammingSubmissionWithResultsDTO.of(submission,
                        hideResults ? List.of() : mapResults(submission.getResults().stream().filter(result -> result != null && !result.isBuildInProgress()).toList())))
                .toList();
        ProgrammingExerciseResponseDTO exerciseDTO = ProgrammingExerciseResponseDTO.of(participation.getProgrammingExercise());
        var response = ProgrammingExerciseStudentParticipationDTO.of(participation, exerciseDTO, submissionDTOs);
        if (!teachesExercise) {
            response = response.withoutStaffContentOfExercise();
        }
        return ResponseEntity.ok(canSeeParticipantInformation(participation) ? response : response.withoutParticipantInformation());
    }

    /**
     * Get the student participation by its repository identifier.
     * The repository name is the last part of the repository URL.
     * The repository URL is built as follows: <code>{server.url}/git/{project_key}/{repo-name}.git</code> with <code>{repo-name}</code> consisting of
     * <code>{project-key}-{repo-type}</code>
     *
     * @param repoNameParam the repository identifier, e.g. {project_key}-{repo-name}
     * @return the ResponseEntity with status 200 (OK) and the participation DTO {@link de.tum.cit.aet.artemis.programming.dto.RepoNameProgrammingStudentParticipationDTO} in body,
     *         or with status 400 (Bad Request) if the repo name is not provided as request parameter,
     *         or with status 404 (Not Found) if the participation is not found,
     *         or with status 403 (Forbidden) if the user doesn't have access to the participation
     */
    @GetMapping("programming-exercise-participations")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<RepoNameProgrammingStudentParticipationDTO> getStudentParticipationByRepoName(@RequestParam(name = "repoName") String repoNameParam) {
        String repoUri;
        if (!StringUtils.hasText(repoNameParam)) {
            throw new BadRequestAlertException("Repository name must be provided", ENTITY_NAME, "repoNameRequired");
        }

        try {
            repoUri = new LocalVCRepositoryUri(localVCBaseUri, repoNameParam).toString();
        }
        catch (URISyntaxException e) {
            throw new BadRequestAlertException("Invalid repository URL", ENTITY_NAME, "invalidRepositoryUrl");
        }
        catch (IllegalArgumentException e) {
            throw new BadRequestAlertException("Invalid repository name", ENTITY_NAME, "invalidRepositoryName");
        }

        // find participation by url
        var participation = programmingExerciseStudentParticipationRepository.findByRepositoryUriElseThrow(repoUri);

        participationAuthCheckService.checkCanAccessParticipationElseThrow(participation);
        if (!canSeeParticipantInformation(participation)) {
            throw new AccessForbiddenException();
        }
        // check if the exercise is released. This also checks if the user can see an exam exercise
        if (!participation.getProgrammingExercise().isReleased()) {
            throw new AccessForbiddenException("exercise", participation.getProgrammingExercise().getId());
        }

        return ResponseEntity.ok(RepoNameProgrammingStudentParticipationDTO.of(participation));
    }

    /**
     * Get the latest result for a given programming exercise participation including its result.
     *
     * @param participationId for which to retrieve the programming exercise participation with latest result and feedbacks.
     * @param withSubmission  flag determining whether the submission is fetched together with the result. It does not
     *                            change the response shape: {@code Result.submission} is an eager association, so the
     *                            submission was on this route's payload for both values of the flag long before the
     *                            DTOs existed, and the SCORPIO client must keep seeing it
     * @return the ResponseEntity with status 200 (OK) and the latest result with feedbacks in its body, 404 if the participation can't be found or 403 if the user is not allowed
     *         to access the participation.
     */
    @FeatureUsage(UserFeature.PROGRAMMING_RESULTS)
    @GetMapping("programming-exercise-participations/{participationId}/latest-result-with-feedbacks")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<ProgrammingParticipationLatestResultDTO> getLatestResultWithFeedbacksForProgrammingExerciseParticipation(@PathVariable Long participationId,
            @RequestParam(defaultValue = "false") boolean withSubmission) {
        // Result.submission and Submission.participation are eager for both fetch variants. Reuse the same participation for authorization and
        // filtering. Without a visible result we still check existence and permissions before returning an empty response.
        var result = resultRepository.findLatestVisibleResultWithFeedbacksForParticipation(participationId, withSubmission, ZonedDateTime.now());
        var participation = result.map(value -> value.getSubmission().getParticipation()).orElseGet(() -> participationRepository.findByIdElseThrow(participationId));
        var viewer = requireParticipationAccess(participation);

        // This endpoint also serves text and other student participations (findByIdElseThrow is not restricted to programming), so the exam hiding must apply to every student
        // participation, not only programming ones; otherwise an unpublished exam result of a non-programming exercise would leak here.
        if (participation instanceof StudentParticipation studentParticipation && participationAuthCheckService.shouldHideExamExerciseResults(studentParticipation)) {
            return ResponseEntity.ok(null);
        }

        // the automatic test-case and SCA feedback lives in the compact typed tables and has to be attached as legacy views before filtering
        return result.map(value -> {
            boolean teachesExercise = resultService.attachAutomaticFeedbackAndFilterSensitiveInformation(participation, List.of(value), viewer);
            boolean hideParticipant = participation instanceof ProgrammingExerciseStudentParticipation studentParticipation && !canSeeParticipantInformation(studentParticipation);
            var response = ProgrammingParticipationLatestResultDTO.of(value);
            if (!teachesExercise) {
                response = response.withoutStaffContentOfExercise();
            }
            return ResponseEntity.ok(hideParticipant ? response.withoutParticipantInformation() : response);
        }).orElseGet(() -> ResponseEntity.ok(null));
    }

    /**
     * Check if the participation has a result yet.
     *
     * @param participationId of the participation to check.
     * @return the ResponseEntity with status 200 (OK) with true if there is a result, otherwise false, 404 if the participation can't be found or 403 if the user is not allowed to
     *         access the participation.
     */
    @FeatureUsage(UserFeature.PROGRAMMING_RESULTS)
    @GetMapping("programming-exercise-participations/{participationId}/has-result")
    @EnforceAtLeastStudent
    public ResponseEntity<Boolean> checkIfParticipationHashResult(@PathVariable Long participationId) {
        var participation = participationRepository.findByIdElseThrow(participationId);
        participationAuthCheckService.checkCanAccessParticipationElseThrow(participation);
        boolean hasResult = resultRepository.existsBySubmissionParticipationId(participationId);
        return ResponseEntity.ok(hasResult);
    }

    /**
     * GET /programming-exercise-participation/:id/latest-pending-submission : get the latest pending submission for the participation.
     * A pending submission is one that does not have a result yet.
     *
     * @param participationId the id of the participation get the latest submission for
     * @param lastGraded      if true will not try to find the latest pending submission, but the latest GRADED pending submission.
     * @return the ResponseEntity with the last pending submission if it exists or null with status Ok (200). Will return notFound (404) if there is no participation for the given
     *         id and forbidden (403) if the user is not allowed to access the participation.
     */
    @FeatureUsage(UserFeature.PROGRAMMING_RESULTS)
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("programming-exercise-participations/{participationId}/latest-pending-submission")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<SubmissionDTO> getLatestPendingSubmission(@PathVariable Long participationId, @RequestParam(defaultValue = "false") boolean lastGraded) {
        var pending = submissionService.getPendingBuild(participationId, lastGraded);
        if (pending.isEmpty()) {
            return ResponseEntity.ok(null);
        }
        var build = pending.get();
        boolean isSubmissionProcessing = false;
        ZonedDateTime buildStartDate = null;
        ZonedDateTime estimatedCompletionDate = null;
        if (sharedQueueManagementService.isPresent()) {
            try {
                var buildTimingInfo = sharedQueueManagementService.get().isSubmissionProcessing(participationId, build.commitHash());
                if (buildTimingInfo != null) {
                    isSubmissionProcessing = true;
                    buildStartDate = buildTimingInfo.buildStartDate();
                    estimatedCompletionDate = buildTimingInfo.estimatedCompletionDate();
                }
            }
            catch (Exception e) {
                log.warn("Failed to get build timing info for submission {} of participation {}: {}", build.commitHash(), participationId, e.getMessage());
            }
        }

        return ResponseEntity.ok(new SubmissionDTO(build.id(), build.submitted(), build.type(), build.exampleSubmission(), build.submissionDate(), build.commitHash(),
                build.buildFailed(), null, "programming", isSubmissionProcessing, buildStartDate, estimatedCompletionDate));
    }

    /**
     * For every student participation of a programming exercise, return its latest pending submission (if any).
     *
     * @param exerciseId for which to search pending submissions.
     * @return a list with one {@link PendingProgrammingSubmissionDTO} per student participation of the exercise; the
     *         {@code submission} is populated if a pending submission exists and {@code null} otherwise.
     */
    @FeatureUsage(UserFeature.PROGRAMMING_RESULTS)
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("programming-exercises/{exerciseId}/latest-pending-submissions")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<List<PendingProgrammingSubmissionDTO>> getLatestPendingSubmissionsByExerciseId(@PathVariable Long exerciseId) {
        return ResponseEntity.ok(submissionService.getLatestPendingSubmissionsForProgrammingExercise(exerciseId));
    }

    /**
     * Resets the specified repository to either the exercise template or graded participation
     *
     * @param participationId       the id of the programming participation that should be resetted
     * @param gradedParticipationId optional parameter that specifies that the repository should be set to the graded participation instead of the exercise template
     * @return the ResponseEntity with status 200 (OK)
     */
    @FeatureUsage(UserFeature.PROGRAMMING_ONLINE_EDITOR)
    @PutMapping("programming-exercise-participations/{participationId}/reset-repository")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> resetRepository(@PathVariable Long participationId, @RequestParam(required = false) Long gradedParticipationId)
            throws GitAPIException, IOException {
        ProgrammingExerciseStudentParticipation participation = programmingExerciseStudentParticipationRepository.findByIdElseThrow(participationId);
        ProgrammingExercise exercise = programmingExerciseRepository.findByStudentParticipationIdWithTemplateParticipation(participationId)
                .orElseThrow(() -> new EntityNotFoundException("Programming Exercise for Participation", participationId));
        participation.setProgrammingExercise(exercise);

        User user = userRepository.getUserWithAuthorities();
        repositoryAccessService.checkAccessRepositoryElseThrow(participation, user, exercise, RepositoryActionType.RESET);
        if (exercise.isExamExercise()) {
            throw new BadRequestAlertException("Cannot reset repository in an exam", ENTITY_NAME, "noRepoResetInExam");
        }

        repositoryAccessService.checkCourseOpenElseThrow(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getEndDate());

        LocalVCRepositoryUri sourceUri;
        if (gradedParticipationId != null) {
            if (gradedParticipationId.equals(participationId)) {
                throw new BadRequestAlertException("The repository cannot be reset to itself", ENTITY_NAME, "gradedParticipationIsTarget");
            }
            ProgrammingExerciseStudentParticipation gradedParticipation = programmingExerciseStudentParticipationRepository.findByIdElseThrow(gradedParticipationId);
            // the access check comes first, so that a caller who may not read the participation gets the same answer wherever it belongs to
            repositoryAccessService.checkAccessRepositoryElseThrow(gradedParticipation, user, exercise, RepositoryActionType.READ);
            ProgrammingExercise gradedExercise = programmingExerciseRepository.getProgrammingExerciseFromParticipationElseThrow(gradedParticipation);
            if (!gradedExercise.getId().equals(exercise.getId())) {
                throw new BadRequestAlertException("The graded participation does not belong to the exercise of the participation", ENTITY_NAME, "gradedParticipationMismatch");
            }

            sourceUri = gradedParticipation.getVcsRepositoryUri();
        }
        else {
            sourceUri = exercise.getVcsTemplateRepositoryUri();
        }

        programmingExerciseParticipationService.resetRepository(participation.getVcsRepositoryUri(), sourceUri);

        // like a push, the reset is kept in the repository but not built outside the build time window, otherwise the reset commit would be graded
        if (isBuildOutsideTimeWindow(participation, ZonedDateTime.now())) {
            return ResponseEntity.ok().build();
        }

        continuousIntegrationTriggerService
                .orElseThrow(() -> new UnsupportedOperationException(
                        "Cannot trigger build because neither the Jenkins nor the LocalCI profile are active. This is a misconfiguration if you want to use programming exercises"))
                .triggerBuild(participation, true);

        return ResponseEntity.ok().build();
    }

    private boolean isBuildOutsideTimeWindow(ProgrammingExerciseStudentParticipation participation, ZonedDateTime instant) {
        return submissionService.findBuildTimeWindowExcluding(participation, instant).isPresent();
    }

    /**
     * Get the repository history with at most one visible result per commit. The feedback dialog fetches details on demand.
     *
     * @param participationId the requested student participation
     * @return the commits and their result summaries
     */
    @GetMapping("programming-exercise-participations/{participationId}/commit-history-with-results")
    @EnforceAtLeastStudent
    public ResponseEntity<CommitHistoryDTO> getCommitHistoryWithResults(@PathVariable long participationId) {
        var participation = programmingExerciseStudentParticipationRepository.findByIdElseThrow(participationId);
        var viewer = hasAccessToParticipationElseThrow(participation);
        checkParticipantRepositoryVisibilityElseThrow(participation);
        var commits = programmingExerciseParticipationService.getCommitInfos(participation.getVcsRepositoryUri());
        var exercise = participation.getProgrammingExerciseElseThrow();
        boolean teaches = authCheckService.isAtLeastTeachingAssistantForExercise(exercise, viewer);
        List<ProgrammingSubmissionWithResultsDTO> submissions = List.of();
        if (!commits.isEmpty() && !participationAuthCheckService.shouldHideExamExerciseResults(participation)) {
            var hashes = commits.stream().map(CommitInfoDTO::hash).collect(Collectors.toSet());
            boolean released = exercise.getAssessmentDueDate() == null || exercise.getAssessmentDueDate().isBefore(ZonedDateTime.now());
            Map<String, CommitResult> badges = new LinkedHashMap<>();
            for (var row : programmingExerciseStudentParticipationRepository.findCommitResults(participationId, released)) {
                if (hashes.contains(row.commitHash())) {
                    badges.putIfAbsent(row.commitHash(), row);
                }
            }
            submissions = commitSubmissions(participation, badges.values(), resultService.shouldFilterFeedback(participation, teaches, viewer));
        }
        var response = ProgrammingExerciseStudentParticipationDTO.of(participation, ProgrammingExerciseResponseDTO.of(exercise), submissions);
        if (!teaches) {
            response = response.withoutStaffContentOfExercise();
        }
        return ResponseEntity.ok(new CommitHistoryDTO(commits, canSeeParticipantInformation(participation) ? response : response.withoutParticipantInformation()));
    }

    private List<ProgrammingSubmissionWithResultsDTO> commitSubmissions(ProgrammingExerciseStudentParticipation participation, Collection<CommitResult> badges, boolean filter) {
        Map<Long, VisibleTestCount> counts = Map.of();
        if (filter && !badges.isEmpty()) {
            var resultIds = badges.stream().map(CommitResult::resultId).toList();
            boolean hideAutomatic = resultService.shouldHideAfterDueDateFeedback(participation, AssessmentType.AUTOMATIC);
            boolean hideManual = resultService.shouldHideAfterDueDateFeedback(participation, AssessmentType.MANUAL);
            counts = programmingExerciseStudentParticipationRepository.countVisibleTests(resultIds, hideAutomatic, hideManual,
                    Feedback.STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER + "%", Feedback.SUBMISSION_POLICY_FEEDBACK_IDENTIFIER + "%").stream()
                    .collect(Collectors.toMap(VisibleTestCount::resultId, count -> count));
        }
        List<ProgrammingSubmissionWithResultsDTO> submissions = new ArrayList<>();
        for (var row : badges) {
            var tests = counts.getOrDefault(row.resultId(), new VisibleTestCount(row.resultId(), 0, 0));
            Integer total = filter ? Integer.valueOf((int) Math.min(tests.total(), SIZE_OF_UNSIGNED_TINYINT)) : row.testCaseCount();
            Integer passed = filter ? Integer.valueOf((int) Math.min(tests.passed(), SIZE_OF_UNSIGNED_TINYINT)) : row.passedTestCaseCount();
            var badge = new ResultResponseDTO(row.resultId(), row.completionDate(), row.successful(), row.score(), row.rated(), null, null, null, row.assessmentType(), null, null,
                    null, total, passed, row.codeIssueCount());
            submissions.add(new ProgrammingSubmissionWithResultsDTO(row.submissionId(), ProgrammingSubmissionWithResultsDTO.SUBMISSION_EXERCISE_TYPE, row.submissionType(),
                    row.submitted(), row.submissionDate(), row.commitHash(), row.buildFailed(), List.of(badge)));
        }
        return submissions;
    }

    /**
     * GET /programming-exercise-participations/{participationId}/commits-history : Get the commit history of a programming exercise participation.
     * Here we check is at least a teaching assistant for the exercise. If true the user can have access to the commit history of any participation of the exercise.
     * If the user is a student, we check if the user is the owner of the participation.
     *
     * @param participationId the id of the participation for which to retrieve the commit history
     * @return the ResponseEntity with status 200 (OK) and with body a list of commitInfo DTOs with the commits information of the participation
     */
    @GetMapping("programming-exercise-participations/{participationId}/commit-history")
    @EnforceAtLeastStudent
    // TODO: we should change this to use a paging mechanism in the future, as this can return a lot of data
    public ResponseEntity<List<CommitInfoDTO>> getCommitHistoryForParticipationRepo(@PathVariable long participationId) {
        ProgrammingExerciseStudentParticipation participation = programmingExerciseStudentParticipationRepository.findByIdElseThrow(participationId);
        participationAuthCheckService.checkCanAccessParticipationElseThrow(participation);
        checkParticipantRepositoryVisibilityElseThrow(participation);
        var commitInfo = programmingExerciseParticipationService.getCommitInfos(participation.getVcsRepositoryUri());
        return ResponseEntity.ok(commitInfo);
    }

    /**
     * GET /programming-exercise-participations/{participationId}/vcs-access-log :
     * Here we check if the user is least an instructor for the exercise. If true the user can have access to the vcs access log of any participation of the exercise.
     *
     * @param participationId the id of the participation for which to retrieve the vcs access log
     * @return the ResponseEntity with status 200 (OK) and with body containing a list of vcsAccessLogDTOs of the participation, or 400 (Bad request) if localVC is not enabled.
     */
    @GetMapping("programming-exercise-participations/{participationId}/vcs-access-log")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<List<VcsAccessLogDTO>> getVcsAccessLogForParticipationRepo(@PathVariable long participationId) {
        if (vcsAccessLogRepository.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        ProgrammingExerciseStudentParticipation participation = programmingExerciseStudentParticipationRepository.findByIdElseThrow(participationId);
        ProgrammingExercise exercise = programmingExerciseRepository.getProgrammingExerciseFromParticipationElseThrow(participation);
        authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.INSTRUCTOR, exercise, null);
        participationAuthCheckService.checkCanAccessParticipationElseThrow(participation);
        log.info("Fetching VCS access logs for participation ID: {}", participationId);
        List<VcsAccessLog> vcsAccessLogs = vcsAccessLogRepository.get().findAllByParticipationId(participationId);
        var vcsAccessLogDTOs = VcsAccessLogOperations.oneEntryPerOperation(vcsAccessLogs).stream().map(VcsAccessLogDTO::of).toList();
        return ResponseEntity.ok(vcsAccessLogDTOs);
    }

    /**
     * GET /programming-exercises/{exerciseId}/commit-history/{repositoryType} : Get the commit history of a programming exercise repository. The repository type can be TEMPLATE or
     * SOLUTION, TESTS or AUXILIARY.
     * Here we check is at least a teaching assistant for the exercise.
     *
     * @param exerciseId     the id of the exercise for which to retrieve the commit history
     * @param repositoryType the type of the repository for which to retrieve the commit history
     * @param repositoryId   the id of the repository
     * @return the ResponseEntity with status 200 (OK) and with body a list of commitInfo DTOs with the commits information of the repository
     */
    @GetMapping("programming-exercises/{exerciseId}/commit-history/{repositoryType}")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<List<CommitInfoDTO>> getCommitHistoryForTemplateSolutionTestOrAuxRepo(@PathVariable long exerciseId, @PathVariable RepositoryType repositoryType,
            @RequestParam Optional<Long> repositoryId) {
        boolean isTemplateRepository = repositoryType.equals(RepositoryType.TEMPLATE);
        boolean isSolutionRepository = repositoryType.equals(RepositoryType.SOLUTION);
        boolean isTestRepository = repositoryType.equals(RepositoryType.TESTS);
        boolean isAuxiliaryRepository = repositoryType.equals(RepositoryType.AUXILIARY);
        ProgrammingExerciseParticipation participation;

        if (!isTemplateRepository && !isSolutionRepository && !isTestRepository && !isAuxiliaryRepository) {
            throw new BadRequestAlertException("Invalid repository type", ENTITY_NAME, "invalidRepositoryType");
        }
        else if (isTemplateRepository) {
            participation = programmingExerciseParticipationService.findTemplateParticipationByProgrammingExerciseId(exerciseId);
        }
        else {
            participation = programmingExerciseParticipationService.findSolutionParticipationByProgrammingExerciseId(exerciseId);
        }
        participationAuthCheckService.checkCanAccessParticipationElseThrow(participation);

        if (isAuxiliaryRepository) {
            var auxiliaryRepo = auxiliaryRepositoryRepository.findByIdElseThrow(repositoryId.orElseThrow());
            if (!auxiliaryRepo.getExercise().getId().equals(exerciseId)) {
                throw new BadRequestAlertException("Invalid repository id", ENTITY_NAME, "invalidRepositoryId");
            }
            return ResponseEntity.ok(programmingExerciseParticipationService.getCommitInfos(auxiliaryRepo.getVcsRepositoryUri()));
        }
        else if (isTestRepository) {
            return ResponseEntity.ok(programmingExerciseParticipationService.getCommitInfos(participation.getProgrammingExercise().getVcsTestRepositoryUri()));
        }
        else if (isTemplateRepository) {
            return ResponseEntity.ok(programmingExerciseParticipationService.getCommitInfos(participation.getProgrammingExercise().getVcsTemplateRepositoryUri()));
        }
        else {
            return ResponseEntity.ok(programmingExerciseParticipationService.getCommitInfos(participation.getProgrammingExercise().getVcsSolutionRepositoryUri()));
        }
    }

    /**
     * GET /programming-exercise-participations/{participationId}/files-content : Get the content of the files of a programming exercise participation.
     *
     * @param participationId the id of the participation for which to retrieve the files content
     * @param commitId        the id of the commit for which to retrieve the files content
     * @return The files of repository along with their content
     */
    @GetMapping("programming-exercise-participations/{participationId}/files-content")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Map<String, String>> getParticipationRepositoryFiles(@PathVariable long participationId, @RequestParam(name = "commitId") String commitId) {
        var participation = programmingExerciseStudentParticipationRepository.findByIdElseThrow(participationId);
        ProgrammingExercise exercise = programmingExerciseRepository.getProgrammingExerciseFromParticipationElseThrow(participation);
        authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.INSTRUCTOR, exercise, null);
        try {
            return ResponseEntity.ok(repositoryService.getFilesContentAtCommit(exercise, commitId, null, participation, null));
        }
        catch (IOException e) {
            log.error("Could not read files at commit {} for participation {}", commitId, participationId, e);
            throw new InternalServerErrorAlertException("Could not read files at commit " + commitId + " for participation " + participationId, ENTITY_NAME, "fileReadError");
        }
    }

    /**
     * GET /programming-exercises/{exerciseId}/files-content-commit-details : Get the content of the files of a programming exercise
     * This method is specifically for the commit details view, where not only Instructors and Admins should have access to the files content as in
     * getParticipationRepositoryFiles but also students and tutors that have access to the participation.
     *
     * @param exerciseId      the id of the exercise for which to retrieve the files content
     * @param participationId the id of the participation for which to retrieve the files content
     * @param commitId        the id of the commit for which to retrieve the files content
     * @param repositoryType  the type of the repository for which to retrieve the files content
     * @return The files of the repository along with their content
     */
    @GetMapping("programming-exercises/{exerciseId}/files-content-commit-details")
    @EnforceAtLeastStudent
    public ResponseEntity<Map<String, String>> getParticipationRepositoryFilesForCommitsDetailsView(@PathVariable long exerciseId, @RequestParam(name = "commitId") String commitId,
            @RequestParam(required = false) Long participationId, @RequestParam(required = false) RepositoryType repositoryType) {
        if (participationId == null || repositoryType != null) {
            throw new BadRequestAlertException("Provide a participationId; editor repositories use the editor content operation", ENTITY_NAME, "invalidParameters");
        }
        try {
            Participation participation = participationRepository.findByIdElseThrow(participationId);
            ProgrammingExerciseParticipation programmingParticipation = repositoryService.getAsProgrammingExerciseParticipationOfExerciseElseThrow(exerciseId, participation,
                    ENTITY_NAME);
            participationAuthCheckService.checkCanAccessParticipationElseThrow(participation);
            checkParticipantRepositoryVisibilityElseThrow(participation);
            return ResponseEntity.ok(repositoryService.getFilesContentAtCommit(programmingParticipation.getProgrammingExercise(), commitId, null, programmingParticipation, null));
        }
        catch (IOException e) {
            log.error("Could not read files at commit {} for exercise {}", commitId, exerciseId, e);
            throw new InternalServerErrorAlertException("Could not read files at commit " + commitId + " for exercise " + exerciseId, ENTITY_NAME, "fileReadError");
        }
    }

    /**
     * Reads an exercise repository for the editor commit details view.
     *
     * @param exerciseId     the owning exercise
     * @param commitId       the requested commit
     * @param repositoryType the explicit editor repository kind
     * @param repositoryId   the auxiliary repository ID, required for auxiliary repositories
     * @return repository text files at the commit
     */
    @GetMapping("programming-exercises/{exerciseId}/files-content-commit-details/for-editor")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<Map<String, String>> getEditorRepositoryFilesAtCommit(@PathVariable long exerciseId, @RequestParam String commitId,
            @RequestParam RepositoryType repositoryType, @RequestParam(required = false) Long repositoryId) {
        var exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesElseThrow(exerciseId);
        var repositoryUri = switch (repositoryType) {
            case TEMPLATE -> exercise.getVcsTemplateRepositoryUri();
            case SOLUTION -> exercise.getVcsSolutionRepositoryUri();
            case TESTS -> exercise.getVcsTestRepositoryUri();
            case AUXILIARY -> {
                if (repositoryId == null) {
                    throw new BadRequestAlertException("Select an auxiliary repository", ENTITY_NAME, "missingRepositoryId");
                }
                var auxiliary = auxiliaryRepositoryRepository.findByIdElseThrow(repositoryId);
                if (!auxiliary.getExercise().getId().equals(exerciseId)) {
                    throw new BadRequestAlertException("Invalid repository id", ENTITY_NAME, "invalidRepositoryId");
                }
                yield auxiliary.getVcsRepositoryUri();
            }
            default -> throw new BadRequestAlertException("Select an exercise repository", ENTITY_NAME, "invalidRepositoryType");
        };
        try {
            return ResponseEntity.ok(repositoryService.getFilesContentAtCommit(repositoryUri, commitId, null));
        }
        catch (IOException e) {
            throw new InternalServerErrorAlertException("Could not read editor repository files at commit " + commitId, ENTITY_NAME, "fileReadError");
        }
    }

    /**
     * POST /programming-exercises/{exerciseId}/files-content-commit-details/selected : Get selected files at a commit for the commit details view.
     *
     * @param exerciseId      the id of the programming exercise
     * @param commitId        the commit from which to retrieve the files
     * @param participationId the id of the participation owning the repository
     * @param filePaths       the repository-relative file paths to retrieve
     * @return the requested text files that exist at the commit
     */
    @UsageInteraction(FeatureInteraction.VIEW)
    @PostMapping("programming-exercises/{exerciseId}/files-content-commit-details/selected")
    @EnforceAtLeastStudent
    public ResponseEntity<Map<String, String>> getSelectedParticipationRepositoryFilesAtCommit(@PathVariable long exerciseId, @RequestParam String commitId,
            @RequestParam long participationId, @RequestBody Set<String> filePaths) {
        Set<String> validFilePaths = validateSelectedFilePaths(filePaths);

        Participation participation = participationRepository.findByIdElseThrow(participationId);
        ProgrammingExerciseParticipation programmingParticipation = repositoryService.getAsProgrammingExerciseParticipationOfExerciseElseThrow(exerciseId, participation,
                ENTITY_NAME);
        participationAuthCheckService.checkCanAccessParticipationElseThrow(participation);
        // Only a recorded submission of this participation is an assessment snapshot; a full hash alone can also name unsubmitted code.
        if (!ObjectId.isId(commitId) || !submissionService.isCommitSubmitted(participationId, commitId)) {
            checkParticipantRepositoryVisibilityElseThrow(participation);
        }
        try {
            return ResponseEntity
                    .ok(repositoryService.getFilesContentAtCommit(programmingParticipation.getProgrammingExercise(), commitId, null, programmingParticipation, validFilePaths));
        }
        catch (IOException e) {
            log.error("Could not read selected files at commit {} for exercise {}", commitId, exerciseId, e);
            throw new InternalServerErrorAlertException("Could not read selected files at commit " + commitId + " for exercise " + exerciseId, ENTITY_NAME, "fileReadError");
        }
    }

    private Set<String> validateSelectedFilePaths(Set<String> filePaths) {
        if (filePaths != null && filePaths.size() > MAX_SELECTED_FILE_PATHS) {
            throw new BadRequestAlertException("Too many selected file paths", ENTITY_NAME, "tooManySelectedFilePaths");
        }

        Set<String> validFilePaths = new HashSet<>();
        if (filePaths != null) {
            ObjectChecker objectChecker = new ObjectChecker();
            for (String filePath : filePaths) {
                if (filePath == null || filePath.isBlank() || filePath.length() > 1024) {
                    continue;
                }
                try {
                    objectChecker.checkPath(filePath);
                    validFilePaths.add(filePath);
                }
                catch (CorruptObjectException ignored) {
                    // AI-generated references can contain malformed paths. Skip only the invalid entry so other references in the batch still work.
                }
            }
        }

        return validFilePaths;
    }

    /**
     * Retrieves the VCS access log of a repository of a programming exercise: the template or solution, which belong to a participation, or the tests or an auxiliary
     * repository, which belong to the exercise.
     *
     * @param exerciseId     the ID of the programming exercise
     * @param repositoryType the type of repository: TEMPLATE, SOLUTION, TESTS or AUXILIARY
     * @param repositoryId   the id of the auxiliary repository, which has to be given for AUXILIARY and is not looked at for the other types
     * @return the ResponseEntity with status 200 (OK) and with body containing a list of vcsAccessLogDTOs of the repository, or 400 (Bad request) if localVC is not enabled.
     * @throws BadRequestAlertException if the repository type is invalid, or an auxiliary repository is not given or does not belong to the exercise
     */
    @GetMapping("programming-exercises/{exerciseId}/vcs-access-log/{repositoryType}")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<List<VcsAccessLogDTO>> getVcsAccessLogForExerciseRepository(@PathVariable long exerciseId, @PathVariable RepositoryType repositoryType,
            @RequestParam(required = false) Long repositoryId) {
        if (vcsAccessLogRepository.isEmpty() || vcsStaffRepositoryAccessLogRepository.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        log.info("Fetching VCS access logs for exercise ID: {} and repository type: {}", exerciseId, repositoryType);
        List<? extends AbstractVcsAccessLogEntry> entries = switch (repositoryType) {
            case TEMPLATE, SOLUTION -> {
                ProgrammingExercise programmingExercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesElseThrow(exerciseId);
                authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.INSTRUCTOR, programmingExercise, null);
                var participation = repositoryType == RepositoryType.TEMPLATE ? programmingExercise.getTemplateParticipation() : programmingExercise.getSolutionParticipation();
                yield vcsAccessLogRepository.get().findAllByParticipationId(participation.getId());
            }
            case TESTS -> vcsStaffRepositoryAccessLogRepository.get().findAllByExerciseIdAndRepositoryType(exerciseId, RepositoryType.TESTS);
            case AUXILIARY -> {
                if (repositoryId == null) {
                    throw new BadRequestAlertException("Select an auxiliary repository", ENTITY_NAME, "missingRepositoryId");
                }
                var auxiliaryRepository = auxiliaryRepositoryRepository.findByIdElseThrow(repositoryId);
                if (!auxiliaryRepository.getExercise().getId().equals(exerciseId)) {
                    throw new BadRequestAlertException("Invalid repository id", ENTITY_NAME, "invalidRepositoryId");
                }
                yield vcsStaffRepositoryAccessLogRepository.get().findAllByAuxiliaryRepositoryId(repositoryId);
            }
            default -> throw new BadRequestAlertException("Can only get vcs access log from the template, solution, tests and auxiliary repositories", ENTITY_NAME,
                    "incorrect repositoryType");
        };
        return ResponseEntity.ok(toDTOs(entries));
    }

    private static <T extends AbstractVcsAccessLogEntry> List<VcsAccessLogDTO> toDTOs(List<T> entries) {
        return VcsAccessLogOperations.oneEntryPerOperation(entries).stream().map(VcsAccessLogDTO::of).toList();
    }

    /**
     * Refuses a tutor the live repository and its history of another student while participant information is hidden. Editors keep the repository permissions they have, which
     * include reading, so they follow the visibility of the participant list only for names.
     */
    private void checkParticipantRepositoryVisibilityElseThrow(Participation participation) {
        if (participation instanceof ProgrammingExerciseStudentParticipation studentParticipation && !canSeeParticipantInformation(studentParticipation)
                && !authCheckService.isAtLeastEditorForExercise(studentParticipation.getExercise())) {
            throw new AccessForbiddenException("Direct repository access is unavailable during anonymous assessment. Use the assessment dashboard.");
        }
    }

    private boolean canSeeParticipantInformation(ProgrammingExerciseStudentParticipation participation) {
        return participationAuthCheckService.canSeeParticipantInformation(participation);
    }

    /**
     * Checks if the user has access to the participation.
     * If the exercise has not started yet and the user is a student, access is denied.
     *
     * @param participation the participation to check
     * @return the authorized viewer with course roles for filtering feedback
     */
    private User hasAccessToParticipationElseThrow(ProgrammingExerciseStudentParticipation participation) {
        var viewer = requireParticipationAccess(participation);
        ZonedDateTime exerciseStartDate = participation.getExercise().getParticipationStartDate();
        if (exerciseStartDate != null && exerciseStartDate.isAfter(ZonedDateTime.now())
                && authCheckService.isOnlyStudentInCourse(participation.getExercise().getCourseViaExerciseGroupOrCourseMemberElseThrow(), viewer)) {
            throw new AccessForbiddenException("Participation not yet started");
        }
        return viewer;
    }

    private User requireParticipationAccess(Participation participation) {
        var viewer = userRepository.getUserWithCourseRolesAndAuthorities();
        if (!participationAuthCheckService.canAccessParticipation(participation, viewer)) {
            throw new AccessForbiddenException("participation", participation.getId());
        }
        return viewer;
    }

}

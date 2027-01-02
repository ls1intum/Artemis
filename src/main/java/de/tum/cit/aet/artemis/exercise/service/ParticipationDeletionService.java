package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.atlas.api.CompetencyProgressApi;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseAttemptIdDTO;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.localci.service.SharedQueueManagementService;
import de.tum.cit.aet.artemis.localci.service.ci.ContinuousIntegrationService;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.localvc.service.StudentGitTokenService;
import de.tum.cit.aet.artemis.localvc.service.vcs.VersionControlService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;
import de.tum.cit.aet.artemis.programming.service.BuildLogEntryService;

@Service
@Profile(PROFILE_CORE)
@Lazy
public class ParticipationDeletionService {

    private static final Logger log = LoggerFactory.getLogger(ParticipationDeletionService.class);

    private final StudentParticipationRepository studentParticipationRepository;

    private final ParticipationRepository participationRepository;

    private final SubmissionRepository submissionRepository;

    private final SubmissionDeletionService submissionDeletionService;

    private final ProgrammingExerciseStudentParticipationRepository programmingExerciseStudentParticipationRepository;

    private final ResultService resultService;

    private final GitService gitService;

    private final BuildLogEntryService buildLogEntryService;

    private final StudentGitTokenService studentGitTokenService;

    private final Optional<ContinuousIntegrationService> continuousIntegrationService;

    private final Optional<CompetencyProgressApi> competencyProgressApi;

    private final Optional<VersionControlService> versionControlService;

    private final Optional<SharedQueueManagementService> localCISharedBuildJobQueueService;

    public ParticipationDeletionService(StudentParticipationRepository studentParticipationRepository, SubmissionRepository submissionRepository,
            SubmissionDeletionService submissionDeletionService, Optional<CompetencyProgressApi> competencyProgressApi, ParticipationRepository participationRepository,
            ResultService resultService, ProgrammingExerciseStudentParticipationRepository programmingExerciseStudentParticipationRepository,
            Optional<ContinuousIntegrationService> continuousIntegrationService, Optional<VersionControlService> versionControlService, GitService gitService,
            BuildLogEntryService buildLogEntryService, StudentGitTokenService studentGitTokenService, Optional<SharedQueueManagementService> localCISharedBuildJobQueueService) {
        this.studentParticipationRepository = studentParticipationRepository;
        this.submissionRepository = submissionRepository;
        this.submissionDeletionService = submissionDeletionService;
        this.competencyProgressApi = competencyProgressApi;
        this.participationRepository = participationRepository;
        this.resultService = resultService;
        this.programmingExerciseStudentParticipationRepository = programmingExerciseStudentParticipationRepository;
        this.continuousIntegrationService = continuousIntegrationService;
        this.versionControlService = versionControlService;
        this.gitService = gitService;
        this.buildLogEntryService = buildLogEntryService;
        this.studentGitTokenService = studentGitTokenService;
        this.localCISharedBuildJobQueueService = localCISharedBuildJobQueueService;
    }

    /**
     * Delete all participations belonging to the given exercise
     *
     * @param exercise                      the exercise
     * @param recalculateCompetencyProgress specify if the competency progress should be recalculated
     */
    public void deleteAllByExercise(Exercise exercise, boolean recalculateCompetencyProgress) {
        deleteAllByExercise(exercise, recalculateCompetencyProgress, DeletionProgressListener.none());
    }

    /**
     * Delete all participations belonging to the given exercise and report how many are deleted.
     *
     * @param exercise                      the exercise
     * @param recalculateCompetencyProgress specify if the competency progress should be recalculated
     * @param progressListener              told after every deleted participation
     */
    public void deleteAllByExercise(Exercise exercise, boolean recalculateCompetencyProgress, DeletionProgressListener progressListener) {
        var participationsToDelete = studentParticipationRepository.findByExerciseId(exercise.getId());
        log.info("Request to delete all {} participations of exercise with id : {}", participationsToDelete.size(), exercise.getId());

        int deleted = 0;
        for (StudentParticipation participation : participationsToDelete) {
            delete(participation.getId());
            progressListener.itemsProcessed(++deleted, participationsToDelete.size());
        }

        if (recalculateCompetencyProgress) {
            competencyProgressApi.ifPresent(api -> api.updateProgressByLearningObjectAsync(exercise));
        }
    }

    /**
     * Delete all participations belonging to the given team
     *
     * @param teamId the id of the team
     */
    public void deleteAllByTeamId(Long teamId) {
        log.info("Request to delete all participations of Team with id : {}", teamId);

        List<StudentParticipation> participationsToDelete = studentParticipationRepository.findByTeamId(teamId);
        for (StudentParticipation participation : participationsToDelete) {
            delete(participation.getId());
        }
    }

    /**
     * Delete the participation by participationId.
     *
     * @param participationId the participationId of the entity
     */
    public void delete(long participationId) {
        deleteParticipation(studentParticipationRepository.findByIdElseThrow(participationId));
    }

    private void deleteParticipation(StudentParticipation participation) {
        long participationId = participation.getId();
        log.info("Request to delete Participation : {}", participation);

        if (participation instanceof ProgrammingExerciseStudentParticipation programmingExerciseParticipation) {
            var repositoryUri = programmingExerciseParticipation.getVcsRepositoryUri();
            String buildPlanId = programmingExerciseParticipation.getBuildPlanId();

            if (buildPlanId != null) {
                var exercise = programmingExerciseParticipation.getProgrammingExercise();
                if (exercise == null) {
                    throw new IllegalStateException("Cannot delete the build plan for participation " + participationId + " without a programming exercise");
                }
                continuousIntegrationService.orElseThrow().deleteBuildPlan(exercise.getProjectKey(), buildPlanId);
            }
            if (programmingExerciseParticipation.getRepositoryUri() != null) {
                try {
                    versionControlService.orElseThrow().deleteRepository(repositoryUri);
                }
                catch (Exception ex) {
                    // Keep the deletion best-effort (the participation must still be deleted), but log the full exception:
                    // a failed repository deletion strands a broken repository on disk that needs to be diagnosed.
                    log.error("Could not delete repository {} of participation {}", repositoryUri, participationId, ex);
                }
            }
            // delete local repository cache
            gitService.deleteLocalRepository(repositoryUri);

            studentGitTokenService.deleteByParticipationId(participationId);
        }

        // If local CI is active, remove all queued jobs for participation
        localCISharedBuildJobQueueService.ifPresent(service -> service.cancelAllJobsForParticipation(participationId));

        deleteResultsAndSubmissionsOfParticipation(participationId);
        studentParticipationRepository.deleteParticipation(participationId);
    }

    /**
     * Remove all results and submissions of the given participation. Will do nothing if invoked with a participation without results/submissions.
     *
     * @param participationId the id of the participation to delete results/submissions from.
     */
    public void deleteResultsAndSubmissionsOfParticipation(Long participationId) {
        log.debug("Request to delete all results and submissions of participation with id : {}", participationId);
        var participation = participationRepository.findByIdWithSubmissionsResults(participationId)
                .orElseThrow(() -> new EntityNotFoundException("Participation", participationId));

        Set<Submission> submissions = participation.getSubmissions();
        // Delete all results for this participation.
        // submission.getResults() can contain null entries, so filter those out to avoid an NPE below.
        Set<Result> resultsToBeDeleted = submissions.stream().flatMap(submission -> submission.getResults().stream()).filter(Objects::nonNull).collect(Collectors.toSet());
        resultService.deleteResultsOfParticipation(resultsToBeDeleted);
        for (var submission : submissions) {
            if (submission instanceof ProgrammingSubmission programmingSubmission) {
                deleteProgrammingSubmission(programmingSubmission, resultsToBeDeleted);
            }
            else {
                submissionDeletionService.delete(submission);
            }
        }
    }

    private void deleteProgrammingSubmission(ProgrammingSubmission submission, Set<Result> deletedResults) {
        // Clearing the build logs saves the submission. Do not merge the deleted results back into it.
        submission.setResults(Set.of());
        buildLogEntryService.deleteBuildLogEntriesForProgrammingSubmission(submission);
        try {
            submissionRepository.deleteById(submission.getId());
        }
        catch (DataIntegrityViolationException failure) {
            // A build that was already running can commit a result after the participation was read. Retry once
            // only if the same submission now has new automatic results. Other integrity failures must propagate.
            var current = submissionRepository.findWithEagerResultsAndAssessorById(submission.getId()).orElseThrow(() -> failure);
            var results = current.getResults();
            if (!(current instanceof ProgrammingSubmission refreshed) || !current.getParticipation().getId().equals(submission.getParticipation().getId()) || results.isEmpty()
                    || results.stream().anyMatch(result -> result == null || !result.isAutomatic() || deletedResults.contains(result))) {
                throw failure;
            }
            resultService.deleteResultsOfParticipation(results);
            refreshed.setResults(Set.of());
            buildLogEntryService.deleteBuildLogEntriesForProgrammingSubmission(refreshed);
            submissionRepository.deleteById(refreshed.getId());
        }
    }

    /**
     * Deletes the build plan on the continuous integration server and sets the initialization state of the participation to inactive.
     * This means the participation can be resumed in the future
     *
     * @param participation that will be set to inactive
     */
    public void cleanupBuildPlan(ProgrammingExerciseStudentParticipation participation) {
        // ignore participations without build plan id
        if (participation.getBuildPlanId() != null) {
            final var projectKey = ((ProgrammingExercise) participation.getExercise()).getProjectKey();
            continuousIntegrationService.orElseThrow().deleteBuildPlan(projectKey, participation.getBuildPlanId());

            // If a graded participation gets cleaned up after the due date set the state back to finished. Otherwise, the participation is initialized
            var dueDate = ExerciseDateService.getDueDate(participation);
            if (!participation.isPracticeMode() && dueDate.isPresent() && ZonedDateTime.now().isAfter(dueDate.get())) {
                participation.setInitializationState(InitializationState.FINISHED);
            }
            else {
                participation.setInitializationState(InitializationState.INACTIVE);
            }
            participation.setBuildPlanId(null);
            programmingExerciseStudentParticipationRepository.saveAndFlush(participation);
        }
    }

    /**
     * NOTICE: be careful with this method because it deletes the students code on the version control server Deletes the repository on the version control server and sets the
     * initialization state of the participation to finished. This means the participation cannot be resumed in the future and would need to be restarted
     *
     * @param participation to be stopped
     */
    public void cleanupRepository(ProgrammingExerciseStudentParticipation participation) {
        // ignore participations without repository URI
        if (participation.getRepositoryUri() != null) {
            versionControlService.orElseThrow().deleteRepository(participation.getVcsRepositoryUri());
            gitService.deleteLocalRepository(participation.getVcsRepositoryUri());
            participation.setRepositoryUri((String) null);
            participation.setInitializationState(InitializationState.FINISHED);
            programmingExerciseStudentParticipationRepository.saveAndFlush(participation);
        }
    }

    /** Group all participations for the reset, including test runs, in a single read. */
    Map<Long, List<Long>> findExamParticipationIdsByExercise(List<Long> exerciseIds) {
        return studentParticipationRepository.findIdsForExamReset(exerciseIds).stream().collect(
                Collectors.groupingBy(ExerciseAttemptIdDTO::exerciseId, Collectors.mapping(ExerciseAttemptIdDTO::participationId, Collectors.toCollection(ArrayList::new))));
    }

    /**
     * Preparation can create attempts while slow repository or build-plan cleanup runs. Recheck all
     * exercises together before replacing the old student exams.
     *
     * @param exercises exercises of the exam being regenerated
     */
    public void deleteLateExamParticipations(List<Exercise> exercises) {
        if (exercises.isEmpty()) {
            return;
        }
        var lateAttempts = findExamParticipationIdsByExercise(exercises.stream().map(Exercise::getId).toList());
        for (var exercise : exercises) {
            var ids = lateAttempts.get(exercise.getId());
            if (ids != null) {
                deleteExamParticipations(exercise, ids);
            }
        }
    }

    /** Delete one exercise's participations through the normal cleanup of repositories, build plans and assessment data. */
    void deleteExamParticipations(Exercise exercise, List<Long> participationIds) {
        deleteExamParticipationsById(participationIds);
        competencyProgressApi.ifPresent(api -> api.updateProgressByLearningObjectAsync(exercise));
    }

    /**
     * Most regenerated exam participations still have just their initial submissions. Delete those in
     * bounded batches, retaining the full cleanup for any participation with dependent data.
     *
     * @param ids participation IDs of the exam attempts being removed
     */
    public void deleteExamParticipationsById(List<Long> ids) {
        final int batchSize = 250;
        for (int offset = 0; offset < ids.size(); offset += batchSize) {
            var batch = ids.subList(offset, Math.min(offset + batchSize, ids.size()));
            var simple = studentParticipationRepository.findSimpleExamParticipationIds(batch);
            if (!simple.isEmpty()) {
                localCISharedBuildJobQueueService.ifPresent(service -> simple.forEach(service::cancelAllJobsForParticipation));
                if (studentParticipationRepository.deleteSimpleExamParticipations(simple) != simple.size()) {
                    // A queued version or assessment may have committed between selection and deletion.
                    studentParticipationRepository.findAllById(simple).forEach(this::deleteParticipation);
                }
            }
            // A test run using this exercise may have been removed since the batch lookup.
            batch.stream().filter(id -> !simple.contains(id)).forEach(id -> studentParticipationRepository.findById(id).ifPresent(this::deleteParticipation));
        }
    }
}

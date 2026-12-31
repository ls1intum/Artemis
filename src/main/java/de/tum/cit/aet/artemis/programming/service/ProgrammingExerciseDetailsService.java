package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.assessment.repository.FinishedResultRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseDetailsDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseExportDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseRelationsDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseResponseDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseStudentParticipationDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingResultRowDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionRowDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionWithResultsDTO;
import de.tum.cit.aet.artemis.programming.dto.ResultResponseDTO;
import de.tum.cit.aet.artemis.programming.repository.AuxiliaryRepositoryRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository.DetailedExercise;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository;
import de.tum.cit.aet.artemis.programming.repository.SubmissionPolicyRepository;

/**
 * Assembles the responses that show a single programming exercise. The exercise is selected with its course or exam and both participations by one query, and every
 * collection by one more query. No entity of the exercise is loaded.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class ProgrammingExerciseDetailsService {

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final AuxiliaryRepositoryRepository auxiliaryRepositoryRepository;

    private final ProgrammingExerciseBuildConfigRepository buildConfigRepository;

    private final SubmissionPolicyRepository submissionPolicyRepository;

    private final TeamAssignmentConfigRepository teamAssignmentConfigRepository;

    private final PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    private final ChannelRepository channelRepository;

    private final GradingCriterionRepository gradingCriterionRepository;

    private final ProgrammingSubmissionRepository programmingSubmissionRepository;

    private final FinishedResultRepository finishedResultRepository;

    private final ExerciseService exerciseService;

    private final ProgrammingExerciseTaskService programmingExerciseTaskService;

    private final ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService;

    public ProgrammingExerciseDetailsService(ProgrammingExerciseRepository programmingExerciseRepository, AuxiliaryRepositoryRepository auxiliaryRepositoryRepository,
            ProgrammingExerciseBuildConfigRepository buildConfigRepository, SubmissionPolicyRepository submissionPolicyRepository,
            TeamAssignmentConfigRepository teamAssignmentConfigRepository, PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository,
            ChannelRepository channelRepository, GradingCriterionRepository gradingCriterionRepository, ProgrammingSubmissionRepository programmingSubmissionRepository,
            FinishedResultRepository finishedResultRepository, ExerciseService exerciseService, ProgrammingExerciseTaskService programmingExerciseTaskService,
            ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService) {
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.auxiliaryRepositoryRepository = auxiliaryRepositoryRepository;
        this.buildConfigRepository = buildConfigRepository;
        this.submissionPolicyRepository = submissionPolicyRepository;
        this.teamAssignmentConfigRepository = teamAssignmentConfigRepository;
        this.plagiarismDetectionConfigRepository = plagiarismDetectionConfigRepository;
        this.channelRepository = channelRepository;
        this.gradingCriterionRepository = gradingCriterionRepository;
        this.programmingSubmissionRepository = programmingSubmissionRepository;
        this.finishedResultRepository = finishedResultRepository;
        this.exerciseService = exerciseService;
        this.programmingExerciseTaskService = programmingExerciseTaskService;
        this.programmingFeedbackSynthesizerService = programmingFeedbackSynthesizerService;
    }

    /**
     * Loads everything the pages show on which the exercise is managed.
     *
     * @param exerciseId                    the id of the exercise
     * @param forExam                       whether an exam exercise is requested, otherwise a course exercise
     * @param withPlagiarismDetectionConfig whether the response reports the plagiarism detection configuration
     * @return the exercise with its settings, categories, competencies, grading criteria, repositories and participations
     * @throws AccessForbiddenException if the exercise belongs to an exam but a course exercise is requested, or the other way round
     */
    public ProgrammingExerciseResponseDTO loadForManagement(long exerciseId, boolean forExam, boolean withPlagiarismDetectionConfig) {
        DetailedExercise detailedExercise = findElseThrow(exerciseId);
        ProgrammingExerciseDetailsDTO exercise = detailedExercise.exercise();
        if (forExam != exercise.examExercise()) {
            throw new AccessForbiddenException("The exercise does not belong to the requested course or exam context");
        }
        var settings = new ExerciseSettingsDTO(teamAssignmentConfigRepository.loadFor(exerciseId, exercise.mode()),
                withPlagiarismDetectionConfig ? plagiarismDetectionConfigRepository.loadFor(exerciseId) : null,
                forExam ? null : channelRepository.findChannelNameByExerciseId(exerciseId));
        var gradingCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exerciseId);
        var relations = new ProgrammingExerciseRelationsDTO(programmingExerciseRepository.findCategoriesByExerciseId(exerciseId), GradingCriterionDTO.ofAll(gradingCriteria),
                programmingExerciseRepository.findCompetencyLinksByExerciseId(exerciseId), auxiliaryRepositoryRepository.findDetailsByExerciseId(exerciseId),
                detailedExercise.templateParticipation(null), detailedExercise.solutionParticipation(null), null);
        return ProgrammingExerciseResponseDTO.ofForManagement(withTestNames(exercise), relations, buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(exerciseId),
                submissionPolicyRepository.findByProgrammingExerciseId(exerciseId), settings, exerciseService.isGradingInstructionFeedbackUsed(gradingCriteria));
    }

    /**
     * Loads the exercise with the latest submission of the template and the solution participation, their latest results and all feedback of these results.
     *
     * @param exerciseId            the id of the exercise
     * @param studentParticipations the student participations to report
     * @return the exercise with its participations and auxiliary repositories
     */
    public ProgrammingExerciseResponseDTO loadWithLatestResults(long exerciseId, List<ProgrammingExerciseStudentParticipationDTO> studentParticipations) {
        DetailedExercise detailedExercise = findWithParticipationsElseThrow(exerciseId);
        ProgrammingExerciseDetailsDTO exercise = detailedExercise.exercise().withoutVariantGroup();
        var latestSubmissions = programmingSubmissionRepository.findLatestRowsByParticipationIds(detailedExercise.participationIds()).stream()
                .collect(Collectors.toMap(ProgrammingSubmissionRowDTO::participationId, submission -> submission));
        var relations = new ProgrammingExerciseRelationsDTO(null, null, null, auxiliaryRepositoryRepository.findDetailsByExerciseId(exerciseId),
                detailedExercise.templateParticipation(withLatestResult(latestSubmissions.get(detailedExercise.participations().templateId()), exercise, false)),
                detailedExercise.solutionParticipation(withLatestResult(latestSubmissions.get(detailedExercise.participations().solutionId()), exercise, true)),
                studentParticipations);
        return ProgrammingExerciseResponseDTO.of(withTestNames(exercise), relations, buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(exerciseId));
    }

    private List<ProgrammingSubmissionWithResultsDTO> withLatestResult(@Nullable ProgrammingSubmissionRowDTO submission, ProgrammingExerciseDetailsDTO exercise,
            boolean isSolutionParticipation) {
        if (submission == null) {
            return List.of();
        }
        List<ResultResponseDTO> results = finishedResultRepository.findLatestResultWithFeedbacksForSubmission(submission.id()).stream().map(result -> ResultResponseDTO
                .ofNested(result, programmingFeedbackSynthesizerService.loadFeedbackItems(result, exercise.id(), exercise.maxPoints(), isSolutionParticipation))).toList();
        return List.of(submission.toDto(results));
    }

    /**
     * Loads the exercise with all submissions of the template and the solution participation.
     *
     * @param exerciseId            the id of the exercise
     * @param withSubmissionResults whether the submissions contain their results, without the feedback
     * @param withGradingCriteria   whether the response contains the grading criteria
     * @return the exercise with its participations and auxiliary repositories
     */
    public ProgrammingExerciseResponseDTO loadWithSubmissions(long exerciseId, boolean withSubmissionResults, boolean withGradingCriteria) {
        DetailedExercise detailedExercise = findWithParticipationsElseThrow(exerciseId);
        var participationIds = detailedExercise.participationIds();
        Map<Long, List<ResultResponseDTO>> results = withSubmissionResults ? programmingSubmissionRepository.findResultRowsByParticipationIds(participationIds).stream()
                .collect(Collectors.groupingBy(ProgrammingResultRowDTO::submissionId, Collectors.mapping(row -> row.toDto(null), Collectors.toUnmodifiableList()))) : null;
        Map<Long, List<ProgrammingSubmissionWithResultsDTO>> submissions = programmingSubmissionRepository.findRowsByParticipationIds(participationIds).stream()
                .collect(Collectors.groupingBy(ProgrammingSubmissionRowDTO::participationId,
                        Collectors.mapping(row -> row.toDto(results == null ? null : results.getOrDefault(row.id(), List.of())), Collectors.toUnmodifiableList())));
        var relations = new ProgrammingExerciseRelationsDTO(null,
                withGradingCriteria ? GradingCriterionDTO.ofAll(gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exerciseId)) : null, null,
                auxiliaryRepositoryRepository.findDetailsByExerciseId(exerciseId),
                detailedExercise.templateParticipation(submissions.getOrDefault(detailedExercise.participations().templateId(), List.of())),
                detailedExercise.solutionParticipation(submissions.getOrDefault(detailedExercise.participations().solutionId(), List.of())), null);
        return ProgrammingExerciseResponseDTO.of(withTestNames(detailedExercise.exercise().withoutVariantGroup()), relations,
                buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(exerciseId));
    }

    /**
     * Loads the exercise with its auxiliary repositories. The problem statement contains the stored test ids.
     *
     * @param exerciseId the id of the exercise
     * @return the exercise with its auxiliary repositories
     */
    public ProgrammingExerciseResponseDTO loadWithAuxiliaryRepositories(long exerciseId) {
        ProgrammingExerciseDetailsDTO exercise = findElseThrow(exerciseId).exercise().withoutVariantGroup();
        var relations = new ProgrammingExerciseRelationsDTO(null, null, null, auxiliaryRepositoryRepository.findDetailsByExerciseId(exerciseId), null, null, null);
        return ProgrammingExerciseResponseDTO.of(exercise, relations, buildConfigRepository.getProgrammingExerciseBuildConfigElseThrow(exerciseId));
    }

    /**
     * Loads what the export of an exercise reads. The auxiliary repositories and the test names are added by the export itself.
     *
     * @param exerciseId     the id of the exercise
     * @param withCategories whether the exported details contain the categories
     * @return the exercise with its grading criteria
     */
    public ProgrammingExerciseExportDTO loadForExport(long exerciseId, boolean withCategories) {
        ProgrammingExerciseDetailsDTO exercise = findElseThrow(exerciseId).exercise().withoutVariantGroup();
        var relations = new ProgrammingExerciseRelationsDTO(withCategories ? programmingExerciseRepository.findCategoriesByExerciseId(exerciseId) : null,
                GradingCriterionDTO.ofAll(gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exerciseId)), null, null, null, null, null);
        return new ProgrammingExerciseExportDTO(exercise, relations, exercise.courseShortName());
    }

    private ProgrammingExerciseDetailsDTO withTestNames(ProgrammingExerciseDetailsDTO exercise) {
        return exercise.withProblemStatement(programmingExerciseTaskService.replaceTestIdsWithNames(exercise.problemStatement(), exercise.id()));
    }

    private DetailedExercise findElseThrow(long exerciseId) {
        return programmingExerciseRepository.findDetailsById(exerciseId).orElseThrow(() -> new EntityNotFoundException("ProgrammingExercise", String.valueOf(exerciseId)));
    }

    private DetailedExercise findWithParticipationsElseThrow(long exerciseId) {
        DetailedExercise exercise = findElseThrow(exerciseId);
        if (exercise.participations().templateId() == null) {
            throw new EntityNotFoundException("TemplateProgrammingExerciseParticipation");
        }
        if (exercise.participations().solutionId() == null) {
            throw new EntityNotFoundException("SolutionProgrammingExerciseParticipation");
        }
        return exercise;
    }
}

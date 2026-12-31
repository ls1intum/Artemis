package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.assessment.service.ResultService.ResultFeedback;
import de.tum.cit.aet.artemis.assessment.service.ResultService.VisibleFeedback;
import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationVisibilityDTO;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationAuthorizationCheckService;
import de.tum.cit.aet.artemis.programming.domain.BuildConfigAdvancedSettings;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseDetailsDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseRelationsDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseResponseDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseStudentParticipationDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingResultRowDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionWithResultsDTO;
import de.tum.cit.aet.artemis.programming.dto.ResultResponseDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository.DetailedParticipation;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository;

/**
 * Loads the participation of a student in a programming exercise with its results, as the current user may see them.
 */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class ProgrammingParticipationResultsService {

    private final ProgrammingExerciseStudentParticipationRepository studentParticipationRepository;

    private final ProgrammingSubmissionRepository programmingSubmissionRepository;

    private final TeamRepository teamRepository;

    private final UserRepository userRepository;

    private final AuthorizationCheckService authCheckService;

    private final ParticipationAuthorizationCheckService participationAuthCheckService;

    private final ExerciseDateService exerciseDateService;

    private final ResultService resultService;

    private final ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService;

    public ProgrammingParticipationResultsService(ProgrammingExerciseStudentParticipationRepository studentParticipationRepository,
            ProgrammingSubmissionRepository programmingSubmissionRepository, TeamRepository teamRepository, UserRepository userRepository,
            AuthorizationCheckService authCheckService, ParticipationAuthorizationCheckService participationAuthCheckService, ExerciseDateService exerciseDateService,
            ResultService resultService, ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService) {
        this.studentParticipationRepository = studentParticipationRepository;
        this.programmingSubmissionRepository = programmingSubmissionRepository;
        this.teamRepository = teamRepository;
        this.userRepository = userRepository;
        this.authCheckService = authCheckService;
        this.participationAuthCheckService = participationAuthCheckService;
        this.exerciseDateService = exerciseDateService;
        this.resultService = resultService;
        this.programmingFeedbackSynthesizerService = programmingFeedbackSynthesizerService;
    }

    /**
     * A participation that the current user may access.
     *
     * @param details         the participation with its exercise
     * @param visibility      the values that decide which results and which feedback a student may see
     * @param teamMembers     the members of the team, empty if a single student participates
     * @param viewer          the current user with the course roles
     * @param ownedByViewer   whether the current user is the student or a member of the team
     * @param teachesExercise whether the current user is at least a teaching assistant in the course
     */
    private record AccessibleParticipation(DetailedParticipation details, ParticipationVisibilityDTO visibility, List<UserNameDTO> teamMembers, User viewer, boolean ownedByViewer,
            boolean teachesExercise) {
    }

    /**
     * Loads a participation with its latest submission and the latest visible official and Athena results.
     *
     * @param participationId the id of the participation
     * @return the participation as the current user may see it
     * @throws EntityNotFoundException  if the participation does not exist
     * @throws AccessForbiddenException if the current user may not access the participation, or not yet
     */
    public ProgrammingExerciseStudentParticipationDTO loadWithLatestResults(long participationId) {
        DetailedParticipation details = studentParticipationRepository.findDetailsById(participationId)
                .orElseThrow(() -> new EntityNotFoundException("ProgrammingExerciseStudentParticipation", String.valueOf(participationId)));
        AccessibleParticipation participation = checkAccessElseThrow(details);
        boolean hideResults = participationAuthCheckService.shouldHideExamExerciseResults(participation.visibility());

        var submission = details.latestSubmission();
        List<ProgrammingResultRowDTO> results = submission == null || hideResults ? List.of()
                : studentParticipationRepository.findLatestOfficialAndAthenaResultsBySubmissionId(submission.id(), ZonedDateTime.now());
        VisibleFeedback visibleFeedback = loadVisibleFeedback(participation, results);
        List<ProgrammingSubmissionWithResultsDTO> submissions = submission == null ? List.of() : List.of(submission.toDto(mapResults(results, visibleFeedback)));

        // the editor tells the student why a push is not built, which needs the build time window of the exercise
        var buildTimeWindow = Optional.ofNullable(details.buildSettings().advancedSettings()).map(BuildConfigAdvancedSettings::buildTimeWindow).orElse(null);
        return toResponse(participation, ProgrammingExerciseResponseDTO.ofForStudent(details.exercise().withoutVariantGroup(), buildTimeWindow), submissions);
    }

    /**
     * Loads a participation with its submissions and all visible results. A submission that has only results which students may not see yet is left out.
     *
     * @param participationId the id of the participation
     * @return the participation as the current user may see it
     * @throws EntityNotFoundException  if the participation does not exist or all of its submissions are left out
     * @throws AccessForbiddenException if the current user may not access the participation, or not yet
     */
    public ProgrammingExerciseStudentParticipationDTO loadWithAllResults(long participationId) {
        DetailedParticipation details = studentParticipationRepository.findDetailsById(participationId)
                .orElseThrow(() -> new EntityNotFoundException("Participation", participationId));
        ZonedDateTime assessmentDueDate = details.exercise().assessmentDueDate();
        boolean assessmentsReleased = assessmentDueDate == null || assessmentDueDate.isBefore(ZonedDateTime.now());
        Map<Long, List<ProgrammingResultRowDTO>> allResults = programmingSubmissionRepository.findResultRowsByParticipationIds(List.of(participationId)).stream()
                .collect(Collectors.groupingBy(ProgrammingResultRowDTO::submissionId));
        Map<Long, List<ProgrammingResultRowDTO>> releasedResults = allResults.values().stream().flatMap(List::stream).filter(result -> isReleased(result, assessmentsReleased))
                .collect(Collectors.groupingBy(ProgrammingResultRowDTO::submissionId));
        var allSubmissions = programmingSubmissionRepository.findRowsByParticipationIds(List.of(participationId));
        var submissions = allSubmissions.stream().filter(submission -> !allResults.containsKey(submission.id()) || releasedResults.containsKey(submission.id())).toList();
        if (submissions.isEmpty() && !allSubmissions.isEmpty()) {
            throw new EntityNotFoundException("Participation", participationId);
        }

        AccessibleParticipation participation = checkAccessElseThrow(details);
        boolean hideResults = participationAuthCheckService.shouldHideExamExerciseResults(participation.visibility());
        // the result of a build that is still running holds only part of its feedback, so it is left out like on the other student endpoints
        List<ProgrammingResultRowDTO> results = hideResults ? List.of()
                : submissions.stream().flatMap(submission -> releasedResults.getOrDefault(submission.id(), List.of()).stream()).filter(result -> !result.buildInProgress())
                        .toList();
        VisibleFeedback visibleFeedback = loadVisibleFeedback(participation, results);
        List<ProgrammingSubmissionWithResultsDTO> submissionDTOs = submissions.stream()
                .map(submission -> submission.toDto(mapResults(results.stream().filter(result -> result.submissionId() == submission.id()).toList(), visibleFeedback))).toList();
        return toResponse(participation, ProgrammingExerciseResponseDTO.of(details.exercise().withoutVariantGroup(), ProgrammingExerciseRelationsDTO.NONE, null), submissionDTOs);
    }

    /**
     * Automatic results are always released, assessments once they are completed and the assessment due date has passed.
     */
    private static boolean isReleased(ProgrammingResultRowDTO result, boolean assessmentsReleased) {
        return result.assessmentType() == AssessmentType.AUTOMATIC || result.assessmentType() == AssessmentType.AUTOMATIC_ATHENA
                || (result.completionDate() != null && assessmentsReleased);
    }

    /**
     * Checks that the current user owns the participation or teaches the course. A student has no access before the exercise or the exam starts.
     */
    private AccessibleParticipation checkAccessElseThrow(DetailedParticipation details) {
        User viewer = userRepository.getUserWithCourseRolesAndAuthorities();
        ProgrammingExerciseDetailsDTO exercise = details.exercise();
        var participation = details.participation().access();
        List<UserNameDTO> teamMembers = participation.teamId() == null ? List.of()
                : teamRepository.findMembersByTeamIds(List.of(participation.teamId())).stream()
                        .map(member -> UserNameDTO.of(member.userId(), member.login(), member.firstName(), member.lastName())).toList();
        boolean ownedByViewer = participation.studentLogin() != null ? participation.studentLogin().equals(viewer.getLogin())
                : teamMembers.stream().anyMatch(member -> member.login().equals(viewer.getLogin()));
        boolean teachesExercise = authCheckService.isAtLeastTeachingAssistantInCourse(exercise.courseId(), viewer);
        if (!ownedByViewer && !teachesExercise) {
            throw new AccessForbiddenException("participation", participation.participationId());
        }
        ZonedDateTime startDate = exercise.participationStartDate();
        if (startDate != null && startDate.isAfter(ZonedDateTime.now()) && authCheckService.isOnlyStudentInCourse(exercise.courseId(), viewer)) {
            throw new AccessForbiddenException("Participation not yet started");
        }
        return new AccessibleParticipation(details, exercise.visibilityOf(participation), teamMembers, viewer, ownedByViewer, teachesExercise);
    }

    private VisibleFeedback loadVisibleFeedback(AccessibleParticipation participation, List<ProgrammingResultRowDTO> results) {
        ProgrammingExerciseDetailsDTO exercise = participation.details().exercise();
        Map<Long, List<FeedbackItemDTO>> feedback = programmingFeedbackSynthesizerService.loadFeedbackItemsOfStudents(results.stream().map(ProgrammingResultRowDTO::id).toList(),
                exercise.id(), exercise.maxPoints());
        return resultService.filterFeedback(participation.visibility(), participation.teachesExercise(), participation.ownedByViewer(),
                results.stream().map(result -> new ResultFeedback(result.id(), result.assessmentType(), feedback.get(result.id()))).toList());
    }

    private static List<ResultResponseDTO> mapResults(List<ProgrammingResultRowDTO> results, VisibleFeedback visibleFeedback) {
        return results.stream().map(result -> {
            var visibleResult = visibleFeedback.hidesTests() ? result.withTestCounts(visibleFeedback.testCaseCount(result.id()), visibleFeedback.passedTestCaseCount(result.id()))
                    : result;
            return visibleResult.toDto(visibleFeedback.feedbackByResultId().get(result.id()));
        }).toList();
    }

    private ProgrammingExerciseStudentParticipationDTO toResponse(AccessibleParticipation participation, ProgrammingExerciseResponseDTO exercise,
            List<ProgrammingSubmissionWithResultsDTO> submissions) {
        var response = participation.details().participation().toDto(participation.teamMembers(), exercise, submissions);
        if (!participation.teachesExercise()) {
            response = response.withoutStaffContentOfExercise();
        }
        return canSeeParticipantInformation(participation) ? response : response.withoutParticipantInformation();
    }

    /**
     * The same decision as {@link ParticipationAuthorizationCheckService#canSeeParticipantInformation}, for the viewer that is already loaded.
     */
    private boolean canSeeParticipantInformation(AccessibleParticipation participation) {
        ProgrammingExerciseDetailsDTO exercise = participation.details().exercise();
        return participation.ownedByViewer() || authCheckService.isAtLeastInstructorInCourse(exercise.courseId(), participation.viewer())
                || !exerciseDateService.isAssessmentAnonymizationActive(exercise.examExercise(), exercise.assessmentType(), exercise.dueDate());
    }
}

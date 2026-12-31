package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.dto.StoredFeedbackDTO;
import de.tum.cit.aet.artemis.assessment.repository.AssessmentNoteRepository;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.dto.AssessmentViewDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ResultWithFeedbackDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionResultRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithFeedbackDTO;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;

/** Reads submissions with their results and feedback for the editors of students and staff, without loading entities. */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class SubmissionViewService {

    private final StudentParticipationRepository studentParticipationRepository;

    private final SubmissionRepository submissionRepository;

    private final TeamRepository teamRepository;

    private final FeedbackRepository feedbackRepository;

    private final AssessmentNoteRepository assessmentNoteRepository;

    private final AuthorizationCheckService authCheckService;

    public SubmissionViewService(StudentParticipationRepository studentParticipationRepository, SubmissionRepository submissionRepository, TeamRepository teamRepository,
            FeedbackRepository feedbackRepository, AssessmentNoteRepository assessmentNoteRepository, AuthorizationCheckService authCheckService) {
        this.studentParticipationRepository = studentParticipationRepository;
        this.submissionRepository = submissionRepository;
        this.teamRepository = teamRepository;
        this.feedbackRepository = feedbackRepository;
        this.assessmentNoteRepository = assessmentNoteRepository;
        this.authCheckService = authCheckService;
    }

    /**
     * Reads a participation for one of the editors. In the staff view, the current user has to be at least a teaching assistant. In the owner view, the caller has to check
     * the ownership.
     *
     * @param participationId the id of the participation
     * @param staffView       whether the endpoint selects the staff audience
     * @return the participation with its exercise and team members
     */
    public ParticipationContextDTO findContextElseThrow(long participationId, boolean staffView) {
        var context = withTeamMembers(
                studentParticipationRepository.findContextById(participationId).orElseThrow(() -> new EntityNotFoundException("StudentParticipation", participationId)));
        if (staffView) {
            checkRoleElseThrow(context, Role.TEACHING_ASSISTANT);
        }
        return context;
    }

    /**
     * Reads a result for its owner or for instructors. Owner reads require current course access, ownership and a published, finished result. Instructor reads have the same
     * result eligibility, with an exception for test runs.
     *
     * @param submissionId   the id of the submission
     * @param resultId       the id of a result of the submission, or null for the latest one
     * @param instructorView whether the endpoint selects the instructor audience
     * @return the result as the audience may see it
     */
    public AssessmentViewDTO findAssessmentElseThrow(long submissionId, @Nullable Long resultId, boolean instructorView) {
        SubmissionRowDTO submission = submissionRepository.findRowById(submissionId).orElse(null);
        if (submission == null) {
            if (submissionRepository.existsById(submissionId)) {
                // the submission belongs to an example or to the template or solution of an exercise
                throw new AccessForbiddenException();
            }
            throw new EntityNotFoundException("Submission", submissionId);
        }
        var context = withTeamMembers(studentParticipationRepository.findContextBySubmissionId(submissionId).orElseThrow(AccessForbiddenException::new));
        checkRoleElseThrow(context, instructorView ? Role.INSTRUCTOR : Role.STUDENT);
        if (!instructorView && !context.isOwnedBy(SecurityUtils.getCurrentUserLogin().orElseThrow())) {
            throw new AccessForbiddenException();
        }

        List<SubmissionResultRowDTO> results = submissionRepository.findResultRowsBySubmissionIds(List.of(submissionId));
        if (resultId != null) {
            results = results.stream().filter(result -> resultId == result.id()).toList();
        }
        if (results.isEmpty()) {
            throw resultId != null ? new EntityNotFoundException("Result", resultId) : new EntityNotFoundException("Result with submission", submissionId);
        }
        SubmissionResultRowDTO row = results.getLast();
        if (!authCheckService.isUserAllowedToGetResult(context, row.isAssessed(), instructorView)) {
            throw new AccessForbiddenException();
        }

        ResultWithFeedbackDTO result = withFeedback(List.of(row)).getFirst();
        if (!instructorView) {
            return new AssessmentViewDTO(context, submission, result.withoutSensitiveInformation());
        }
        var note = assessmentNoteRepository.findRowsByResultId(row.id()).stream().findFirst().orElse(null);
        return new AssessmentViewDTO(context, submission, new ResultWithFeedbackDTO(result.result(), result.feedbacks(), note));
    }

    /**
     * Adds the results and their stored feedback to submissions.
     *
     * @param submissions the submissions
     * @return the submissions in the same order, their results ordered by id
     */
    public List<SubmissionWithFeedbackDTO> withResults(List<SubmissionRowDTO> submissions) {
        if (submissions.isEmpty()) {
            return List.of();
        }
        var results = withFeedback(submissionRepository.findResultRowsBySubmissionIds(submissions.stream().map(SubmissionRowDTO::id).toList()));
        Map<Long, List<ResultWithFeedbackDTO>> resultsBySubmission = results.stream().collect(Collectors.groupingBy(result -> result.result().submissionId()));
        return submissions.stream().map(submission -> new SubmissionWithFeedbackDTO(submission, resultsBySubmission.getOrDefault(submission.id(), List.of()))).toList();
    }

    private List<ResultWithFeedbackDTO> withFeedback(List<SubmissionResultRowDTO> results) {
        if (results.isEmpty()) {
            return List.of();
        }
        Map<Long, List<FeedbackItemDTO>> feedbackByResult = feedbackRepository.findStoredByResultIds(results.stream().map(SubmissionResultRowDTO::id).toList()).stream()
                .collect(Collectors.groupingBy(StoredFeedbackDTO::resultId, Collectors.mapping(StoredFeedbackDTO::item, Collectors.toCollection(ArrayList::new))));
        return results.stream().map(result -> new ResultWithFeedbackDTO(result, feedbackByResult.getOrDefault(result.id(), List.of()), null)).toList();
    }

    private ParticipationContextDTO withTeamMembers(ParticipationContextDTO context) {
        Long teamId = context.participation().teamId();
        if (teamId == null) {
            return context;
        }
        return context.withTeamMembers(teamRepository.findMembersByTeamIds(List.of(teamId)).stream()
                .map(member -> UserNameDTO.of(member.userId(), member.login(), member.firstName(), member.lastName())).toList());
    }

    private void checkRoleElseThrow(ParticipationContextDTO context, Role role) {
        if (!authCheckService.isAtLeastRoleInExercise(role, context.exercise().id())) {
            throw new AccessForbiddenException("Course", context.exercise().course().id());
        }
    }
}

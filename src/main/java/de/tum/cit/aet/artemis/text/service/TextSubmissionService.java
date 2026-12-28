package de.tum.cit.aet.artemis.text.service;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.ManualResultCreationRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.FeedbackService;
import de.tum.cit.aet.artemis.athena.api.AthenaApi;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationSubmitTargetDTO;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.exercise.service.SavedSubmission;
import de.tum.cit.aet.artemis.exercise.service.SubmissionService;
import de.tum.cit.aet.artemis.exercise.service.SubmissionVersionService;
import de.tum.cit.aet.artemis.exercise.service.team.TeamAssessmentService;
import de.tum.cit.aet.artemis.text.config.TextEnabled;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.repository.TextSubmissionRepository;

@Conditional(TextEnabled.class)
@Lazy
@Service
public class TextSubmissionService extends SubmissionService {

    private static final Logger log = LoggerFactory.getLogger(TextSubmissionService.class);

    private final TextSubmissionRepository textSubmissionRepository;

    private final SubmissionVersionService submissionVersionService;

    private final ExerciseDateService exerciseDateService;

    public TextSubmissionService(TextSubmissionRepository textSubmissionRepository, SubmissionRepository submissionRepository,
            StudentParticipationRepository studentParticipationRepository, ParticipationService participationService, ResultRepository resultRepository,
            UserRepository userRepository, AuthorizationCheckService authCheckService, SubmissionVersionService submissionVersionService, FeedbackRepository feedbackRepository,
            ExerciseDateService exerciseDateService, ParticipationRepository participationRepository, ComplaintRepository complaintRepository, FeedbackService feedbackService,
            Optional<AthenaApi> athenaApi, ManualResultCreationRepository manualResultCreationRepository, TeamAssessmentService teamAssessmentService) {
        super(submissionRepository, userRepository, authCheckService, resultRepository, studentParticipationRepository, participationService, feedbackRepository,
                exerciseDateService, participationRepository, complaintRepository, feedbackService, athenaApi, manualResultCreationRepository, teamAssessmentService);
        this.textSubmissionRepository = textSubmissionRepository;
        this.submissionVersionService = submissionVersionService;
        this.exerciseDateService = exerciseDateService;
    }

    /**
     * Handles text submissions sent from the client and saves them in the database.
     *
     * @param textSubmission            the text submission that should be saved
     * @param exercise                  the corresponding text exercise
     * @param user                      the user who initiated the save/submission
     * @param participationFromExamGate the participation the exam submission gate already resolved, or null when the
     *                                      caller has none and it has to be looked up here
     * @return the saved text submission
     */
    public SavedSubmission<TextSubmission, StudentParticipationDTO> handleTextSubmission(TextSubmission textSubmission, TextExercise exercise, User user,
            @Nullable StudentParticipationSubmitTargetDTO participationFromExamGate) {
        // Don't allow submissions after the due date (except if the exercise was started after the due date)
        // Reuse the participation the exam submission gate already resolved, when the caller passed one. It only does
        // so for a single, non test run participation of an exam exercise, which is exactly the case where this lookup
        // would return the same row. Every other caller passes null and the participation is resolved here.
        // A projection, rebuilt with the exercise and the user this method already has: nothing here reads the
        // participation's submissions, and loading the entity for them pulled the whole eager exercise chain along.
        final var target = participationFromExamGate != null ? participationFromExamGate
                : participationService.findSubmitTargetByExerciseAndStudent(exercise, user).orElseThrow(
                        () -> new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY, "No participation found for " + user.getLogin() + " in exercise " + exercise.getId()));
        if (textSubmission.getId() != null && !textSubmissionRepository.existsByIdAndParticipationId(textSubmission.getId(), target.id())) {
            throw new AccessForbiddenException();
        }
        final var dueDate = ExerciseDateService.getDueDate(exercise, target);
        // Important: for exam exercises, we should NOT check the exercise due date, we only check if for course exercises
        if (dueDate.isPresent() && exerciseDateService.isAfterDueDate(exercise, target, user) && target.initializationDate().isBefore(dueDate.get())) {
            throw new AccessForbiddenException();
        }

        // NOTE: from now on we always set submitted to true to prevent problems here! Except for late submissions of course exercises to prevent issues in auto-save
        if (exercise.isExamExercise() || exerciseDateService.isBeforeDueDate(exercise, target, user) || target.testRun()) {
            textSubmission.setSubmitted(true);
        }

        // Once a result exists, the assessed submission must stay unchanged. Clients do not necessarily receive unreleased
        // results, so this decision must use persisted state rather than the submitted entity.
        if (textSubmission.getId() != null && resultRepository.existsBySubmissionId(textSubmission.getId())) {
            log.debug("Creating a new submission because the existing submission has a result for user: {}", user.getLogin());
            textSubmission.setId(null);
        }

        textSubmission = save(textSubmission, target, exercise, user);
        // Mapped here rather than read back off the submission: its participation is only a foreign key, and reading it
        // would load the entity this whole path exists to avoid.
        return new SavedSubmission<>(textSubmission,
                StudentParticipationDTO.of(target.afterSubmission(), exercise, participationService.findSubmitParticipant(exercise, user, target), true));
    }

    /**
     * Saves the given submission. Is used for creating and updating text submissions.
     *
     * @param textSubmission the submission that should be saved
     * @param participation  the participation the submission belongs to
     * @param textExercise   the exercise the submission belongs to
     * @param user           the user who initiated the save
     * @return the textSubmission entity that was saved to the database
     */
    private TextSubmission save(TextSubmission textSubmission, StudentParticipationSubmitTargetDTO target, TextExercise textExercise, User user) {
        // update submission properties
        textSubmission.setSubmissionDate(ZonedDateTime.now());
        textSubmission.setType(SubmissionType.MANUAL);
        // the foreign key is all the save needs from the participation, and the id gives it that without a load
        textSubmission.setParticipation(StudentParticipation.idOnlyReference(target.id()));

        // remove result from submission (in the unlikely case it is passed here), so that students cannot inject a result
        textSubmission.setResults(new HashSet<>());
        if (textSubmission.getId() != null) {
            // Autosave of an existing submission: only the client-editable fields changed, and the row is already there.
            // Saving the detached entity would merge it, which reads the submission and its whole eager association graph
            // back before writing it.
            int updatedRows = textSubmissionRepository.updateExistingSubmission(textSubmission.getId(), target.id(), textSubmission.getText(), textSubmission.getLanguage(),
                    textSubmission.isSubmitted(), textSubmission.getSubmissionDate(), textSubmission.getType());
            if (updatedRows == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Submission changed during save. Please try again.");
            }
        }
        else {
            textSubmission = textSubmissionRepository.save(textSubmission);
        }

        if (target.initializationState() != InitializationState.FINISHED) {
            // Only this one column changes and the row exists, so it is an update by id rather than a save of an entity.
            studentParticipationRepository.updateInitializationState(target.id(), InitializationState.FINISHED);
        }

        // versioning of submission
        try {
            // a practice participation of a team exercise is individual, so it has no team to version for
            if (textExercise.isTeamMode() && !target.testRun()) {
                submissionVersionService.saveVersionForTeam(textSubmission, user);
            }
            else if (textExercise.isExamExercise()) {
                submissionVersionService.saveVersionForIndividualAsync(textSubmission, user);
            }
        }
        catch (Exception ex) {
            log.error("Text submission version could not be saved", ex);
        }

        return textSubmission;
    }

    /**
     * Given an exercise id, find a random text submission for that exercise which still doesn't have any manual result. No manual result means that no user has started an
     * assessment for the corresponding submission yet.
     *
     * @param textExercise        the exercise for which we want to retrieve a submission without manual result
     * @param athenaConfig        the Athena settings of the course the exercise belongs to
     * @param skipAssessmentQueue skip using the assessment queue and do NOT optimize the assessment order (default: false)
     * @param examMode            flag to determine if test runs should be removed. This should be set to true for exam exercises
     * @param correctionRound     - the correction round we want our submission to have results for
     * @return a textSubmission without any manual result or an empty Optional if no submission without manual result could be found
     */
    public Optional<TextSubmission> getRandomTextSubmissionEligibleForNewAssessment(TextExercise textExercise, CourseAthenaConfigDTO athenaConfig, boolean skipAssessmentQueue,
            boolean examMode, int correctionRound) {
        return super.getRandomAssessableSubmission(textExercise, athenaConfig, skipAssessmentQueue, examMode, correctionRound,
                textSubmissionRepository::findWithEagerParticipationExerciseResultAssessorById);
    }

    /**
     * Lock a given text submission that still needs to be assessed to prevent other tutors from receiving and assessing it.
     *
     * @param textSubmissionId id of the textSubmission to be locked
     * @param correctionRound  get submission with results in the correction round
     * @return the locked textSubmission
     */
    public TextSubmission lockTextSubmissionToBeAssessed(long textSubmissionId, int correctionRound) {
        // Resuming an assessment must retain its private note as well as its feedback. Assessment preparation loads the text blocks separately.
        final var textSubmission = textSubmissionRepository.findByIdWithParticipationExerciseResultAssessorAssessmentNoteElseThrow(textSubmissionId);
        lockTextSubmissionToBeAssessed(textSubmission, correctionRound);
        return textSubmission;
    }

    /**
     * Opens the result for a submission already loaded by the caller. Another assessor's draft opens read-only. A draft that can be claimed is checked again under the
     * submission lock.
     *
     * @param textSubmission  the submission to lock
     * @param correctionRound the round to lock
     */
    public void lockTextSubmissionToBeAssessed(TextSubmission textSubmission, int correctionRound) {
        var existingResult = textSubmission.getResultForCorrectionRound(correctionRound);
        if (existingResult != null) {
            teamAssessmentService.checkCanAssessElseThrow(textSubmission, existingResult.getAssessmentType() == null);
            var exercise = textSubmission.getParticipation().getExercise();
            User requester = userRepository.getUserWithAuthorities();
            User assessor = existingResult.getAssessor();
            if (existingResult.getCompletionDate() == null && assessor != null && !assessor.getId().equals(requester.getId())) {
                return;
            }
            boolean mayOpenOtherDrafts = authCheckService.isAtLeastInstructorForExercise(exercise, requester);
            var claimedResult = manualResultCreationRepository.claimExistingManualResult(textSubmission.getId(), existingResult.getId(), requester, mayOpenOtherDrafts,
                    exercise.isTeamMode());
            textSubmission.getResults().remove(existingResult);
            if (claimedResult.isPresent()) {
                textSubmission.addResult(claimedResult.get());
                return;
            }
        }
        lockSubmission(textSubmission, correctionRound);
    }

    public TextSubmission findOneWithEagerResultFeedbackAndTextBlocks(Long submissionId) {
        return textSubmissionRepository.findWithEagerResultsAndFeedbackAndTextBlocksById(submissionId).orElseThrow();
    }
}

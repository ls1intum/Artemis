package de.tum.cit.aet.artemis.exercise.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.service.GradingScaleService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.service.messaging.InstanceMessageSendService;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationDueDateUpdateDTO;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationUpdateDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.localvc.service.RepositoryReopenService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for updating participations.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.EXERCISE_PARTICIPATIONS_STAFF)
@RestController
@RequestMapping("api/exercise/")
public class ParticipationUpdateResource {

    private static final Logger log = LoggerFactory.getLogger(ParticipationUpdateResource.class);

    private static final String ENTITY_NAME = "participation";

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final ParticipationService participationService;

    private final AuthorizationCheckService authCheckService;

    private final ExerciseDateService exerciseDateService;

    private final InstanceMessageSendService instanceMessageSendService;

    private final RepositoryReopenService repositoryReopenService;

    private final GradingScaleService gradingScaleService;

    private final ExerciseRepository exerciseRepository;

    private final UserRepository userRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    public ParticipationUpdateResource(ParticipationService participationService, ExerciseRepository exerciseRepository, AuthorizationCheckService authCheckService,
            UserRepository userRepository, StudentParticipationRepository studentParticipationRepository, ExerciseDateService exerciseDateService,
            InstanceMessageSendService instanceMessageSendService, GradingScaleService gradingScaleService, RepositoryReopenService repositoryReopenService) {
        this.participationService = participationService;
        this.exerciseRepository = exerciseRepository;
        this.authCheckService = authCheckService;
        this.userRepository = userRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.exerciseDateService = exerciseDateService;
        this.instanceMessageSendService = instanceMessageSendService;
        this.gradingScaleService = gradingScaleService;
        this.repositoryReopenService = repositoryReopenService;
    }

    /**
     * PUT /participations : Updates an existing participation's presentation score.
     *
     * @param exerciseId the id of the exercise, the participation belongs to
     * @param dto        the DTO containing the participation update information
     * @return the ResponseEntity with status 200 (OK) and with body the updated participation, or with status 400 (Bad Request) if the participation is not valid, or with status
     *         500 (Internal Server Error) if the participation couldn't be updated
     */
    @Operation(summary = "Set the presentation score of a participation", description = "Removes the score if the request contains none or the exercise has no presentation score.")
    @ApiResponse(responseCode = "200", description = "The updated participation without its participant")
    @ApiResponse(responseCode = "400", description = "A required field is missing, the participation is a practice participation, the score is not between 0 and 100, or the participant already gave the maximum number of presentations.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least a tutor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The participation does not exist.", content = @Content)
    @ApiResponse(responseCode = "409", description = "The participation or the request belongs to another exercise.", content = @Content)
    @PutMapping("exercises/{exerciseId}/participations")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<StudentParticipationDTO> updateParticipation(@PathVariable long exerciseId, @Valid @RequestBody ParticipationUpdateDTO dto) {
        log.debug("REST request to update Participation : {}", dto);
        if (dto.exerciseId() != exerciseId) {
            throw new ConflictException("The exercise of the participation does not match the exercise id in the URL", ENTITY_NAME, "noidmatch");
        }

        // Load the existing participation from database to avoid orphan removal issues with detached entities
        StudentParticipation existingParticipation = studentParticipationRepository.findByIdElseThrow(dto.id());
        var user = userRepository.getUserWithAuthorities();
        authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.TEACHING_ASSISTANT, existingParticipation.getExercise(), user);
        if (existingParticipation.getExercise().getId() != exerciseId) {
            throw new ConflictException("The participation does not belong to the specified exercise", ENTITY_NAME, "noidmatch");
        }

        Course course = existingParticipation.getExercise().getCourseViaExerciseGroupOrCourseMemberElseThrow();
        boolean hideParticipant = !authCheckService.isAtLeastInstructorInCourse(course, user) && !authCheckService.isOwnerOfParticipation(existingParticipation)
                && exerciseDateService.isAssessmentAnonymizationActive(existingParticipation.getExercise());
        String participantLabel = hideParticipant ? existingParticipation.getId().toString() : existingParticipation.getParticipant().getName();
        Double newPresentationScore = dto.presentationScore();

        if (newPresentationScore != null && existingParticipation.getExercise().getPresentationScoreEnabled()) {
            Optional<GradingScale> gradingScale = gradingScaleService.findGradingScaleByCourseId(course.getId());

            // Presentation Score is only valid for non practice participations
            if (existingParticipation.isPracticeMode()) {
                throw new BadRequestAlertException("Presentation score is not allowed for practice participations", ENTITY_NAME, "presentationScoreInvalid");
            }

            // Validity of presentationScore for basic presentations
            if (course.getPresentationScore() != null && course.getPresentationScore() > 0) {
                if (newPresentationScore >= 1.) {
                    newPresentationScore = 1.;
                }
                else {
                    newPresentationScore = null;
                }
            }
            // Validity of presentationScore for graded presentations
            if (gradingScale.isPresent() && gradingScale.get().getPresentationsNumber() != null) {
                if (newPresentationScore != null && (newPresentationScore > 100. || newPresentationScore < 0.)) {
                    throw new BadRequestAlertException("The presentation grade must be between 0 and 100", ENTITY_NAME, "presentationGradeInvalid");
                }

                long presentationCountForParticipant = studentParticipationRepository.countPresentationScoresForParticipant(course.getId(),
                        existingParticipation.getParticipant().getId(), existingParticipation.getId());
                if (presentationCountForParticipant >= gradingScale.get().getPresentationsNumber()) {
                    throw new BadRequestAlertException("Participant already gave the maximum number of presentations", ENTITY_NAME,
                            "invalid.presentations.maxNumberOfPresentationsExceeded",
                            Map.of("name", participantLabel, "presentationsNumber", gradingScale.get().getPresentationsNumber()));
                }
            }
        }
        // Validity of presentationScore for no presentations
        else {
            newPresentationScore = null;
        }

        // Log if presentation score was removed or reduced
        if (existingParticipation.getPresentationScore() != null && newPresentationScore == null || course.getPresentationScore() != null
                && existingParticipation.getPresentationScore() != null && newPresentationScore != null && existingParticipation.getPresentationScore() > newPresentationScore) {
            log.info("{} removed the presentation score of {} for exercise with participationId {}", user.getLogin(), existingParticipation.getParticipantIdentifier(),
                    existingParticipation.getExercise().getId());
        }

        // Apply the update to the managed entity
        existingParticipation.setPresentationScore(newPresentationScore);

        StudentParticipation updatedParticipation = studentParticipationRepository.saveAndFlush(existingParticipation);
        var response = StudentParticipationDTO.ofAfterUpdate(updatedParticipation);
        return ResponseEntity.ok().headers(HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, participantLabel))
                .body(hideParticipant ? response.withoutParticipantInformation() : response);
    }

    /**
     * PUT /participations/update-individual-due-date : Updates the individual due dates for the given already existing participations.
     * <p>
     * If the exercise is a programming exercise, also triggers a scheduling
     * update for the participations where the individual due date has changed.
     *
     * @param exerciseId        of the exercise the participations belong to.
     * @param dueDateUpdateDTOs the DTOs containing participation IDs and new due dates.
     * @return all participations where the individual due date actually changed.
     */
    @Operation(summary = "Set the individual due dates of participations")
    @ApiResponse(responseCode = "200", description = "Only the participations whose due date changed")
    @ApiResponse(responseCode = "400", description = "A required field is missing, a participation is sent for another exercise, or the exercise is an exam or quiz exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an instructor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    @PutMapping("exercises/{exerciseId}/participations/update-individual-due-date")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<List<StudentParticipationDTO>> updateParticipationDueDates(@PathVariable long exerciseId,
            @Valid @RequestBody List<@Valid ParticipationDueDateUpdateDTO> dueDateUpdateDTOs) {
        final boolean anyInvalidExerciseId = dueDateUpdateDTOs.stream().anyMatch(dto -> dto.exerciseId() != exerciseId);
        if (anyInvalidExerciseId) {
            throw new BadRequestAlertException("The participation needs to be connected to the specified exercise", ENTITY_NAME, "exerciseidmismatch");
        }

        final Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);

        if (exercise.isExamExercise()) {
            throw new BadRequestAlertException("Cannot set individual due dates for exam exercises", ENTITY_NAME, "examexercise");
        }
        if (exercise instanceof QuizExercise) {
            throw new BadRequestAlertException("Cannot set individual due dates for quiz exercises", ENTITY_NAME, "quizexercise");
        }

        final List<StudentParticipation> changedParticipations = participationService.updateIndividualDueDatesFromDTOs(exercise, dueDateUpdateDTOs);
        final List<StudentParticipation> updatedParticipations = studentParticipationRepository.saveAllAndFlush(changedParticipations);

        if (!updatedParticipations.isEmpty() && exercise instanceof ProgrammingExercise programmingExercise) {
            repositoryReopenService.reopenAfterDateChange(programmingExercise.getId(), updatedParticipations.stream().map(StudentParticipation::getId).collect(Collectors.toSet()));
            log.info("Updating scheduling for exercise {} (id {}) due to changed individual due dates.", exercise.getTitle(), exercise.getId());
            instanceMessageSendService.sendProgrammingExerciseSchedule(programmingExercise.getId());
            List<StudentParticipation> participationsBeforeDueDate = updatedParticipations.stream().filter(exerciseDateService::isBeforeDueDate).toList();
            List<StudentParticipation> participationsAfterDueDate = updatedParticipations.stream().filter(exerciseDateService::isAfterDueDate).toList();

            if (exercise.isTeamMode()) {
                participationService.initializeTeamParticipations(participationsBeforeDueDate);
                participationService.initializeTeamParticipations(participationsAfterDueDate);
            }
        }

        return ResponseEntity.ok().body(updatedParticipations.stream().map(StudentParticipationDTO::ofAfterUpdate).toList());
    }

}

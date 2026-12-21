package de.tum.cit.aet.artemis.iris.web;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastStudentInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.service.solutionstudy.IrisSolutionStudyService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * The Iris solution study of an exercise: an instructor adds an exercise they create or import, and ends the study with an export of its data.
 */
@Conditional(IrisEnabled.class)
@Lazy
@FeatureUsage(UserFeature.IRIS_SETTINGS)
@RestController
@RequestMapping("api/iris/")
public class IrisSolutionStudyResource {

    private static final String ENTITY_NAME = "irisSolutionStudy";

    private final IrisSolutionStudyService irisSolutionStudyService;

    private final ExerciseRepository exerciseRepository;

    public IrisSolutionStudyResource(IrisSolutionStudyService irisSolutionStudyService, ExerciseRepository exerciseRepository) {
        this.irisSolutionStudyService = irisSolutionStudyService;
        this.exerciseRepository = exerciseRepository;
    }

    /**
     * Whether an exercise is part of the solution study, so that the student waits for a tutor to start it.
     *
     * @param exerciseId the exercise
     * @return whether the exercise is a study exercise
     */
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("exercises/{exerciseId}/solution-study")
    @EnforceAtLeastStudentInExercise
    public ResponseEntity<Boolean> isStudyExercise(@PathVariable long exerciseId) {
        return ResponseEntity.ok(irisSolutionStudyService.isStudyExercise(exerciseId));
    }

    /**
     * Adds an exercise the instructor just created or imported to the solution study. Only an individual programming or text exercise of a course can take
     * part, since the groups and the start are per student.
     *
     * @param exerciseId the exercise
     * @return 200 (OK), or 400 (Bad Request) for an exercise that cannot take part
     */
    @PutMapping("exercises/{exerciseId}/solution-study")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<Void> addExercise(@PathVariable long exerciseId) {
        var exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (!exercise.isCourseExercise() || exercise.isTeamMode() || chatModeOf(exercise) == null) {
            throw new BadRequestAlertException("Only an individual programming or text exercise of a course can be part of the solution study.", ENTITY_NAME,
                    "notASolutionStudyExercise");
        }
        irisSolutionStudyService.addExercise(exerciseId);
        return ResponseEntity.ok().build();
    }

    /**
     * Exports the solution study of an exercise for the evaluation, before the instructor ends it.
     *
     * @param exerciseId the study exercise
     * @return a ZIP file with the groups and the Iris chats of the exercise since each student's start
     */
    @UsageInteraction(FeatureInteraction.ACTION)
    @GetMapping("exercises/{exerciseId}/solution-study/export")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<byte[]> export(@PathVariable long exerciseId) {
        var exercise = findStudyExerciseElseThrow(exerciseId);
        var headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment().filename("iris-solution-study-" + exerciseId + ".zip").build());
        return ResponseEntity.ok().headers(headers).contentType(MediaType.APPLICATION_OCTET_STREAM).body(irisSolutionStudyService.export(exerciseId, chatModeOf(exercise)));
    }

    /**
     * Ends the solution study of an exercise and removes its groups; the exercise is an ordinary exercise afterwards.
     *
     * @param exerciseId the study exercise
     * @return 204 (No Content)
     */
    @DeleteMapping("exercises/{exerciseId}/solution-study")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<Void> end(@PathVariable long exerciseId) {
        findStudyExerciseElseThrow(exerciseId);
        irisSolutionStudyService.end(exerciseId);
        return ResponseEntity.noContent().build();
    }

    private Exercise findStudyExerciseElseThrow(long exerciseId) {
        var exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (!irisSolutionStudyService.isStudyExercise(exerciseId)) {
            throw new BadRequestAlertException("The exercise is not part of the solution study.", ENTITY_NAME, "notAStudyExercise");
        }
        return exercise;
    }

    private static IrisChatMode chatModeOf(Exercise exercise) {
        return switch (exercise) {
            case ProgrammingExercise ignored -> IrisChatMode.PROGRAMMING_EXERCISE_CHAT;
            case TextExercise ignored -> IrisChatMode.TEXT_EXERCISE_CHAT;
            default -> null;
        };
    }
}

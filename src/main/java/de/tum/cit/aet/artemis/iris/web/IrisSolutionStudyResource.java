package de.tum.cit.aet.artemis.iris.web;

import java.time.Instant;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.service.solutionstudy.IrisSolutionStudyService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.SolutionStudyStatus;

/**
 * The Iris solution study of an exercise: an instructor adds an exercise they create or import, ends the study, exports its data and deletes it.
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
     * Whether the exercise still has study data: the groups stay after the end until an instructor deletes them.
     *
     * @param exerciseId the exercise
     * @return true if group assignments exist
     */
    @GetMapping("exercises/{exerciseId}/solution-study")
    @EnforceAtLeastInstructorInExercise
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    public ResponseEntity<Boolean> hasData(@PathVariable long exerciseId) {
        return ResponseEntity.ok(irisSolutionStudyService.hasData(exerciseId));
    }

    /**
     * Ends the solution study of an exercise: Iris tutors as usual and every student can start the exercise. The groups stay for the export.
     *
     * @param exerciseId the study exercise
     * @return 204 (No Content)
     */
    @PostMapping("exercises/{exerciseId}/solution-study/end")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<Void> end(@PathVariable long exerciseId) {
        var exercise = programmingExerciseElseThrow(exerciseId);
        if (exercise.getSolutionStudyStatus() != SolutionStudyStatus.ACTIVE) {
            throw new BadRequestAlertException("The exercise is not part of the solution study.", ENTITY_NAME, "notAStudyExercise");
        }
        irisSolutionStudyService.end(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId(), exerciseId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Exports the groups and the Iris chats about the exercise from each student's start through the cutoff. It changes nothing and can be repeated.
     *
     * @param exerciseId the study exercise
     * @param until      inclusive end of the chat export
     * @return a ZIP file with the groups and the Iris chats of the exercise since each student's start
     */
    @PostMapping("exercises/{exerciseId}/solution-study/export")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<byte[]> export(@PathVariable long exerciseId, @RequestParam Instant until) {
        var exercise = programmingExerciseElseThrow(exerciseId);
        if (!irisSolutionStudyService.hasData(exerciseId)) {
            throw new BadRequestAlertException("The exercise has no study data.", ENTITY_NAME, "noStudyData");
        }
        var headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment().filename("iris-solution-study-" + exerciseId + ".zip").build());
        return ResponseEntity.ok().headers(headers).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(irisSolutionStudyService.export(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId(), exerciseId, until));
    }

    /**
     * Deletes the group assignments of an ended study. The Iris chats stay.
     *
     * @param exerciseId the exercise
     * @return 204 (No Content)
     */
    @DeleteMapping("exercises/{exerciseId}/solution-study")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<Void> deleteData(@PathVariable long exerciseId) {
        if (programmingExerciseElseThrow(exerciseId).getSolutionStudyStatus() == SolutionStudyStatus.ACTIVE) {
            throw new BadRequestAlertException("End the study before deleting its data.", ENTITY_NAME, "studyStillRunning");
        }
        irisSolutionStudyService.deleteData(exerciseId);
        return ResponseEntity.noContent().build();
    }

    private ProgrammingExercise programmingExerciseElseThrow(long exerciseId) {
        if (!(exerciseRepository.findByIdElseThrow(exerciseId) instanceof ProgrammingExercise programming)) {
            throw new BadRequestAlertException("The exercise is not part of the solution study.", ENTITY_NAME, "notAStudyExercise");
        }
        return programming;
    }
}

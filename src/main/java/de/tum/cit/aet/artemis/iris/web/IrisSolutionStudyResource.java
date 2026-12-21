package de.tum.cit.aet.artemis.iris.web;

import java.time.Instant;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.service.solutionstudy.IrisSolutionStudyService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.SolutionStudyStatus;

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
     * Exports the solution study of an exercise for the evaluation, before the instructor ends it.
     *
     * @param exerciseId the study exercise
     * @param until      inclusive end of the chat export
     * @return a ZIP file with the groups and the Iris chats of the exercise since each student's start
     */
    @PostMapping("exercises/{exerciseId}/solution-study/export")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<byte[]> export(@PathVariable long exerciseId, @RequestParam Instant until) {
        var exercise = findStudyExerciseElseThrow(exerciseId);
        var headers = new HttpHeaders();
        headers.setContentDisposition(ContentDisposition.attachment().filename("iris-solution-study-" + exerciseId + ".zip").build());
        return ResponseEntity.ok().headers(headers).contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(irisSolutionStudyService.export(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId(), exerciseId, until));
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
        if (findStudyExerciseElseThrow(exerciseId).getSolutionStudyStatus() != SolutionStudyStatus.EXPORTED) {
            throw new BadRequestAlertException("Export the study before ending it.", ENTITY_NAME, "studyExportRequired");
        }
        irisSolutionStudyService.end(exerciseId);
        return ResponseEntity.noContent().build();
    }

    private ProgrammingExercise findStudyExerciseElseThrow(long exerciseId) {
        var exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (!(exercise instanceof ProgrammingExercise programming) || programming.getSolutionStudyStatus() == null) {
            throw new BadRequestAlertException("The exercise is not part of the solution study.", ENTITY_NAME, "notAStudyExercise");
        }
        return programming;
    }
}

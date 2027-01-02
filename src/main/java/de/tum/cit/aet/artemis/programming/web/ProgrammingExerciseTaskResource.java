package de.tum.cit.aet.artemis.programming.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTask;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseTaskDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseTaskService;

/**
 * REST controller for managing {@link ProgrammingExerciseTask}.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.PROGRAMMING_AUTHORING)
@RestController
@RequestMapping("api/programming/")
public class ProgrammingExerciseTaskResource {

    private static final Logger log = LoggerFactory.getLogger(ProgrammingExerciseTaskResource.class);

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final ProgrammingExerciseTaskService programmingExerciseTaskService;

    public ProgrammingExerciseTaskResource(ProgrammingExerciseTaskService programmingExerciseTaskService, ProgrammingExerciseRepository programmingExerciseRepository) {
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.programmingExerciseTaskService = programmingExerciseTaskService;
    }

    /**
     * GET programming-exercises/:exerciseId/tasks
     * Get all tasks with test cases and solution entries for a programming exercise.
     * <p>
     * Excludes inactive test cases from the returned tasks. A task that has only inactive test cases is returned without test cases.
     *
     * @param exerciseId of the exercise
     * @return the {@link ResponseEntity} with status {@code 200}.
     */
    @GetMapping("programming-exercises/{exerciseId}/tasks")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<Set<ProgrammingExerciseTaskDTO>> getTasks(@PathVariable Long exerciseId) {
        log.debug("REST request to retrieve ProgrammingExerciseTasks for ProgrammingExercise with id : {}", exerciseId);
        // Reload the exercise from the database as we can't trust data from the client
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);

        return ResponseEntity.ok(
                programmingExerciseTaskService.getTasksWithTestCases(exerciseId).stream().map(ProgrammingExerciseTaskDTO::withoutInactiveTestCases).collect(Collectors.toSet()));
    }

    /**
     * GET programming-exercises/:exerciseId/tasks-with-unassigned
     * Get all tasks with test cases and solution entries for a programming exercise
     * including test cases not manually assigned to any tasks in an 'Not assigned to task' task
     *
     * @param exerciseId of the exercise
     * @return the {@link ResponseEntity} with status {@code 200}.
     */
    @GetMapping("programming-exercises/{exerciseId}/tasks-with-unassigned-test-cases")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<List<ProgrammingExerciseTaskDTO>> getTasksWithUnassignedTask(@PathVariable Long exerciseId) {
        log.debug("REST request to retrieve ProgrammingExerciseTasks for ProgrammingExercise with id : {}", exerciseId);
        // Reload the exercise from the database as we can't trust data from the client
        ProgrammingExercise exercise = programmingExerciseRepository.findByIdElseThrow(exerciseId);

        return ResponseEntity.ok(programmingExerciseTaskService.getTasksWithUnassignedTestCases(exerciseId));
    }
}

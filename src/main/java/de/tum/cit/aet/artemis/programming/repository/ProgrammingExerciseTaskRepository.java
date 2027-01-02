package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTask;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseTestCaseResponseDTO;

/**
 * Spring Data repository for the ProgrammingExerciseTask entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ProgrammingExerciseTaskRepository extends ArtemisJpaRepository<ProgrammingExerciseTask, Long> {

    /** One test case together with the task it is assigned to. */
    record TestCaseOfTask(long taskId, String taskName, ProgrammingExerciseTestCaseResponseDTO testCase) {
    }

    /**
     * Reads the test cases of all tasks of a programming exercise. Tasks without test cases are not part of the result.
     *
     * @param exerciseId the id of the exercise
     * @return one row for each test case of a task
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseTaskRepository$TestCaseOfTask(task.id, task.taskName,
                new de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseTestCaseResponseDTO(testCase.id, testCase.testName, testCase.weight,
                    COALESCE(testCase.bonusMultiplier, 1.0), COALESCE(testCase.bonusPoints, 0.0), testCase.active, testCase.visibility, testCase.type))
            FROM ProgrammingExerciseTask task
                JOIN task.testCases testCase
            WHERE task.exercise.id = :exerciseId
                AND testCase.exercise.id = :exerciseId
            """)
    List<TestCaseOfTask> findTestCasesOfTasksByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Gets all tasks with its test cases for a programming exercise
     *
     * @param exerciseId of the exercise
     * @return All tasks with solution entries and associated test cases
     */
    @Query("""
            SELECT t
            FROM ProgrammingExerciseTask t
                LEFT JOIN FETCH t.testCases tc
            WHERE t.exercise.id = :exerciseId
            """)
    Set<ProgrammingExerciseTask> findByExerciseIdWithTestCases(@Param("exerciseId") Long exerciseId);

    /**
     * Deletes all tasks of a programming exercise. Hibernate removes their links to the test cases first.
     *
     * @param exerciseId the id of the exercise
     */
    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM ProgrammingExerciseTask task
            WHERE task.exercise.id = :exerciseId
            """)
    void deleteAllByExerciseId(@Param("exerciseId") long exerciseId);
}

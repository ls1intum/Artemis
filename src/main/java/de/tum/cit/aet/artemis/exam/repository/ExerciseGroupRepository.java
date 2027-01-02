package de.tum.cit.aet.artemis.exam.repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.dto.ExerciseGroupListRowDTO;
import de.tum.cit.aet.artemis.exam.dto.ExerciseOfGroupDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDeletionInfoDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeCountDTO;

/**
 * Spring Data JPA repository for the ExerciseGroup entity.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Repository
public interface ExerciseGroupRepository extends ArtemisJpaRepository<ExerciseGroup, Long> {

    @EntityGraph(type = LOAD, attributePaths = { "exercises" })
    Optional<ExerciseGroup> findWithExercisesById(Long exerciseGroupId);

    /**
     * Reads the exercise groups of an exam, in their stored order.
     *
     * @param examId the exam whose exercise groups are returned
     * @return the exercise groups without their exercises
     */
    @Query("""
            SELECT eg.id, eg.title, eg.isMandatory
            FROM ExerciseGroup eg
            WHERE eg.exam.id = :examId
            ORDER BY eg.sortOrder, eg.id
            """)
    List<ExerciseGroupListRowDTO> findListRowsByExamId(@Param("examId") long examId);

    /**
     * Reads the values of the exercises of an exam that the exam management shows.
     *
     * @param examId the exam whose exercises are returned
     * @return the exercises, ordered by id
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exam.dto.ExerciseOfGroupDTO(e.exerciseGroup.id, e.id, TYPE(e), e.title, e.maxPoints, e.bonusPoints, e.includedInOverallScore,
                e.assessmentType, e.mode, e.shortName, programming.projectKey, programming.allowOfflineIde, programming.allowOnlineEditor, programming.allowOnlineIde,
                modeling.diagramType, fileUpload.filePattern)
            FROM Exercise e
                LEFT JOIN ProgrammingExercise programming ON programming.id = e.id
                LEFT JOIN ModelingExercise modeling ON modeling.id = e.id
                LEFT JOIN FileUploadExercise fileUpload ON fileUpload.id = e.id
            WHERE e.exerciseGroup.exam.id = :examId
            ORDER BY e.id
            """)
    List<ExerciseOfGroupDTO> findExercisesOfGroupsByExamId(@Param("examId") long examId);

    /**
     * Count the exercise groups of an exam.
     *
     * @param examId the id of the exam
     * @return the number of exercise groups
     */
    long countByExamId(long examId);

    /**
     * Returns a mapping from exercise type to count for the exercises of an exam.
     *
     * @param examId the id of the exam
     * @return a list of mappings from exercise type to count
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeCountDTO(TYPE(e), COUNT(e))
            FROM Exercise e
            WHERE e.exerciseGroup.exam.id = :examId
                AND TYPE(e) IN (ModelingExercise, TextExercise, ProgrammingExercise, QuizExercise, FileUploadExercise)
            GROUP BY TYPE(e)
            """)
    List<ExerciseTypeCountDTO> countExercisesByExamIdGroupedByType(@Param("examId") long examId);

    /**
     * Returns a mapping from exercise type to count for the exercises of an exercise group.
     *
     * @param exerciseGroupId the id of the exercise group
     * @return a list of mappings from exercise type to count
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTypeCountDTO(TYPE(e), COUNT(e))
            FROM Exercise e
            WHERE e.exerciseGroup.id = :exerciseGroupId
                AND TYPE(e) IN (ModelingExercise, TextExercise, ProgrammingExercise, QuizExercise, FileUploadExercise)
            GROUP BY TYPE(e)
            """)
    List<ExerciseTypeCountDTO> countExercisesByExerciseGroupIdGroupedByType(@Param("exerciseGroupId") long exerciseGroupId);

    /**
     * Fetches minimal exercise information needed for the progress of deleting an exam, in the order the exercises are deleted.
     *
     * @param examId the id of the exam
     * @return the id, title and type of every exercise of the exam
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseDeletionInfoDTO(
                e.id,
                e.title,
                CASE TYPE(e)
                    WHEN de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.PROGRAMMING
                    WHEN de.tum.cit.aet.artemis.text.domain.TextExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.TEXT
                    WHEN de.tum.cit.aet.artemis.modeling.domain.ModelingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.MODELING
                    WHEN de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.FILE_UPLOAD
                    WHEN de.tum.cit.aet.artemis.quiz.domain.QuizExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ
                END
            )
            FROM Exercise e
            WHERE e.exerciseGroup.exam.id = :examId
            ORDER BY e.id
            """)
    List<ExerciseDeletionInfoDTO> findExerciseDeletionInfoByExamId(@Param("examId") long examId);

    /**
     * Fetches minimal exercise information needed for the progress of deleting an exercise group, in the order the exercises are deleted.
     *
     * @param exerciseGroupId the id of the exercise group
     * @return the id, title and type of every exercise of the group
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseDeletionInfoDTO(
                e.id,
                e.title,
                CASE TYPE(e)
                    WHEN de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.PROGRAMMING
                    WHEN de.tum.cit.aet.artemis.text.domain.TextExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.TEXT
                    WHEN de.tum.cit.aet.artemis.modeling.domain.ModelingExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.MODELING
                    WHEN de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.FILE_UPLOAD
                    WHEN de.tum.cit.aet.artemis.quiz.domain.QuizExercise THEN de.tum.cit.aet.artemis.exercise.domain.ExerciseType.QUIZ
                END
            )
            FROM Exercise e
            WHERE e.exerciseGroup.id = :exerciseGroupId
            ORDER BY e.id
            """)
    List<ExerciseDeletionInfoDTO> findExerciseDeletionInfoByExerciseGroupId(@Param("exerciseGroupId") long exerciseGroupId);

    /**
     * Get one exerciseGroup by id with all exercises.
     *
     * @param exerciseGroupId the id of the entity
     * @return the exercise group with all exercise
     */
    @NonNull
    default ExerciseGroup findByIdWithExercisesElseThrow(long exerciseGroupId) {
        return getValueElseThrow(findWithExercisesById(exerciseGroupId), exerciseGroupId);
    }

    // Spring Data only allows void, int/Integer or long/Long here; moveToExerciseGroupIfNoStudentExams wraps the count.
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE Exercise e
            SET e.exerciseGroup = (
                    SELECT eg
                    FROM ExerciseGroup eg
                    WHERE eg.id = :exerciseGroupId
                )
            WHERE e.id = :exerciseId
                AND NOT EXISTS (
                      SELECT 1
                      FROM StudentExam se
                      WHERE se.exam.id = :examId
                  )
            """)
    int updateExerciseGroupIfNoStudentExams(@Param("exerciseId") long exerciseId, @Param("exerciseGroupId") long exerciseGroupId, @Param("examId") long examId);

    /**
     * Moves an exam exercise into a different exercise group, but only while the exam has no student exam at all.
     * The guard sits inside the statement so a concurrent generation cannot commit between check and write. Being a
     * bulk update, it bypasses the persistence context: a previously loaded {@code Exercise} keeps its old group.
     *
     * @param exerciseId      the id of the exercise to move
     * @param exerciseGroupId the id of the target exercise group
     * @param examId          the id of the exam the exercise belongs to
     * @return whether the exercise was moved; false when a student exam already exists for the exam
     */
    default boolean moveToExerciseGroupIfNoStudentExams(long exerciseId, long exerciseGroupId, long examId) {
        return updateExerciseGroupIfNoStudentExams(exerciseId, exerciseGroupId, examId) > 0;
    }
}

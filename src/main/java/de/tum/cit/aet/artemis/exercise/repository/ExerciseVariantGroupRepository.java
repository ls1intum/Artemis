package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseVariantGroup;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseVariantGroupDTO;

/**
 * Spring Data JPA repository for the {@link ExerciseVariantGroup} entity.
 * <p>
 * The {@code Course → ExerciseVariantGroup} relationship is unidirectional (the {@code course_id} foreign key lives on
 * the {@code exercise_variant_group} table but is owned by the {@code Course} collection), so the group itself has no
 * {@code course} attribute. Course-scoped lookups therefore navigate the collection from {@link de.tum.cit.aet.artemis.course.domain.Course}.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ExerciseVariantGroupRepository extends ArtemisJpaRepository<ExerciseVariantGroup, Long> {

    @Query("""
            SELECT g.id, g.title, g.maxPoints, g.releaseDate, g.startDate, g.dueDate, g.assessmentDueDate, g.exampleSolutionPublicationDate, e.id
            FROM ExerciseVariantGroup g
                LEFT JOIN g.exercises e
            WHERE g.course.id = :courseId
            """)
    List<ExerciseVariantGroupDTO.MemberRowDTO> findMemberRowsByCourseId(@Param("courseId") long courseId);

    @Query("""
            SELECT DISTINCT evg
            FROM Course c
                JOIN c.exerciseVariantGroups evg
                LEFT JOIN FETCH evg.exercises
            WHERE c.id = :courseId
                AND evg.id = :groupId
            """)
    Optional<ExerciseVariantGroup> findByIdAndCourseId(@Param("groupId") Long groupId, @Param("courseId") Long courseId);

    default ExerciseVariantGroup findByIdAndCourseIdElseThrow(Long groupId, Long courseId) throws EntityNotFoundException {
        return getValueElseThrow(findByIdAndCourseId(groupId, courseId), groupId);
    }

    @Query("""
            SELECT g.title
            FROM ExerciseVariantGroup g
            WHERE g.id = :groupId
                AND g.course.id = :courseId
            """)
    Optional<String> findTitleByIdAndCourseId(@Param("groupId") long groupId, @Param("courseId") long courseId);

    /**
     * Deletes a group of a course. Its member exercises stay and lose their group, see the {@code ON DELETE SET NULL} foreign key on
     * {@code exercise.exercise_variant_group_id}.
     *
     * @param groupId  the id of the exercise variant group to delete
     * @param courseId the id of the course the group must belong to
     * @return 1 if the group was deleted, or 0 if the course has no such group
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM ExerciseVariantGroup g
            WHERE g.id = :groupId
                AND g.course.id = :courseId
            """)
    int deleteByIdAndCourseId(@Param("groupId") long groupId, @Param("courseId") long courseId);

    /**
     * Deletes a group of a course, see {@link #deleteByIdAndCourseId}.
     *
     * @param groupId  the id of the exercise variant group to delete
     * @param courseId the id of the course the group must belong to
     * @throws EntityNotFoundException if the course has no such group
     */
    default void deleteByIdAndCourseIdElseThrow(long groupId, long courseId) throws EntityNotFoundException {
        if (deleteByIdAndCourseId(groupId, courseId) == 0) {
            throw new EntityNotFoundException("ExerciseVariantGroup", groupId);
        }
    }

    /**
     * Claims an exercise for a group, but only while it still belongs to none. Two variant jobs generated from the
     * same source race here: both can read the source as ungrouped and then assign it, so the later write would take
     * it out of the group the earlier one created and leave that group without the original it promised. Letting the
     * database decide who wins makes the loser observable — a caller that does not update a row knows another job
     * claimed the exercise first. Native for the same reason as {@link #attachToCourse}: this is a plain conditional
     * FK write, and JPQL bulk updates on the polymorphic {@code Exercise} hierarchy are not.
     *
     * @param exerciseId the exercise to claim
     * @param groupId    the group to claim it for
     * @return 1 when the exercise was claimed, 0 when it already belonged to a group
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query(value = """
            UPDATE exercise
            SET exercise_variant_group_id = :groupId
            WHERE id = :exerciseId
                AND exercise_variant_group_id IS NULL
            """, nativeQuery = true)
    int claimExerciseIfUngrouped(@Param("exerciseId") long exerciseId, @Param("groupId") long groupId);

    /**
     * Commits a conditional membership claim together with its validated assignment. A rejected timeline or failed
     * assignment rolls back the claim and all database changes made by the assignment, rather than leaving membership
     * pointing at a group whose timeline was never adopted.
     *
     * @param exerciseId the source exercise to claim
     * @param groupId    the destination group
     * @param assignment validation and assignment, invoked only after a successful claim
     * @return whether this operation claimed and assigned the exercise
     */
    @Transactional
    default boolean claimAndAssignExerciseIfUngrouped(long exerciseId, long groupId, Runnable assignment) {
        if (claimExerciseIfUngrouped(exerciseId, groupId) != 1) {
            return false;
        }
        assignment.run();
        return true;
    }

    /**
     * Gives up a claim made by {@link #claimExerciseIfUngrouped} when the assignment that followed it was rejected
     * before anything else was written. Scoped to the claiming group, so it can never release a membership somebody
     * else established in the meantime.
     *
     * @param exerciseId the exercise to release
     * @param groupId    the group it was claimed for
     * @return 1 when the claim was released, 0 when the exercise no longer belonged to that group
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query(value = """
            UPDATE exercise
            SET exercise_variant_group_id = NULL
            WHERE id = :exerciseId
                AND exercise_variant_group_id = :groupId
            """, nativeQuery = true)
    int releaseExerciseFromGroup(@Param("exerciseId") long exerciseId, @Param("groupId") long groupId);

    /**
     * Resolves the group owning the given exercise, or empty if the exercise is not a variant.
     * <p>
     * Navigating from {@code Exercise} in JPQL rather than reading {@link de.tum.cit.aet.artemis.exercise.domain.Exercise#getExerciseVariantGroup()}
     * is deliberate: that association is {@code LAZY} and {@code spring.jpa.open-in-view} is disabled, so the exercise is
     * already detached by the time an update resource needs the owning group's timeline.
     *
     * @param exerciseId the id of the (potential) member exercise
     * @return the owning group, or empty if the exercise has none
     */
    @Query("""
            SELECT e.exerciseVariantGroup
            FROM Exercise e
            WHERE e.id = :exerciseId
            """)
    Optional<ExerciseVariantGroup> findByExerciseId(@Param("exerciseId") long exerciseId);
}

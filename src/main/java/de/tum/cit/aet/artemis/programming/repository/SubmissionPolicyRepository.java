package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;

/**
 * Spring Data repository for the SubmissionPolicy entity. The policy holds the key to its exercise and the exercise
 * carries no mapped association to it, so loading an exercise never reads the policy. A flow that needs it reads it here
 * and may attach it to the exercise it already holds with {@link #attachTo(ProgrammingExercise)} or
 * {@link #attachTo(Collection)}. An exercise has at most one policy.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface SubmissionPolicyRepository extends ArtemisJpaRepository<SubmissionPolicy, Long> {

    /** The number of exercises whose policies are read by one query when attaching them in bulk. */
    int ATTACH_BATCH_SIZE = 1000;

    @Nullable
    SubmissionPolicy findByProgrammingExerciseId(Long exerciseId);

    @Query("""
            SELECT s
            FROM SubmissionPolicy s
            WHERE s.programmingExercise.id IN :exerciseIds
            """)
    Set<SubmissionPolicy> findAllByProgrammingExerciseIds(@Param("exerciseIds") Collection<Long> exerciseIds);

    @Modifying
    @Transactional // ok because of the delete
    @Query("""
            DELETE FROM SubmissionPolicy policy
            WHERE policy.programmingExercise.id = :exerciseId
            """)
    void deleteByProgrammingExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Stores a new policy for an exercise that already exists, since the policy carries the key, and leaves it on the
     * exercise's slot. An id the policy carries is dropped, so that it can never change the policy of another exercise.
     *
     * @param exercise  the stored exercise
     * @param requested the policy the exercise should have, or null for none
     * @return the stored policy, or null if none was requested
     */
    @Nullable
    default SubmissionPolicy createFor(ProgrammingExercise exercise, @Nullable SubmissionPolicy requested) {
        SubmissionPolicy stored = null;
        if (requested != null) {
            requested.setId(null);
            requested.setProgrammingExercise(exercise);
            stored = save(requested);
        }
        exercise.setSubmissionPolicy(stored);
        return stored;
    }

    /**
     * Replaces the policy of an exercise by one of another type, which has to be a new row. The previous policy goes
     * first, because an exercise has at most one.
     *
     * @param exercise    the stored exercise
     * @param replacement the policy the exercise should have instead
     * @return the stored replacement
     */
    @Transactional // ok because the exercise must keep its policy if the replacement cannot be stored
    default SubmissionPolicy replaceFor(ProgrammingExercise exercise, SubmissionPolicy replacement) {
        deleteByProgrammingExerciseId(exercise.getId());
        replacement.setId(null);
        replacement.setProgrammingExercise(exercise);
        return save(replacement);
    }

    /**
     * Puts the policy of an exercise onto it, for a flow that reads or maps it through the exercise. An exercise without a
     * policy is left empty.
     *
     * @param exercise the exercise; one that is not persisted yet has no stored policy and is left untouched
     */
    default void attachTo(ProgrammingExercise exercise) {
        if (exercise.getId() != null) {
            exercise.setSubmissionPolicy(findByProgrammingExerciseId(exercise.getId()));
        }
    }

    /**
     * Puts the policies of several exercises onto them with one query per {@value #ATTACH_BATCH_SIZE} exercises, so that a
     * list of exercises does not read one policy per exercise.
     *
     * @param exercises the exercises to attach the policies to
     */
    default void attachTo(Collection<ProgrammingExercise> exercises) {
        Map<Long, ProgrammingExercise> exercisesById = new HashMap<>();
        exercises.stream().filter(exercise -> exercise.getId() != null).forEach(exercise -> exercisesById.put(exercise.getId(), exercise));
        exercisesById.values().forEach(exercise -> exercise.setSubmissionPolicy(null));
        List<Long> exerciseIds = List.copyOf(exercisesById.keySet());
        for (int from = 0; from < exerciseIds.size(); from += ATTACH_BATCH_SIZE) {
            List<Long> batch = exerciseIds.subList(from, Math.min(from + ATTACH_BATCH_SIZE, exerciseIds.size()));
            findAllByProgrammingExerciseIds(batch).forEach(policy -> exercisesById.get(policy.getProgrammingExercise().getId()).setSubmissionPolicy(policy));
        }
    }
}

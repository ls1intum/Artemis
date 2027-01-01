package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;

/**
 * Spring Data repository for the SubmissionPolicy entity. The policy holds the key to its exercise and the exercise does
 * not know its policy, so a flow that needs it reads it here and passes it on next to the exercise. An exercise has at
 * most one policy.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface SubmissionPolicyRepository extends ArtemisJpaRepository<SubmissionPolicy, Long> {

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
     * Stores a new policy for an exercise that already exists, since the policy carries the key. An id the policy carries
     * is dropped, so that it can never change the policy of another exercise.
     *
     * @param exercise the stored exercise
     * @param policy   the policy the exercise should have
     * @return the stored policy, which is the given instance with its new id
     */
    default SubmissionPolicy createFor(ProgrammingExercise exercise, SubmissionPolicy policy) {
        policy.setId(null);
        policy.setProgrammingExercise(exercise);
        return save(policy);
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
     * Reads the policies of several exercises with one query, so that a list of exercises does not read one policy per
     * exercise.
     *
     * @param exercises the exercises to read the policies of
     * @return the policies by the id of their exercise; an exercise without a policy has no entry
     */
    default Map<Long, SubmissionPolicy> findAllByExerciseId(Collection<? extends Exercise> exercises) {
        List<Long> programmingExerciseIds = exercises.stream().filter(ProgrammingExercise.class::isInstance).map(Exercise::getId).toList();
        return findAllByExerciseIds(programmingExerciseIds);
    }

    /**
     * Variant of {@link #findAllByExerciseId(Collection)} for callers that did not load the exercises.
     *
     * @param programmingExerciseIds the ids of the programming exercises
     * @return the policies by the id of their exercise; an exercise without a policy has no entry
     */
    default Map<Long, SubmissionPolicy> findAllByExerciseIds(List<Long> programmingExerciseIds) {
        if (programmingExerciseIds.isEmpty()) {
            return Map.of();
        }
        return findAllByProgrammingExerciseIds(programmingExerciseIds).stream().collect(Collectors.toMap(policy -> policy.getProgrammingExercise().getId(), Function.identity()));
    }
}

package de.tum.cit.aet.artemis.iris.repository;

import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionStudyExercise;

@Lazy
@Repository
@Conditional(IrisEnabled.class)
public interface IrisSolutionStudyExerciseRepository extends ArtemisJpaRepository<IrisSolutionStudyExercise, Long> {

    Optional<IrisSolutionStudyExercise> findByExerciseId(long exerciseId);

    boolean existsByExerciseId(long exerciseId);

    /**
     * Ends the study of an exercise; the database removes the groups of its students with it.
     *
     * @param exerciseId the exercise
     */
    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM IrisSolutionStudyExercise study
            WHERE study.exerciseId = :exerciseId
            """)
    void deleteByExerciseId(@Param("exerciseId") long exerciseId);
}

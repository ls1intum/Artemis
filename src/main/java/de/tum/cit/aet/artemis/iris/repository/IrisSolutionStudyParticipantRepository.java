package de.tum.cit.aet.artemis.iris.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionStudyParticipant;

@Lazy
@Repository
@Conditional(IrisEnabled.class)
public interface IrisSolutionStudyParticipantRepository extends ArtemisJpaRepository<IrisSolutionStudyParticipant, Long> {

    @Query("""
            SELECT participant.group
            FROM IrisSolutionStudyParticipant participant, IrisSolutionStudyExercise study
            WHERE participant.studyExerciseId = study.id
                AND study.exerciseId = :exerciseId
                AND participant.userId = :userId
            """)
    Optional<IrisSolutionGroup> findGroup(@Param("exerciseId") long exerciseId, @Param("userId") long userId);

    boolean existsByStudyExerciseIdAndUserId(long studyExerciseId, long userId);

    List<IrisSolutionStudyParticipant> findAllByStudyExerciseIdOrderByIdAsc(long studyExerciseId);
}

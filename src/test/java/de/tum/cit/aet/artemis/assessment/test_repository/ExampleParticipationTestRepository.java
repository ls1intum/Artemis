package de.tum.cit.aet.artemis.assessment.test_repository;

import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.repository.ExampleParticipationRepository;

@Lazy
@Repository
@Primary
public interface ExampleParticipationTestRepository extends ExampleParticipationRepository {

    Set<ExampleParticipation> findAllByExerciseId(long exerciseId);

    @Query("""
            SELECT ex
            FROM ExampleParticipation ex
                JOIN FETCH ex.submissions s
            WHERE s.id = :submissionId
            """)
    Optional<ExampleParticipation> findBySubmissionId(@Param("submissionId") long submissionId);
}

package de.tum.cit.aet.artemis.programming.test_repository;

import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.programming.domain.StudentGitToken;
import de.tum.cit.aet.artemis.programming.repository.StudentGitTokenRepository;

/**
 * Spring Data JPA repository for the StudentGitToken entity tests.
 */
@Lazy
@Repository
@Primary
public interface StudentGitTokenTestRepository extends StudentGitTokenRepository {

    @Query("""
            SELECT DISTINCT p
            FROM StudentGitToken p
                LEFT JOIN FETCH p.participation
                LEFT JOIN FETCH p.user
            WHERE p.user.id = :userId AND p.participation.id = :participationId
            """)
    Optional<StudentGitToken> findByUserIdAndParticipationId(@Param("userId") long userId, @Param("participationId") long participationId);
}

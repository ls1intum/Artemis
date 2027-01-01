package de.tum.cit.aet.artemis.assessment.test_repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;

/** Tests check the stored complaint, production code reads only the values it returns. */
@Lazy
@Repository
@Primary
public interface ComplaintTestRepository extends ComplaintRepository {

    @Query("""
            SELECT c
            FROM Complaint c
                LEFT JOIN FETCH c.result r
                LEFT JOIN FETCH r.assessor
                LEFT JOIN r.submission s
            WHERE s.id = :submissionId
            """)
    Optional<Complaint> findByResultSubmissionId(@Param("submissionId") long submissionId);

    @Query("""
            SELECT c
            FROM Complaint c
                LEFT JOIN FETCH c.result r
                LEFT JOIN FETCH r.assessor
                LEFT JOIN FETCH c.complaintResponse response
                LEFT JOIN FETCH response.reviewer
            WHERE c.exerciseId IN :exerciseIds
            """)
    List<Complaint> findAllByExerciseIdIn(@Param("exerciseIds") Set<Long> exerciseIds);
}

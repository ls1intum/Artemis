package de.tum.cit.aet.artemis.exam.repository;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.ExamSession;
import de.tum.cit.aet.artemis.exam.dto.ExamSessionAnalysisDTO;
import de.tum.cit.aet.artemis.exam.dto.detail.ExamSessionForDetailDTO;

/**
 * Spring Data JPA repository for the ExamSession entity.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Repository
public interface ExamSessionRepository extends ArtemisJpaRepository<ExamSession, Long> {

    @Query("""
            SELECT COUNT(es.id)
            FROM ExamSession es
            WHERE es.studentExam.exam.id = :examId
            """)
    long countByExamId(@Param("examId") long examId);

    @Query("""
            SELECT COUNT(es.id)
            FROM ExamSession es
            WHERE es.studentExam.id = :studentExamId
            """)
    long findExamSessionCountByStudentExamId(@Param("studentExamId") Long studentExamId);

    @Query("""
            SELECT es.id, es.sessionToken, es.userAgent, es.browserFingerprintHash, es.instanceId, es.ipAddress, es.createdDate
            FROM ExamSession es
            WHERE es.studentExam.id = :studentExamId
            ORDER BY es.id
            """)
    List<ExamSessionForDetailDTO> findForDetailByStudentExamId(@Param("studentExamId") long studentExamId);

    @Query("""
            SELECT es.id, se.id, se.testRun, e.id, e.course.id, u.id, u.login, es.browserFingerprintHash, es.ipAddress, es.userAgent, es.createdDate
            FROM ExamSession es
                JOIN es.studentExam se
                JOIN se.user u
                JOIN se.exam e
            WHERE e.id = :examId
            ORDER BY es.id
            """)
    List<ExamSessionAnalysisDTO> findForAnalysisByExamId(long examId);

    /**
     * Deletes all exam sessions for a given exam.
     * This must be called before deleting student exams to avoid foreign key constraint violations.
     *
     * @param examId the ID of the exam whose sessions should be deleted
     */
    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM ExamSession es
            WHERE es.studentExam.exam.id = :examId
            """)
    void deleteAllByExamId(@Param("examId") long examId);
}

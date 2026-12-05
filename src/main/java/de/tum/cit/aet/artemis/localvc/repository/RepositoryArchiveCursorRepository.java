package de.tum.cit.aet.artemis.localvc.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.localvc.domain.RepositoryArchiveCursor;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveCandidateDTO;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveExamTimesDTO;
import de.tum.cit.aet.artemis.localvc.dto.ArchiveOwnerDTO;

@Profile("scheduling & localvc")
@Lazy
@Repository
public interface RepositoryArchiveCursorRepository extends ArtemisJpaRepository<RepositoryArchiveCursor, Long> {

    @Query("""
            SELECT new de.tum.cit.aet.artemis.localvc.dto.ArchiveCandidateDTO(p.id, p.repositoryUri)
            FROM ProgrammingExerciseStudentParticipation p
            WHERE p.id > :afterId AND p.repositoryUri IS NOT NULL
            ORDER BY p.id
            """)
    List<ArchiveCandidateDTO> findStudents(@Param("afterId") long afterId, Pageable page);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.localvc.dto.ArchiveCandidateDTO(p.id, p.repositoryUri)
            FROM TemplateProgrammingExerciseParticipation p
            WHERE p.id > :afterId AND p.repositoryUri IS NOT NULL
            ORDER BY p.id
            """)
    List<ArchiveCandidateDTO> findTemplates(@Param("afterId") long afterId, Pageable page);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.localvc.dto.ArchiveCandidateDTO(p.id, p.repositoryUri)
            FROM SolutionProgrammingExerciseParticipation p
            WHERE p.id > :afterId AND p.repositoryUri IS NOT NULL
            ORDER BY p.id
            """)
    List<ArchiveCandidateDTO> findSolutions(@Param("afterId") long afterId, Pageable page);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.localvc.dto.ArchiveCandidateDTO(p.id, p.testRepositoryUri)
            FROM ProgrammingExercise p
            WHERE p.id > :afterId AND p.testRepositoryUri IS NOT NULL
            ORDER BY p.id
            """)
    List<ArchiveCandidateDTO> findTests(@Param("afterId") long afterId, Pageable page);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.localvc.dto.ArchiveCandidateDTO(p.id, p.repositoryUri)
            FROM AuxiliaryRepository p
            WHERE p.id > :afterId AND p.repositoryUri IS NOT NULL
            ORDER BY p.id
            """)
    List<ArchiveCandidateDTO> findAuxiliaries(@Param("afterId") long afterId, Pageable page);

    // Each arm probes its generated filename index. A question mark marks exceptional URI spellings requiring Java decoding.
    @Query(value = """
            SELECT repository_url
            FROM participation
            WHERE archive_repo_name IN :names
            UNION ALL
            SELECT test_repository_url
            FROM exercise
            WHERE archive_repo_name IN :names
            UNION ALL
            SELECT repository_url
            FROM programming_exercise_auxiliary_repositories
            WHERE archive_repo_name IN :names
            """, nativeQuery = true)
    List<String> findPhysicalRepositoryUris(@Param("names") Collection<String> names, Pageable page);

    // A URL can occur on several owners. A duplicate project key makes implicit base repository ownership ambiguous.
    @Query("""
            WITH owners AS (
                SELECT p.repositoryUri AS uri, p.id AS participationId, p.testRun AS practice, p.individualDueDate AS individualDue,
                    CASE WHEN p.student IS NULL AND p.team IS NULL THEN NULL ELSE p.exercise.id END AS exerciseId
                FROM ProgrammingExerciseStudentParticipation p WHERE p.repositoryUri IN :uris
                UNION ALL
                SELECT p.repositoryUri, NULL, TRUE, NULL, e.id
                FROM TemplateProgrammingExerciseParticipation p LEFT JOIN p.programmingExercise e WHERE p.repositoryUri IN :uris
                UNION ALL
                SELECT p.repositoryUri, NULL, TRUE, NULL, e.id
                FROM SolutionProgrammingExerciseParticipation p LEFT JOIN p.programmingExercise e WHERE p.repositoryUri IN :uris
                UNION ALL
                SELECT e.testRepositoryUri, NULL, TRUE, NULL, e.id FROM ProgrammingExercise e WHERE e.testRepositoryUri IN :uris
                UNION ALL
                SELECT a.repositoryUri, NULL, TRUE, NULL, a.exercise.id FROM AuxiliaryRepository a WHERE a.repositoryUri IN :uris
            )
            SELECT new de.tum.cit.aet.artemis.localvc.dto.ArchiveOwnerDTO(
                o.uri, o.participationId, o.practice, o.individualDue,
                CASE WHEN EXISTS (SELECT 1 FROM ProgrammingExercise other WHERE other.projectKey = e.projectKey AND other.id <> e.id) THEN NULL ELSE e.projectKey END,
                CASE WHEN g.id IS NULL THEN c.id ELSE ec.id END, CASE WHEN g.id IS NULL THEN c.endDate ELSE ec.endDate END,
                e.dueDate, e.buildAndTestStudentSubmissionsAfterDueDate, exam.id, exam.examMode, exam.startDate, exam.endDate, exam.workingTime, exam.gracePeriod,
                EXISTS (SELECT 1 FROM BuildJob b WHERE b.exerciseId = e.id AND b.buildStatus IN ('QUEUED', 'BUILDING')))
            FROM owners o
                LEFT JOIN ProgrammingExercise e ON e.id = o.exerciseId
                LEFT JOIN e.course c
                LEFT JOIN e.exerciseGroup g
                LEFT JOIN g.exam exam
                LEFT JOIN exam.course ec
            """)
    List<ArchiveOwnerDTO> findOwners(@Param("uris") Collection<String> uris, Pageable page);

    // Use the indexed extrema for shared exam deadlines. A final check on each student's repository must not count
    // every other attempt in a real exam. Test exams additionally need a known start for each assigned working period.
    @Query("""
            SELECT new de.tum.cit.aet.artemis.localvc.dto.ArchiveExamTimesDTO(
                NOT EXISTS (SELECT 1 FROM StudentExam s WHERE s.exam.id = :examId AND (s.testRun IS NULL OR s.testRun = FALSE) AND s.workingTime IS NULL)
                    AND (:needsStart = FALSE OR NOT EXISTS (
                        SELECT 1 FROM StudentExam s WHERE s.exam.id = :examId AND (s.testRun IS NULL OR s.testRun = FALSE) AND s.startedDate IS NULL)),
                (SELECT s.workingTime FROM StudentExam s WHERE s.exam.id = :examId AND (s.testRun IS NULL OR s.testRun = FALSE) AND s.workingTime IS NOT NULL
                    ORDER BY s.workingTime DESC LIMIT 1),
                CASE WHEN :needsStart = TRUE THEN (SELECT MAX(s.startedDate) FROM StudentExam s WHERE s.exam.id = :examId AND (s.testRun IS NULL OR s.testRun = FALSE))
                    ELSE NULL END)
            """)
    ArchiveExamTimesDTO findExamTimes(@Param("examId") long examId, @Param("needsStart") boolean needsStart);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.localvc.dto.ArchiveExamTimesDTO(
                COUNT(s) = 1 AND COUNT(s.workingTime) = 1 AND COUNT(s.startedDate) = 1, MAX(s.workingTime), MAX(s.startedDate))
            FROM StudentExam s
                JOIN s.studentParticipations p
            WHERE s.exam.id = :examId
                AND p.id = :participationId
                AND (s.testRun IS NULL OR s.testRun = FALSE)
            """)
    ArchiveExamTimesDTO findAttemptTimes(@Param("examId") long examId, @Param("participationId") long participationId);
}

package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.Bonus;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the Bonus entity
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface BonusRepository extends ArtemisJpaRepository<Bonus, Long> {

    @Query("""
            SELECT gs.bonusFrom
            FROM GradingScale gs
            WHERE gs.exam.id = :examId
            """)
    Set<Bonus> findAllByBonusToExamId(@Param("examId") long examId);

    boolean existsByBonusToGradingScaleId(long bonusToGradingScaleId);

    /**
     * Finds the exams that use the grades of the given exam as their bonus.
     *
     * @param sourceExamId the id of the exam with the source grading scale
     * @return the titles of these exams with the titles of their courses
     */
    @Query("""
            SELECT CONCAT(targetExam.title, ' (', targetExam.course.title, ')')
            FROM Bonus bonus
                JOIN bonus.bonusToGradingScale.exam targetExam
            WHERE bonus.sourceGradingScale.exam.id = :sourceExamId
            ORDER BY targetExam.id
            """)
    List<String> findTitlesOfExamsWithBonusFromExam(@Param("sourceExamId") long sourceExamId);

    /**
     * Finds the exams that use the grades of the given course itself as their bonus. Exams of the course are included, its exams as a source are not.
     *
     * @param sourceCourseId the id of the course with the source grading scale
     * @return the titles of these exams with the titles of their courses
     */
    @Query("""
            SELECT CONCAT(targetExam.title, ' (', targetExam.course.title, ')')
            FROM Bonus bonus
                JOIN bonus.bonusToGradingScale.exam targetExam
            WHERE bonus.sourceGradingScale.course.id = :sourceCourseId
            ORDER BY targetExam.id
            """)
    List<String> findTitlesOfExamsWithBonusFromCourse(@Param("sourceCourseId") long sourceCourseId);

    /**
     * Finds the exams of other courses that use the grades of the given course or of one of its exams as their bonus.
     *
     * @param courseId the id of the course
     * @return the titles of these exams with the titles of their courses
     */
    @Query("""
            SELECT CONCAT(targetExam.title, ' (', targetExam.course.title, ')')
            FROM Bonus bonus
                JOIN bonus.bonusToGradingScale.exam targetExam
                LEFT JOIN bonus.sourceGradingScale.exam sourceExam
            WHERE (bonus.sourceGradingScale.course.id = :courseId OR sourceExam.course.id = :courseId)
                AND targetExam.course.id <> :courseId
            ORDER BY targetExam.id
            """)
    List<String> findTitlesOfExamsInOtherCoursesWithBonusFromCourse(@Param("courseId") long courseId);

    /**
     * Deletes the bonuses that use the grades of the given exam.
     *
     * @param sourceExamId the id of the exam with the source grading scale
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM Bonus bonus
            WHERE bonus.sourceGradingScale.id IN (
                SELECT source.id
                FROM GradingScale source
                WHERE source.exam.id = :sourceExamId
            )
            """)
    void deleteAllFromExam(@Param("sourceExamId") long sourceExamId);

    /**
     * Deletes the bonuses that use the grades of the given course itself. Bonuses that use the grades of its exams stay.
     *
     * @param sourceCourseId the id of the course with the source grading scale
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM Bonus bonus
            WHERE bonus.sourceGradingScale.id IN (
                SELECT source.id
                FROM GradingScale source
                WHERE source.course.id = :sourceCourseId
            )
            """)
    void deleteAllFromCourse(@Param("sourceCourseId") long sourceCourseId);

    /**
     * Deletes the bonuses of exams in other courses that use the grades of the given course or of one of its exams.
     *
     * @param courseId the id of the course
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM Bonus bonus
            WHERE bonus.sourceGradingScale.id IN (
                SELECT source.id
                FROM GradingScale source
                    LEFT JOIN source.exam sourceExam
                WHERE source.course.id = :courseId
                    OR sourceExam.course.id = :courseId
            )
                AND bonus.bonusToGradingScale.id NOT IN (
                    SELECT target.id
                    FROM GradingScale target
                    WHERE target.exam.course.id = :courseId
                )
            """)
    void deleteAllOfOtherCoursesFromCourse(@Param("courseId") long courseId);

}

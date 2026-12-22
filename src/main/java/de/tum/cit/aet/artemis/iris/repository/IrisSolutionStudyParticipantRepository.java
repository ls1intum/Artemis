package de.tum.cit.aet.artemis.iris.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.dto.UserNameRefDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;
import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionStudyParticipant;
import de.tum.cit.aet.artemis.iris.dto.export.IrisSolutionStudyExportParticipantDTO;

@Lazy
@Repository
@Conditional(IrisEnabled.class)
public interface IrisSolutionStudyParticipantRepository extends ArtemisJpaRepository<IrisSolutionStudyParticipant, Long> {

    @Query("""
            SELECT participant.group
            FROM IrisSolutionStudyParticipant participant, ProgrammingExercise study
            WHERE participant.exerciseId = study.id
                AND study.id = :exerciseId AND study.solutionStudyStatus = de.tum.cit.aet.artemis.programming.domain.SolutionStudyStatus.ACTIVE
                AND participant.userId = :userId
            """)
    Optional<IrisSolutionGroup> findGroup(@Param("exerciseId") long exerciseId, @Param("userId") long userId);

    // A partial start remains retryable until both the participation and the assignment exist.
    @Query("""
            SELECT new de.tum.cit.aet.artemis.account.dto.UserNameRefDTO(ucr.user.id, ucr.user.firstName, ucr.user.lastName, ucr.user.login)
            FROM UserCourseRole ucr
            WHERE ucr.course.id = :courseId
                AND ucr.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                AND ucr.user.deleted = FALSE
                AND NOT EXISTS (
                    SELECT staffRole
                    FROM UserCourseRole staffRole
                    WHERE staffRole.course.id = :courseId
                        AND staffRole.user = ucr.user
                        AND staffRole.role <> de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                )
                AND NOT EXISTS (
                    SELECT participation
                    FROM StudentParticipation participation, IrisSolutionStudyParticipant assignment
                    WHERE participation.exercise.id = :exerciseId
                        AND participation.student = ucr.user
                        AND assignment.exerciseId = :exerciseId AND assignment.userId = ucr.user.id
                )
            ORDER BY ucr.user.lastName, ucr.user.firstName, ucr.user.id
            """)
    List<UserNameRefDTO> findStudentsAwaitingStart(@Param("courseId") long courseId, @Param("exerciseId") long exerciseId);

    boolean existsByExerciseIdAndUserId(long exerciseId, long userId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.iris.dto.export.IrisSolutionStudyExportParticipantDTO(participant.userId, participant.group, participant.assignedAt,
                student.login, student.firstName, student.lastName)
            FROM IrisSolutionStudyParticipant participant, User student
            WHERE student.id = participant.userId
                AND participant.exerciseId = :exerciseId
            ORDER BY participant.id
            """)
    List<IrisSolutionStudyExportParticipantDTO> findAllForExport(@Param("exerciseId") long exerciseId);

    boolean existsByExerciseId(long exerciseId);

    @Transactional // ok because of update
    @Modifying
    @Query("""
            UPDATE ProgrammingExercise e
            SET e.solutionStudyStatus = de.tum.cit.aet.artemis.programming.domain.SolutionStudyStatus.ENDED
            WHERE e.id = :exerciseId
                AND e.solutionStudyStatus = de.tum.cit.aet.artemis.programming.domain.SolutionStudyStatus.ACTIVE
            """)
    int markEnded(@Param("exerciseId") long exerciseId);

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM IrisSolutionStudyParticipant p
            WHERE p.exerciseId = :exerciseId
            """)
    void deleteAssignments(@Param("exerciseId") long exerciseId);
}

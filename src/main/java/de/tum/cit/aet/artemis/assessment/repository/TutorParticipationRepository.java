package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.TutorParticipation;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.DashboardTutorDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

/**
 * Spring Data JPA repository for the TutorParticipation entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface TutorParticipationRepository extends ArtemisJpaRepository<TutorParticipation, Long> {

    @EntityGraph(type = LOAD, attributePaths = { "trainedExampleParticipations", "trainedExampleParticipations.submissions.results" })
    TutorParticipation findWithEagerExampleSubmissionAndResultsByAssessedExerciseAndTutor(Exercise assessedExercise, User tutor);

    boolean existsByAssessedExerciseIdAndTutorId(Long assessedExerciseId, Long tutorId);

    /**
     * Course dashboards only display the tutor's status.
     *
     * @param exerciseIds exercises displayed on the dashboard
     * @param tutorId     requesting tutor
     * @return the tutor's participation ID and status for each exercise they have started
     */
    @Query("""
            SELECT t.assessedExercise.id, t.id, t.status, NULL, NULL
            FROM TutorParticipation t
            WHERE t.assessedExercise.id IN :exerciseIds AND t.tutor.id = :tutorId
            """)
    List<DashboardTutorDTO.ParticipationRowDTO> findCourseDashboardParticipations(@Param("exerciseIds") Set<Long> exerciseIds, @Param("tutorId") long tutorId);

    /**
     * Preserve the tutor's status even when they have not trained on any examples yet.
     *
     * @param exerciseIds exercises displayed on the dashboard
     * @param tutorId     requesting tutor
     * @return the tutor's status and training history by exercise
     */
    @Query("""
            SELECT t.assessedExercise.id, t.id, t.status, ex.id, ex.usedForTutorial
            FROM TutorParticipation t
                LEFT JOIN t.trainedExampleParticipations ex
            WHERE t.assessedExercise.id IN :exerciseIds AND t.tutor.id = :tutorId
            """)
    List<DashboardTutorDTO.ParticipationRowDTO> findExamDashboardParticipations(@Param("exerciseIds") Set<Long> exerciseIds, @Param("tutorId") long tutorId);

    /**
     * Finds the participations of the tutors who trained on an example. A delete cannot select them itself, because Hibernate removes the links to the examples first.
     *
     * @param exampleParticipationId the id of the example
     * @return the ids of the tutor participations
     */
    @Query("""
            SELECT t.id
            FROM TutorParticipation t
                JOIN t.trainedExampleParticipations ex
            WHERE ex.id = :exampleParticipationId
            """)
    List<Long> findIdsByTrainedExampleParticipationId(@Param("exampleParticipationId") long exampleParticipationId);

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM TutorParticipation t
            WHERE t.assessedExercise.id = :assessedExerciseId
            """)
    void deleteAllByAssessedExerciseId(@Param("assessedExerciseId") long assessedExerciseId);
}

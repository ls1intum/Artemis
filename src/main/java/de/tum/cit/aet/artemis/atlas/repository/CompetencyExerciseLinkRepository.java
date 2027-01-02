package de.tum.cit.aet.artemis.atlas.repository;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.dto.ExerciseCompetencySummaryDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathExerciseRowDTO;
import de.tum.cit.aet.artemis.atlas.dto.LinkedExerciseDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface CompetencyExerciseLinkRepository extends ArtemisJpaRepository<CompetencyExerciseLink, Long> {

    @Query("""
            SELECT cel
            FROM CompetencyExerciseLink cel
                LEFT JOIN FETCH cel.competency
            WHERE cel.exercise.id = :exerciseId
            """)
    List<CompetencyExerciseLink> findByExerciseIdWithCompetency(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT cel.exercise.id, c.id, c.title, c.taxonomy, cel.weight, cel.generatedByAi
            FROM CompetencyExerciseLink cel
                JOIN cel.competency c
            WHERE cel.exercise.id IN :exerciseIds
            """)
    List<ExerciseCompetencySummaryDTO> findSummariesByExerciseIds(Set<Long> exerciseIds);

    @Query("""
            SELECT cel.exercise
            FROM CompetencyExerciseLink cel
            WHERE cel.competency.id IN :competencyIds
            """)
    Set<de.tum.cit.aet.artemis.exercise.domain.Exercise> findExercisesByCompetencyIds(@Param("competencyIds") Set<Long> competencyIds);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.atlas.dto.LinkedExerciseDTO(link.weight, link.generatedByAi, e.id, e.title, e.shortName, TYPE(e), e.releaseDate, e.startDate,
                e.dueDate, e.assessmentDueDate, e.maxPoints, e.bonusPoints, e.assessmentType, e.difficulty, e.includedInOverallScore, e.mode,
                programmingExercise.allowOnlineEditor, programmingExercise.allowOfflineIde, e.exerciseGroup.id IS NOT NULL, COALESCE(course.id, exam.course.id),
                course.onlineCourse)
            FROM CompetencyExerciseLink link
                JOIN link.exercise e
                LEFT JOIN ProgrammingExercise programmingExercise ON programmingExercise.id = e.id
                LEFT JOIN e.course course
                LEFT JOIN e.exerciseGroup exerciseGroup
                LEFT JOIN exerciseGroup.exam exam
            WHERE link.competency.id = :competencyId
            ORDER BY e.id
            """)
    List<LinkedExerciseDTO> findLinkedExercises(long competencyId);

    /**
     * Finds the exercises of a learning path.
     *
     * @param competencyIds the competencies of the learning path
     * @return the exercises, including exercises that are not released yet
     */
    @Query("""
            SELECT link.competency.id, link.weight, e.id, e.title, e.releaseDate, e.dueDate, e.exerciseGroup.id IS NOT NULL, e.maxPoints, e.difficulty,
                e.includedInOverallScore, e.assessmentType
            FROM CompetencyExerciseLink link
                JOIN link.exercise e
            WHERE link.competency.id IN :competencyIds
            ORDER BY e.id
            """)
    List<LearningPathExerciseRowDTO> findLearningPathExercises(@Param("competencyIds") Set<Long> competencyIds);

    Optional<CompetencyExerciseLink> findByExerciseIdAndCompetencyId(long exerciseId, long competencyId);

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CompetencyExerciseLink link
            WHERE link.exercise.id = :exerciseId
                AND link.competency.id IN :competencyIds
            """)
    void deleteByExerciseIdAndCompetencyIds(@Param("exerciseId") long exerciseId, @Param("competencyIds") Set<Long> competencyIds);

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM CompetencyExerciseLink link
            WHERE link.competency.id = :competencyId
            """)
    void deleteAllByCompetencyId(@Param("competencyId") long competencyId);
}

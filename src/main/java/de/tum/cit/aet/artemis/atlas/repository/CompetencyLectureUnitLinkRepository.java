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
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyLectureUnitIdDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathUnitRowDTO;
import de.tum.cit.aet.artemis.atlas.dto.LinkedLectureUnitDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Conditional(AtlasEnabled.class)
@Lazy
@Repository
public interface CompetencyLectureUnitLinkRepository extends ArtemisJpaRepository<CompetencyLectureUnitLink, Long> {

    @Query("""
            SELECT clul.id.lectureUnitId
            FROM CompetencyLectureUnitLink clul
            WHERE clul.competency.id IN :competencyIds
            """)
    Set<Long> findLectureUnitIdsByCompetencyIds(@Param("competencyIds") Set<Long> competencyIds);

    /**
     * Finds the links of the given competencies as competency and lecture unit id pairs.
     *
     * @param competencyIds the competencies
     * @return one pair per link
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.atlas.dto.CompetencyLectureUnitIdDTO(clul.id.competencyId, clul.id.lectureUnitId)
            FROM CompetencyLectureUnitLink clul
            WHERE clul.id.competencyId IN :competencyIds
            """)
    Set<CompetencyLectureUnitIdDTO> findLinkIdsByCompetencyIds(@Param("competencyIds") Set<Long> competencyIds);

    // An exercise unit takes its name, its release date and its visibility from its exercise.
    // The exercise unit is joined on its own: with TREAT, Hibernate turns the outer join of the exercise into an inner join, which drops the other units.
    @Query("""
            SELECT link.weight, link.generatedByAi, u.id, lecture.id, lecture.course.id,
                CASE TYPE(u) WHEN AttachmentVideoUnit THEN 'attachment' WHEN OnlineUnit THEN 'online' WHEN TextUnit THEN 'text' ELSE 'exercise' END,
                CASE WHEN TYPE(u) = ExerciseUnit THEN e.title ELSE u.name END,
                CASE WHEN TYPE(u) = ExerciseUnit THEN e.releaseDate ELSE u.releaseDate END,
                CASE TYPE(u) WHEN AttachmentVideoUnit THEN TREAT(u AS AttachmentVideoUnit).description WHEN OnlineUnit THEN TREAT(u AS OnlineUnit).description END,
                CASE TYPE(u) WHEN AttachmentVideoUnit THEN TREAT(u AS AttachmentVideoUnit).videoSource WHEN OnlineUnit THEN TREAT(u AS OnlineUnit).source END,
                CASE TYPE(u) WHEN TextUnit THEN TREAT(u AS TextUnit).content END,
                e.exerciseGroup.id IS NOT NULL, completion.user.id IS NOT NULL,
                attachment.id, attachment.name, attachment.link, attachment.releaseDate, attachment.uploadDate, attachment.version, attachment.attachmentType,
                attachment.studentVersion
            FROM CompetencyLectureUnitLink link
                JOIN link.lectureUnit u
                JOIN u.lecture lecture
                LEFT JOIN ExerciseUnit exerciseUnit ON exerciseUnit.id = u.id
                LEFT JOIN exerciseUnit.exercise e
                LEFT JOIN Attachment attachment ON attachment.attachmentVideoUnit.id = u.id
                LEFT JOIN LectureUnitCompletion completion ON completion.lectureUnit = u AND completion.user.id = :userId
            WHERE link.competency.id = :competencyId
            ORDER BY u.id
            """)
    List<LinkedLectureUnitDTO> findLinkedLectureUnits(long competencyId, long userId);

    Optional<CompetencyLectureUnitLink> findByLectureUnitIdAndCompetencyId(long lectureUnitId, long competencyId);

    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM CompetencyLectureUnitLink clul
            WHERE clul.lectureUnit.id = :lectureUnitId
                AND clul.competency.id = :competencyId
            """)
    void deleteByLectureUnitIdAndCompetencyId(@Param("lectureUnitId") long lectureUnitId, @Param("competencyId") long competencyId);

    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM CompetencyLectureUnitLink clul
            WHERE clul.competency.id = :competencyId
            """)
    void deleteAllByCompetencyId(@Param("competencyId") long competencyId);

    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM CompetencyLectureUnitLink clul
            WHERE clul.lectureUnit.lecture.id = :lectureId
            """)
    void deleteAllByLectureId(@Param("lectureId") long lectureId);

    /**
     * Finds the lecture units of a learning path. Units that show an exercise are left out, because the exercises are linked themselves.
     *
     * @param competencyIds the competencies of the learning path
     * @param userId        the owner of the learning path
     * @return the lecture units with the completion of the user, including units that are not released yet
     */
    @Query("""
            SELECT link.competency.id, link.weight, u.id, u.name, u.releaseDate, lecture.endDate, completion.user.id IS NOT NULL
            FROM CompetencyLectureUnitLink link
                JOIN link.lectureUnit u
                JOIN u.lecture lecture
                LEFT JOIN LectureUnitCompletion completion ON completion.lectureUnit = u AND completion.user.id = :userId
            WHERE link.competency.id IN :competencyIds
                AND TYPE(u) <> ExerciseUnit
            ORDER BY u.id
            """)
    List<LearningPathUnitRowDTO> findLearningPathUnits(@Param("competencyIds") Set<Long> competencyIds, @Param("userId") long userId);
}

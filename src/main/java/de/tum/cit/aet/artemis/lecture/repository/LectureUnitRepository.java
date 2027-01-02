package de.tum.cit.aet.artemis.lecture.repository;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.hibernate.NonUniqueResultException;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.dto.CourseEntityIdDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.LectureUnitSearchableEntityDTO;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.ProcessingPhase;
import de.tum.cit.aet.artemis.lecture.domain.TranscriptionStatus;
import de.tum.cit.aet.artemis.lecture.dto.LectureLearningStatisticsDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitAccessDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitCitationDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitCombinedStatusDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitCompetencyLinkDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitIngestedVersionsDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitMaterialDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitMaterialVersionsDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitRowDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitSlideSourceDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitTitleDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitVideoSourceDTO;

/**
 * Spring Data JPA repository for the Lecture Unit entity.
 */
@Conditional(LectureEnabled.class)
@Lazy
@Repository
public interface LectureUnitRepository extends ArtemisJpaRepository<LectureUnit, Long> {

    /**
     * @param entityIds the ids to check
     * @return the subset that is currently indexable
     */
    @Query("""
            SELECT lectureUnit.id
            FROM LectureUnit lectureUnit
            WHERE lectureUnit.id IN :entityIds
                AND TYPE(lectureUnit) IN (TextUnit, OnlineUnit, AttachmentVideoUnit)
            """)
    Set<Long> findIndexableUnitIds(@Param("entityIds") Collection<Long> entityIds);

    /**
     * The concrete content subtypes are the indexable ones; exercise units are never indexed.
     *
     * @param afterId  the id the previous page stopped at
     * @param pageable the page size
     * @return the next indexable lecture unit ids in ascending order
     */
    @Query("""
            SELECT lectureUnit.id
            FROM LectureUnit lectureUnit
            WHERE lectureUnit.id > :afterId
                AND TYPE(lectureUnit) IN (TextUnit, OnlineUnit, AttachmentVideoUnit)
            ORDER BY lectureUnit.id ASC
            """)
    List<Long> findIndexableUnitIdsAfter(@Param("afterId") long afterId, Pageable pageable);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.lecture.dto.LectureLearningStatisticsDTO(
                unit.lecture.id, unit.lecture.title,
                CASE WHEN TYPE(unit) = AttachmentVideoUnit THEN 'attachment' WHEN TYPE(unit) = TextUnit THEN 'text' ELSE 'online' END,
                COUNT(unit.id), SUM(CASE WHEN completion.user.id IS NOT NULL THEN 1 ELSE 0 END))
            FROM LectureUnit unit
                LEFT JOIN unit.completedUsers completion ON completion.user.id = :userId
                LEFT JOIN Attachment attachment ON attachment.attachmentVideoUnit.id = unit.id
            WHERE unit.lecture.course.id = :courseId
                AND TYPE(unit) IN (AttachmentVideoUnit, TextUnit, OnlineUnit)
                AND (COALESCE(unit.releaseDate, attachment.releaseDate) IS NULL OR COALESCE(unit.releaseDate, attachment.releaseDate) < :now)
            GROUP BY unit.lecture.id, unit.lecture.title, TYPE(unit)
            """)
    List<LectureLearningStatisticsDTO> findLearningStatistics(@Param("courseId") long courseId, @Param("userId") long userId, @Param("now") ZonedDateTime now);

    @Query("""
            SELECT lu
            FROM LectureUnit lu
            WHERE lu.id = :lectureUnitId
            """)
    Optional<LectureUnit> findById(@Param("lectureUnitId") long lectureUnitId);

    /**
     * Returns the (courseId, lectureUnitId) pairs of the text, online, and attachment/video units in the given courses
     * (the concrete content subtypes, excluding exercise units), resolving each unit's course through its lecture. Bulk:
     * all requested courses are resolved in a single query.
     *
     * @param courseIds the ids of the courses
     * @return the (courseId, unitId) pairs of the text, online, and attachment/video units
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.core.dto.CourseEntityIdDTO(lu.lecture.course.id, lu.id)
            FROM LectureUnit lu
            WHERE lu.lecture.course.id IN :courseIds
                AND TYPE(lu) IN (TextUnit, OnlineUnit, AttachmentVideoUnit)
            """)
    List<CourseEntityIdDTO> findIndexableUnitIdCourseIdPairsForCourses(@Param("courseIds") Collection<Long> courseIds);

    /**
     * Returns the (courseId, unitId) pairs of the attachment/video units in the given courses whose attachment is a PDF
     * the ingestion path would process: a {@code FILE} attachment whose link ends in {@code .pdf} in any case, on a
     * lecture that is not a tutorial lecture. These are the conditions {@code PyrisLectureUnitEligibility} applies, and
     * this query has to stay equivalent to it: the result is what slide coverage expects to find, so a unit counted here
     * that the ingestion path never processes is reported missing for as long as it exists.
     * <p>
     * The suffix is compared through {@code LOWER(...)}, the same case-insensitive check the ingestion path makes. A
     * bare {@code LIKE '%.pdf'} is not engine-agnostic: the column is {@code utf8mb4_unicode_ci} on MySQL, which matches
     * {@code .PDF} as well, while PostgreSQL compares case-sensitively and does not, so the same data would report
     * different coverage on the two supported databases. Bulk: all requested courses in a single query.
     *
     * @param courseIds the ids of the courses
     * @return the (courseId, unitId) pairs of units whose attachment is a PDF
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.core.dto.CourseEntityIdDTO(avu.lecture.course.id, avu.id)
            FROM AttachmentVideoUnit avu
            WHERE avu.lecture.course.id IN :courseIds
                AND avu.lecture.isTutorialLecture = FALSE
                AND avu.attachment IS NOT NULL
                AND avu.attachment.attachmentType = de.tum.cit.aet.artemis.lecture.domain.AttachmentType.FILE
                AND LOWER(avu.attachment.link) LIKE '%.pdf'
            """)
    List<CourseEntityIdDTO> findUnitIdCourseIdPairsWithPdfAttachmentForCourses(@Param("courseIds") Collection<Long> courseIds);

    /**
     * Returns the video sources of the attachment/video units in the given courses that have a non-blank video source on a
     * lecture that is not a tutorial lecture. The ingestion path processes a video only under these conditions and only
     * from a supported source (see {@code PyrisLectureUnitEligibility}); the source check needs the URL, so the caller
     * applies it to the returned sources. A tutorial lecture's video counted here would be reported missing permanently.
     * <p>
     * The {@code TRIM(...) <> ''} check treats an empty or space-only source as absent; it approximates the trigger's
     * {@code String.isBlank()} rather than matching it exactly, since JPQL {@code TRIM} strips only spaces (not tabs or
     * newlines), a gap that is moot for URL video sources. Bulk: all requested courses in a single query.
     *
     * @param courseIds the ids of the courses
     * @return the course, unit and video source of each unit with a video source
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.lecture.dto.LectureUnitVideoSourceDTO(avu.lecture.course.id, avu.id, avu.videoSource)
            FROM AttachmentVideoUnit avu
            WHERE avu.lecture.course.id IN :courseIds
                AND avu.lecture.isTutorialLecture = FALSE
                AND avu.videoSource IS NOT NULL
                AND TRIM(avu.videoSource) <> ''
            """)
    List<LectureUnitVideoSourceDTO> findVideoSourcesForCourses(@Param("courseIds") Collection<Long> courseIds);

    @Query("""
            SELECT lu
            FROM LectureUnit lu
                LEFT JOIN FETCH lu.competencyLinks cl
                LEFT JOIN FETCH cl.competency
                LEFT JOIN FETCH lu.exercise e
                LEFT JOIN FETCH e.competencyLinks ecl
                LEFT JOIN FETCH ecl.competency
                LEFT JOIN FETCH lu.slides
            WHERE lu.id = :lectureUnitId
            """)
    Optional<LectureUnit> findWithCompetenciesAndSlidesById(@Param("lectureUnitId") long lectureUnitId);

    @Query("""
            SELECT lu.id
            FROM LectureUnit lu
                JOIN lu.completedUsers cu
            WHERE lu.lecture.id = :lectureId
                AND cu.user.id = :userId
            """)
    Set<Long> findCompletedUnitIdsForLectureAndUser(@Param("lectureId") long lectureId, @Param("userId") long userId);

    /**
     * Finds a lecture unit by name, lecture title and course id. Currently, name duplicates are allowed but this method throws an exception if multiple lecture units with the
     * same name are found.
     *
     * @param name         the name of the lecture unit
     * @param lectureTitle the title of the lecture containing the lecture unit
     * @param courseId     the id of the course containing the lecture
     * @return the lecture unit with the given name, lecture title and course id
     * @throws NonUniqueResultException if multiple lecture units with the same name in the same lecture are found
     */
    @Query("""
            SELECT lu
            FROM LectureUnit lu
                LEFT JOIN FETCH lu.competencyLinks cl
                LEFT JOIN FETCH cl.competency
            WHERE lu.name = :name
                AND lu.lecture.title = :lectureTitle
                AND lu.lecture.course.id = :courseId
            """)
    Optional<LectureUnit> findByNameAndLectureTitleAndCourseIdWithCompetencies(@Param("name") String name, @Param("lectureTitle") String lectureTitle,
            @Param("courseId") long courseId) throws NonUniqueResultException;

    /**
     * Loads all lecture units for the given IDs together with their parent lecture in a single query.
     *
     * @param ids the IDs of the lecture units to load
     * @return the lecture units with their lectures eagerly fetched; units whose ID is not found are simply absent from the result
     */
    @Query("""
            SELECT lu
            FROM LectureUnit lu
                JOIN FETCH lu.lecture
            WHERE lu.id IN :ids
            """)
    List<LectureUnit> findAllByIdsWithLecture(@Param("ids") Collection<Long> ids);

    /**
     * Loads the versions of the material Iris has ingested for the given lecture units, used to pin citations and point-outs to the material they were generated from.
     * <p>
     * The versions are only reported once processing reached {@link ProcessingPhase#DONE}: while a unit is being reprocessed, the vector database still serves the previous
     * revision, so the live versions would not describe the material a citation or point-out was actually generated from.
     *
     * @param courseId the course whose material is available to the chat run
     * @return one entry per lecture unit in this course
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.lecture.dto.LectureUnitIngestedVersionsDTO(
                lu.id,
                CASE WHEN ps.phase = ProcessingPhase.DONE THEN ps.attachmentVersion ELSE NULL END,
                CASE WHEN ps.phase = ProcessingPhase.DONE AND t.id IS NOT NULL THEN ps.transcriptionVersion ELSE NULL END)
            FROM LectureUnit lu
                LEFT JOIN LectureUnitProcessingState ps ON ps.lectureUnit.id = lu.id
                LEFT JOIN LectureTranscription t ON t.lectureUnit.id = lu.id
                AND t.transcriptionStatus = TranscriptionStatus.COMPLETED
            WHERE lu.lecture.course.id = :courseId
            """)
    List<LectureUnitIngestedVersionsDTO> findIngestedVersionsByCourseId(@Param("courseId") long courseId);

    /**
     * Loads the versions of the material a lecture unit currently offers.
     * <p>
     * Iris citations and point-outs are pinned to the version of the material they were generated from. Fetching the current versions when they are followed — rather than
     * carrying them along with the chat — is what makes the comparison reflect the material as it is right now.
     * <p>
     * The transcription version is only reported for a {@link TranscriptionStatus#COMPLETED} transcription, because the version describes the last completed one: a run in
     * progress writes its raw segments as {@link TranscriptionStatus#PENDING} and the version only follows once the enriched result arrives. Reporting it in between would
     * let a citation of the previous video compare equal and jump to a timestamp that no longer describes what is said there — for the length of the run, or indefinitely
     * if it never completes.
     *
     * @param lectureUnitId the ID of the lecture unit
     * @return the current versions, or empty if the unit does not exist
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.lecture.dto.LectureUnitMaterialVersionsDTO(
                a.version,
                CASE WHEN t.id IS NOT NULL THEN ps.transcriptionVersion ELSE NULL END,
                CASE WHEN avu.videoSource IS NOT NULL THEN TRUE ELSE FALSE END)
            FROM LectureUnit lu
                LEFT JOIN AttachmentVideoUnit avu ON avu.id = lu.id
                LEFT JOIN avu.attachment a
                LEFT JOIN LectureUnitProcessingState ps ON ps.lectureUnit.id = lu.id
                LEFT JOIN LectureTranscription t ON t.lectureUnit.id = lu.id
                AND t.transcriptionStatus = TranscriptionStatus.COMPLETED
            WHERE lu.id = :lectureUnitId
            """)
    Optional<LectureUnitMaterialVersionsDTO> findMaterialVersionsById(@Param("lectureUnitId") long lectureUnitId);

    // An exercise unit takes its name, its release date and its visibility from its exercise.
    // The exercise unit is joined on its own: with TREAT, Hibernate turns the outer join of the exercise into an inner join, which drops the other units.
    @Query("""
            SELECT u.id,
                CASE TYPE(u) WHEN AttachmentVideoUnit THEN 'attachment' WHEN OnlineUnit THEN 'online' WHEN TextUnit THEN 'text' ELSE 'exercise' END,
                CASE WHEN TYPE(u) = ExerciseUnit THEN e.title ELSE u.name END,
                CASE WHEN TYPE(u) = ExerciseUnit THEN e.releaseDate ELSE u.releaseDate END,
                CASE TYPE(u) WHEN AttachmentVideoUnit THEN TREAT(u AS AttachmentVideoUnit).description WHEN OnlineUnit THEN TREAT(u AS OnlineUnit).description END,
                CASE TYPE(u) WHEN AttachmentVideoUnit THEN TREAT(u AS AttachmentVideoUnit).videoSource WHEN OnlineUnit THEN TREAT(u AS OnlineUnit).source END,
                CASE TYPE(u) WHEN TextUnit THEN TREAT(u AS TextUnit).content END,
                e.id, e.exerciseGroup.id IS NOT NULL, lecture.id, lecture.isTutorialLecture,
                course.id, course.title, course.shortName, course.courseInformationSharingConfiguration,
                attachment.id, attachment.name, attachment.link, attachment.releaseDate, attachment.uploadDate, attachment.version, attachment.attachmentType,
                attachment.studentVersion, attachment.displayPageNumbers
            FROM LectureUnit u
                JOIN u.lecture lecture
                JOIN lecture.course course
                LEFT JOIN ExerciseUnit exerciseUnit ON exerciseUnit.id = u.id
                LEFT JOIN exerciseUnit.exercise e
                LEFT JOIN Attachment attachment ON attachment.attachmentVideoUnit.id = u.id
            WHERE u.id = :lectureUnitId
            """)
    Optional<LectureUnitRowDTO> findRowById(long lectureUnitId);

    default LectureUnitRowDTO findRowByIdElseThrow(long lectureUnitId) {
        return getArbitraryValueElseThrow(findRowById(lectureUnitId), Long.toString(lectureUnitId));
    }

    @Query("""
            SELECT competency.id, competency.title, competency.taxonomy, link.weight, link.generatedByAi
            FROM CompetencyLectureUnitLink link
                JOIN link.competency competency
            WHERE link.lectureUnit.id = :lectureUnitId
            ORDER BY competency.id
            """)
    List<LectureUnitCompetencyLinkDTO> findCompetencyLinksById(long lectureUnitId);

    /**
     * Loads a single lecture unit together with its parent lecture (and, transitively, the lecture's course) in one query.
     * Used by the Atlas orchestrator tools, which run with no open session and must scope a unit to its course without a lazy traversal.
     *
     * @param lectureUnitId the id of the lecture unit to load
     * @return the lecture unit with its lecture eagerly fetched, or empty when no unit has the given id
     */
    @Query("""
            SELECT lu
            FROM LectureUnit lu
                JOIN FETCH lu.lecture
            WHERE lu.id = :lectureUnitId
            """)
    Optional<LectureUnit> findWithLectureById(@Param("lectureUnitId") long lectureUnitId);

    default LectureUnit findByIdWithCompetenciesAndSlidesElseThrow(long lectureUnitId) {
        return getValueElseThrow(findWithCompetenciesAndSlidesById(lectureUnitId), lectureUnitId);
    }

    default LectureUnit findByIdElseThrow(long lectureUnitId) {
        return getValueElseThrow(findById(lectureUnitId), lectureUnitId);
    }

    /**
     * Reconnects the competency links to the lecture unit to avoid issues with JPA cascading operations.
     *
     * @param lectureUnit the lecture unit whose competency links need to be reconnected
     */
    default void reconnectCompetencyLinks(LectureUnit lectureUnit) {
        if (lectureUnit.getCompetencyLinks() != null && !lectureUnit.getCompetencyLinks().isEmpty()) {
            for (var competencyLink : lectureUnit.getCompetencyLinks()) {
                // reconnect to avoid: JpaSystemException: attempted to assign id from null one-to-one property
                competencyLink.setLectureUnit(lectureUnit);
            }
        }
    }

    /**
     * @param ids items to label
     * @return unit labels and their parent lecture ids
     */
    @Query("""
            SELECT u.id, CASE WHEN TYPE(u) = ExerciseUnit THEN e.title ELSE u.name END, u.lecture.id
            FROM LectureUnit u
                LEFT JOIN TREAT(u AS ExerciseUnit).exercise e
            WHERE u.id IN :ids
            """)
    List<LectureUnitTitleDTO> findUnitTitles(@Param("ids") Collection<Long> ids);

    /**
     * @param ids cited lecture unit ids
     * @return citation labels in the same form as LectureUnit.getName(), including the linked exercise title
     */
    @Query("""
            SELECT u.id, l.title, CASE WHEN TYPE(u) = ExerciseUnit THEN e.title ELSE u.name END, l.id, l.course.id
            FROM LectureUnit u
                JOIN u.lecture l
                LEFT JOIN TREAT(u AS ExerciseUnit).exercise e
            WHERE u.id IN :ids
            """)
    List<LectureUnitCitationDTO> findCitationMetadata(@Param("ids") Collection<Long> ids);

    /**
     * @param unitId item to index
     * @return current metadata if the item is indexable
     */
    @Query("""
            SELECT u.id, l.course.id, l.id, l.title, u.name,
                CASE TYPE(u)
                    WHEN TextUnit THEN TREAT(u AS TextUnit).content
                    WHEN OnlineUnit THEN TREAT(u AS OnlineUnit).description
                    WHEN AttachmentVideoUnit THEN TREAT(u AS AttachmentVideoUnit).description
                END,
                CASE TYPE(u)
                    WHEN TextUnit THEN 'text'
                    WHEN OnlineUnit THEN 'online'
                    WHEN AttachmentVideoUnit THEN 'attachment_video'
                END,
                u.releaseDate
            FROM LectureUnit u
                JOIN u.lecture l
            WHERE u.id = :unitId
                AND TYPE(u) IN (TextUnit, OnlineUnit, AttachmentVideoUnit)
            """)
    Optional<LectureUnitSearchableEntityDTO> findLectureUnitForIndex(@Param("unitId") long unitId);

    // ExerciseUnit inherits visibility from its exercise. An unlinked exercise unit has no release restriction.
    @Query("""
            SELECT viewer.id, l.id, l.course.id, CASE WHEN TYPE(u) = ExerciseUnit THEN e.releaseDate ELSE u.releaseDate END, e.exerciseGroup.id IS NOT NULL
            FROM LectureUnit u
                LEFT JOIN u.lecture l
                LEFT JOIN ExerciseUnit eu ON eu.id = u.id
                LEFT JOIN eu.exercise e
                JOIN User viewer ON viewer.login = :login
            WHERE u.id = :unitId
            """)
    Optional<LectureUnitAccessDTO> findAccess(long unitId, String login);

    default LectureUnitAccessDTO findAccessElseThrow(long unitId, String login) {
        return getArbitraryValueElseThrow(findAccess(unitId, login), Long.toString(unitId));
    }

    @Query("""
            SELECT u.id, COALESCE(s.phase, de.tum.cit.aet.artemis.lecture.domain.ProcessingPhase.IDLE), COALESCE(s.retryCount, 0), s.startedAt, s.errorKey,
                   t.transcriptionStatus, s.currentStage, s.stageProgress, s.stageTotal, s.lastHeartbeatAt
            FROM AttachmentVideoUnit u
                LEFT JOIN LectureUnitProcessingState s ON s.lectureUnit.id = u.id
                LEFT JOIN LectureTranscription t ON t.lectureUnit.id = u.id
            WHERE u.lecture.id = :lectureId
            ORDER BY u.lectureUnitOrder
            """)
    List<LectureUnitCombinedStatusDTO> findCombinedStatuses(long lectureId);

    @Query("""
            SELECT lu.id, lu.name, lecture.title,
                CASE WHEN LENGTH(TRIM(lu.content)) > 0 THEN TRUE ELSE FALSE END,
                CASE WHEN LENGTH(TRIM(lu.description)) > 0 THEN TRUE ELSE FALSE END,
                CASE WHEN CAST(t.segments AS String) NOT IN ('[]', 'null') THEN TRUE ELSE FALSE END,
                a.attachmentType, a.link
            FROM LectureUnit lu
                JOIN lu.lecture lecture
                LEFT JOIN Attachment a ON a.attachmentVideoUnit.id = lu.id
                LEFT JOIN LectureTranscription t ON t.lectureUnit.id = lu.id
            WHERE lecture.course.id = :courseId AND TYPE(lu) IN (TextUnit, AttachmentVideoUnit)
            ORDER BY lecture.startDate NULLS LAST, lecture.id, lu.lectureUnitOrder
            """)
    List<LectureUnitMaterialDTO> findMaterialByCourseId(long courseId);

    @Query("""
            SELECT lu.id, lu.name, lu.lecture.id, lu.lecture.title, a.attachmentType, a.link, a.version
            FROM LectureUnit lu
                LEFT JOIN Attachment a ON a.attachmentVideoUnit.id = lu.id
            WHERE lu.id IN :ids
            """)
    List<LectureUnitSlideSourceDTO> findSlideSources(Collection<Long> ids);

    @Query("""
            SELECT lu.id
            FROM LectureUnit lu
            WHERE lu.lecture.course.id = :courseId
                AND lu.id IN :ids
            """)
    Set<Long> findIdsInCourse(long courseId, Collection<Long> ids);
}

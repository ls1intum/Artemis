package de.tum.cit.aet.artemis.lecture.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.dto.LecturePlaybackContextDTO;
import de.tum.cit.aet.artemis.lecture.dto.LecturePlaybackRowDTO;

@Conditional(LectureEnabled.class)
@Lazy
@Repository
public interface LecturePlaybackRepository extends ArtemisJpaRepository<LectureUnit, Long> {

    // The schedule orders lectures independently of content release. Undated lectures and tutorials have no successor.
    @Query("""
            SELECT c.id, c.onlineCourse, successor.id, successor.title
            FROM Lecture l
                JOIN l.course c
                LEFT JOIN Lecture successor ON successor.course.id = c.id
                AND NOT l.isTutorialLecture
                AND NOT successor.isTutorialLecture
                AND (COALESCE(successor.startDate, successor.endDate) > COALESCE(l.startDate, l.endDate)
                    OR (COALESCE(successor.startDate, successor.endDate) = COALESCE(l.startDate, l.endDate) AND successor.id > l.id))
            WHERE l.id = :lectureId
            ORDER BY COALESCE(successor.startDate, successor.endDate), successor.id
            LIMIT 1
            """)
    Optional<LecturePlaybackContextDTO> findPlaybackContext(long lectureId);

    // Only course exercises can supply a release date. No exam, missing or foreign exercise can supply an announcement.
    @Query("""
            SELECT u.lecture.id, u.id, CASE WHEN TYPE(u) = ExerciseUnit THEN e.releaseDate ELSE COALESCE(u.releaseDate, attachment.releaseDate) END,
                u.announceReleaseDate, e.id, video.videoSource
            FROM LectureUnit u
                LEFT JOIN ExerciseUnit exerciseUnit ON exerciseUnit.id = u.id
                LEFT JOIN exerciseUnit.exercise e
                LEFT JOIN AttachmentVideoUnit video ON video.id = u.id
                LEFT JOIN Attachment attachment ON attachment.attachmentVideoUnit.id = u.id
            WHERE u.lecture.id IN :lectureIds
                AND u.lecture.course.id = :courseId
                AND (TYPE(u) <> ExerciseUnit OR (e.course.id = :courseId AND e.exerciseGroup IS NULL))
            ORDER BY u.lecture.id, u.lectureUnitOrder, u.id
            """)
    List<LecturePlaybackRowDTO> findPlaybackRows(long courseId, Collection<Long> lectureIds);

    @Query("""
            SELECT u.lecture.id, u.id, COALESCE(u.releaseDate, a.releaseDate), u.announceReleaseDate, CAST(NULL AS Long), u.videoSource
            FROM AttachmentVideoUnit u
                LEFT JOIN u.attachment a
            WHERE u.lecture.id = :lectureId
                AND u.id = :unitId
            """)
    Optional<LecturePlaybackRowDTO> findRecording(long lectureId, long unitId);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            UPDATE LectureUnit u
            SET u.announceReleaseDate = :announce
            WHERE u.lecture.id = :lectureId
                AND u.id = :unitId
            """)
    int updateReleaseAnnouncement(long lectureId, long unitId, boolean announce);
}

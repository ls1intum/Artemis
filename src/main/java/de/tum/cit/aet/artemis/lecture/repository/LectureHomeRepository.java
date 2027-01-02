package de.tum.cit.aet.artemis.lecture.repository;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;

@Repository
@Lazy
@Conditional(LectureEnabled.class)
public interface LectureHomeRepository extends ArtemisJpaRepository<Lecture, Long> {

    // A unit becomes visible only after every configured release date has passed. Compare nullable dates explicitly so legacy undated material still uses ADDED.
    String UNIT_AND_ATTACHMENT_RELEASE = "CASE WHEN u.releaseDate IS NULL OR a.releaseDate > u.releaseDate THEN a.releaseDate ELSE u.releaseDate END";

    String RELEASE = "CASE WHEN e.releaseDate IS NULL OR (" + UNIT_AND_ATTACHMENT_RELEASE + ") > e.releaseDate THEN (" + UNIT_AND_ATTACHMENT_RELEASE + ") ELSE e.releaseDate END";

    String ADDED = "CASE WHEN u.createdDate IS NULL THEN a.uploadDate WHEN a.uploadDate > u.createdDate THEN a.uploadDate ELSE u.createdDate END";

    String ACCESSIBLE = """
            FROM Lecture l
                JOIN l.lectureUnits u
                LEFT JOIN ExerciseUnit eu ON eu.id=u.id
                LEFT JOIN eu.exercise e
                LEFT JOIN AttachmentVideoUnit av ON av.id=u.id
                LEFT JOIN av.attachment a
            WHERE l.course.id=:courseId
                AND (TYPE(u) <> ExerciseUnit OR (e.course.id=:courseId AND e.exerciseGroup IS NULL
                    AND (l.course.onlineCourse=FALSE OR EXISTS(SELECT launch.id FROM LtiResourceLaunch launch WHERE launch.exercise=e AND launch.user.id=:userId))
                    AND (e.mode=de.tum.cit.aet.artemis.exercise.domain.ExerciseMode.INDIVIDUAL OR EXISTS(SELECT t.id FROM Team t JOIN t.students m WHERE t.exercise=e AND m.id=:userId))))
            """;

    String BASE = ACCESSIBLE + """
                AND (u.releaseDate IS NULL OR u.releaseDate<=:asOf) AND (a.releaseDate IS NULL OR a.releaseDate<=:asOf)
                AND (e.releaseDate IS NULL OR e.releaseDate<=:asOf)
            """;

    String PUBLICATION = """
                CASE WHEN m.releaseDate IS NULL THEN m.addedDate
                 WHEN m.addedDate IS NULL OR m.releaseDate > m.addedDate THEN m.releaseDate ELSE m.addedDate END
            """;

    String LECTURE_UPDATES = """
            SELECT m.lectureId AS id, m.title AS title, MAX(""" + PUBLICATION + """
            ) AS publicationDate
            FROM (SELECT l.id AS lectureId, l.title AS title,\s""" + RELEASE + " AS releaseDate, " + ADDED + " AS addedDate\n" + BASE + """
            ) m
            GROUP BY m.lectureId, m.title
            """;

    record Recording(long lectureId, String lectureTitle, long unitId, @Nullable String title, String source, String revision, double position, double duration, byte[] coverage) {
    }

    // One student and one course. Never load a lecture graph, a playlist or the other students' history.
    @Query("""
            SELECT l.id, l.title, u.id, u.name, u.videoSource, p.mediaRevision, p.positionSeconds, p.durationSeconds, p.coverage
            FROM LectureUnitProgress p
                JOIN AttachmentVideoUnit u ON u.id = p.lectureUnitId
                JOIN u.lecture l
                LEFT JOIN u.attachment a
            WHERE p.userId = :userId AND l.course.id = :courseId AND NOT l.isTutorialLecture
                AND u.videoSource IS NOT NULL AND p.positionSeconds > 0 AND p.positionSeconds < p.durationSeconds - 1
                AND (u.releaseDate IS NULL OR u.releaseDate < :asOf) AND (a.releaseDate IS NULL OR a.releaseDate < :asOf)
                AND NOT EXISTS (SELECT 1 FROM LectureUnitCompletion c WHERE c.user.id = :userId AND c.lectureUnit = u)
            ORDER BY p.updatedAt DESC, p.id DESC
            LIMIT 1
            """)
    Optional<Recording> findRecordingToResume(long courseId, long userId, ZonedDateTime asOf);

    record ExerciseSession(long lectureId, String lectureTitle, long unitId, String title, long exerciseId) {
    }

    // The browser supplies only an untrusted unit ID. Reuse Home's course, release, team and LTI checks.
    @Query("""
            SELECT l.id, l.title, u.id, e.title, e.id
            """ + BASE + """
                AND NOT l.isTutorialLecture AND u.id = :exerciseUnitId AND e.id IS NOT NULL
                AND NOT EXISTS (SELECT 1 FROM LectureUnitCompletion c WHERE c.user.id = :userId AND c.lectureUnit = u)
            """)
    Optional<ExerciseSession> findExerciseToResume(long courseId, long userId, ZonedDateTime asOf, long exerciseUnitId);

    interface Item {

        long getId();

        String getTitle();

        ZonedDateTime getPublicationDate();
    }

    interface Changes {

        @Nullable
        ZonedDateTime getUnitRelease();

        @Nullable
        ZonedDateTime getAttachmentRelease();

        @Nullable
        ZonedDateTime getExerciseRelease();
    }

    @Query("""
            SELECT MIN(CASE WHEN u.releaseDate > :asOf THEN u.releaseDate END) AS unitRelease,
                MIN(CASE WHEN a.releaseDate > :asOf THEN a.releaseDate END) AS attachmentRelease,
                MIN(CASE WHEN e.releaseDate > :asOf THEN e.releaseDate END) AS exerciseRelease
            """ + ACCESSIBLE)
    Changes findChanges(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf);

    @Query(LECTURE_UPDATES + """
            ORDER BY publicationDate DESC NULLS LAST, m.lectureId
            """)
    List<Item> findMostRecent(@Param("courseId") long courseId, @Param("userId") long userId, @Param("asOf") ZonedDateTime asOf, Pageable pageable);
}

package de.tum.cit.aet.artemis.lecture.repository;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.BitSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnitProgress;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressRowDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressUpdateDTO;

@Conditional(LectureEnabled.class)
@Lazy
@Repository
public interface LectureUnitProgressRepository extends ArtemisJpaRepository<LectureUnitProgress, Long>, JpaSpecificationExecutor<LectureUnitProgress> {

    /**
     * Delete playback summaries in one statement, even on deployments without Atlas.
     *
     * @param courseId course whose student data is being reset
     */
    default void deletePlaybackByCourseId(long courseId) {
        delete((progress, query, builder) -> {
            var ids = query.subquery(Long.class);
            var unit = ids.from(LectureUnit.class);
            ids.select(unit.get("id")).where(builder.equal(unit.get("lecture").get("course").get("id"), courseId));
            return progress.get("lectureUnitId").in(ids);
        });
    }

    /**
     * @param userId    the learner whose progress to read
     * @param lectureId the requested lecture, or null for the learner's personal data export
     * @return the matching private recording summaries
     */
    @Query("""
            SELECT p.id, p.lectureUnitId, p.mediaRevision, p.positionSeconds, p.durationSeconds, p.cursorVersion, p.coverage, p.updatedAt
            FROM LectureUnitProgress p
                JOIN LectureUnit u ON u.id = p.lectureUnitId
            WHERE p.userId = :userId
                AND (:lectureId IS NULL OR u.lecture.id = :lectureId)
            """)
    List<LectureUnitProgressRowDTO> findForUser(long userId, @Nullable Long lectureId);

    /** Projection used only inside the lecture module. The client never supplies the fraction. */
    record Coverage(long userId, long unitId, String videoSource, String mediaRevision, double fraction) {

        public Coverage(long userId, long unitId, String videoSource, String mediaRevision, double duration, byte[] sections) {
            this(userId, unitId, videoSource, mediaRevision,
                    duration > 0 ? Math.clamp(LectureUnitProgressRowDTO.watchedSeconds(BitSet.valueOf(sections), duration) / duration, 0, 1) : 0);
        }
    }

    @Query("""
            SELECT new de.tum.cit.aet.artemis.lecture.repository.LectureUnitProgressRepository$Coverage(p.userId, p.lectureUnitId, u.videoSource, p.mediaRevision, p.durationSeconds, p.coverage)
            FROM LectureUnitProgress p
                JOIN AttachmentVideoUnit u ON u.id = p.lectureUnitId
                JOIN UserCourseRole ucr ON ucr.course = u.lecture.course AND ucr.user.id = p.userId AND ucr.role = STUDENT
                LEFT JOIN u.attachment a
            WHERE p.userId IN :userIds AND p.lectureUnitId IN :unitIds
                AND u.videoSource IS NOT NULL
                AND (COALESCE(u.releaseDate, a.releaseDate) IS NULL OR COALESCE(u.releaseDate, a.releaseDate) < :now)
            """)
    List<Coverage> findCoverage(Set<Long> userIds, Set<Long> unitIds, ZonedDateTime now);

    @Query("""
            SELECT p.userId
            FROM LectureUnitProgress p
                JOIN LectureUnit u ON u.id = p.lectureUnitId
                JOIN UserCourseRole ucr ON ucr.course = u.lecture.course AND ucr.user.id = p.userId AND ucr.role = STUDENT
            WHERE p.lectureUnitId = :unitId AND p.coverage <> :emptyCoverage
            """)
    Set<Long> findViewers(long unitId, byte[] emptyCoverage);

    record Checkpoint(LectureUnitProgressDTO progress, boolean refresh) {
    }

    /**
     * Write the timestamp first. The unique user/unit key makes simultaneous first plays update the same row.
     * Each writer therefore sees the preceding writer's coverage before merging, including across server nodes.
     * Recheck the recording and release after that write so a delayed checkpoint cannot replace a newer recording's summary.
     *
     * @param userId      the signed-in learner
     * @param lectureId   the lecture the learner opened
     * @param unitId      the unit playing the recording
     * @param videoSource the stored source that matched the submitted revision
     * @param checkpoint  the submitted cursor and recording version
     * @param played      validated intervals played since the previous checkpoint
     * @return the stored cursor and distinct watched time
     */
    @Transactional // ok because the checkpoint's timestamp, coverage and cursor are one modifying operation
    default Checkpoint recordCheckpoint(long userId, long lectureId, long unitId, String videoSource, LectureUnitProgressUpdateDTO checkpoint, BitSet played) {
        var now = ZonedDateTime.now(ZoneOffset.UTC);
        touchProgress(userId, unitId, checkpoint.mediaRevision(), checkpoint.duration(), new byte[0], now);
        var previous = findCurrentRecording(userId, lectureId, unitId, videoSource, now);
        if (previous.isEmpty()) {
            throw new ConflictException("The recording changed", "lectureUnit", "playbackChanged");
        }
        var merged = previous.get().merge(checkpoint, played);
        writeProgress(userId, unitId, merged.mediaRevision(), merged.position(), merged.duration(), merged.version(), merged.coverage().toByteArray());
        var saved = merged.summary();
        var before = previous.get().summary();
        boolean first = before.watchedSeconds() == 0 && saved.watchedSeconds() > 0;
        boolean crossed = Math.floor(20 * saved.watchedSeconds() / saved.duration()) != Math.floor(20 * before.watchedSeconds() / before.duration());
        // An empty final checkpoint publishes intervals deferred by the last periodic save. Replaying a range adds no credit.
        boolean publish = Boolean.TRUE.equals(checkpoint.finalCheckpoint()) && saved.watchedSeconds() > 0
                && (checkpoint.ranges().isEmpty() || saved.watchedSeconds() != before.watchedSeconds());
        return new Checkpoint(saved, first || crossed || publish);
    }

    @Modifying
    @Query("""
            INSERT INTO LectureUnitProgress (userId, lectureUnitId, mediaRevision, positionSeconds, durationSeconds, cursorVersion, coverage, updatedAt)
                VALUES (:userId, :unitId, :revision, 0.0, :duration, 0L, :emptyCoverage, :now)
                ON CONFLICT (userId, lectureUnitId) DO UPDATE
            SET updatedAt = :now
            """)
    void touchProgress(long userId, long unitId, String revision, double duration, byte[] emptyCoverage, ZonedDateTime now);

    @Query("""
            SELECT p.id, p.lectureUnitId, p.mediaRevision, p.positionSeconds, p.durationSeconds, p.cursorVersion, p.coverage, p.updatedAt
            FROM LectureUnitProgress p
                JOIN AttachmentVideoUnit u ON u.id = p.lectureUnitId
                LEFT JOIN u.attachment a
            WHERE p.userId = :userId
                AND p.lectureUnitId = :unitId
                AND u.lecture.id = :lectureId
                AND u.videoSource = :videoSource
                AND (COALESCE(u.releaseDate, a.releaseDate) IS NULL OR COALESCE(u.releaseDate, a.releaseDate) < :now)
            """)
    Optional<LectureUnitProgressRowDTO> findCurrentRecording(long userId, long lectureId, long unitId, String videoSource, ZonedDateTime now);

    @Modifying
    @Query("""
            UPDATE LectureUnitProgress p
            SET p.mediaRevision = :revision, p.positionSeconds = :positionSeconds, p.durationSeconds = :durationSeconds, p.cursorVersion = :cursorVersion, p.coverage = :coverage
            WHERE p.userId = :userId
                AND p.lectureUnitId = :unitId
            """)
    void writeProgress(long userId, long unitId, String revision, double positionSeconds, double durationSeconds, long cursorVersion, byte[] coverage);

    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM LectureUnitProgress p
            WHERE p.userId = :userId
                AND p.lectureUnitId = :unitId
                AND p.mediaRevision = :revision
            """)
    int clearProgress(long userId, long unitId, String revision);
}

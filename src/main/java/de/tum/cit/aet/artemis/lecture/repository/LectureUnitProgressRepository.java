package de.tum.cit.aet.artemis.lecture.repository;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.BitSet;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnitProgress;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressRowDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressUpdateDTO;

@Conditional(LectureEnabled.class)
@Lazy
@Repository
public interface LectureUnitProgressRepository extends ArtemisJpaRepository<LectureUnitProgress, Long> {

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
    default LectureUnitProgressDTO recordCheckpoint(long userId, long lectureId, long unitId, String videoSource, LectureUnitProgressUpdateDTO checkpoint, BitSet played) {
        var now = ZonedDateTime.now(ZoneOffset.UTC);
        touchProgress(userId, unitId, checkpoint.mediaRevision(), checkpoint.duration(), new byte[0], now);
        var previous = findCurrentRecording(userId, lectureId, unitId, videoSource, now);
        if (previous.isEmpty()) {
            throw new ConflictException("The recording changed", "lectureUnit", "playbackChanged");
        }
        var merged = previous.get().merge(checkpoint, played);
        writeProgress(userId, unitId, merged.mediaRevision(), merged.position(), merged.duration(), merged.version(), merged.coverage().toByteArray());
        return merged.summary();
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
    void clearProgress(long userId, long unitId, String revision);
}

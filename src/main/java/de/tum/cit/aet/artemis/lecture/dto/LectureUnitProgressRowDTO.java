package de.tum.cit.aet.artemis.lecture.dto;

import static de.tum.cit.aet.artemis.lecture.dto.LectureUnitProgressUpdateDTO.INTERVAL_SECONDS;

import java.time.ZonedDateTime;
import java.util.BitSet;
import java.util.StringJoiner;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.exception.ConflictException;

/** Stored coverage, never sent to the player. A replay sets the same bits, and a seek leaves the gap untouched. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LectureUnitProgressRowDTO(long historyId, long unitId, String mediaRevision, double position, double duration, long version, BitSet coverage,
        ZonedDateTime updatedAt) {

    /** Database projection. The in-memory value uses content equality and never exposes the stored byte array. */
    public LectureUnitProgressRowDTO(long historyId, long unitId, String mediaRevision, double position, double duration, long version, byte[] coverage, ZonedDateTime updatedAt) {
        this(historyId, unitId, mediaRevision, position, duration, version, BitSet.valueOf(coverage), updatedAt);
    }

    // Reserve 18 of JavaScript's 53 exact integer bits for the cursor. This leaves 35 for the history row ID.
    // At 20-second checkpoints the counter repeats after 60 days of continuous playback of the same recording.
    private static final long VERSIONS_PER_HISTORY = 1L << 18;

    /**
     * A stale checkpoint can contribute coverage but cannot move the cursor, even when its position is farther ahead.
     *
     * @param checkpoint the submitted position and recording version
     * @param played     a new set of validated ten-second intervals, extended in place with previous coverage
     * @return the summary to store
     */
    public LectureUnitProgressRowDTO merge(LectureUnitProgressUpdateDTO checkpoint, BitSet played) {
        boolean sameRecording = mediaRevision.equals(checkpoint.mediaRevision());
        long currentVersion = sameRecording ? version : 0;
        // A cleared history gets a new row when playback resumes. Only concurrent first saves can use zero.
        if (checkpoint.version() > currentVersion || (checkpoint.version() > 0 && checkpoint.version() / VERSIONS_PER_HISTORY != historyId)) {
            throw new ConflictException("Reload the recording before saving progress", "lectureUnit", "playbackChanged");
        }
        if (sameRecording) {
            played.or(coverage);
        }
        boolean current = checkpoint.version() == currentVersion;
        double newDuration = current ? checkpoint.duration() : duration;
        int end = (int) Math.ceil(newDuration / INTERVAL_SECONDS);
        if (played.length() > end) {
            played.clear(end, played.length());
        }
        long nextVersion = current ? historyId * VERSIONS_PER_HISTORY + (currentVersion + 1) % VERSIONS_PER_HISTORY : currentVersion;
        return new LectureUnitProgressRowDTO(historyId, unitId, checkpoint.mediaRevision(), current ? checkpoint.position() : position, newDuration, nextVersion, played,
                updatedAt);
    }

    /** @return the precise resume position and the estimated duration of distinct intervals played */
    public LectureUnitProgressDTO summary() {
        return new LectureUnitProgressDTO(position, duration, version, watchedSeconds(coverage, duration), updatedAt);
    }

    /**
     * @param coverage distinct watched intervals
     * @param duration length of the recording in seconds
     * @return the watched duration, counting the last interval only up to the end of the video
     */
    public static double watchedSeconds(BitSet coverage, double duration) {
        int intervals = (int) Math.ceil(duration / INTERVAL_SECONDS);
        double watched = (double) coverage.cardinality() * INTERVAL_SECONDS;
        if (coverage.get(intervals - 1)) {
            watched -= (double) intervals * INTERVAL_SECONDS - duration;
        }
        return watched;
    }

    /** @return the stored intervals as contiguous ranges in seconds for the personal data export */
    public String playedRanges() {
        var ranges = new StringJoiner(", ");
        int start = coverage.nextSetBit(0);
        while (start >= 0) {
            int end = coverage.nextClearBit(start);
            int endSeconds = end * INTERVAL_SECONDS;
            ranges.add(start * INTERVAL_SECONDS + "-" + (endSeconds > duration ? Double.toString(duration) : Integer.toString(endSeconds)));
            start = coverage.nextSetBit(end);
        }
        return ranges.toString();
    }
}

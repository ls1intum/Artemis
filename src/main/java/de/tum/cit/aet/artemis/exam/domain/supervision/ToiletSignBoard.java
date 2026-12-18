package de.tum.cit.aet.artemis.exam.domain.supervision;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * The toilet signs of an exam, kept in distributed memory for one exam day.
 * <p>
 * Only groups that differ from the default are stored. A room in no stored group is a free group of its own.
 *
 * @param examId     the id of the exam
 * @param generation when the board was created, in milliseconds since the epoch; a board created after an expiry or a restart starts a newer generation
 * @param revision   the number of changes within the generation, so clients can drop a board older than the one they show
 * @param roomIds    the rooms assigned to the exam when the board was stored, sorted; a different assignment counts as a change
 * @param groups     the stored groups, ordered by their smallest room id
 */
public record ToiletSignBoard(long examId, long generation, long revision, List<Long> roomIds, List<ToiletSignGroup> groups) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}

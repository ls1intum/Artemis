package de.tum.cit.aet.artemis.exam.service.supervision;

import static de.tum.cit.aet.artemis.exam.web.ExamWebsocketTopics.EXAM_SUPERVISION_TOILET_SIGNS;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.communication.service.WebsocketMessagingService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;
import de.tum.cit.aet.artemis.core.service.distributed.api.map.DistributedMap;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.supervision.ToiletSignBoard;
import de.tum.cit.aet.artemis.exam.domain.supervision.ToiletSignGroup;
import de.tum.cit.aet.artemis.exam.domain.supervision.ToiletSignStatus;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomForDistributionDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignBoardDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignGroupDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRoomRepository;

/**
 * Keeps the toilet signs of the rooms of an exam in step.
 * <p>
 * Rooms that share toilets form a group, and all signs of a group show the same state. The room that sets the toilets to occupied holds
 * the lock of its group: only that room may free them again, unless an editor releases the lock. Closing applies to the whole group.
 * <p>
 * The signs live in distributed memory shared by all server nodes and expire twelve hours after the last change, so they last one exam
 * day and need no database table. Every change runs under a cluster-wide lock of the exam, so two rooms that set the toilets to occupied
 * at the same moment cannot both get them. After a change the whole board goes out over the websocket.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamToiletSignService {

    private static final String ENTITY_NAME = "examToiletSign";

    private static final String BOARDS = "exam-toilet-signs";

    private static final Duration BOARD_TIME_TO_LIVE = Duration.ofHours(12);

    /**
     * A change of a board takes milliseconds, so a lock held for longer belongs to a node that is stuck.
     */
    private static final Duration LOCK_WAIT = Duration.ofSeconds(5);

    private static final Comparator<ToiletSignGroup> BY_SMALLEST_ROOM = Comparator.comparing(group -> group.roomIds().getFirst());

    private final DistributedDataProvider distributedDataProvider;

    private final DistributedMap<Long, ToiletSignBoard> boards;

    private final ExamRoomRepository examRoomRepository;

    private final WebsocketMessagingService websocketMessagingService;

    public ExamToiletSignService(DistributedDataProvider distributedDataProvider, ExamRoomRepository examRoomRepository, WebsocketMessagingService websocketMessagingService) {
        this.distributedDataProvider = distributedDataProvider;
        this.boards = distributedDataProvider.getExpiringMap(BOARDS, BOARD_TIME_TO_LIVE);
        this.examRoomRepository = examRoomRepository;
        this.websocketMessagingService = websocketMessagingService;
    }

    /**
     * The result of releasing the lock of a group.
     *
     * @param board                    the board after the release
     * @param releasedLockHolderRoomId the room that held the lock, or {@code null} if the toilets were not occupied
     */
    public record LockRelease(ExamToiletSignBoardDTO board, @Nullable Long releasedLockHolderRoomId) {
    }

    /**
     * Gets the toilet signs of all rooms of an exam.
     *
     * @param examId the id of the exam
     * @return the board, with every room of the exam in exactly one group
     */
    public ExamToiletSignBoardDTO getBoard(long examId) {
        ToiletSignBoard board = currentBoard(examId);
        return toDTO(board, groupsOf(board, roomIdsOf(examId)));
    }

    /**
     * Sets the state of the toilet signs in the group of a room.
     *
     * @param examId the id of the exam
     * @param roomId the id of the room that sets the state, which has to be assigned to the exam
     * @param status the new state
     * @return the board after the change
     * @throws EntityNotFoundException if the room is not assigned to the exam
     * @throws ConflictException       if another room holds the lock, or the toilets are closed and the room sets them to occupied
     */
    public ExamToiletSignBoardDTO setStatus(long examId, long roomId, ToiletSignStatus status) {
        return change(examId, roomId, groups -> replaceGroupOf(groups, roomId, group -> withStatus(group, roomId, status))).board();
    }

    /**
     * Frees the toilets of a group whose lock a room forgot to release.
     *
     * @param examId the id of the exam
     * @param roomId the id of any room of the group, which has to be assigned to the exam
     * @return the board after the release and the room that held the lock
     * @throws EntityNotFoundException if the room is not assigned to the exam
     */
    public LockRelease releaseLock(long examId, long roomId) {
        Change change = change(examId, roomId, groups -> replaceGroupOf(groups, roomId, group -> group.status() == ToiletSignStatus.OCCUPIED ? free(group.roomIds()) : group));
        return new LockRelease(change.board(), groupOf(change.before(), roomId).lockHolderRoomId());
    }

    /**
     * Makes a room share its toilets with the given rooms. The rooms leave their previous groups.
     *
     * @param examId        the id of the exam
     * @param roomId        the id of the room, which has to be assigned to the exam
     * @param syncedRoomIds the other rooms of the new group; an empty list takes the room out of its group
     * @return the board after the change
     * @throws EntityNotFoundException  if the room is not assigned to the exam
     * @throws BadRequestAlertException if one of the synced rooms is not assigned to the exam
     * @throws ConflictException        if the toilets of an affected group are not free
     */
    public ExamToiletSignBoardDTO syncRooms(long examId, long roomId, List<Long> syncedRoomIds) {
        List<Long> selected = Stream.concat(Stream.of(roomId), syncedRoomIds.stream()).distinct().sorted().toList();
        return change(examId, roomId, groups -> regroup(groups, selected)).board();
    }

    private record Change(List<ToiletSignGroup> before, ExamToiletSignBoardDTO board) {
    }

    private Change change(long examId, long roomId, UnaryOperator<List<ToiletSignGroup>> rule) {
        List<Long> roomIds = roomIdsOf(examId);
        if (!roomIds.contains(roomId)) {
            throw new EntityNotFoundException("ExamRoom", roomId);
        }
        DistributedLock lock = distributedDataProvider.getLock(BOARDS + ":" + examId);
        if (!lock.tryLock(LOCK_WAIT)) {
            throw new ConflictException("The toilet signs of the exam are being changed elsewhere", ENTITY_NAME, "toiletSignsBusy");
        }
        ToiletSignBoard board;
        List<ToiletSignGroup> before;
        List<ToiletSignGroup> after;
        boolean changed;
        try {
            board = currentBoard(examId);
            before = groupsOf(board, roomIds);
            after = rule.apply(before);
            changed = !after.equals(before);
            if (changed) {
                board = new ToiletSignBoard(examId, board.revision() + 1, after.stream().filter(group -> !isDefault(group)).toList());
                // put, not replace, because only put renews the time to live
                boards.put(examId, board, BOARD_TIME_TO_LIVE);
            }
        }
        finally {
            lock.unlock();
        }
        ExamToiletSignBoardDTO boardDTO = toDTO(board, after);
        if (changed) {
            websocketMessagingService.sendMessage(EXAM_SUPERVISION_TOILET_SIGNS.at(examId), boardDTO);
        }
        return new Change(before, boardDTO);
    }

    private ToiletSignBoard currentBoard(long examId) {
        ToiletSignBoard board = boards.get(examId);
        return board != null ? board : new ToiletSignBoard(examId, 0, List.of());
    }

    private List<Long> roomIdsOf(long examId) {
        return examRoomRepository.findAllForDistributionByExamId(examId).stream().map(ExamRoomForDistributionDTO::id).distinct().sorted().toList();
    }

    /**
     * Expands the stored groups to cover every room of the exam. Rooms that are no longer assigned to the exam are left out.
     */
    private static List<ToiletSignGroup> groupsOf(ToiletSignBoard board, List<Long> roomIds) {
        Set<Long> ungrouped = new HashSet<>(roomIds);
        List<ToiletSignGroup> groups = new ArrayList<>();
        for (ToiletSignGroup group : board.groups()) {
            List<Long> assigned = group.roomIds().stream().filter(ungrouped::contains).toList();
            if (!assigned.isEmpty()) {
                groups.add(new ToiletSignGroup(assigned, group.status(), group.lockHolderRoomId()));
                assigned.forEach(ungrouped::remove);
            }
        }
        roomIds.stream().filter(ungrouped::contains).forEach(roomId -> groups.add(free(List.of(roomId))));
        groups.sort(BY_SMALLEST_ROOM);
        return groups;
    }

    private static ToiletSignGroup withStatus(ToiletSignGroup group, long roomId, ToiletSignStatus status) {
        return switch (status) {
            case OCCUPIED -> switch (group.status()) {
                case FREE -> new ToiletSignGroup(group.roomIds(), ToiletSignStatus.OCCUPIED, roomId);
                case OCCUPIED -> requireLockHolder(group, roomId);
                case CLOSED -> throw new ConflictException("The toilets are closed", ENTITY_NAME, "toiletsClosed");
            };
            case FREE -> switch (group.status()) {
                case FREE -> group;
                case OCCUPIED -> free(requireLockHolder(group, roomId).roomIds());
                case CLOSED -> free(group.roomIds());
            };
            case CLOSED -> new ToiletSignGroup(group.roomIds(), ToiletSignStatus.CLOSED, null);
        };
    }

    private static ToiletSignGroup requireLockHolder(ToiletSignGroup group, long roomId) {
        if (group.lockHolderRoomId() == null || group.lockHolderRoomId() != roomId) {
            throw new ConflictException("Another room holds the lock of the toilets", ENTITY_NAME, "lockedByOtherRoom");
        }
        return group;
    }

    private static List<ToiletSignGroup> regroup(List<ToiletSignGroup> groups, List<Long> selected) {
        if (!groups.stream().flatMap(group -> group.roomIds().stream()).toList().containsAll(selected)) {
            throw new BadRequestAlertException("A synced room does not belong to the exam", ENTITY_NAME, "roomNotInExam");
        }
        List<ToiletSignGroup> affected = groups.stream().filter(group -> group.roomIds().stream().anyMatch(selected::contains)).toList();
        if (affected.stream().anyMatch(group -> group.status() != ToiletSignStatus.FREE)) {
            throw new ConflictException("Rooms can only change their group while its toilets are free", ENTITY_NAME, "groupNotFree");
        }
        List<ToiletSignGroup> next = new ArrayList<>(groups.stream().filter(group -> !affected.contains(group)).toList());
        for (ToiletSignGroup group : affected) {
            List<Long> remaining = group.roomIds().stream().filter(id -> !selected.contains(id)).toList();
            if (!remaining.isEmpty()) {
                next.add(free(remaining));
            }
        }
        next.add(free(selected));
        next.sort(BY_SMALLEST_ROOM);
        return next;
    }

    private static List<ToiletSignGroup> replaceGroupOf(List<ToiletSignGroup> groups, long roomId, UnaryOperator<ToiletSignGroup> change) {
        return groups.stream().map(group -> group.roomIds().contains(roomId) ? change.apply(group) : group).toList();
    }

    private static ToiletSignGroup groupOf(List<ToiletSignGroup> groups, long roomId) {
        return groups.stream().filter(group -> group.roomIds().contains(roomId)).findFirst().orElseThrow();
    }

    private static ToiletSignGroup free(List<Long> roomIds) {
        return new ToiletSignGroup(roomIds, ToiletSignStatus.FREE, null);
    }

    private static boolean isDefault(ToiletSignGroup group) {
        return group.roomIds().size() == 1 && group.status() == ToiletSignStatus.FREE;
    }

    private static ExamToiletSignBoardDTO toDTO(ToiletSignBoard board, List<ToiletSignGroup> groups) {
        return new ExamToiletSignBoardDTO(board.examId(), board.revision(), groups.stream().map(ExamToiletSignGroupDTO::from).toList());
    }
}

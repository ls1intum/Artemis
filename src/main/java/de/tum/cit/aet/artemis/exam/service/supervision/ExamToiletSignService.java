package de.tum.cit.aet.artemis.exam.service.supervision;

import static de.tum.cit.aet.artemis.exam.web.ExamWebsocketTopics.EXAM_SUPERVISION_TOILET_SIGNS;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.communication.service.WebsocketMessagingService;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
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
 * day and need no database table. A board created after an expiry or a restart starts a new generation, so clients replace the board
 * they show although its revision counts from zero again. A new assignment of rooms to the exam counts as a change as well, so an answer
 * computed for the old rooms is older than one computed for the new rooms. Every change runs under a cluster-wide lock of the exam, so two rooms that set the toilets to occupied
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
     * Gets the toilet signs of all rooms of an exam.
     *
     * @param examId the id of the exam
     * @return the board, with every room of the exam in exactly one group
     */
    public ExamToiletSignBoardDTO getBoard(long examId) {
        List<Long> roomIds = roomIdsOf(examId);
        ToiletSignBoard board = boards.get(examId);
        if (board == null || !isCurrent(board, roomIds)) {
            board = storeCurrentBoard(examId);
        }
        return toDTO(board, groupsOf(board, board.roomIds()));
    }

    /**
     * Stores a missing or outdated board under the lock of the exam, so a change that still holds the board it read before cannot store it over the
     * new one.
     *
     * @throws ServiceUnavailableAlertException if a change holds the lock for too long; the board cannot be read reliably then, and the client retries
     */
    private ToiletSignBoard storeCurrentBoard(long examId) {
        DistributedLock lock = distributedDataProvider.getLock(BOARDS + ":" + examId);
        if (!lock.tryLock(LOCK_WAIT)) {
            throw new ServiceUnavailableAlertException("The toilet signs of the exam are being changed elsewhere", ENTITY_NAME, "toiletSignsBusy");
        }
        try {
            return currentBoard(examId, roomIdsOf(examId));
        }
        finally {
            lock.unlock();
        }
    }

    /**
     * Sets the state of the toilet signs in the group of a room.
     *
     * @param examId the id of the exam
     * @param roomId the id of the room that sets the state, which has to be assigned to the exam
     * @param status the new state
     * @return the board after the change
     * @throws EntityNotFoundException          if the room is not assigned to the exam
     * @throws ConflictException                if another room holds the lock, or the toilets are closed and the room sets them to occupied
     * @throws ServiceUnavailableAlertException if the rooms of the exam are being distributed, so the change can be repeated
     */
    public ExamToiletSignBoardDTO setStatus(long examId, long roomId, ToiletSignStatus status) {
        return change(examId, roomId, groups -> replaceGroupOf(groups, roomId, group -> withStatus(group, roomId, status)));
    }

    /**
     * Frees the toilets of a group whose lock a room forgot to release.
     * <p>
     * {@code beforeRelease} runs with the room that holds the lock before the release is stored, so a failure in it, such as a failed audit
     * write, leaves the lock in place and the release can be repeated.
     *
     * @param examId        the id of the exam
     * @param roomId        the id of any room of the group, which has to be assigned to the exam
     * @param beforeRelease called with the room that holds the lock, only if the toilets are occupied
     * @return the board after the release
     * @throws EntityNotFoundException if the room is not assigned to the exam
     */
    public ExamToiletSignBoardDTO releaseLock(long examId, long roomId, LongConsumer beforeRelease) {
        return change(examId, roomId, groups -> replaceGroupOf(groups, roomId, group -> {
            if (group.status() != ToiletSignStatus.OCCUPIED) {
                return group;
            }
            beforeRelease.accept(group.lockHolderRoomId());
            return free(group.roomIds());
        }));
    }

    /**
     * Makes a room share its toilets with the given rooms. The rooms leave their previous groups.
     *
     * @param examId        the id of the exam
     * @param roomId        the id of the room, which has to be assigned to the exam
     * @param syncedRoomIds the other rooms of the new group; an empty list takes the room out of its group
     * @param generation    the generation of the board the rooms were chosen on
     * @param revision      the revision of the board the rooms were chosen on
     * @return the board after the change
     * @throws EntityNotFoundException  if the room is not assigned to the exam
     * @throws BadRequestAlertException if one of the synced rooms is not assigned to the exam
     * @throws ConflictException        if the toilets of an affected group are not free, or if the board changed since the rooms were chosen
     */
    public ExamToiletSignBoardDTO syncRooms(long examId, long roomId, List<Long> syncedRoomIds, long generation, long revision) {
        List<Long> selected = Stream.concat(Stream.of(roomId), syncedRoomIds.stream()).distinct().sorted().toList();
        // the request replaces the whole group, so a group changed by another window in the meantime would lose that change
        return change(examId, roomId, board -> {
            if (board.generation() != generation || board.revision() != revision) {
                throw new ConflictException("The toilet signs changed since the rooms were chosen", ENTITY_NAME, "boardChanged");
            }
        }, groups -> regroup(groups, selected));
    }

    private ExamToiletSignBoardDTO change(long examId, long roomId, UnaryOperator<List<ToiletSignGroup>> rule) {
        return change(examId, roomId, board -> {
        }, rule);
    }

    private ExamToiletSignBoardDTO change(long examId, long roomId, Consumer<ToiletSignBoard> checkBoard, UnaryOperator<List<ToiletSignGroup>> rule) {
        DistributedLock lock = distributedDataProvider.getLock(BOARDS + ":" + examId);
        if (!lock.tryLock(LOCK_WAIT)) {
            throw new ConflictException("The toilet signs of the exam are being changed elsewhere", ENTITY_NAME, "toiletSignsBusy");
        }
        ToiletSignBoard board;
        List<ToiletSignGroup> before;
        List<ToiletSignGroup> after;
        boolean changed;
        try {
            List<Long> assignedRoomIds = roomIdsOf(examId);
            // a distribution between deleting and saving the room assignments leaves the rooms unknown, so no change is checked against them
            if (assignedRoomIds.isEmpty()) {
                throw new ServiceUnavailableAlertException("The rooms of the exam are being distributed", ENTITY_NAME, "toiletSignsBusy");
            }
            if (!assignedRoomIds.contains(roomId)) {
                throw new EntityNotFoundException("ExamRoom", roomId);
            }
            board = currentBoard(examId, assignedRoomIds);
            checkBoard.accept(board);
            before = groupsOf(board, board.roomIds());
            after = rule.apply(before);
            changed = !after.equals(before);
            if (changed) {
                board = new ToiletSignBoard(examId, board.generation(), board.revision() + 1, board.roomIds(), after.stream().filter(group -> !isDefault(group)).toList());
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
        return boardDTO;
    }

    /**
     * Gets the stored board for the rooms assigned to the exam now, which the caller read while holding the lock of the exam.
     * <p>
     * A missing board is created with a new generation, and a board stored for other rooms gets the next revision. Rooms that left the exam also
     * leave their groups, so a room that is assigned again starts as a free group of its own, whatever happened to the board in between. Either is stored right away, so every
     * node and every read sees the same version, and sent like a change, because connected clients may still show the board that expired or a room
     * that left the exam.
     */
    private ToiletSignBoard currentBoard(long examId, List<Long> roomIds) {
        ToiletSignBoard stored = boards.get(examId);
        if (stored != null && isCurrent(stored, roomIds)) {
            return stored;
        }
        ToiletSignBoard current = stored == null ? new ToiletSignBoard(examId, System.currentTimeMillis(), 0, roomIds, List.of())
                : new ToiletSignBoard(examId, stored.generation(), stored.revision() + 1, roomIds, storedGroupsOf(stored, roomIds));
        boards.put(examId, current, BOARD_TIME_TO_LIVE);
        websocketMessagingService.sendMessage(EXAM_SUPERVISION_TOILET_SIGNS.at(examId), toDTO(current, groupsOf(current, roomIds)));
        return current;
    }

    /**
     * Whether a stored board fits the rooms assigned to the exam now. A new distribution deletes all room assignments before it saves the new ones, so
     * an exam without rooms says nothing about the rooms it will have; storing that moment would erase every group and its state.
     */
    private static boolean isCurrent(ToiletSignBoard board, List<Long> roomIds) {
        return roomIds.isEmpty() || board.roomIds().equals(roomIds);
    }

    private List<Long> roomIdsOf(long examId) {
        return examRoomRepository.findAllForDistributionByExamId(examId).stream().map(ExamRoomForDistributionDTO::id).distinct().sorted().toList();
    }

    /**
     * Expands the stored groups to cover every room of the exam. Rooms that are no longer assigned to the exam are left out. A group whose lock holder
     * left is free again, because no remaining room could set it free.
     */
    private static List<ToiletSignGroup> groupsOf(ToiletSignBoard board, List<Long> roomIds) {
        Set<Long> ungrouped = new HashSet<>(roomIds);
        List<ToiletSignGroup> groups = new ArrayList<>();
        for (ToiletSignGroup group : board.groups()) {
            List<Long> assigned = group.roomIds().stream().filter(ungrouped::contains).toList();
            if (!assigned.isEmpty()) {
                boolean holderLeft = group.lockHolderRoomId() != null && !assigned.contains(group.lockHolderRoomId());
                groups.add(holderLeft ? free(assigned) : new ToiletSignGroup(assigned, group.status(), group.lockHolderRoomId()));
                assigned.forEach(ungrouped::remove);
            }
        }
        roomIds.stream().filter(ungrouped::contains).forEach(roomId -> groups.add(free(List.of(roomId))));
        groups.sort(BY_SMALLEST_ROOM);
        return groups;
    }

    /**
     * The groups to store for the given rooms: the stored groups without rooms that left the exam, and without groups that became a free single room.
     */
    private static List<ToiletSignGroup> storedGroupsOf(ToiletSignBoard board, List<Long> roomIds) {
        return groupsOf(board, roomIds).stream().filter(group -> !isDefault(group)).toList();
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

    private static ToiletSignGroup free(List<Long> roomIds) {
        return new ToiletSignGroup(roomIds, ToiletSignStatus.FREE, null);
    }

    private static boolean isDefault(ToiletSignGroup group) {
        return group.roomIds().size() == 1 && group.status() == ToiletSignStatus.FREE;
    }

    private static ExamToiletSignBoardDTO toDTO(ToiletSignBoard board, List<ToiletSignGroup> groups) {
        return new ExamToiletSignBoardDTO(board.examId(), board.generation(), board.revision(), groups.stream().map(ExamToiletSignGroupDTO::from).toList());
    }
}

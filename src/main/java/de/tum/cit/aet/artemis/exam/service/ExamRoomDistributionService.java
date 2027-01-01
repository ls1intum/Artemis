package de.tum.cit.aet.artemis.exam.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.validation.constraints.NotEmpty;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamUser;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoom;
import de.tum.cit.aet.artemis.exam.domain.room.LayoutStrategy;
import de.tum.cit.aet.artemis.exam.dto.room.AttendanceCheckerAppExamInformationDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamDistributionCapacityDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomForDistributionDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamSeatDTO;
import de.tum.cit.aet.artemis.exam.dto.room.SeatsOfExamRoomDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRepository;
import de.tum.cit.aet.artemis.exam.repository.ExamRoomExamAssignmentRepository;
import de.tum.cit.aet.artemis.exam.repository.ExamRoomRepository;
import de.tum.cit.aet.artemis.exam.repository.ExamUserRepository;

/**
 * Service Implementation for managing distributions of exam users to exam rooms in an exam.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamRoomDistributionService {

    private static final String ENTITY_NAME = "examRoomDistributionService";

    /**
     * The room and the seat that belong to the names stored in an exam user.
     */
    private record PlannedSeat(ExamRoom room, ExamSeatDTO seat) {
    }

    private final ExamRepository examRepository;

    private final ExamRoomRepository examRoomRepository;

    private final ExamRoomService examRoomService;

    private final ExamRoomExamAssignmentRepository examRoomExamAssignmentRepository;

    private final ExamUserRepository examUserRepository;

    public ExamRoomDistributionService(ExamRepository examRepository, ExamRoomRepository examRoomRepository, ExamRoomService examRoomService,
            ExamRoomExamAssignmentRepository examRoomExamAssignmentRepository, ExamUserRepository examUserRepository) {
        this.examRepository = examRepository;
        this.examRoomRepository = examRoomRepository;
        this.examRoomService = examRoomService;
        this.examRoomExamAssignmentRepository = examRoomExamAssignmentRepository;
        this.examUserRepository = examUserRepository;
    }

    /**
     * Calculates the usable seats of all rooms, both for the default, and the largest layouts, while respecting the reserve factor
     *
     * @param examRoomIds   The ids of the rooms to distribute to
     * @param reserveFactor Percentage of seats that should not be included
     * @return Information regarding the combined default and maximum room capacities
     */
    public ExamDistributionCapacityDTO getDistributionCapacitiesByIds(@NonNull Set<Long> examRoomIds, double reserveFactor) {
        final Set<ExamRoom> examRoomsForExam = examRoomRepository.findAllWithEagerLayoutStrategiesByIdIn(examRoomIds);

        return getDistributionCapacities(examRoomsForExam, reserveFactor);
    }

    private ExamDistributionCapacityDTO getDistributionCapacities(@NonNull Set<ExamRoom> examRooms, double reserveFactor) {
        final int numberOfDefaultUsableSeats = examRooms.stream()
                .mapToInt(examRoom -> examRoomService.getSizeAfterApplyingReserveFactor(examRoomService.getDefaultLayoutStrategyOrElseThrow(examRoom).getCapacity(), reserveFactor))
                .sum();

        final int numberOfMaximumUsableSeats = examRooms.stream().map(examRoom -> examRoom.getLayoutStrategies().stream().max(Comparator.comparingInt(LayoutStrategy::getCapacity)))
                .mapToInt(layoutStrategy -> layoutStrategy.map(strategy -> examRoomService.getSizeAfterApplyingReserveFactor(strategy.getCapacity(), reserveFactor)).orElse(0))
                .sum();

        return new ExamDistributionCapacityDTO(numberOfDefaultUsableSeats, numberOfMaximumUsableSeats);
    }

    /**
     * Distribute all students who are registered for a given exam across a selection of rooms.
     * Existing planned seats and room assignments are replaced.
     *
     * @param examId                The exam
     * @param examRoomIds           The ids of the rooms to distribute to, ordered, no duplicates
     * @param useOnlyDefaultLayouts if we want to only use 'default' layouts
     * @param reserveFactor         Percentage of seats that should not be included
     * @throws BadRequestAlertException if the capacity doesn't suffice to seat the students
     */
    public void distributeRegisteredStudents(long examId, @NotEmpty List<Long> examRoomIds, boolean useOnlyDefaultLayouts, double reserveFactor) {
        examRoomIds = examRoomIds.stream().distinct().toList();

        final Exam exam = examRepository.findByIdElseThrow(examId);
        final Set<ExamRoom> examRoomsForExam = examRoomRepository.findAllWithEagerLayoutStrategiesByIdIn(Set.copyOf(examRoomIds));

        ExamDistributionCapacityDTO capacities = getDistributionCapacities(examRoomsForExam, reserveFactor);
        int numberOfExamUsers = Math.toIntExact(examUserRepository.countByExamId(examId));

        boolean defaultLayoutsSuffice = capacities.combinedDefaultCapacity() >= numberOfExamUsers;
        if (!defaultLayoutsSuffice && useOnlyDefaultLayouts) {
            throw new BadRequestAlertException("Not enough seats available in the selected rooms", ENTITY_NAME, "notEnoughExamSeats",
                    Map.of("numberOfUsableSeats", capacities.combinedDefaultCapacity(), "numberOfExamUsers", numberOfExamUsers));
        }

        boolean maxLayoutsSuffice = capacities.combinedMaximumCapacity() >= numberOfExamUsers;
        if (!maxLayoutsSuffice) {
            throw new BadRequestAlertException("Not enough seats available in the selected rooms", ENTITY_NAME, "notEnoughExamSeats",
                    Map.of("numberOfUsableSeats", capacities.combinedMaximumCapacity(), "numberOfExamUsers", numberOfExamUsers));
        }

        List<ExamRoom> orderedExamRooms = getOrderedExamRooms(examRoomsForExam, examRoomIds);
        var seats = defaultLayoutsSuffice ? defaultSeats(orderedExamRooms, reserveFactor) : alternativeSeats(orderedExamRooms, reserveFactor, numberOfExamUsers);
        examRoomExamAssignmentRepository.publishSeatingPlan(exam, orderedExamRooms, () -> examUserRepository.assignPlannedSeats(examId, seats));
    }

    private List<ExamRoom> getOrderedExamRooms(Set<ExamRoom> examRooms, List<Long> examRoomIds) {
        Map<Long, ExamRoom> roomById = examRooms.stream().collect(Collectors.toMap(ExamRoom::getId, Function.identity()));

        return examRoomIds.stream().map(roomById::get).toList();
    }

    /**
     * This function assumes that the default layout capacity of each room does suffice.
     *
     * @param examRoomsForExam all exam rooms that students of this exam can be distributed to
     * @param reserveFactor    Percentage of seats that should not be included
     * @return usable seats in room order
     */
    private SequencedMap<String, List<ExamSeatDTO>> defaultSeats(List<ExamRoom> examRoomsForExam, double reserveFactor) {
        SequencedMap<String, List<ExamSeatDTO>> roomNumberToUsableSeatsDefaultLayout = new LinkedHashMap<>();
        for (ExamRoom examRoom : examRoomsForExam) {
            roomNumberToUsableSeatsDefaultLayout.put(examRoom.getRoomNumber(), examRoomService.getDefaultUsableSeats(examRoom, reserveFactor));
        }

        return roomNumberToUsableSeatsDefaultLayout;
    }

    /**
     * This function assumes that the default layout capacity of each room doesn't suffice, and attempts to find a
     * selection of layouts that would allow to seat all students and also minimizes the wasted space.
     * <p>
     * This function assumes that there is at least one valid layout combination, so that all students fit.
     *
     * @param examRoomsForExam  all exam rooms that students of this exam can be distributed to
     * @param numberOfExamUsers number of registrations used to select the layouts
     * @param reserveFactor     Percentage of seats that should not be included
     * @return usable seats for the selected layouts in room order
     */
    private SequencedMap<String, List<ExamSeatDTO>> alternativeSeats(List<ExamRoom> examRoomsForExam, double reserveFactor, int numberOfExamUsers) {

        Map<Long, LayoutStrategy> layoutStrategyToBeUsedByRoomId = getBestLayoutPerRoomCombination(Set.copyOf(examRoomsForExam), numberOfExamUsers, reserveFactor);

        SequencedMap<String, List<ExamSeatDTO>> roomNumberToUsableSeats = new LinkedHashMap<>();
        for (ExamRoom examRoom : examRoomsForExam) {
            LayoutStrategy layoutStrategyForThisRoom = layoutStrategyToBeUsedByRoomId.get(examRoom.getId());
            List<ExamSeatDTO> seatsForThisStrategy = examRoomService.getUsableSeatsForLayout(examRoom, layoutStrategyForThisRoom, reserveFactor);

            roomNumberToUsableSeats.put(examRoom.getRoomNumber(), seatsForThisStrategy);
        }

        return roomNumberToUsableSeats;
    }

    private Map<Long, LayoutStrategy> getBestLayoutPerRoomCombination(Set<ExamRoom> examRoomsForExam, int numberOfExamUsers, double reserveFactor) {
        Map<Long, List<LayoutStrategy>> layoutStrategiesByRoomId = getLayoutStrategiesAtLeastDefaultSizeByExamRoomId(examRoomsForExam);
        return getBestLayoutByRoomIdPermutation(layoutStrategiesByRoomId, numberOfExamUsers, reserveFactor);
    }

    private Map<Long, List<LayoutStrategy>> getLayoutStrategiesAtLeastDefaultSizeByExamRoomId(Set<ExamRoom> examRoomsForExam) {
        Map<Long, List<LayoutStrategy>> layoutStrategiesAtLeastDefaultSizeByExamRoom = new HashMap<>();
        for (ExamRoom examRoom : examRoomsForExam) {
            final LayoutStrategy defaultStrategy = examRoomService.getDefaultLayoutStrategyOrElseThrow(examRoom);

            for (LayoutStrategy layoutStrategy : examRoom.getLayoutStrategies()) {
                if (layoutStrategy.getCapacity() < defaultStrategy.getCapacity()) {
                    continue;
                }

                layoutStrategiesAtLeastDefaultSizeByExamRoom.putIfAbsent(examRoom.getId(), new ArrayList<>());
                layoutStrategiesAtLeastDefaultSizeByExamRoom.get(examRoom.getId()).add(layoutStrategy);
            }
        }

        return layoutStrategiesAtLeastDefaultSizeByExamRoom;
    }

    private Map<Long, LayoutStrategy> getBestLayoutByRoomIdPermutation(Map<Long, List<LayoutStrategy>> layoutsByRoom, int requiredCapacity, double reserveFactor) {
        List<Long> roomIds = new ArrayList<>(layoutsByRoom.keySet());

        return getBestLayoutPermutationRecursive(layoutsByRoom, roomIds, 0, new HashMap<>(), 0, requiredCapacity, reserveFactor, null, Integer.MAX_VALUE);
    }

    private Map<Long, LayoutStrategy> getBestLayoutPermutationRecursive(Map<Long, List<LayoutStrategy>> layoutsByRoom, List<Long> roomIds, int roomIndex,
            Map<Long, LayoutStrategy> current, int currentCapacity, int requiredCapacity, double reserveFactor, Map<Long, LayoutStrategy> best, int bestCapacity) {

        // If we've assigned all rooms, check if it's valid/better
        if (roomIndex == roomIds.size()) {
            if (currentCapacity >= requiredCapacity && currentCapacity < bestCapacity) {
                best = new HashMap<>(current); // copy since 'current' is mutable
            }

            return best;
        }

        long roomId = roomIds.get(roomIndex);
        for (LayoutStrategy strategy : layoutsByRoom.get(roomId)) {
            current.put(roomId, strategy);
            int newCapacity = currentCapacity + examRoomService.getSizeAfterApplyingReserveFactor(strategy.getCapacity(), reserveFactor);

            // pruning: if capacity already >= bestCapacity, no need to continue
            if (newCapacity < bestCapacity) {
                best = getBestLayoutPermutationRecursive(layoutsByRoom, roomIds, roomIndex + 1, current, newCapacity, requiredCapacity, reserveFactor, best, bestCapacity);

                // update bestCapacity if best changed
                if (best != null) {
                    bestCapacity = best.values().stream().mapToInt(layoutStrategy -> examRoomService.getSizeAfterApplyingReserveFactor(layoutStrategy.getCapacity(), reserveFactor))
                            .sum();
                }
            }

            current.remove(roomId); // backtrack
        }

        return best;
    }

    public Set<ExamRoomForDistributionDTO> getRoomDataForDistribution() {
        return examRoomRepository.findAllCurrentExamRoomsForDistribution();
    }

    /**
     * Generates information relevant for displaying rooms and students in the attendance checker app
     *
     * @param examId The exam id
     * @return the generated information
     */
    public AttendanceCheckerAppExamInformationDTO getAttendanceCheckerAppInformation(long examId) {
        Exam exam = examRepository.findByIdElseThrow(examId);
        var examUsers = examUserRepository.findForAttendanceByExamId(examId);
        if (examUsers.stream().noneMatch(user -> StringUtils.hasText(user.plannedRoom()) && StringUtils.hasText(user.plannedSeat()))) {
            throw new BadRequestAlertException("No distribution has happened, yet", ENTITY_NAME, "noStudentDistributed");
        }

        Set<ExamRoom> examRooms = examRoomRepository.findAllByExamId(examId);

        return AttendanceCheckerAppExamInformationDTO.from(exam, examRooms, examUsers);
    }

    /**
     * Gets all rooms that are used in a given exam
     *
     * @param examId The id of the exam
     * @return A DTO representation of all exam rooms that are used in the exam.
     */
    public Set<ExamRoomForDistributionDTO> getRoomsUsedInExam(long examId) {
        return examRoomRepository.findRoomsForDistributionByExamId(examId);
    }

    /**
     * Obtains a list of all names of all seats of a room
     *
     * @param examRoomId The id of the exam room
     * @return A DTO containing information about all seats of the room
     */
    public SeatsOfExamRoomDTO getSeatsOfExamRoom(long examRoomId) {
        return examRoomRepository.findSeatsById(examRoomId).map(room -> new SeatsOfExamRoomDTO(room.seats().stream().map(ExamSeatDTO::name).toList()))
                .orElseThrow(() -> new BadRequestAlertException("Exam room does not exist", ENTITY_NAME, "room.notFound"));
    }

    /**
     * Reseats a student and fills the gap if the old room is persisted.
     *
     * @param examId        the exam whose seats are being changed
     * @param examUserId    The id of the exam user
     * @param newRoomNumber The {@code roomNumber} of the new room
     * @param newSeatName   The {@code seatName} of the new seat
     * @throws BadRequestAlertException if the new seat is already occupied
     */
    public void reseatStudent(long examId, long examUserId, String newRoomNumber, String newSeatName) {
        Set<ExamUser> examUsers = examUserRepository.findForSeatAssignmentByExamId(examId);
        ExamUser examUser = examUsers.stream().filter(registration -> registration.getId() == examUserId).findFirst()
                .orElseThrow(() -> new BadRequestAlertException("Exam user does not exist", ENTITY_NAME, "examUsers.notFound"));
        Map<Long, PlannedSeat> plannedSeats = findPlannedSeats(examId, examUsers);

        String oldRoomNumber = examUser.getPlannedRoom();
        String oldSeatName = examUser.getPlannedSeat();
        PlannedSeat oldPlannedSeat = plannedSeats.get(examUserId);
        ExamUser lastStudentInOldRoom = oldPlannedSeat != null ? findLastStudentInRoom(oldPlannedSeat.room(), examUsers, plannedSeats) : null;

        if (StringUtils.hasText(newSeatName)) {
            checkSeatNotAlreadyTakenOrElseThrow(examUsers, newRoomNumber, newSeatName);
            setRoomAndSeatAndSaveExamUser(examUser, newRoomNumber, newSeatName);
        }
        else {
            seatStudentDynamicLocation(examUser, examUsers, plannedSeats, newRoomNumber);
        }

        if (lastStudentInOldRoom != null) {
            boolean movedToDifferentRoom = !Objects.equals(oldRoomNumber, newRoomNumber);
            boolean lastStudentIsNotMovedStudent = !lastStudentInOldRoom.getId().equals(examUser.getId());

            if (movedToDifferentRoom && lastStudentIsNotMovedStudent) {
                setRoomAndSeatAndSaveExamUser(lastStudentInOldRoom, oldRoomNumber, oldSeatName);
            }
        }
    }

    /**
     * Finds the persisted rooms and seats of the given exam users by the names stored in them.
     *
     * @param examId    the exam that the exam users belong to
     * @param examUsers the exam users
     * @return the room and seat by exam user id, without the exam users whose location is missing or not persisted
     */
    private Map<Long, PlannedSeat> findPlannedSeats(long examId, Set<ExamUser> examUsers) {
        Set<ExamRoom> examRooms = examRoomRepository.findAllByExamId(examId);
        Map<Long, PlannedSeat> plannedSeats = new HashMap<>();
        for (ExamUser examUser : examUsers) {
            // An exam can mix persisted rooms with legacy ones that only exist as a name, so one miss must not stop the lookup for the others.
            findPlannedSeat(examUser, examRooms).ifPresent(plannedSeat -> plannedSeats.put(examUser.getId(), plannedSeat));
        }
        return plannedSeats;
    }

    private static Optional<PlannedSeat> findPlannedSeat(ExamUser examUser, Set<ExamRoom> examRooms) {
        String roomNumber = examUser.getPlannedRoom();
        String seatName = examUser.getPlannedSeat();
        if (!StringUtils.hasText(roomNumber) || !StringUtils.hasText(seatName)) {
            return Optional.empty();
        }
        return examRooms.stream().filter(room -> room.getRoomNumber().equalsIgnoreCase(roomNumber)).findFirst()
                .flatMap(room -> room.getSeats().stream().filter(seat -> seat.name().equalsIgnoreCase(seatName)).findFirst().map(seat -> new PlannedSeat(room, seat)));
    }

    /**
     * Finds the last student in an exam room. A student is the last student in a room if they are last in the ascending
     * order of seats.
     *
     * @param room         The exam room
     * @param examUsers    The exam users participating in the exam. Must contain at least all exam users that are in the
     *                         given room
     * @param plannedSeats The persisted rooms and seats by exam user id
     * @return The last student in the room
     */
    private ExamUser findLastStudentInRoom(ExamRoom room, Set<ExamUser> examUsers, Map<Long, PlannedSeat> plannedSeats) {
        List<List<ExamSeatDTO>> rowsOfSeats = ExamRoomService.getSortedRowsWithSortedSeats(room, true);
        Map<ExamSeatDTO, ExamUser> seatToUser = getExamUserInRoomBySeat(examUsers, plannedSeats, room);

        for (List<ExamSeatDTO> row : rowsOfSeats.reversed()) {
            for (ExamSeatDTO seat : row.reversed()) {
                if (!seatToUser.containsKey(seat)) {
                    continue;
                }

                return seatToUser.get(seat);
            }
        }

        return null;
    }

    private Map<ExamSeatDTO, ExamUser> getExamUserInRoomBySeat(Set<ExamUser> examUsers, Map<Long, PlannedSeat> plannedSeats, ExamRoom examRoom) {
        return examUsers.stream().filter(examUser -> {
            PlannedSeat plannedSeat = plannedSeats.get(examUser.getId());
            return plannedSeat != null && plannedSeat.room().getId().equals(examRoom.getId());
        }).collect(Collectors.toMap(examUser -> plannedSeats.get(examUser.getId()).seat(), Function.identity()));
    }

    /**
     * Seats a student to a new, persisted room. This function dynamically determines the next free seat.
     *
     * @param examUser      The exam user to move
     * @param examUsers     The registrations of the exam
     * @param plannedSeats  The persisted rooms and seats by exam user id
     * @param newRoomNumber The room number of the new room
     */
    private void seatStudentDynamicLocation(ExamUser examUser, Set<ExamUser> examUsers, Map<Long, PlannedSeat> plannedSeats, String newRoomNumber) {
        if (Objects.equals(examUser.getPlannedRoom(), newRoomNumber)) {
            throw new BadRequestAlertException("The student already sits in this room", ENTITY_NAME, "room.alreadyInRoom");
        }

        ExamRoom newRoom = examRoomRepository.findByExamIdAndRoomNumberWithLayoutStrategies(examUser.getExam().getId(), newRoomNumber)
                .orElseThrow(() -> new BadRequestAlertException("New room could not be found", ENTITY_NAME, "room.notFound"));

        Map<ExamSeatDTO, ExamUser> seatToUser = getExamUserInRoomBySeat(examUsers, plannedSeats, newRoom);

        List<ExamSeatDTO> seatsOfNewRoom = examRoomService.getDefaultUsableSeats(newRoom, 0.0);
        for (ExamSeatDTO seat : seatsOfNewRoom) {
            if (!seatToUser.containsKey(seat)) {
                setRoomAndSeatAndSaveExamUser(examUser, newRoomNumber, seat.name());
                return;
            }
        }

        throw new BadRequestAlertException("Not enough space in the new room", ENTITY_NAME, "room.noFreeSeats");
    }

    private void setRoomAndSeatAndSaveExamUser(ExamUser examUser, String newRoom, String newSeat) {
        examUser.setPlannedRoom(newRoom);
        examUser.setPlannedSeat(newSeat);
        examUserRepository.save(examUser);
    }

    private void checkSeatNotAlreadyTakenOrElseThrow(Set<ExamUser> examUsers, String roomNumber, String seatName) {
        examUsers.stream().filter(examUser -> Objects.equals(roomNumber, examUser.getPlannedRoom()) && Objects.equals(seatName, examUser.getPlannedSeat())).findAny()
                .ifPresent(examUser -> {
                    throw new BadRequestAlertException("Someone already sits here", ENTITY_NAME, "room.seatTaken",
                            Map.of("studentLogin", examUserRepository.findStudentLoginByExamUserId(examUser.getId())));
                });
    }
}

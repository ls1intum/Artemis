package de.tum.cit.aet.artemis.exam.service.supervision;

import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomForDistributionDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionContextDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionRoomDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRepository;
import de.tum.cit.aet.artemis.exam.repository.ExamRoomRepository;
import de.tum.cit.aet.artemis.exam.repository.ExamUserRepository;

/**
 * Provides what the staff of an exam needs to supervise it on site.
 * <p>
 * A student sits where the actual room and seat say once both are set, and where the distribution planned otherwise.
 * Room numbers are compared without regard to case, like the room assignment of the attendance checker.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamSupervisionService {

    private final ExamRepository examRepository;

    private final ExamRoomRepository examRoomRepository;

    private final ExamUserRepository examUserRepository;

    public ExamSupervisionService(ExamRepository examRepository, ExamRoomRepository examRoomRepository, ExamUserRepository examUserRepository) {
        this.examRepository = examRepository;
        this.examRoomRepository = examRoomRepository;
        this.examUserRepository = examUserRepository;
    }

    /**
     * Gets the exam with the rooms assigned to it and the number of students seated in each room.
     *
     * @param examId the id of the exam
     * @return the exam and its rooms, ordered by room number
     */
    public ExamSupervisionContextDTO getSupervisionContext(long examId) {
        Exam exam = examRepository.findByIdElseThrow(examId);
        Map<String, Long> studentsPerRoom = examUserRepository.findSupervisionLocationsByExamId(examId).stream()
                .map(location -> effectiveRoom(location.plannedRoom(), location.actualRoom(), location.actualSeat())).filter(Objects::nonNull)
                .collect(groupingBy(ExamSupervisionService::roomKey, counting()));
        List<ExamSupervisionRoomDTO> rooms = examRoomRepository.findAllForDistributionByExamId(examId).stream()
                .sorted(Comparator.comparing(ExamRoomForDistributionDTO::roomNumber).thenComparing(ExamRoomForDistributionDTO::id))
                .map(room -> new ExamSupervisionRoomDTO(room.id(), room.roomNumber(), room.name(), room.building(),
                        studentsPerRoom.getOrDefault(roomKey(room.roomNumber()), 0L).intValue()))
                .toList();
        return new ExamSupervisionContextDTO(exam.getId(), exam.getTitle(), exam.getStartDate(), exam.getEndDate(), rooms);
    }

    private static boolean hasActualSeat(@Nullable String actualRoom, @Nullable String actualSeat) {
        return StringUtils.hasText(actualRoom) && StringUtils.hasText(actualSeat);
    }

    @Nullable
    private static String effectiveRoom(@Nullable String plannedRoom, @Nullable String actualRoom, @Nullable String actualSeat) {
        String room = hasActualSeat(actualRoom, actualSeat) ? actualRoom : plannedRoom;
        return StringUtils.hasText(room) ? room.strip() : null;
    }

    private static String roomKey(String roomNumber) {
        return roomNumber.strip().toLowerCase(Locale.ROOT);
    }
}

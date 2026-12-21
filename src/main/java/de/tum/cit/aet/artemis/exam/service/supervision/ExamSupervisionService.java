package de.tum.cit.aet.artemis.exam.service.supervision;

import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;

import java.text.Collator;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.supervision.SeatingPlanIdentifier;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomForDistributionDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionContextDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionRoomDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionSeatingPlanDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionSeatingPlanEntryDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamSupervisionStudentLocationDTO;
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
        Map<String, Long> studentsPerRoom = examUserRepository.findSupervisionLocationsByExamId(examId).stream().map(ExamSupervisionService::effectiveRoomKey)
                .filter(Objects::nonNull).collect(groupingBy(Function.identity(), counting()));
        List<ExamSupervisionRoomDTO> rooms = examRoomRepository.findAllForDistributionByExamId(examId).stream()
                .sorted(Comparator.comparing(ExamRoomForDistributionDTO::roomNumber).thenComparing(ExamRoomForDistributionDTO::id))
                .map(room -> new ExamSupervisionRoomDTO(room.id(), room.roomNumber(), room.name(), room.building(),
                        studentsPerRoom.getOrDefault(roomKey(room.roomNumber()), 0L).intValue()))
                .toList();
        return new ExamSupervisionContextDTO(exam.getId(), exam.getTitle(), exam.getStartDate(), exam.getEndDate(), rooms);
    }

    /**
     * Gets the students seated in a room of an exam, each labelled only with the chosen identifier.
     * Entries are ordered by label as a German reader expects, students without a value for the identifier last.
     *
     * @param examId     the id of the exam
     * @param roomId     the id of the room, which has to be assigned to the exam
     * @param identifier the identifier the labels show
     * @return the seating plan of the room
     * @throws EntityNotFoundException if the room is not assigned to the exam
     */
    public ExamSupervisionSeatingPlanDTO getSeatingPlan(long examId, long roomId, SeatingPlanIdentifier identifier) {
        ExamRoomForDistributionDTO room = examRoomRepository.findAllForDistributionByExamId(examId).stream().filter(examRoom -> examRoom.id() == roomId).findFirst()
                .orElseThrow(() -> new EntityNotFoundException("ExamRoom", roomId));
        String roomKey = roomKey(room.roomNumber());
        // a collator is not thread-safe, so every request gets its own
        Collator collator = Collator.getInstance(Locale.GERMAN);
        Comparator<ExamSupervisionSeatingPlanEntryDTO> byLabelThenSeat = Comparator.comparing(ExamSupervisionSeatingPlanEntryDTO::label, Comparator.nullsLast(collator::compare))
                .thenComparing(ExamSupervisionSeatingPlanEntryDTO::seat, Comparator.nullsLast(Comparator.naturalOrder()));
        // the query narrows by containment only, so the effective room is decided here with the rule the room counts use
        List<ExamSupervisionSeatingPlanEntryDTO> entries = examUserRepository.findSupervisionLocationCandidatesByExamIdAndRoomPattern(examId, containing(roomKey)).stream()
                .filter(student -> roomKey.equals(effectiveRoomKey(student)))
                .map(student -> new ExamSupervisionSeatingPlanEntryDTO(labelOf(student, identifier), effectiveSeat(student))).sorted(byLabelThenSeat).toList();
        return new ExamSupervisionSeatingPlanDTO(room.id(), room.roomNumber(), room.name(), identifier, entries);
    }

    @Nullable
    private static String labelOf(ExamSupervisionStudentLocationDTO student, SeatingPlanIdentifier identifier) {
        String label = switch (identifier) {
            case NAME -> Stream.of(student.lastName(), student.firstName()).filter(StringUtils::hasText).map(String::strip).collect(Collectors.joining(", "));
            case REGISTRATION_NUMBER -> student.registrationNumber();
            case LOGIN -> student.login();
        };
        return StringUtils.hasText(label) ? label.strip() : null;
    }

    private static boolean hasActualSeat(ExamSupervisionStudentLocationDTO student) {
        return StringUtils.hasText(student.actualRoom()) && StringUtils.hasText(student.actualSeat());
    }

    @Nullable
    private static String effectiveRoomKey(ExamSupervisionStudentLocationDTO student) {
        String room = hasActualSeat(student) ? student.actualRoom() : student.plannedRoom();
        return StringUtils.hasText(room) ? roomKey(room) : null;
    }

    @Nullable
    private static String effectiveSeat(ExamSupervisionStudentLocationDTO student) {
        String seat = hasActualSeat(student) ? student.actualSeat() : student.plannedSeat();
        return StringUtils.hasText(seat) ? seat.strip() : null;
    }

    /**
     * A LIKE pattern for values that contain the key, with the wildcards and the escape character of the key escaped.
     */
    private static String containing(String key) {
        return "%" + key.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    private static String roomKey(String roomNumber) {
        return roomNumber.strip().toLowerCase(Locale.ROOT);
    }
}

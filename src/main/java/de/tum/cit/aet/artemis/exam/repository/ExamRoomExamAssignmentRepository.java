package de.tum.cit.aet.artemis.exam.repository;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoom;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoomExamAssignment;

/**
 * Spring Data JPA repository for the {@link de.tum.cit.aet.artemis.exam.domain.room.ExamRoomExamAssignment} entity.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Repository
public interface ExamRoomExamAssignmentRepository extends ArtemisJpaRepository<ExamRoomExamAssignment, Long> {

    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM ExamRoomExamAssignment assignment
            WHERE assignment.exam.id = :examId
            """)
    void deleteAllByExamId(long examId);

    /**
     * Publish room assignments and planned seats atomically. Layout selection happens before this transaction.
     *
     * @param exam        the exam being seated
     * @param rooms       rooms selected for this plan
     * @param assignSeats persist the planned seats for the current registrations
     */
    @Transactional // ok because a failed room replacement must also roll back changes to the seats
    default void publishSeatingPlan(Exam exam, List<ExamRoom> rooms, Runnable assignSeats) {
        assignSeats.run();
        deleteAllByExamId(exam.getId());
        var assignments = rooms.stream().map(room -> {
            var assignment = new ExamRoomExamAssignment();
            assignment.setExamRoom(room);
            assignment.setExam(exam);
            return assignment;
        }).toList();
        saveAll(assignments);
    }
}

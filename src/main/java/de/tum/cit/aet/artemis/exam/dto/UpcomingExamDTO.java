package de.tum.cit.aet.artemis.exam.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;

/**
 * Slim projection of an {@link Exam} for the admin "upcoming exams" overview table.
 * <p>
 * Carries only what that table renders: the exam link (id / title), the practice-exam badge, the linked course (id /
 * title) and the three schedule dates. All other exam fields (review window, results-publication date, etc.) are
 * intentionally dropped as the page reads none of them.
 *
 * @param id          the id of the exam
 * @param title       the title of the exam
 * @param examMode    the mode of the exam (REAL, PRACTICE, or PRACTICE_WITH_SUPERVISED_SESSION)
 * @param course      the (slim) course the exam belongs to
 * @param visibleDate the date from which the exam is visible to students
 * @param startDate   the date from which students can start the exam
 * @param endDate     the date until which students can work on the exam
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record UpcomingExamDTO(Long id, String title, ExamMode examMode, @Nullable CourseForUpcomingExamDTO course, ZonedDateTime visibleDate, ZonedDateTime startDate,
        ZonedDateTime endDate) {

    /**
     * Slim course projection embedded in an {@link UpcomingExamDTO}. Carries only the id and title the overview links.
     *
     * @param id    the id of the course
     * @param title the title of the course
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record CourseForUpcomingExamDTO(Long id, String title) {
    }

    /** Constructs the course link from the two course columns of the upcoming exam query. */
    public UpcomingExamDTO(Long id, String title, ExamMode examMode, Long courseId, String courseTitle, ZonedDateTime visibleDate, ZonedDateTime startDate, ZonedDateTime endDate) {
        this(id, title, examMode, new CourseForUpcomingExamDTO(courseId, courseTitle), visibleDate, startDate, endDate);
    }
}

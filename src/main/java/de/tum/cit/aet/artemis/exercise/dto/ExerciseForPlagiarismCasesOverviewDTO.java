package de.tum.cit.aet.artemis.exercise.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.dto.CourseWithIdDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamWithIdAndCourseDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseForPlagiarismCasesOverviewDTO(long id, String title, String type, ExerciseGroupWithIdAndExamDTO exerciseGroup) {

    /** Maps a row of the query for the exercises of an exam, whose type is the exercise class. */
    public ExerciseForPlagiarismCasesOverviewDTO(long id, String title, Class<?> type, long exerciseGroupId, long examId, long courseId) {
        this(id, title, ExerciseType.getExerciseTypeFromClass(type).getValue(),
                new ExerciseGroupWithIdAndExamDTO(exerciseGroupId, new ExamWithIdAndCourseDTO(examId, new CourseWithIdDTO(courseId))));
    }
}

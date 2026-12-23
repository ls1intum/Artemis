package de.tum.cit.aet.artemis.quiz.dto.exercise;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;

/**
 * DTO returned by the paged quiz exercise search backing the exercise import table.
 * <p>
 * Structure-preserving on the wire: exposes {@code id}, {@code title}, the polymorphic {@code type} discriminator
 * ("quiz", matching {@code Exercise}'s {@code @JsonTypeInfo}), and a nested course-title holder reachable via either
 * {@code course.title} (course exercises) or {@code exerciseGroup.exam.course.title} (exam exercises), matching what
 * the shared exercise import renderer consumes. It deliberately avoids any {@code @Entity} references and only carries
 * {@link Long}/{@link String} plus minimal nested DTO record holders.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record QuizExerciseForSearchDTO(String type, Long id, String title, QuizSearchCourseDTO course, QuizSearchExerciseGroupDTO exerciseGroup) {

    /**
     * Polymorphic type discriminator matching {@code @JsonSubTypes} name for {@link QuizExercise} on {@code Exercise}.
     */
    private static final String TYPE = "quiz";

    /** Property paths for the projection of the existing exercise search specification. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record SearchRowDTO(Long id, String title, Long courseId, String courseTitle, Long exerciseGroupId, String exerciseGroupExamTitle, Long exerciseGroupExamCourseId,
            String exerciseGroupExamCourseTitle) {

        /** @return the nested course or exam reference used by the import table */
        public QuizExerciseForSearchDTO toSearchResult() {
            if (exerciseGroupId != null) {
                var course = exerciseGroupExamCourseId == null ? null : new QuizSearchCourseDTO(exerciseGroupExamCourseTitle);
                var group = new QuizSearchExerciseGroupDTO(new QuizSearchExamDTO(exerciseGroupExamTitle, course));
                return new QuizExerciseForSearchDTO(TYPE, id, title, null, group);
            }
            return new QuizExerciseForSearchDTO(TYPE, id, title, courseId == null ? null : new QuizSearchCourseDTO(courseTitle), null);
        }
    }
}

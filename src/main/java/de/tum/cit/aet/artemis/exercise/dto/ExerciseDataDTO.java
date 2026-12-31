package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Set;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.domain.BaseExercise;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

/**
 * An exercise with the course or exam it belongs to, its variant group and its categories. All exercise detail responses are built from it.
 *
 * @param fields               the values of the exercise itself
 * @param course               the course of a course exercise, null for an exam exercise, whose course is part of the exam
 * @param exerciseGroup        the exercise group of an exam exercise with its exam, null for a course exercise
 * @param exerciseVariantGroup the variant group, null if there is none or it was not loaded
 * @param categories           the categories, null if they were not loaded
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseDataDTO(ExerciseFieldsDTO fields, @Nullable ExerciseCourseDTO course, @Nullable ExerciseGroupContextDTO exerciseGroup,
        @Nullable ExerciseVariantGroupReferenceDTO exerciseVariantGroup, @Nullable Set<String> categories) {

    /**
     * Reads a loaded exercise. An association that was not loaded stays out.
     *
     * @param exercise     the exercise
     * @param athenaConfig the Athena settings of its course, null if the response does not report them
     * @return the exercise as the responses read it
     */
    public static ExerciseDataDTO of(Exercise exercise, @Nullable CourseAthenaConfigDTO athenaConfig) {
        ExerciseGroup group = Hibernate.isInitialized(exercise.getExerciseGroup()) ? exercise.getExerciseGroup() : null;
        // categories is lazy: copy it, so that no response holds the live Hibernate collection
        Set<String> categories = exercise.getCategories() != null && Hibernate.isInitialized(exercise.getCategories()) ? new HashSet<>(exercise.getCategories()) : null;
        return new ExerciseDataDTO(ExerciseFieldsDTO.of(exercise),
                exercise.isExamExercise() ? null : ExerciseCourseDTO.of(exercise.getCourseViaExerciseGroupOrCourseMember(), athenaConfig),
                ExerciseGroupContextDTO.of(group, athenaConfig), ExerciseVariantGroupReferenceDTO.ofNullable(exercise.getExerciseVariantGroup()), categories);
    }

    public boolean isExamExercise() {
        return exerciseGroup != null;
    }

    public boolean isCourseExercise() {
        return course != null;
    }

    /**
     * @return the course of the exercise, directly or through its exam, null if it was not loaded
     */
    public @Nullable ExerciseCourseDTO courseOrExamCourse() {
        if (!isExamExercise()) {
            return course;
        }
        return exerciseGroup.exam() == null ? null : exerciseGroup.exam().course();
    }

    /**
     * @return whether students can see the exercise, which is never the case for an exam exercise, see {@link Exercise#isVisibleToStudents()}
     */
    public boolean isVisibleToStudents() {
        return !isExamExercise() && BaseExercise.isReleased(fields.releaseDate());
    }

    /**
     * Leaves out what students must not see, like {@link Exercise#filterSensitiveInformation()} does for a loaded exercise.
     *
     * @return the exercise as students can see it
     */
    public ExerciseDataDTO withoutSensitiveInformation() {
        ZonedDateTime publicationDate = isExamExercise() ? exerciseGroup.exam().exampleSolutionPublicationDate() : fields.exampleSolutionPublicationDate();
        return new ExerciseDataDTO(fields.withoutSensitiveInformation(Exercise.isExampleSolutionPublished(publicationDate)), course, exerciseGroup, exerciseVariantGroup,
                categories);
    }

    /**
     * Adds the Athena settings of the course for a response that reports them.
     *
     * @param athenaConfig the Athena settings of the course of this course exercise
     * @return the same exercise with the settings
     */
    public ExerciseDataDTO withAthenaConfig(CourseAthenaConfigDTO athenaConfig) {
        return new ExerciseDataDTO(fields, course == null ? null : course.withAthenaConfig(athenaConfig), exerciseGroup, exerciseVariantGroup, categories);
    }

    /**
     * Leaves out the variant group, which exports and search results do not report.
     *
     * @return the same exercise without a variant group
     */
    public ExerciseDataDTO withoutExerciseVariantGroup() {
        return new ExerciseDataDTO(fields, course, exerciseGroup, null, categories);
    }

    /**
     * @return the exercise as nested in participations
     */
    public ParticipationDTO.ParticipationExerciseDTO toParticipationExerciseDTO() {
        ExerciseCourseDTO course = courseOrExamCourse();
        return new ParticipationDTO.ParticipationExerciseDTO(fields.id(), fields.type(), fields.type().getValue(), fields.assessmentType(), fields.dueDate(),
                fields.assessmentDueDate(), fields.maxPoints(), new ParticipationDTO.CourseDTO(course.id(), course.accuracyOfScores()));
    }
}

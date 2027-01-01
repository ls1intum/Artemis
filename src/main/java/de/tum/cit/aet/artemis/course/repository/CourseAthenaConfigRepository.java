package de.tum.cit.aet.artemis.course.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Optional;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseAthenaConfig;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

/**
 * Spring Data JPA repository for the {@link CourseAthenaConfig} entity, which reads a course's Athena settings without
 * any association on the course, as {@link CourseConfigurationRepository} does for the course configuration. The
 * configuration holds the key to its course, and every course owns exactly one row, created together with the course.
 * <p>
 * The two feature flags are switched independently and save immediately, so each one is written by its own conditional
 * statement rather than by storing a whole configuration read earlier: two instructors switching the two features at
 * the same time would otherwise each write the value they last saw for the other feature, and the slower request would
 * silently undo the faster one. Writing one column per statement means a request can only ever change the feature it
 * was actually about.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CourseAthenaConfigRepository extends ArtemisJpaRepository<CourseAthenaConfig, Long> {

    /**
     * The Athena settings of a course, read as values rather than as the entity.
     *
     * @param courseId the id of the course
     * @return the settings, which read as switched off for a course whose settings row is missing, or empty if there is no such course
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO(
                COALESCE(athenaConfig.gradingFeedbackEnabled, FALSE), COALESCE(athenaConfig.formativeFeedbackEnabled, FALSE),
                COALESCE(athenaConfig.defaultFeedbackDetail, 0), COALESCE(athenaConfig.defaultFeedbackFormality, 0))
            FROM Course course
                LEFT JOIN CourseAthenaConfig athenaConfig ON athenaConfig.course.id = course.id
            WHERE course.id = :courseId
            """)
    Optional<CourseAthenaConfigDTO> findConfigByCourseId(@Param("courseId") long courseId);

    /**
     * The Athena settings of a course that is known to exist, for a response that reports the two switches.
     *
     * @param courseId the id of the course
     * @return the settings, switched off if there are none
     */
    default CourseAthenaConfigDTO findConfigOrDisabled(long courseId) {
        return findConfigByCourseId(courseId).orElse(CourseAthenaConfigDTO.DISABLED);
    }

    /**
     * The Athena settings of the course an exercise belongs to, directly or through its exam. Read them once where an
     * Athena flow starts and hand them on to the code below.
     *
     * @param exercise the exercise
     * @return the settings, switched off if the exercise has no course
     */
    default CourseAthenaConfigDTO findConfigForExercise(@NonNull Exercise exercise) {
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        return findConfigForExerciseOfCourse(course == null ? null : course.getId());
    }

    /**
     * The Athena settings for an exercise of which only the id of its course is known, see {@link #findConfigForExercise(Exercise)}.
     *
     * @param courseId the id of the course the exercise belongs to, directly or through its exam
     * @return the settings, switched off if the exercise has no course
     */
    default CourseAthenaConfigDTO findConfigForExerciseOfCourse(@Nullable Long courseId) {
        return courseId == null ? CourseAthenaConfigDTO.DISABLED : findConfigOrDisabled(courseId);
    }

    /**
     * Switches the grading feedback flag of a configuration, if it does not already have the requested value.
     * <p>
     * The database decides whether the flag actually changed, which is what the caller needs in order to know whether
     * Athena's due-date scheduling has to be republished. Deciding that from a value read earlier would get it wrong
     * whenever a concurrent request changed the flag in between: the refresh would be skipped although the flag flipped.
     *
     * @param configId the id of the configuration to update
     * @param enabled  whether Athena should suggest feedback to tutors while they assess
     * @return 1 if the flag changed, 0 if it already had the requested value
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE CourseAthenaConfig config
            SET config.gradingFeedbackEnabled = :enabled
            WHERE config.id = :configId
                AND config.gradingFeedbackEnabled <> :enabled
            """)
    int updateGradingFeedbackEnabled(@Param("configId") long configId, @Param("enabled") boolean enabled);

    /**
     * Switches the formative feedback flag of a configuration, if it does not already have the requested value.
     *
     * @param configId the id of the configuration to update
     * @param enabled  whether students may request preliminary Athena feedback before the due date
     * @return 1 if the flag changed, 0 if it already had the requested value
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE CourseAthenaConfig config
            SET config.formativeFeedbackEnabled = :enabled
            WHERE config.id = :configId
                AND config.formativeFeedbackEnabled <> :enabled
            """)
    int updateFormativeFeedbackEnabled(@Param("configId") long configId, @Param("enabled") boolean enabled);

    /**
     * Changes the course default for Athena feedback detail, if it does not already have the requested value.
     *
     * @param configId the id of the configuration to update
     * @param value    the default feedback detail (1-3), or 0 to clear it back to "no course default"
     * @return 1 if the value changed, 0 if it already had the requested value
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE CourseAthenaConfig config
            SET config.defaultFeedbackDetail = :value
            WHERE config.id = :configId
                AND config.defaultFeedbackDetail <> :value
            """)
    int updateDefaultFeedbackDetail(@Param("configId") long configId, @Param("value") int value);

    /**
     * Changes the course default for Athena feedback formality, if it does not already have the requested value.
     *
     * @param configId the id of the configuration to update
     * @param value    the default feedback formality (1-3), or 0 to clear it back to "no course default"
     * @return 1 if the value changed, 0 if it already had the requested value
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE CourseAthenaConfig config
            SET config.defaultFeedbackFormality = :value
            WHERE config.id = :configId
                AND config.defaultFeedbackFormality <> :value
            """)
    int updateDefaultFeedbackFormality(@Param("configId") long configId, @Param("value") int value);

    /**
     * Returns the id of a course's Athena configuration, reading the foreign key without loading either entity.
     *
     * @param courseId the id of the course to read the configuration id of
     * @return the id of the course's Athena configuration, or empty if there is no such course
     */
    @Query("""
            SELECT athenaConfig.id
            FROM CourseAthenaConfig athenaConfig
            WHERE athenaConfig.course.id = :courseId
            """)
    Optional<Long> findAthenaConfigIdByCourseId(@Param("courseId") long courseId);
}

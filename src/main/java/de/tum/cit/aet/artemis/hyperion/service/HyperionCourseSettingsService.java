package de.tum.cit.aet.artemis.hyperion.service;

import java.util.function.UnaryOperator;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettingsEntity;
import de.tum.cit.aet.artemis.hyperion.dto.HyperionCourseSettingsDTO;
import de.tum.cit.aet.artemis.hyperion.repository.HyperionCourseSettingsRepository;

/**
 * Reads and writes the Hyperion settings of a course.
 * <p>
 * Every course owns one settings row from its creation. A course whose row is missing reads as the defaults, and an update adds the
 * missing row before it writes.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionCourseSettingsService {

    private final HyperionCourseSettingsRepository settingsRepository;

    private final CourseRepository courseRepository;

    public HyperionCourseSettingsService(HyperionCourseSettingsRepository settingsRepository, CourseRepository courseRepository) {
        this.settingsRepository = settingsRepository;
        this.courseRepository = courseRepository;
    }

    /**
     * Returns the settings of a course, or the defaults when the course has no settings row.
     *
     * @param courseId the course
     * @return the settings
     */
    public HyperionCourseSettings getSettings(long courseId) {
        return settingsRepository.findByCourseId(courseId).map(HyperionCourseSettingsEntity::getSettings).orElseGet(HyperionCourseSettings::defaultSettings);
    }

    /**
     * Reads generation settings and the instructor's student access decision in one course lookup.
     *
     * @param courseId the course
     * @return the settings including the student access decision
     */
    public HyperionCourseSettingsDTO getManagementSettings(long courseId) {
        return settingsRepository.findByCourseId(courseId).map(entity -> HyperionCourseSettingsDTO.of(entity.getSettings(), entity.isOnlyReviewedQuestions(),
                entity.isStudentPracticeEnabled(), entity.isOpenStudentPracticeWhenComplete()))
                .orElseGet(() -> HyperionCourseSettingsDTO.of(HyperionCourseSettings.defaultSettings(), false, false, false));
    }

    /**
     * Edits the generation settings of a course in place. A course whose settings row is missing receives its default rows first.
     *
     * @param courseId the course
     * @param change   the change to apply to the stored settings
     * @return the stored settings
     */
    public HyperionCourseSettingsDTO updateSettings(long courseId, UnaryOperator<HyperionCourseSettings> change) {
        return settingsRepository.editSettings(courseId, change).orElseGet(() -> {
            courseRepository.ensureDefaultConfigurations(courseId);
            return settingsRepository.editSettings(courseId, change).orElseThrow();
        });
    }

    /**
     * @param courseId the course
     * @param enabled  whether students may use Smart Quizzes in this course
     */
    public void setStudentPracticeEnabled(long courseId, boolean enabled) {
        if (settingsRepository.updateStudentPracticeEnabled(courseId, enabled) == 0) {
            courseRepository.ensureDefaultConfigurations(courseId);
            settingsRepository.updateStudentPracticeEnabled(courseId, enabled);
        }
    }

    /**
     * @param courseId the course
     * @return whether the course uses only the pool questions an instructor marked as reviewed; not while the course has no settings row
     */
    public boolean usesOnlyReviewedQuestions(long courseId) {
        return settingsRepository.existsByCourseIdAndOnlyReviewedQuestionsTrue(courseId);
    }

    /**
     * Sets whether the course uses only the pool questions an instructor marked as reviewed, in student practice and in quizzes created from the
     * pool. A course whose settings row is missing receives its default rows first.
     *
     * @param courseId the course
     * @param enabled  whether only reviewed questions are used
     */
    public void setOnlyReviewedQuestions(long courseId, boolean enabled) {
        if (settingsRepository.updateOnlyReviewedQuestions(courseId, enabled) == 0) {
            courseRepository.ensureDefaultConfigurations(courseId);
            settingsRepository.updateOnlyReviewedQuestions(courseId, enabled);
        }
    }

    /**
     * Sets or clears whether student practice opens on its own once the course's first pool is complete.
     *
     * @param courseId the course
     * @param enabled  whether practice opens then
     */
    public void setOpenStudentPracticeWhenComplete(long courseId, boolean enabled) {
        if (settingsRepository.updateOpenStudentPracticeWhenComplete(courseId, enabled) == 0) {
            courseRepository.ensureDefaultConfigurations(courseId);
            settingsRepository.updateOpenStudentPracticeWhenComplete(courseId, enabled);
        }
    }

    /**
     * @param courseId the course
     * @return whether student practice opens on its own once the course's first pool is complete
     */
    public boolean opensStudentPracticeWhenComplete(long courseId) {
        return settingsRepository.existsByCourseIdAndOpenStudentPracticeWhenCompleteTrue(courseId);
    }

    /**
     * Opens student practice when the course asked for that once its first pool is complete, and clears the request.
     *
     * @param courseId the course
     * @return whether practice opened
     */
    public boolean openStudentPracticeRequestedWhenComplete(long courseId) {
        return settingsRepository.openStudentPracticeRequestedWhenComplete(courseId) > 0;
    }
}

package de.tum.cit.aet.artemis.hyperion.api;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.core.api.AbstractApi;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPracticeDTO;
import de.tum.cit.aet.artemis.hyperion.repository.HyperionCourseSettingsRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;

/**
 * Cross-module API providing access to the Hyperion AI Quiz Question Pool for external modules like Atlas.
 */
@Controller
@Lazy
@Profile(PROFILE_CORE)
@Conditional(HyperionEnabled.class)
public class QuizQuestionPoolApi implements AbstractApi {

    private final QuizQuestionPoolItemRepository itemRepository;

    private final HyperionCourseSettingsRepository settingsRepository;

    public QuizQuestionPoolApi(QuizQuestionPoolItemRepository itemRepository, HyperionCourseSettingsRepository settingsRepository) {
        this.itemRepository = itemRepository;
        this.settingsRepository = settingsRepository;
    }

    /**
     * @param courseId the ID of the course
     * @return whether its instructors have enabled student practice
     */
    public boolean isStudentPracticeEnabled(long courseId) {
        return settingsRepository.existsByCourseIdAndStudentPracticeEnabledTrue(courseId);
    }

    /**
     * @param courseId the ID of the course
     * @return whether its instructors show students the explanations of the pool's questions; hidden while the course has no settings
     */
    public boolean isExplanationsEnabled(long courseId) {
        return settingsRepository.findManagementSettings(courseId).map(row -> row.settings().explanationsEnabled()).orElse(false);
    }

    /**
     * Finds lightweight candidate metadata for all items in a course's quiz question pool that are eligible
     * for adaptive practice quizzing, avoiding full question JSON loading until items are sampled. Eligible are the questions in use
     * ({@link QuizQuestionPoolItemRepository#IN_USE}), so while the course uses only reviewed questions, only reviewed ones, whose material is
     * fully visible to students.
     *
     * @param courseId the ID of the course
     * @return the list of eligible candidate DTOs
     */
    public List<QuizQuestionPoolCandidateDTO> getPracticeEligibleQuestionCandidates(long courseId) {
        return itemRepository.findAllPracticeEligibleCandidatesByCourseId(courseId);
    }

    /**
     * Checks eligibility without loading individual questions.
     *
     * @param courseId the ID of the course
     * @return whether any question is currently eligible for student practice
     */
    public boolean hasPracticeEligibleQuestions(long courseId) {
        return itemRepository.hasPracticeEligibleQuestions(courseId);
    }

    /**
     * Loads the questions a student may still see in an allocated practice session.
     *
     * @param courseId  the ID of the course
     * @param itemIds   the IDs of the allocated questions
     * @param completed whether the questions have already been graded
     * @return the visible items for a completed session, or the currently eligible items for an open one
     */
    public List<QuizQuestionPoolPracticeDTO> findPracticeSessionItems(long courseId, Collection<Long> itemIds, boolean completed) {
        if (completed) {
            return itemRepository.findVisiblePracticeItemsById(courseId, itemIds);
        }
        return itemRepository.findPracticeEligibleItemsById(courseId, itemIds);
    }
}

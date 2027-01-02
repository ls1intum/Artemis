package de.tum.cit.aet.artemis.course.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.admin.repository.LLMTokenUsageRequestRepository;
import de.tum.cit.aet.artemis.admin.repository.LLMTokenUsageTraceRepository;
import de.tum.cit.aet.artemis.assessment.repository.BonusRepository;
import de.tum.cit.aet.artemis.assessment.repository.PresentationAssessmentInstanceRepository;
import de.tum.cit.aet.artemis.atlas.api.CompetencyProgressApi;
import de.tum.cit.aet.artemis.atlas.api.LearnerProfileApi;
import de.tum.cit.aet.artemis.communication.service.ConversationDataCleanupService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.repository.UserCourseRoleRepository;
import de.tum.cit.aet.artemis.course.domain.CourseOperationType;
import de.tum.cit.aet.artemis.course.dto.CourseSummaryDTO;
import de.tum.cit.aet.artemis.course.repository.CourseHomeVisitRepository;
import de.tum.cit.aet.artemis.exam.api.ExamDeletionApi;
import de.tum.cit.aet.artemis.exam.api.ExamRepositoryApi;
import de.tum.cit.aet.artemis.exam.dto.ExamDeletionInfoDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDeletionInfoDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDeletionService;
import de.tum.cit.aet.artemis.iris.api.IrisSettingsApi;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;
import de.tum.cit.aet.artemis.notification.repository.CourseNotificationRepository;
import de.tum.cit.aet.artemis.notification.repository.UserCourseNotificationSettingPresetRepository;
import de.tum.cit.aet.artemis.notification.repository.UserCourseNotificationSettingSpecificationRepository;
import de.tum.cit.aet.artemis.tutorialgroup.api.TutorialGroupApi;

/**
 * Service for resetting a course by deleting all student data while preserving the course structure.
 * This is useful for data privacy compliance (e.g., GDPR) or reusing course templates.
 * <p>
 * <b>Data that is PRESERVED (kept after reset):</b>
 * <table border="1">
 * <tr>
 * <th>Category</th>
 * <th>Data Type</th>
 * </tr>
 * <tr>
 * <td>Course Structure</td>
 * <td>Course settings, exercises, exams, lectures, competencies, tutorial group definitions</td>
 * </tr>
 * <tr>
 * <td>Communication</td>
 * <td>Channel/conversation structure (but not messages or per-user membership)</td>
 * </tr>
 * <tr>
 * <td>Staff</td>
 * <td>Instructor assignments only</td>
 * </tr>
 * <tr>
 * <td>Plagiarism</td>
 * <td>Plagiarism cases (retained under their own retention period; removed separately by the age-based cleanup)</td>
 * </tr>
 * </table>
 * <p>
 * <b>Data that is DELETED (removed during reset):</b>
 * <table border="1">
 * <tr>
 * <th>Category</th>
 * <th>Data Type</th>
 * </tr>
 * <tr>
 * <td>Exercise Data</td>
 * <td>Participations, submissions, results, feedbacks, plagiarism results</td>
 * </tr>
 * <tr>
 * <td>Exam Data</td>
 * <td>Student exams, exam participations, exam submissions, exam grades, exam users (seating, identity checks, signature/photo files)</td>
 * </tr>
 * <tr>
 * <td>Learning Analytics</td>
 * <td>Competency progress, learner profiles</td>
 * </tr>
 * <tr>
 * <td>Communication</td>
 * <td>Posts, answer posts, reactions, conversation participants (channel membership), notifications, notification settings</td>
 * </tr>
 * <tr>
 * <td>AI Features</td>
 * <td>Iris chat sessions, LLM token usage traces</td>
 * </tr>
 * <tr>
 * <td>Presentation Assessments</td>
 * <td>Presentation assessment instances, including scores, remarks, dates, and student links</td>
 * </tr>
 * <tr>
 * <td>Tutorial Groups</td>
 * <td>Tutorial group registrations (student assignments to groups)</td>
 * </tr>
 * <tr>
 * <td>Enrollment</td>
 * <td>Students, tutors, and editors removed from their groups</td>
 * </tr>
 * </table>
 */
@Service
@Profile(PROFILE_CORE)
@Lazy
public class CourseResetService {

    private static final Logger log = LoggerFactory.getLogger(CourseResetService.class);

    private static final int TOTAL_RESET_STEPS = 12;

    private final ExerciseDeletionService exerciseDeletionService;

    private final ExerciseRepository exerciseRepository;

    private final Optional<ExamDeletionApi> examDeletionApi;

    private final Optional<ExamRepositoryApi> examRepositoryApi;

    private final Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi;

    private final Optional<CompetencyProgressApi> competencyProgressApi;

    private final Optional<LearnerProfileApi> learnerProfileApi;

    private final Optional<IrisSettingsApi> irisSettingsApi;

    private final Optional<TutorialGroupApi> tutorialGroupApi;

    private final ConversationDataCleanupService conversationDataCleanupService;

    private final CourseNotificationRepository courseNotificationRepository;

    private final UserCourseNotificationSettingPresetRepository userCourseNotificationSettingPresetRepository;

    private final UserCourseNotificationSettingSpecificationRepository userCourseNotificationSettingSpecificationRepository;

    private final LLMTokenUsageRequestRepository llmTokenUsageRequestRepository;

    private final LLMTokenUsageTraceRepository llmTokenUsageTraceRepository;

    private final PresentationAssessmentInstanceRepository presentationAssessmentInstanceRepository;

    private final CourseOperationProgressService progressService;

    private final CourseAdminService courseAdminService;

    private final ParticipationRepository participationRepository;

    private final SubmissionRepository submissionRepository;

    private final UserCourseRoleRepository userCourseRoleRepository;

    private final CourseHomeVisitRepository homeVisitRepository;

    private final BonusRepository bonusRepository;

    public CourseResetService(ExerciseDeletionService exerciseDeletionService, ExerciseRepository exerciseRepository, Optional<ExamDeletionApi> examDeletionApi,
            Optional<ExamRepositoryApi> examRepositoryApi, Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi, Optional<CompetencyProgressApi> competencyProgressApi,
            Optional<LearnerProfileApi> learnerProfileApi, Optional<IrisSettingsApi> irisSettingsApi, Optional<TutorialGroupApi> tutorialGroupApi,
            ConversationDataCleanupService conversationDataCleanupService, CourseNotificationRepository courseNotificationRepository,
            UserCourseNotificationSettingPresetRepository userCourseNotificationSettingPresetRepository,
            UserCourseNotificationSettingSpecificationRepository userCourseNotificationSettingSpecificationRepository,
            LLMTokenUsageRequestRepository llmTokenUsageRequestRepository, LLMTokenUsageTraceRepository llmTokenUsageTraceRepository,
            PresentationAssessmentInstanceRepository presentationAssessmentInstanceRepository, CourseOperationProgressService progressService,
            CourseAdminService courseAdminService, ParticipationRepository participationRepository, SubmissionRepository submissionRepository,
            UserCourseRoleRepository userCourseRoleRepository, CourseHomeVisitRepository homeVisitRepository, BonusRepository bonusRepository) {
        this.homeVisitRepository = homeVisitRepository;
        this.bonusRepository = bonusRepository;
        this.exerciseDeletionService = exerciseDeletionService;
        this.exerciseRepository = exerciseRepository;
        this.examDeletionApi = examDeletionApi;
        this.examRepositoryApi = examRepositoryApi;
        this.lectureUnitRepositoryApi = lectureUnitRepositoryApi;
        this.competencyProgressApi = competencyProgressApi;
        this.learnerProfileApi = learnerProfileApi;
        this.irisSettingsApi = irisSettingsApi;
        this.tutorialGroupApi = tutorialGroupApi;
        this.conversationDataCleanupService = conversationDataCleanupService;
        this.courseNotificationRepository = courseNotificationRepository;
        this.userCourseNotificationSettingPresetRepository = userCourseNotificationSettingPresetRepository;
        this.userCourseNotificationSettingSpecificationRepository = userCourseNotificationSettingSpecificationRepository;
        this.llmTokenUsageRequestRepository = llmTokenUsageRequestRepository;
        this.llmTokenUsageTraceRepository = llmTokenUsageTraceRepository;
        this.presentationAssessmentInstanceRepository = presentationAssessmentInstanceRepository;
        this.progressService = progressService;
        this.courseAdminService = courseAdminService;
        this.participationRepository = participationRepository;
        this.submissionRepository = submissionRepository;
        this.userCourseRoleRepository = userCourseRoleRepository;
    }

    /**
     * Resets all student data for a course while preserving the course structure.
     * This removes all student, tutor, and editor data while keeping instructor assignments.
     * Progress is reported via WebSocket for real-time UI updates using weighted progress
     * that accounts for the complexity of each operation.
     *
     * @param courseId the ID of the course to reset
     */
    public void resetStudentData(long courseId) {
        log.info("Resetting all student data for course {}", courseId);
        ZonedDateTime startedAt = ZonedDateTime.now();
        int stepsCompleted = 0;

        double totalWeight = 0;
        double completedWeight = 0;

        // Per-exercise/exam failures are collected rather than aborting the whole batch at the first bad item; if any
        // occurred, the reset is reported as incomplete at the end so the caller retries it (the reset is idempotent).
        List<Long> failedItems = new ArrayList<>();

        CourseOperationClaim operationClaim = progressService.startOperation(courseId, CourseOperationType.RESET, "Resetting exercises", TOTAL_RESET_STEPS, startedAt);

        try {
            // Calculate weighted progress based on course content
            CourseSummaryDTO summary = courseAdminService.getCourseSummary(courseId);

            // Calculate actual exam weight based on real exam data (student exams, programming exercises)
            // Apply 0.5 factor for reset (structure preserved, only student data deleted)
            List<ExamDeletionInfoDTO> examInfoList = examRepositoryApi.map(api -> api.findDeletionInfoByCourseId(courseId)).orElse(List.of());
            double actualExamWeight = examInfoList.stream()
                    .mapToDouble(info -> CourseOperationWeights.calculateExamWeight(info.studentExamCount(), info.programmingExerciseCount()) * 0.5).sum();
            long presentationAssessmentInstanceCount = presentationAssessmentInstanceRepository.countByPresentationAssessmentCourseId(courseId);
            double presentationAssessmentInstanceWeight = presentationAssessmentInstanceCount * CourseOperationWeights.getWeightPerPresentationAssessmentInstance();

            totalWeight = CourseOperationWeights.calculateResetTotalWeight(summary, actualExamWeight) + presentationAssessmentInstanceWeight;

            // Exams of other courses would otherwise calculate their bonus from the missing results. Exams of this course are reset as well and keep their bonus settings.
            bonusRepository.deleteAllOfOtherCoursesFromCourse(courseId);

            // Step 1: Reset exercises (with per-exercise progress updates)
            completedWeight = resetExercisesWithWeightedProgress(courseId, stepsCompleted, operationClaim, completedWeight, totalWeight, failedItems);
            stepsCompleted++;

            // Step 2: Reset exams (with per-exam progress updates)
            completedWeight = resetExamsWithWeightedProgress(courseId, examInfoList, stepsCompleted, operationClaim, completedWeight, totalWeight, failedItems);
            stepsCompleted++;

            // Step 3: Delete competency progress
            double competencyProgressWeight = summary.numberOfCompetencyProgress() * CourseOperationWeights.getWeightPerCompetencyProgress();
            progressService.updateProgress(operationClaim, "Deleting competency progress", stepsCompleted, TOTAL_RESET_STEPS,
                    calculateProgressPercent(completedWeight, totalWeight));
            deleteCompetencyProgress(courseId);
            completedWeight += competencyProgressWeight;
            stepsCompleted++;

            // Step 4: Delete learner profiles
            double learnerProfileWeight = summary.numberOfLearnerProfiles() * CourseOperationWeights.getWeightPerLearnerProfile();
            progressService.updateProgress(operationClaim, "Deleting learner profiles", stepsCompleted, TOTAL_RESET_STEPS, calculateProgressPercent(completedWeight, totalWeight));
            deleteCourseLearnerProfiles(courseId);
            completedWeight += learnerProfileWeight;
            stepsCompleted++;

            // Step 5: Delete posts from conversations
            double postsWeight = summary.numberOfPosts() * CourseOperationWeights.getWeightPerPost() + summary.numberOfAnswerPosts() * CourseOperationWeights.getWeightPerAnswer();
            progressService.updateProgress(operationClaim, "Deleting posts", stepsCompleted, TOTAL_RESET_STEPS, calculateProgressPercent(completedWeight, totalWeight));
            deletePostsFromConversations(courseId);
            completedWeight += postsWeight;
            stepsCompleted++;

            // Step 6: Delete notifications
            progressService.updateProgress(operationClaim, "Deleting notifications", stepsCompleted, TOTAL_RESET_STEPS, calculateProgressPercent(completedWeight, totalWeight));
            deleteNotifications(courseId);
            completedWeight += CourseOperationWeights.getWeightNotifications();
            stepsCompleted++;

            // Step 7: Delete notification settings
            progressService.updateProgress(operationClaim, "Deleting notification settings", stepsCompleted, TOTAL_RESET_STEPS,
                    calculateProgressPercent(completedWeight, totalWeight));
            deleteNotificationSettings(courseId);
            completedWeight += CourseOperationWeights.getWeightNotificationSettings();
            stepsCompleted++;

            // Step 8: Delete Iris data
            double irisWeight = summary.numberOfIrisChatSessions() * CourseOperationWeights.getWeightPerIrisSession();
            progressService.updateProgress(operationClaim, "Deleting Iris data", stepsCompleted, TOTAL_RESET_STEPS, calculateProgressPercent(completedWeight, totalWeight));
            deleteIrisData(courseId);
            completedWeight += irisWeight;
            stepsCompleted++;

            // Step 9: Delete LLM token usage traces
            double llmWeight = summary.numberOfLLMTraces() * CourseOperationWeights.getWeightPerLlmTrace();
            progressService.updateProgress(operationClaim, "Deleting LLM usage traces", stepsCompleted, TOTAL_RESET_STEPS, calculateProgressPercent(completedWeight, totalWeight));
            deleteLLMTokenUsageTraces(courseId);
            completedWeight += llmWeight;
            stepsCompleted++;

            // Step 10: Delete presentation assessment instances
            progressService.updateProgress(operationClaim, "Deleting presentation assessment instances", stepsCompleted, TOTAL_RESET_STEPS,
                    calculateProgressPercent(completedWeight, totalWeight));
            deletePresentationAssessmentInstances(courseId);
            completedWeight += presentationAssessmentInstanceWeight;
            stepsCompleted++;

            // Step 11: Delete tutorial group registrations
            progressService.updateProgress(operationClaim, "Deleting tutorial group registrations", stepsCompleted, TOTAL_RESET_STEPS,
                    calculateProgressPercent(completedWeight, totalWeight));
            deleteTutorialGroupRegistrations(courseId);
            completedWeight += CourseOperationWeights.getWeightTutorialRegistrations();
            stepsCompleted++;

            // Step 12: Unenroll students, tutors, and editors
            long usersToUnenroll = summary.numberOfStudents() + summary.numberOfTutors() + summary.numberOfEditors();
            double unenrollWeight = usersToUnenroll * CourseOperationWeights.getWeightPerUserUnenroll();
            progressService.updateProgress(operationClaim, "Unenrolling users", stepsCompleted, TOTAL_RESET_STEPS, calculateProgressPercent(completedWeight, totalWeight));
            homeVisitRepository.deleteByCourseId(courseId);
            unenrollStudentsTutorsAndEditors(courseId);
            completedWeight += unenrollWeight;
            stepsCompleted++;

            // If any individual exercise/exam could not be reset, report the reset as incomplete so it is retried
            // (the retry is a no-op for the items that already succeeded) rather than silently marking it done.
            if (!failedItems.isEmpty()) {
                throw new IllegalStateException("Reset of course " + courseId + " is incomplete; failed to reset exercise/exam id(s): " + failedItems);
            }

            progressService.completeOperation(operationClaim, TOTAL_RESET_STEPS, 0);
            log.info("Successfully reset all student data for course {}", courseId);
        }
        catch (Exception e) {
            log.error("Failed to reset course {}", courseId, e);
            progressService.failOperation(operationClaim, "Reset failed", stepsCompleted, TOTAL_RESET_STEPS, 0, e.getMessage(),
                    calculateProgressPercent(completedWeight, totalWeight));
            throw e;
        }
        finally {
            progressService.releaseOperationClaim(operationClaim);
        }
    }

    private double calculateProgressPercent(double completedWeight, double totalWeight) {
        if (totalWeight <= 0) {
            return 0;
        }
        return Math.min(100.0, (completedWeight / totalWeight) * 100.0);
    }

    /**
     * Resets exercises with weighted progress reporting for individual exercise reset operations.
     * Each exercise's weight is calculated based on its type and the number of participations/submissions.
     *
     * @param courseId        the course ID
     * @param stepsCompleted  the number of steps completed so far
     * @param operationClaim  the claim that owns the reset operation
     * @param completedWeight the weight of already completed operations
     * @param totalWeight     the total weight for the entire reset
     * @return the updated completed weight after resetting all exercises
     */
    private double resetExercisesWithWeightedProgress(long courseId, int stepsCompleted, CourseOperationClaim operationClaim, double completedWeight, double totalWeight,
            List<Long> failedItems) {
        Set<ExerciseDeletionInfoDTO> exercises = exerciseRepository.findDeletionInfoByCourseId(courseId);
        int totalExercises = exercises.size();
        int processed = 0;

        for (ExerciseDeletionInfoDTO exercise : exercises) {
            // Calculate weight for this specific exercise (slightly less than delete since structure preserved)
            long participations = participationRepository.countByExerciseId(exercise.id());
            long submissions = submissionRepository.countByExerciseId(exercise.id());

            double exerciseWeight;
            if (exercise.isProgrammingExercise()) {
                exerciseWeight = CourseOperationWeights.calculateProgrammingExerciseWeight(participations, submissions) * 0.7;
            }
            else {
                exerciseWeight = CourseOperationWeights.calculateOtherExerciseWeight(participations, submissions) * 0.5;
            }

            // Report progress before resetting this exercise
            progressService.updateProgress(operationClaim, "Resetting exercise: " + exercise.title(), stepsCompleted, TOTAL_RESET_STEPS, processed, totalExercises, 0,
                    calculateProgressPercent(completedWeight, totalWeight));

            try {
                exerciseDeletionService.reset(exercise.id());
            }
            catch (Exception e) {
                log.error("Failed to reset exercise {} of course {}; continuing with the remaining exercises", exercise.id(), courseId, e);
                failedItems.add(exercise.id());
            }
            completedWeight += exerciseWeight;
            processed++;

            // Report progress after resetting
            progressService.updateProgress(operationClaim, "Resetting exercises", stepsCompleted, TOTAL_RESET_STEPS, processed, totalExercises, 0,
                    calculateProgressPercent(completedWeight, totalWeight));
        }

        return completedWeight;
    }

    /**
     * Resets exams with weighted progress reporting for individual exam reset operations.
     *
     * @param courseId        the course ID
     * @param examInfoList    pre-fetched exam deletion info (to avoid redundant queries)
     * @param stepsCompleted  the number of steps completed so far
     * @param operationClaim  the claim that owns the reset operation
     * @param completedWeight the weight of already completed operations
     * @param totalWeight     the total weight for the entire reset
     * @return the updated completed weight after resetting all exams
     */
    private double resetExamsWithWeightedProgress(long courseId, List<ExamDeletionInfoDTO> examInfoList, int stepsCompleted, CourseOperationClaim operationClaim,
            double completedWeight, double totalWeight, List<Long> failedItems) {
        if (examDeletionApi.isEmpty()) {
            return completedWeight;
        }

        int totalExams = examInfoList.size();
        int processed = 0;

        for (ExamDeletionInfoDTO examInfo : examInfoList) {
            double examWeight = CourseOperationWeights.calculateExamWeight(examInfo.studentExamCount(), examInfo.programmingExerciseCount()) * 0.5; // Less weight for reset vs
                                                                                                                                                    // delete

            progressService.updateProgress(operationClaim, "Resetting exam", stepsCompleted, TOTAL_RESET_STEPS, processed, totalExams, 0,
                    calculateProgressPercent(completedWeight, totalWeight));

            try {
                examDeletionApi.get().reset(examInfo.examId());
            }
            catch (Exception e) {
                log.error("Failed to reset exam {} of course {}; continuing with the remaining exams", examInfo.examId(), courseId, e);
                failedItems.add(examInfo.examId());
            }
            completedWeight += examWeight;
            processed++;

            progressService.updateProgress(operationClaim, "Resetting exams", stepsCompleted, TOTAL_RESET_STEPS, processed, totalExams, 0,
                    calculateProgressPercent(completedWeight, totalWeight));
        }

        return completedWeight;
    }

    /**
     * Deletes all competency progress records for students in the course.
     * The competency definitions themselves are preserved.
     *
     * @param courseId the ID of the course whose competency progress should be deleted
     */
    private void deleteCompetencyProgress(long courseId) {
        lectureUnitRepositoryApi.ifPresent(api -> api.deletePlaybackByCourseId(courseId));
        competencyProgressApi.ifPresent(api -> api.resetProgressByCourseId(courseId));
    }

    /**
     * Deletes all course-specific learner profiles for students in the course.
     * This removes learning analytics data collected for the course.
     *
     * @param courseId the ID of the course whose learner profiles should be deleted
     */
    private void deleteCourseLearnerProfiles(long courseId) {
        learnerProfileApi.ifPresent(api -> api.deleteAllForCourseId(courseId));
    }

    /**
     * Deletes all posts and messages from conversations in the course while preserving
     * the conversation/channel structure. Deletion is performed in the correct order
     * (reactions -> answer posts -> posts) to handle foreign key constraints,
     * as bulk delete queries bypass JPA cascade behavior.
     *
     * @param courseId the ID of the course whose posts should be deleted
     */
    private void deletePostsFromConversations(long courseId) {
        conversationDataCleanupService.deleteAllConversationDataForCourse(courseId);
    }

    /**
     * Deletes all course notifications for the course.
     *
     * @param courseId the ID of the course whose notifications should be deleted
     */
    private void deleteNotifications(long courseId) {
        courseNotificationRepository.deleteAllByCourseId(courseId);
    }

    /**
     * Deletes all user notification settings (presets and specifications) for the course.
     * This removes user preferences for how they receive notifications in this course.
     *
     * @param courseId the ID of the course whose notification settings should be deleted
     */
    private void deleteNotificationSettings(long courseId) {
        userCourseNotificationSettingPresetRepository.deleteAllByCourseId(courseId);
        userCourseNotificationSettingSpecificationRepository.deleteAllByCourseId(courseId);
    }

    /**
     * Deletes the students' Iris AI tutor data for the course: the chat sessions carrying the conversation history,
     * and the proactive struggle episodes of the course's own exercises.
     *
     * <p>
     * Episodes need their own call. They are keyed on the exercise rather than on a session, and the reset preserves
     * the course's exercises, so neither the session delete above nor the episode table's exercise foreign key would
     * reach them. Each row carries a {@code user_id} and the shape of one student's struggle, so leaving them behind
     * would keep student data past the reset that exists to remove it.
     *
     * @param courseId the ID of the course whose Iris data should be deleted
     */
    private void deleteIrisData(long courseId) {
        irisSettingsApi.ifPresent(api -> {
            api.deleteCourseChatSessions(courseId);
            api.deleteCourseProactiveEpisodes(courseId);
        });
    }

    /**
     * Deletes all LLM token usage traces for the course.
     * This removes records of AI model usage (tokens consumed, costs) for the course.
     *
     * @param courseId the ID of the course whose LLM traces should be deleted
     */
    private void deleteLLMTokenUsageTraces(long courseId) {
        // Delete requests first to avoid foreign key constraint violations
        llmTokenUsageRequestRepository.deleteAllByTraceCourseId(courseId);
        llmTokenUsageTraceRepository.deleteAllByCourseId(courseId);
    }

    /**
     * Deletes all presentation assessment instances for the course while preserving the presentation assessment definitions.
     *
     * @param courseId the ID of the course whose presentation assessment instances should be deleted
     */
    private void deletePresentationAssessmentInstances(long courseId) {
        presentationAssessmentInstanceRepository.deleteAllByCourseId(courseId);
    }

    /**
     * Deletes all tutorial group registrations for the course.
     * The tutorial group definitions themselves are preserved.
     *
     * @param courseId the ID of the course whose tutorial group registrations should be deleted
     */
    private void deleteTutorialGroupRegistrations(long courseId) {
        tutorialGroupApi.ifPresent(api -> api.deleteAllRegistrationsByCourseId(courseId));
    }

    /**
     * Unenrolls all students, tutors, and editors from the course.
     * Only instructors are preserved.
     *
     * @param courseId the ID of the course whose students, tutors, and editors should be unenrolled
     */
    private void unenrollStudentsTutorsAndEditors(long courseId) {
        userCourseRoleRepository.deleteByCourse_IdAndRoleIn(courseId, List.of(CourseRole.STUDENT, CourseRole.TEACHING_ASSISTANT, CourseRole.EDITOR));
    }
}

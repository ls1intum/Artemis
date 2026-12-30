package de.tum.cit.aet.artemis.course.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PRESENTATION_STUDENT_VIEW_ENABLED;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.api.CourseCompetencyApi;
import de.tum.cit.aet.artemis.communication.domain.FaqState;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.service.ModuleFeatureService;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.dto.CourseAvailableTabsDTO;
import de.tum.cit.aet.artemis.course.dto.CourseContentAvailabilityDTO;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exam.api.ExamRepositoryApi;
import de.tum.cit.aet.artemis.iris.api.IrisSettingsApi;
import de.tum.cit.aet.artemis.lecture.api.LectureApi;
import de.tum.cit.aet.artemis.quiz.api.QuizQuestionApi;
import de.tum.cit.aet.artemis.tutorialgroup.api.TutorialGroupApi;

/**
 * Service for computing which course overview tabs are available to a user.
 * <p>
 * This is the single source of truth for tab availability: the client uses it both to render the course sidebar and to
 * decide whether a tab may be opened. Each flag comes from a cheap indexed {@code exists}/{@code count} query or a
 * course column; no exercises, lectures, exams, scores or participations are loaded.
 */
@Profile(PROFILE_CORE)
@Service
@Lazy
public class CourseAvailableTabsService {

    private final Optional<LectureApi> lectureApi;

    private final Optional<ExamRepositoryApi> examRepositoryApi;

    private final Optional<CourseCompetencyApi> courseCompetencyApi;

    private final Optional<TutorialGroupApi> tutorialGroupApi;

    private final Optional<IrisSettingsApi> irisSettingsApi;

    private final Optional<QuizQuestionApi> quizQuestionApi;

    private final CourseRepository courseRepository;

    private final ModuleFeatureService moduleFeatureService;

    private final FeatureToggleService featureToggleService;

    public CourseAvailableTabsService(Optional<LectureApi> lectureApi, Optional<ExamRepositoryApi> examRepositoryApi, Optional<CourseCompetencyApi> courseCompetencyApi,
            Optional<TutorialGroupApi> tutorialGroupApi, Optional<IrisSettingsApi> irisSettingsApi, Optional<QuizQuestionApi> quizQuestionApi, CourseRepository courseRepository,
            ModuleFeatureService moduleFeatureService, FeatureToggleService featureToggleService) {
        this.lectureApi = lectureApi;
        this.examRepositoryApi = examRepositoryApi;
        this.courseCompetencyApi = courseCompetencyApi;
        this.tutorialGroupApi = tutorialGroupApi;
        this.irisSettingsApi = irisSettingsApi;
        this.quizQuestionApi = quizQuestionApi;
        this.courseRepository = courseRepository;
        this.moduleFeatureService = moduleFeatureService;
        this.featureToggleService = featureToggleService;
    }

    /**
     * Computes which course overview tabs are available for the given course and user. Each flag comes from a cheap
     * indexed {@code exists}/{@code count} query or a course column; no exercises, lectures, exams, scores or
     * participations are loaded.
     *
     * @param courseId the authorized course identifier
     * @param login    the viewer's login
     * @return the available tabs
     */
    public CourseAvailableTabsDTO getAvailableTabs(long courseId, String login) {
        boolean iris = irisSettingsApi.map(api -> api.isIrisEnabledForCourse(courseId)).orElse(false);
        return getAvailableTabs(courseId, login, iris);
    }

    /**
     * Reuses the course-level Iris decision made while loading the home page.
     *
     * @param courseId the authorized course identifier
     * @param login    the viewer's login
     * @param iris     whether Iris is enabled for this course
     * @return the available tabs
     */
    public CourseAvailableTabsDTO getAvailableTabs(long courseId, String login, boolean iris) {
        // One query answers whether the course has lectures, competencies, tutorial groups, accepted FAQs and
        // practice quizzes. Each of these used to be a separate round trip, one per feature module, on every course
        // entry. The database is shared regardless of which modules are enabled, so the course side can answer them all
        // at once — but enablement still has to be applied here, otherwise a disabled module would show its tab as soon
        // as any rows happen to exist.
        CourseContentAvailabilityDTO content = courseRepository.findContentAvailability(courseId, login, FaqState.ACCEPTED, ZonedDateTime.now())
                .orElseThrow(() -> new EntityNotFoundException("Course", courseId));
        boolean lectures = lectureApi.isPresent() && content.lectures();
        // The competency check covers both competencies and prerequisites (single-table inheritance)
        boolean competencies = courseCompetencyApi.isPresent() && content.competencies();
        boolean tutorialGroups = tutorialGroupApi.isPresent() && content.tutorialGroups();
        boolean training = quizQuestionApi.isPresent() && content.practiceQuizzes();
        boolean faq = content.acceptedFaqs();
        boolean smartQuizzes = content.studentPracticeEnabled() && courseCompetencyApi.isPresent() && moduleFeatureService.isHyperionEnabled()
                && featureToggleService.isFeatureEnabled(Feature.SmartQuizzes);
        boolean presentations = PRESENTATION_STUDENT_VIEW_ENABLED && content.presentationAssessmentsEnabled()
                && featureToggleService.isFeatureEnabled(Feature.PresentationAssessments);

        boolean exams = examRepositoryApi.isPresent() && content.visibleExams();

        var config = content.sharingConfiguration();
        boolean communication = config == CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING || config == CourseInformationSharingConfiguration.COMMUNICATION_ONLY;
        return new CourseAvailableTabsDTO(lectures, exams, competencies, tutorialGroups, iris, faq, content.learningPathsEnabled(), communication, training, smartQuizzes,
                presentations);
    }
}

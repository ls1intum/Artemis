package de.tum.cit.aet.artemis.atlas.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeQuestionDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSessionDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSessionReviewDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSessionSummaryDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeSubmissionDTO;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.dto.CourseAvailableTabsDTO;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionFailureMode;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterDecisionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterVerdictDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;
import de.tum.cit.aet.artemis.hyperion.repository.HyperionCourseSettingsRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.lecture.domain.Attachment;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.Slide;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.lecture.repository.AttachmentRepository;
import de.tum.cit.aet.artemis.lecture.repository.LectureUnitRepository;
import de.tum.cit.aet.artemis.lecture.test_repository.SlideTestRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.EntityIdRefDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.MultipleChoiceSubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCBatchTest;

class PracticeQuizIntegrationTest extends AbstractSpringIntegrationLocalCILocalVCBatchTest {

    private static final String TEST_PREFIX = "practicequiztest";

    @Autowired
    private QuizQuestionPoolItemRepository quizQuestionPoolItemRepository;

    @Autowired
    private HyperionCourseSettingsRepository settingsRepository;

    @Autowired
    private FeatureToggleService featureToggleService;

    @Autowired
    private CompetencyUtilService competencyUtilService;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private LectureUnitRepository lectureUnitRepository;

    @Autowired
    private AttachmentRepository attachmentRepository;

    @Autowired
    private SlideTestRepository slideRepository;

    private Course course;

    private QuizQuestionPoolItem poolItem1;

    private QuizQuestionPoolItem poolItem2;

    private QuizQuestionPoolItem poolItemUnreleased;

    private Competency competency;

    private LectureUnit lectureUnit;

    @BeforeEach
    void initTestCase() {
        featureToggleService.enableFeature(Feature.SmartQuizzes);
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
        course = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        competency = competencyUtilService.createCompetency(course, "Practice Competency");
        Lecture lecture = lectureUtilService.createLecture(course);
        lectureUnit = lectureUtilService.createTextUnit(lecture);

        // Create practice-eligible questions in the AI question pool
        poolItem1 = createPoolItem(0, "Item 1 Title", "Item 1 Text", competency.getId(), lectureUnit.getId());
        poolItem2 = createPoolItem(1, "Item 2 Title", "Item 2 Text", competency.getId(), lectureUnit.getId());

        // Create an unreleased lecture unit with a pool item to test that future-dated units are excluded
        TextUnit unreleasedUnit = lectureUtilService.createTextUnit(lecture);
        unreleasedUnit.setReleaseDate(ZonedDateTime.now().plusDays(7));
        lectureUnitRepository.save(unreleasedUnit);
        poolItemUnreleased = createPoolItem(2, "Item Unreleased", "Text", competency.getId(), unreleasedUnit.getId());
    }

    @AfterEach
    void tearDown() {
        featureToggleService.disableFeature(Feature.SmartQuizzes);
    }

    private QuizQuestionPoolItem createPoolItem(int index, String title, String text, Long competencyId, Long lectureUnitId) {
        QuizQuestionPoolItem item = new QuizQuestionPoolItem();
        item.setCourse(course);
        item.setCompetencyIds(Set.of(competencyId));
        item.setLectureUnitId(lectureUnitId);
        item.setLanguage(QuizQuestionGenerationLanguage.EN);
        item.setQuestionType(QuizQuestionGenerationType.MULTIPLE_CHOICE);
        item.setDifficulty(QuizQuestionDifficulty.MEDIUM);
        item.setItemIndex(index);
        item.setState(QuizQuestionPoolItemState.FILTERED);
        item.setAccepted(true);

        GeneratedQuizAnswerOptionDTO opt1 = new GeneratedQuizAnswerOptionDTO("Correct Option", true, "Hint 1", "Explanation 1");
        GeneratedQuizAnswerOptionDTO opt2 = new GeneratedQuizAnswerOptionDTO("Wrong Option", false, null, null);
        GeneratedQuizQuestionDTO question = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, title, text, List.of(opt1, opt2), "Overall Hint",
                "Overall Explanation");
        item.setQuestion(question);

        return quizQuestionPoolItemRepository.save(item);
    }

    @Test
    void testPracticeUsesEveryQuestionTheFilterAcceptedUnlessAnInstructorExcludedIt() {
        // the earlier filter accepted questions with a factual-error severity of 0.2, which flags them; a flag does not keep a question from use
        QuizQuestionPoolItem flagged = createPoolItem(3, "Flagged", "Text", competency.getId(), lectureUnit.getId());
        flagged.setDecision(
                new QuizQuestionFilterDecisionDTO(true, 0.8, List.of(new QuizQuestionFilterVerdictDTO(QuizQuestionFailureMode.FACTUAL_ERROR, 0.2, false, "a")), "checked", null));
        QuizQuestionPoolItem repaired = createPoolItem(4, "Repaired", "Text", competency.getId(), lectureUnit.getId());
        repaired.setDecision(new QuizQuestionFilterDecisionDTO(true, 1.0, List.of(new QuizQuestionFilterVerdictDTO(QuizQuestionFailureMode.EXPLANATION, 0, false, "Repaired: b")),
                "repaired", true));
        QuizQuestionPoolItem excluded = createPoolItem(5, "Excluded", "Text", competency.getId(), lectureUnit.getId());
        excluded.setReviewState(QuizQuestionReviewState.EXCLUDED);
        QuizQuestionPoolItem rejected = createPoolItem(6, "Rejected", "Text", competency.getId(), lectureUnit.getId());
        rejected.setAccepted(false);
        QuizQuestionPoolItem notJudged = createPoolItem(7, "Not judged", "Text", competency.getId(), lectureUnit.getId());
        notJudged.setState(QuizQuestionPoolItemState.GENERATED);
        notJudged.setAccepted(null);
        quizQuestionPoolItemRepository.saveAll(List.of(flagged, repaired, excluded, rejected, notJudged));

        List<Long> eligibleIds = quizQuestionPoolItemRepository.findAllPracticeEligibleCandidatesByCourseId(course.getId()).stream().map(QuizQuestionPoolCandidateDTO::id).toList();

        assertThat(eligibleIds).contains(poolItem1.getId(), flagged.getId(), repaired.getId()).doesNotContain(excluded.getId(), rejected.getId(), notJudged.getId(),
                poolItemUnreleased.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceUsesOnlyReviewedQuestionsWhileTheCourseAsksForThemAndNeverNamesTheReviewerOrTheEditor() throws Exception {
        settingsRepository.updateStudentPracticeEnabled(course.getId(), true);
        String practice = "/api/atlas/courses/" + course.getId() + "/smart-quizzes";
        User reviewer = userUtilService.createAndSaveUser(TEST_PREFIX + "reviewer");
        User editor = userUtilService.createAndSaveUser(TEST_PREFIX + "poolEditor");
        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isTrue();

        settingsRepository.updateOnlyReviewedQuestions(course.getId(), true);
        // no question is reviewed yet, so nothing is left to practice
        assertThat(quizQuestionPoolItemRepository.findAllPracticeEligibleCandidatesByCourseId(course.getId())).isEmpty();
        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isFalse();
        request.post(practice + "/start", null, HttpStatus.BAD_REQUEST);

        // the question was edited before it was reviewed, since an edit removes the review
        QuizQuestionPoolItem stored = quizQuestionPoolItemRepository.findByIdElseThrow(poolItem1.getId());
        quizQuestionPoolItemRepository.updateEditedQuestion(stored.getId(), stored.getVersion(), stored.getQuestion(), stored.getQuestion(), stored.getTestedLines(),
                editor.getId(), ZonedDateTime.now());
        quizQuestionPoolItemRepository.markReviewed(poolItem1.getId(), quizQuestionPoolItemRepository.findByIdElseThrow(poolItem1.getId()).getVersion(), reviewer.getId(),
                ZonedDateTime.now());
        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isTrue();
        String started = request.performMvcRequest(post(practice + "/start")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        PracticeSessionDTO session = request.get(practice + "/current", HttpStatus.OK, PracticeSessionDTO.class);
        assertThat(session.questions()).extracting(PracticeQuestionDTO::id).containsExactly(poolItem1.getId());

        request.postWithResponseBody(practice + "/sessions/" + session.id() + "/submit", new PracticeSubmissionDTO(List.of()), PracticeSessionReviewDTO.class, HttpStatus.OK);
        String reviewed = request.performMvcRequest(get(practice + "/sessions/" + session.id())).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        // what students receive names neither the reviewer nor the editor, nor when the question was reviewed or edited
        assertThat(List.of(started, reviewed)).allSatisfy(json -> assertThat(json).doesNotContain("reviewer", "reviewedAt", reviewer.getLogin(), reviewer.getLastName(), "editor",
                "editedAt", editor.getLogin(), editor.getLastName()));

        // A later edit must not expose an unreviewed replacement through the completed session.
        stored = quizQuestionPoolItemRepository.findByIdElseThrow(poolItem1.getId());
        quizQuestionPoolItemRepository.updateEditedQuestion(stored.getId(), stored.getVersion(), poolItem2.getQuestion(), stored.getQuestion(), stored.getTestedLines(),
                editor.getId(), ZonedDateTime.now());
        assertThat(request.get(practice + "/sessions/" + session.id(), HttpStatus.OK, PracticeSessionReviewDTO.class).questions()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void courseOptInControlsEveryPracticeEndpointAndPreservesSessions() throws Exception {
        String practice = "/api/atlas/courses/" + course.getId() + "/smart-quizzes";
        assertThat(availableTabs().smartQuizzes()).isFalse();
        request.post(practice + "/start", null, HttpStatus.FORBIDDEN);

        settingsRepository.updateStudentPracticeEnabled(course.getId(), true);
        assertThat(availableTabs().smartQuizzes()).isTrue();
        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isTrue();
        PracticeSessionDTO active = request.postWithResponseBody(practice + "/start", null, PracticeSessionDTO.class, HttpStatus.OK);
        String session = practice + "/sessions/" + active.id();

        settingsRepository.updateStudentPracticeEnabled(course.getId(), false);
        assertThat(availableTabs().smartQuizzes()).isFalse();
        request.get(practice + "/ready", HttpStatus.FORBIDDEN, Boolean.class);
        request.post(practice + "/start", null, HttpStatus.FORBIDDEN);
        request.get(practice + "/current", HttpStatus.FORBIDDEN, PracticeSessionDTO.class);
        request.get(practice + "/sessions", HttpStatus.FORBIDDEN, PracticeSessionSummaryDTO[].class);
        request.get(session, HttpStatus.FORBIDDEN, PracticeSessionReviewDTO.class);
        request.get(session + "/resume", HttpStatus.FORBIDDEN, PracticeSessionDTO.class);
        request.post(session + "/submit", new PracticeSubmissionDTO(List.of()), HttpStatus.FORBIDDEN);

        settingsRepository.updateStudentPracticeEnabled(course.getId(), true);
        assertThat(request.get(session + "/resume", HttpStatus.OK, PracticeSessionDTO.class).id()).isEqualTo(active.id());
        assertThat(request.get(practice + "/sessions", HttpStatus.OK, PracticeSessionSummaryDTO[].class)).singleElement()
                .satisfies(summary -> assertThat(summary.completed()).isFalse());

        lectureUnit.setReleaseDate(ZonedDateTime.now().plusDays(1));
        lectureUnitRepository.save(lectureUnit);
        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isFalse();
    }

    private CourseAvailableTabsDTO availableTabs() throws Exception {
        return request.get("/api/course/courses/" + course.getId() + "/available-tabs", HttpStatus.OK, CourseAvailableTabsDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void questionsWaitForBothTheUnitAndItsAttachmentToBeReleased() throws Exception {
        settingsRepository.updateStudentPracticeEnabled(course.getId(), true);
        ZonedDateTime future = ZonedDateTime.now().plusDays(1);
        lectureUnit.setReleaseDate(future);
        lectureUnitRepository.save(lectureUnit);
        AttachmentVideoUnit unit = lectureUtilService.createAttachmentVideoUnit(lectureUnit.getLecture(), false);
        unit.setReleaseDate(null);
        lectureUnitRepository.save(unit);
        unit.getAttachment().setReleaseDate(future);
        attachmentRepository.save(unit.getAttachment());
        QuizQuestionPoolItem item = createPoolItem(3, "From an attachment", "Text", competency.getId(), unit.getId());
        String practice = "/api/atlas/courses/" + course.getId() + "/smart-quizzes";

        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isFalse();
        request.post(practice + "/start", null, HttpStatus.BAD_REQUEST);

        // The file download also checks both dates when a unit has its own release date.
        ZonedDateTime past = ZonedDateTime.now().minusDays(1);
        unit.setReleaseDate(past);
        lectureUnitRepository.save(unit);
        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isFalse();

        unit.getAttachment().setReleaseDate(past);
        attachmentRepository.save(unit.getAttachment());
        unit.setReleaseDate(future);
        lectureUnitRepository.save(unit);
        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isFalse();

        unit.setReleaseDate(null);
        lectureUnitRepository.save(unit);
        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isTrue();
        PracticeSessionDTO active = request.postWithResponseBody(practice + "/start", null, PracticeSessionDTO.class, HttpStatus.OK);
        assertThat(active.questions()).extracting(PracticeQuestionDTO::id).containsExactly(item.getId());
    }

    @Test
    void practiceWithholdsTheOriginalPdfWhenStudentsReceiveADifferentFileOrTheDeckIsBeingReplaced() {
        AttachmentVideoUnit unit = lectureUtilService.createAttachmentVideoUnit(lectureUnit.getLecture(), false);
        Attachment attachment = unit.getAttachment();
        QuizQuestionPoolItem item = createPoolItem(3, "From a deck", "Text", competency.getId(), unit.getId());
        List<Long> itemIds = List.of(item.getId());
        Slide slide = addSlide(unit, 1);

        // API clients can upload a separate student PDF without marking individual slides hidden.
        String studentPdf = "student.pdf";
        assertThat(attachmentRepository.updateStudentVersionIfUnchangedSince(attachment.getId(), studentPdf, attachment.getVersion(), attachment.getSha256Hash(), null)).isOne();
        assertThat(quizQuestionPoolItemRepository.findVisiblePracticeItemsById(course.getId(), itemIds)).isEmpty();
        assertThat(attachmentRepository.clearStudentVersionOfFileIfUnchanged(attachment.getId(), studentPdf, attachment.getVersion(), attachment.getSha256Hash())).isOne();
        assertThat(quizQuestionPoolItemRepository.findVisiblePracticeItemsById(course.getId(), itemIds)).hasSize(1);

        // The student download also withholds the original while slide visibility still refers to an earlier file.
        slide.setAttachmentRevision(attachment.getVersion(), "previous-hash");
        slideRepository.save(slide);
        assertThat(quizQuestionPoolItemRepository.findVisiblePracticeItemsById(course.getId(), itemIds)).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void hidingOneSlideWithholdsTheDeckFromNewActiveAndCompletedSessions() throws Exception {
        settingsRepository.updateStudentPracticeEnabled(course.getId(), true);
        AttachmentVideoUnit unit = lectureUtilService.createAttachmentVideoUnit(lectureUnit.getLecture(), false);
        QuizQuestionPoolItem item = createPoolItem(3, "From a deck", "Text", competency.getId(), unit.getId());
        Slide slide = addSlide(unit, 1);
        addSlide(unit, 2);
        assertThat(quizQuestionPoolItemRepository.findAllPracticeEligibleCandidatesByCourseId(course.getId())).extracting(QuizQuestionPoolCandidateDTO::id)
                .containsExactlyInAnyOrder(poolItem1.getId(), poolItem2.getId(), item.getId());

        String practice = "/api/atlas/courses/" + course.getId() + "/smart-quizzes";
        PracticeSessionDTO first = request.postWithResponseBody(practice + "/start", null, PracticeSessionDTO.class, HttpStatus.OK);
        String completedSession = practice + "/sessions/" + first.id();
        PracticeSubmissionDTO submission = new PracticeSubmissionDTO(List.of());
        PracticeSessionReviewDTO completed = request.postWithResponseBody(completedSession + "/submit", submission, PracticeSessionReviewDTO.class, HttpStatus.OK);
        assertThat(completed.questions()).extracting(q -> q.question().id()).containsExactlyInAnyOrder(poolItem1.getId(), poolItem2.getId(), item.getId());
        PracticeSessionDTO active = request.postWithResponseBody(practice + "/start", null, PracticeSessionDTO.class, HttpStatus.OK);
        String activeSession = practice + "/sessions/" + active.id();

        slide.setHidden(ZonedDateTime.now().plusDays(1));
        slideRepository.save(slide);
        PracticeSessionDTO resumed = request.get(activeSession + "/resume", HttpStatus.OK, PracticeSessionDTO.class);
        assertThat(resumed.questions()).extracting(PracticeQuestionDTO::id).containsExactlyInAnyOrder(poolItem1.getId(), poolItem2.getId());
        PracticeSessionReviewDTO submitted = request.postWithResponseBody(activeSession + "/submit", submission, PracticeSessionReviewDTO.class, HttpStatus.OK);
        assertThat(submitted.questions()).extracting(q -> q.question().id()).containsExactlyInAnyOrder(poolItem1.getId(), poolItem2.getId());
        assertThat(submitted.maxPoints()).isEqualTo(2.0);
        assertThat(request.get(completedSession, HttpStatus.OK, PracticeSessionReviewDTO.class).questions()).extracting(q -> q.question().id())
                .containsExactlyInAnyOrder(poolItem1.getId(), poolItem2.getId());

        lectureUnit.setReleaseDate(ZonedDateTime.now().plusDays(1));
        lectureUnitRepository.save(lectureUnit);
        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isFalse();
        request.post(practice + "/start", null, HttpStatus.BAD_REQUEST);

        // Superseded pages are absent from the current deck; their old visibility no longer applies.
        slide.setSuperseded(true);
        slideRepository.save(slide);
        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isTrue();
        // A visible, retained question can still be reviewed after an instructor excluded it from new quizzes.
        item.setReviewState(QuizQuestionReviewState.EXCLUDED);
        quizQuestionPoolItemRepository.save(item);
        assertThat(request.get(practice + "/ready", HttpStatus.OK, Boolean.class)).isFalse();
        assertThat(request.get(completedSession, HttpStatus.OK, PracticeSessionReviewDTO.class).questions()).extracting(q -> q.question().id()).containsExactly(item.getId());
        // The deck question withheld at submission never counted towards the second attempt.
        lectureUnit.setReleaseDate(null);
        lectureUnitRepository.save(lectureUnit);
        assertThat(request.get(activeSession, HttpStatus.OK, PracticeSessionReviewDTO.class).questions()).isEqualTo(submitted.questions());
    }

    private Slide addSlide(AttachmentVideoUnit unit, int slideNumber) {
        Slide slide = new Slide();
        slide.setSlideNumber(slideNumber);
        slide.setSlideImagePath("practice-quiz-slide-" + slideNumber + ".png");
        slide.setAttachmentVideoUnit(unit);
        slide.setAttachmentRevision(unit.getAttachment().getVersion(), unit.getAttachment().getSha256Hash());
        return slideRepository.save(slide);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testStartAndSubmitPracticeQuizFlow() throws Exception {
        settingsRepository.updateStudentPracticeEnabled(course.getId(), true);
        // 1. Start practice session
        PracticeSessionDTO sessionDTO = request.postWithResponseBody("/api/atlas/courses/" + course.getId() + "/smart-quizzes/start", null, PracticeSessionDTO.class,
                HttpStatus.OK);

        assertThat(sessionDTO).isNotNull();
        assertThat(sessionDTO.id()).isPositive();
        assertThat(sessionDTO.questions()).isNotEmpty();

        long sessionId = sessionDTO.id();
        // Verify question explanation is hidden in practice session DTO and unreleased unit questions are excluded
        assertThat(sessionDTO.questions()).extracting(PracticeQuestionDTO::id).doesNotContain(poolItemUnreleased.getId());
        assertThat(sessionDTO.questions().getFirst().explanation()).isNull();

        // 2. Check current in-progress session
        PracticeSessionDTO currentSession = request.get("/api/atlas/courses/" + course.getId() + "/smart-quizzes/current", HttpStatus.OK, PracticeSessionDTO.class);
        assertThat(currentSession).isNotNull();
        assertThat(currentSession.id()).isEqualTo(sessionId);

        // 2b. Resume the session by its ID; its questions were stored together with the session and stay without solutions
        PracticeSessionDTO resumedSession = request.get("/api/atlas/courses/" + course.getId() + "/smart-quizzes/sessions/" + sessionId + "/resume", HttpStatus.OK,
                PracticeSessionDTO.class);
        assertThat(resumedSession.id()).isEqualTo(sessionId);
        assertThat(resumedSession.questions()).extracting(PracticeQuestionDTO::id).containsExactlyElementsOf(sessionDTO.questions().stream().map(PracticeQuestionDTO::id).toList());
        assertThat(resumedSession.questions().getFirst().explanation()).isNull();

        // 3. Attempting to review an unfinished session should fail to prevent leaking solutions
        request.get("/api/atlas/courses/" + course.getId() + "/smart-quizzes/sessions/" + sessionId, HttpStatus.BAD_REQUEST, PracticeSessionReviewDTO.class);

        // 4. Submit answers
        var malformedAnswer = new MultipleChoiceSubmittedAnswerFromLiveClientDTO(new EntityIdRefDTO(poolItem1.getId()), Collections.singleton(null));
        request.post("/api/atlas/courses/" + course.getId() + "/smart-quizzes/sessions/" + sessionId + "/submit", new PracticeSubmissionDTO(List.of(malformedAnswer)),
                HttpStatus.BAD_REQUEST);
        SubmittedAnswerFromLiveClientDTO answerDTO = new MultipleChoiceSubmittedAnswerFromLiveClientDTO(new EntityIdRefDTO(poolItem1.getId()), Set.of(new EntityIdRefDTO(0L)));
        PracticeSubmissionDTO submission = new PracticeSubmissionDTO(List.of(answerDTO));

        PracticeSessionReviewDTO reviewDTO = request.postWithResponseBody("/api/atlas/courses/" + course.getId() + "/smart-quizzes/sessions/" + sessionId + "/submit", submission,
                PracticeSessionReviewDTO.class, HttpStatus.OK);

        assertThat(reviewDTO).isNotNull();
        assertThat(reviewDTO.id()).isEqualTo(sessionId);
        assertThat(reviewDTO.completedAt()).isNotNull();
        assertThat(reviewDTO.questions()).isNotEmpty();
        // The course shows students no explanations (the default), so the review leaves them out
        assertThat(reviewDTO.questions().getFirst().question().explanation()).isNull();
        assertThat(reviewDTO.questions().getFirst().question().answerOptions()).allSatisfy(option -> assertThat(option.explanation()).isNull());

        // 4b. A second submission of the completed session is rejected, and it can no longer be resumed
        request.postWithResponseBody("/api/atlas/courses/" + course.getId() + "/smart-quizzes/sessions/" + sessionId + "/submit", submission, PracticeSessionReviewDTO.class,
                HttpStatus.BAD_REQUEST);
        request.get("/api/atlas/courses/" + course.getId() + "/smart-quizzes/sessions/" + sessionId + "/resume", HttpStatus.BAD_REQUEST, PracticeSessionDTO.class);

        // 5. Verify review endpoint; once the course shows explanations, the review includes them
        settingsRepository.editSettings(course.getId(),
                settings -> new HyperionCourseSettings(settings.poolGenerationEnabled(), settings.singleChoiceQuestionsPerTenSlides(), settings.multipleChoiceEnabled(),
                        settings.multipleChoiceQuestionsPerTenSlides(), settings.multipleChoiceMinCorrectOptions(), settings.multipleChoiceMaxCorrectOptions(),
                        settings.easyPercent(), settings.mediumPercent(), settings.hardPercent(), true, false, false));
        PracticeSessionReviewDTO fetchedReview = request.get("/api/atlas/courses/" + course.getId() + "/smart-quizzes/sessions/" + sessionId, HttpStatus.OK,
                PracticeSessionReviewDTO.class);
        assertThat(fetchedReview).isNotNull();
        assertThat(fetchedReview.id()).isEqualTo(sessionId);
        assertThat(fetchedReview.questions().getFirst().question().explanation()).isEqualTo("Overall Explanation");

        // 6. Verify sessions list
        List<PracticeSessionSummaryDTO> summaries = request.getList("/api/atlas/courses/" + course.getId() + "/smart-quizzes/sessions", HttpStatus.OK,
                PracticeSessionSummaryDTO.class);
        assertThat(summaries).hasSize(1);
        assertThat(summaries.getFirst().id()).isEqualTo(sessionId);
        assertThat(summaries.getFirst().completed()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testEndpointsBlockWhenFeatureToggleDisabled() throws Exception {
        settingsRepository.updateStudentPracticeEnabled(course.getId(), true);
        featureToggleService.disableFeature(Feature.SmartQuizzes);
        assertThat(availableTabs().smartQuizzes()).isFalse();
        request.post("/api/atlas/courses/" + course.getId() + "/smart-quizzes/start", null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testCrossCourseSessionAccessBlocked() throws Exception {
        settingsRepository.updateStudentPracticeEnabled(course.getId(), true);
        PracticeSessionDTO sessionDTO = request.postWithResponseBody("/api/atlas/courses/" + course.getId() + "/smart-quizzes/start", null, PracticeSessionDTO.class,
                HttpStatus.OK);
        // 1. Not enrolled in other course -> 403 Forbidden
        Course foreignCourse = courseUtilService.createCourse();
        request.get("/api/atlas/courses/" + foreignCourse.getId() + "/smart-quizzes/sessions/" + sessionDTO.id(), HttpStatus.FORBIDDEN, PracticeSessionReviewDTO.class);

        // 2. Enrolled in other course, but session belongs to course -> 404 Not Found
        Course enrolledOtherCourse = courseUtilService.createCourse();
        User student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.enrollUserInCourse(student, enrolledOtherCourse, CourseRole.STUDENT);
        settingsRepository.updateStudentPracticeEnabled(enrolledOtherCourse.getId(), true);
        request.get("/api/atlas/courses/" + enrolledOtherCourse.getId() + "/smart-quizzes/sessions/" + sessionDTO.id(), HttpStatus.NOT_FOUND, PracticeSessionReviewDTO.class);
    }
}

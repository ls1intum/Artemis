package de.tum.cit.aet.artemis.metis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.AdditionalAnswers;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.AiSelectionDecision;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.metis.domain.MetisCheck;
import de.tum.cit.aet.artemis.metis.domain.MetisCheckStatus;
import de.tum.cit.aet.artemis.metis.domain.MetisQuestion;
import de.tum.cit.aet.artemis.metis.dto.MetisQuestionApprovalRequestDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisQuestionDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisQuestionTextRequestDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisReviewPageDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisReviewRowDTO;
import de.tum.cit.aet.artemis.metis.repository.MetisCheckRepository;
import de.tum.cit.aet.artemis.metis.repository.MetisQuestionRepository;
import de.tum.cit.aet.artemis.metis.service.MetisQuestionGenerationService;
import de.tum.cit.aet.artemis.metis.service.MetisQuestionReviewService;
import de.tum.cit.aet.artemis.metis.util.MetisUtilService;
import de.tum.cit.aet.artemis.programming.AbstractProgrammingIntegrationIndependentTest;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroup;
import de.tum.cit.aet.artemis.tutorialgroup.util.TutorialGroupUtilService;

/**
 * The review of the generated questions of an exercise through its REST endpoints: the pages of the review, approving one main question or all of them, changing
 * the text of a main question, and the checks a regeneration makes before it asks the language model, each against the roles that may and may not use them and
 * against questions of another exercise.
 * <p>
 * The clock is frozen per method, so that the times of the approvals are known. A regeneration that passes every check needs the student's repository, which
 * this bucket cannot read, so it ends with the conflict of an unreadable repository here; {@code MetisGenerationIntegrationTest} covers the regeneration
 * itself against real repositories. No method switches the check of an exercise on, so no check of this class is ever claimed by a dispatch elsewhere.
 */
class MetisQuestionReviewIntegrationTest extends AbstractProgrammingIntegrationIndependentTest {

    private static final String TEST_PREFIX = "metisquestionreview";

    /** The frozen time of every method. Every other time is an offset from it, in whole seconds, which the database keeps exactly. */
    private static final ZonedDateTime NOW = ZonedDateTime.parse("2024-04-08T09:00:00Z");

    private static final ZonedDateTime DUE = NOW.minusDays(1);

    private static final String COMMIT_HASH = "c".repeat(40);

    /** The error key of a request that bean validation rejects. */
    private static final String VALIDATION = "validation";

    private static final String NEW_TEXT = "Which case does the second branch of compare handle?";

    @Autowired
    private MetisUtilService metisUtilService;

    @Autowired
    private MetisCheckRepository checkRepository;

    @Autowired
    private MetisQuestionRepository questionRepository;

    @Autowired
    private MetisQuestionGenerationService generationService;

    @Autowired
    private TutorialGroupUtilService tutorialGroupUtilService;

    private Course course;

    private ProgrammingExercise exercise;

    private long exerciseId;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 3, 1, 1, 1);
        course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(TEST_PREFIX);
        exercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        exerciseId = exercise.getId();
        Exercise stored = exerciseRepository.findByIdElseThrow(exerciseId);
        stored.setReleaseDate(DUE.minusDays(7));
        exerciseRepository.save(stored);
        exerciseUtilService.updateExerciseDueDate(exerciseId, DUE);
        // The fixture seeds cloud AI consent only for accounts without any decision; the regeneration checks the consent before it reads the repository
        for (String student : List.of("student1", "student2", "student3")) {
            userUtilService.setAiSelectionDecision(user(student), AiSelectionDecision.CLOUD_AI);
        }
        freezeClockAt(NOW);
    }

    @AfterEach
    void tearDown() {
        TimeUtil.resetClock();
    }

    @Nested
    class ReviewPage {

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldListTheMainQuestionsOfEveryStudentWithoutTheAnswers() throws Exception {
            MetisCheck inReview = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion second = mainQuestion(inReview, 2);
            MetisQuestion first = approved(mainQuestion(inReview, 1), NOW.minusHours(1));
            MetisCheck started = check(exercise, "student2", MetisCheckStatus.IN_PROGRESS);
            MetisQuestion answered = update(shown(mainQuestion(started, 1), NOW.minusMinutes(5)), question -> {
                question.setAnswerText("It copies the input.");
                question.setAnsweredAt(NOW.minusMinutes(4));
                question.setLlmScore(2);
                question.setLlmRationale("Vague about why the input is copied.");
                question.setLlmRatedAt(NOW.minusMinutes(4));
            });
            MetisQuestion followUp = metisUtilService.saveFollowUp(started.getId(), 2, answered.getId(), "Why is the copy needed?", 60);
            // A check that went back into the queue keeps the questions of its earlier run until its next run deletes them
            MetisCheck pending = check(exercise, "student3", MetisCheckStatus.PENDING);
            mainQuestion(pending, 1);

            String json = request.get(reviewPath(), HttpStatus.OK, String.class);
            MetisReviewPageDTO page = reviewPage("");

            assertThat(page.rows()).extracting(MetisReviewRowDTO::participationId).containsExactly(inReview.getParticipationId(), started.getParticipationId(),
                    pending.getParticipationId());
            assertThat(page.rows()).extracting(MetisReviewRowDTO::studentName).first().isEqualTo(TEST_PREFIX + "student1First " + TEST_PREFIX + "student1Last");
            assertThat(page.rows()).extracting(row -> row.check().status()).containsExactly(MetisCheckStatus.IN_REVIEW, MetisCheckStatus.IN_PROGRESS, MetisCheckStatus.PENDING);
            List<MetisQuestionDTO> questionsInReview = page.rows().getFirst().questions();
            assertThat(questionsInReview).extracting(MetisQuestionDTO::id).containsExactly(first.getId(), second.getId());
            assertThat(questionsInReview.getFirst().questionText()).isEqualTo(first.getQuestionText());
            assertThat(questionsInReview.getFirst().approvedAt().toInstant()).isEqualTo(NOW.minusHours(1).toInstant());
            assertThat(questionsInReview.getLast().approvedAt()).isNull();
            // The question of the started check tells the page that it has been shown, and nothing about its answer; its follow-up is never reviewed
            MetisQuestionDTO shownQuestion = page.rows().get(1).questions().getFirst();
            assertThat(shownQuestion.shownAt()).isNotNull();
            assertThat(page.rows().get(1).questions()).hasSize(1);
            assertThat(json).doesNotContain(followUp.getQuestionText(), "It copies the input.", "Vague about why the input is copied.", "llmScore", "answeredAt");
            assertThat(page.rows().getLast().questions()).isEmpty();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldFilterTheStudentsButCountEveryCheckOfTheExercise() throws Exception {
            tutorialGroup("Metis Monday", "student1", "student2");
            tutorialGroup("Metis A & B", "student3");
            MetisCheck first = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisCheck second = check(exercise, "student2", MetisCheckStatus.READY);
            MetisCheck third = check(exercise, "student3", MetisCheckStatus.IN_REVIEW);
            check(otherExercise(), "student1", MetisCheckStatus.FAILED);

            MetisReviewPageDTO inReview = reviewPage("?statuses=IN_REVIEW");
            MetisReviewPageDTO startable = reviewPage("?statuses=READY&statuses=IN_PROGRESS");
            MetisReviewPageDTO ofMonday = reviewPage("?tutorialGroupTitle=Metis%20Monday");
            MetisReviewPageDTO inReviewOfTheOtherGroup = reviewPage("?tutorialGroupTitle=Metis%20A%20%26%20B&statuses=IN_REVIEW");
            MetisReviewPageDTO ofNoGroup = reviewPage("?tutorialGroupTitle=Metis");

            assertThat(participationIds(inReview)).containsExactly(first.getParticipationId(), third.getParticipationId());
            assertThat(participationIds(startable)).containsExactly(second.getParticipationId());
            assertThat(participationIds(ofMonday)).containsExactly(first.getParticipationId(), second.getParticipationId());
            assertThat(participationIds(inReviewOfTheOtherGroup)).containsExactly(third.getParticipationId());
            assertThat(ofNoGroup.rows()).isEmpty();
            assertThat(List.of(inReview, startable, ofMonday, inReviewOfTheOtherGroup, ofNoGroup)).allSatisfy(page -> {
                assertThat(page.totalRows()).isEqualTo(page.rows().size());
                assertThat(page.statusCounts()).isEqualTo(Map.of(MetisCheckStatus.IN_REVIEW, 2L, MetisCheckStatus.READY, 1L));
                assertThat(page.tutorialGroupTitles()).containsExactly("Metis A & B", "Metis Monday");
            });
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldReadOnePageAndAnswerARequestPastTheLastOneWithTheLastOne() throws Exception {
            MetisCheck first = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisCheck second = check(exercise, "student2", MetisCheckStatus.IN_REVIEW);
            MetisCheck third = check(exercise, "student3", MetisCheckStatus.IN_REVIEW);

            MetisReviewPageDTO firstPage = reviewPage("?page=0&size=2");
            MetisReviewPageDTO secondPage = reviewPage("?page=1&size=2");
            // The approval of the last student of a filtered page empties it, and the page asks for it again
            MetisReviewPageDTO pastTheLast = reviewPage("?page=7&size=2");

            assertThat(firstPage.page()).isZero();
            assertThat(participationIds(firstPage)).containsExactly(first.getParticipationId(), second.getParticipationId());
            assertThat(secondPage.page()).isEqualTo(1);
            assertThat(participationIds(secondPage)).containsExactly(third.getParticipationId());
            assertThat(pastTheLast).isEqualTo(secondPage);
            assertThat(List.of(firstPage, secondPage)).extracting(MetisReviewPageDTO::totalRows).containsOnly(3);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldAnswerWithAnEmptyFirstPageWhenNoStudentHasACheck() throws Exception {
            assertThat(reviewPage("?page=3")).isEqualTo(new MetisReviewPageDTO(0, 0, Map.of(), List.of(), List.of()));
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldReadTheQuestionsOfThePageOnlyWithOneStatement() throws Exception {
            for (String student : List.of("student1", "student2", "student3")) {
                MetisCheck check = check(exercise, student, MetisCheckStatus.IN_REVIEW);
                mainQuestion(check, 1);
                mainQuestion(check, 2);
            }
            // The first request of a user may load what later requests find in a cache
            reviewPage("?size=1");
            queryInterceptor.startQueryCount();
            reviewPage("?size=1");
            long statementsForOneStudent = queryInterceptor.getQueryCount();

            MetisReviewPageDTO page = assertThatDb(() -> reviewPage("?size=3")).hasBeenCalledTimes(statementsForOneStudent);

            assertThat(page.rows()).hasSize(3).allSatisfy(row -> assertThat(row.questions()).hasSize(2));
            assertThat(statementsOnQuestions()).isEqualTo(1);
            // A page whose checks have no questions of their current generation does not ask for any
            queryInterceptor.startQueryCount();
            reviewPage("?statuses=PENDING");
            assertThat(statementsOnQuestions()).isZero();
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = { "?page=-1", "?size=0", "?size=101", "?statuses=APPROVED" })
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseAParameterOutOfItsRange(String query) throws Exception {
            request.get(reviewPath() + query, HttpStatus.BAD_REQUEST, MetisReviewPageDTO.class);
        }

        private static List<Long> participationIds(MetisReviewPageDTO page) {
            return page.rows().stream().map(MetisReviewRowDTO::participationId).toList();
        }

        private long statementsOnQuestions() {
            return queryInterceptor.getStatements().stream().filter(sql -> sql.toLowerCase(Locale.ROOT).contains("from metis_question")).count();
        }

        private TutorialGroup tutorialGroup(String title, String... students) {
            Set<User> members = Stream.of(students).map(MetisQuestionReviewIntegrationTest.this::user).collect(Collectors.toSet());
            return tutorialGroupUtilService.createAndSaveTutorialGroup(course.getId(), title, "", 10, false, "Garching", "English", user("tutor1"), members);
        }
    }

    @Nested
    class ApproveQuestion {

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldApproveAMainQuestionAndReleaseTheCheckWithTheLastOne() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion first = mainQuestion(check, 1);
            MetisQuestion second = mainQuestion(check, 2);

            MetisQuestionDTO approvedFirst = approve(first);

            assertThat(approvedFirst.id()).isEqualTo(first.getId());
            assertThat(approvedFirst.questionText()).isEqualTo(first.getQuestionText());
            assertThat(approvedFirst.approvedAt().toInstant()).isEqualTo(NOW.toInstant());
            assertThat(statusOf(check)).as("one main question is still unapproved").isEqualTo(MetisCheckStatus.IN_REVIEW);

            freezeClockAt(NOW.plusMinutes(5));
            MetisQuestionDTO approvedSecond = approve(second);

            assertThat(approvedSecond.approvedAt().toInstant()).isEqualTo(NOW.plusMinutes(5).toInstant());
            assertThat(statusOf(check)).isEqualTo(MetisCheckStatus.READY);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldKeepTheFirstApprovalWhenAQuestionIsApprovedAgain() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion question = mainQuestion(check, 1);
            approve(question);
            freezeClockAt(NOW.plusHours(1));

            MetisQuestionDTO approvedAgain = approve(question);

            assertThat(approvedAgain.approvedAt().toInstant()).isEqualTo(NOW.toInstant());
            assertThat(statusOf(check)).isEqualTo(MetisCheckStatus.READY);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldReleaseACheckWhoseQuestionsAreApprovedWhenAnApprovalIsRepeated() throws Exception {
            // A request that approved the last question and was interrupted before it released the check
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion question = approved(mainQuestion(check, 1), NOW.minusHours(1));

            approve(question);

            assertThat(statusOf(check)).isEqualTo(MetisCheckStatus.READY);
            assertThat(reload(question).getApprovedAt().toInstant()).isEqualTo(NOW.minusHours(1).toInstant());
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToApproveAFollowUpQuestion() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_PROGRESS);
            MetisQuestion main = shown(mainQuestion(check, 1), NOW.minusMinutes(5));
            MetisQuestion followUp = metisUtilService.saveFollowUp(check.getId(), 2, main.getId(), "Why is the copy needed?", 60);

            request.postAndExpectError(approvePath(followUp), seenNow(followUp), HttpStatus.BAD_REQUEST, "metis.notMainQuestion");

            assertThat(reload(followUp).getApprovedAt()).isNull();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToApproveAQuestionThatAnotherEditorHadGeneratedAgainMeanwhile() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion question = mainQuestion(check, 1);
            MetisQuestionApprovalRequestDTO seen = seenNow(question);
            // While this editor reads the question, another one has it generated again
            questionRepository.replaceAfterRegenerationSharingTheCheck(check.getId(), question.getId(), "Why does the copy keep the input intact?", 120, 0,
                    question.getQuestionText());

            request.postAndExpectError(approvePath(question), seen, HttpStatus.CONFLICT, "metis.questionChanged");

            assertThat(reload(question).getApprovedAt()).isNull();
            assertThat(statusOf(check)).as("nobody has reviewed the new text").isEqualTo(MetisCheckStatus.IN_REVIEW);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToApproveAQuestionWhoseTextAnotherEditorChangedMeanwhileAndApproveItOnceRead() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion question = mainQuestion(check, 1);
            MetisQuestionApprovalRequestDTO seen = seenNow(question);
            questionRepository.updateTextIfNotShown(question.getId(), NEW_TEXT);

            request.postAndExpectError(approvePath(question), seen, HttpStatus.CONFLICT, "metis.questionChanged");
            assertThat(reload(question).getApprovedAt()).isNull();

            // The review page loads the question again after the refusal, and the approval of what it shows now holds
            assertThat(approve(question).questionText()).isEqualTo(NEW_TEXT);
            assertThat(reload(question).getApprovedAt()).isNotNull();
            assertThat(statusOf(check)).isEqualTo(MetisCheckStatus.READY);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToApproveAQuestionWhoseIdentifierAnotherEditorCorrectedOnlyInCase() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion question = update(mainQuestion(check, 1), stored -> stored.setQuestionText("Why does getID return a copy of the list?"));
            MetisQuestionApprovalRequestDTO seen = seenNow(question);
            // Another editor corrects the identifier while this one reads the question; the collation of the column on MySQL would equate the two texts
            String corrected = "Why does getId return a copy of the list?";
            questionRepository.updateTextIfNotShown(question.getId(), corrected);

            request.postAndExpectError(approvePath(question), seen, HttpStatus.CONFLICT, "metis.questionChanged");

            assertThat(reload(question).getApprovedAt()).isNull();
            assertThat(statusOf(check)).isEqualTo(MetisCheckStatus.IN_REVIEW);
            // The review page loads the question again after the refusal, and the approval of the corrected text holds
            assertThat(approve(question).questionText()).isEqualTo(corrected);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseAnApprovalThatDoesNotNameTheRegenerationCountTheEditorSaw() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion question = mainQuestion(check, 1);

            // Read as 0, the missing count would match a question that was never generated again
            request.postWithoutResponseBody(approvePath(question), Map.of("questionText", question.getQuestionText()), HttpStatus.BAD_REQUEST);

            assertThat(reload(question).getApprovedAt()).isNull();
            assertThat(statusOf(check)).isEqualTo(MetisCheckStatus.IN_REVIEW);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToApproveAQuestionThatAnotherEditorApprovedAndThenChangedMeanwhile() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion question = mainQuestion(check, 1);
            MetisQuestionApprovalRequestDTO seen = seenNow(question);
            // While this editor reads the question, another one approves it and then changes its text, which keeps the approval
            approve(question);
            questionRepository.updateTextIfNotShown(question.getId(), NEW_TEXT);

            request.postAndExpectError(approvePath(question), seen, HttpStatus.CONFLICT, "metis.questionChanged");

            // The review page loads the question again after the refusal, and the approval of what it shows now holds without a second approval time
            ZonedDateTime approvedAt = reload(question).getApprovedAt();
            freezeClockAt(NOW.plusMinutes(5));
            assertThat(approve(question).questionText()).isEqualTo(NEW_TEXT);
            assertThat(reload(question).getApprovedAt().toInstant()).isEqualTo(approvedAt.toInstant());
        }
    }

    @Nested
    class ApproveAllQuestions {

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldApproveEveryOpenMainQuestionAndReleaseTheChecksInReview() throws Exception {
            MetisCheck unapproved = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion firstOfUnapproved = mainQuestion(unapproved, 1);
            MetisQuestion secondOfUnapproved = mainQuestion(unapproved, 2);
            MetisCheck partlyApproved = check(exercise, "student2", MetisCheckStatus.IN_REVIEW);
            MetisQuestion approvedBefore = approved(mainQuestion(partlyApproved, 1), NOW.minusDays(1));
            MetisQuestion openOfPartlyApproved = mainQuestion(partlyApproved, 2);
            MetisCheck started = check(exercise, "student3", MetisCheckStatus.IN_PROGRESS);
            MetisQuestion mainOfStarted = shown(mainQuestion(started, 1), NOW.minusMinutes(5));
            MetisQuestion followUp = metisUtilService.saveFollowUp(started.getId(), 2, mainOfStarted.getId(), "Why is the copy needed?", 60);
            MetisCheck ofOtherExercise = check(otherExercise(), "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion questionOfOtherExercise = mainQuestion(ofOtherExercise, 1);

            request.postWithoutResponseBody(approveAllPath(), HttpStatus.OK, new LinkedMultiValueMap<>());

            for (MetisQuestion approvedNow : List.of(firstOfUnapproved, secondOfUnapproved, openOfPartlyApproved, mainOfStarted)) {
                ZonedDateTime approvedAt = reload(approvedNow).getApprovedAt();
                assertThat(approvedAt).as("approval of question %d", approvedNow.getId()).isNotNull();
                assertThat(approvedAt.toInstant()).isEqualTo(NOW.toInstant());
            }
            assertThat(reload(approvedBefore).getApprovedAt().toInstant()).isEqualTo(NOW.minusDays(1).toInstant());
            assertThat(reload(followUp).getApprovedAt()).as("follow-ups are never reviewed").isNull();
            assertThat(statusOf(unapproved)).isEqualTo(MetisCheckStatus.READY);
            assertThat(statusOf(partlyApproved)).isEqualTo(MetisCheckStatus.READY);
            assertThat(statusOf(started)).isEqualTo(MetisCheckStatus.IN_PROGRESS);
            assertThat(reload(questionOfOtherExercise).getApprovedAt()).isNull();
            assertThat(statusOf(ofOtherExercise)).isEqualTo(MetisCheckStatus.IN_REVIEW);
        }
    }

    @Nested
    class UpdateQuestionText {

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = MetisCheckStatus.class, names = { "READY", "IN_REVIEW" })
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldReplaceTheTextAndKeepTheApproval(MetisCheckStatus status) throws Exception {
            MetisCheck check = check(exercise, "student1", status);
            MetisQuestion question = approved(mainQuestion(check, 1), NOW.minusHours(1));

            MetisQuestionDTO changed = updateText(question, "  " + NEW_TEXT + "\n");

            assertThat(changed.questionText()).isEqualTo(NEW_TEXT);
            assertThat(changed.approvedAt().toInstant()).isEqualTo(NOW.minusHours(1).toInstant());
            assertThat(changed.regenerationCount()).isZero();
            assertThat(reload(question).getQuestionText()).isEqualTo(NEW_TEXT);
            assertThat(statusOf(check)).isEqualTo(status);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToChangeAShownQuestion() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_PROGRESS);
            MetisQuestion question = shown(mainQuestion(check, 1), NOW.minusMinutes(1));

            request.putAndExpectError(textPath(question), new MetisQuestionTextRequestDTO(NEW_TEXT), HttpStatus.CONFLICT, "metis.questionShown");

            assertThat(reload(question).getQuestionText()).isEqualTo(question.getQuestionText());
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToChangeAnUnshownQuestionOfAStartedCheck() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_PROGRESS);
            shown(mainQuestion(check, 1), NOW.minusMinutes(1));
            MetisQuestion unshown = mainQuestion(check, 2);

            request.putAndExpectError(textPath(unshown), new MetisQuestionTextRequestDTO(NEW_TEXT), HttpStatus.CONFLICT, "metis.notEditable");

            assertThat(reload(unshown).getQuestionText()).isEqualTo(unshown.getQuestionText());
        }

        @ParameterizedTest(name = "{0}")
        @EnumSource(value = MetisCheckStatus.class, names = { "PENDING", "GENERATING", "SKIPPED", "FAILED" })
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToChangeAQuestionLeftOverFromAnEarlierGeneration(MetisCheckStatus status) throws Exception {
            // A check that went back into the queue keeps the questions of its earlier run until its next run deletes them, and so does one whose run failed
            // unexpectedly before it got that far
            MetisCheck check = check(exercise, "student1", status);
            MetisQuestion leftover = mainQuestion(check, 1);

            request.putAndExpectError(textPath(leftover), new MetisQuestionTextRequestDTO(NEW_TEXT), HttpStatus.CONFLICT, "metis.notEditable");

            assertThat(reload(leftover).getQuestionText()).isEqualTo(leftover.getQuestionText());
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToChangeAFollowUpQuestion() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_PROGRESS);
            MetisQuestion main = shown(mainQuestion(check, 1), NOW.minusMinutes(5));
            MetisQuestion followUp = metisUtilService.saveFollowUp(check.getId(), 2, main.getId(), "Why is the copy needed?", 60);

            request.putAndExpectError(textPath(followUp), new MetisQuestionTextRequestDTO(NEW_TEXT), HttpStatus.BAD_REQUEST, "metis.notMainQuestion");

            assertThat(reload(followUp).getQuestionText()).isEqualTo("Why is the copy needed?");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRejectABlankOrTooLongText() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.READY);
            MetisQuestion question = mainQuestion(check, 1);

            request.putAndExpectError(textPath(question), new MetisQuestionTextRequestDTO(" \n "), HttpStatus.BAD_REQUEST, VALIDATION);
            request.putAndExpectError(textPath(question), new MetisQuestionTextRequestDTO("x".repeat(2001)), HttpStatus.BAD_REQUEST, VALIDATION);

            assertThat(reload(question).getQuestionText()).isEqualTo(question.getQuestionText());
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldStoreTheTextWithoutTheControlCharactersThatADatabaseCannotStore() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.READY);
            MetisQuestion question = mainQuestion(check, 1);

            // PostgreSQL refuses U+0000 in a text column; line breaks and tabs stay. What surrounds the text is dropped only once those characters are gone
            MetisQuestionDTO changed = updateText(question, "\u0000 Which case does\u0007 this handle?\n\tif (left == right) \u0000");

            assertThat(changed.questionText()).isEqualTo("Which case does this handle?\n\tif (left == right)");
            assertThat(reload(question).getQuestionText()).isEqualTo(changed.questionText());
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRejectATextOfNothingButControlCharactersAndWhiteSpace() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.READY);
            MetisQuestion question = mainQuestion(check, 1);

            request.putAndExpectError(textPath(question), new MetisQuestionTextRequestDTO("\u0000 \u0007\n"), HttpStatus.BAD_REQUEST, "metis.emptyQuestionText");

            assertThat(reload(question).getQuestionText()).isEqualTo(question.getQuestionText());
        }

        @Test
        void shouldRefuseTheChangeWhenTheStudentIsShownTheQuestionWhileTheRequestRuns() {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.READY);
            MetisQuestion question = mainQuestion(check, 1);
            // The student starts and sees the question after every read of the request, right before its write
            MetisQuestionReviewService service = serviceWithAWriteThatRuns(() -> {
                checkRepository.markStarted(check.getId(), NOW);
                questionRepository.markShown(question.getId(), NOW);
            });

            assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> service.updateQuestionText(exerciseId, question.getId(), NEW_TEXT))
                    .extracting(ConflictException::getErrorKey).isEqualTo("metis.questionShown");
            assertThat(reload(question).getQuestionText()).isEqualTo(question.getQuestionText());
        }

        @Test
        void shouldRefuseTheChangeWhenTheStudentStartsWhileTheRequestRuns() {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion question = mainQuestion(check, 2);
            // The student's window opened and the student started after every read of the request; the first question is shown, this one is not
            MetisQuestionReviewService service = serviceWithAWriteThatRuns(() -> checkRepository.markStarted(check.getId(), NOW));

            assertThatExceptionOfType(ConflictException.class).isThrownBy(() -> service.updateQuestionText(exerciseId, question.getId(), NEW_TEXT))
                    .extracting(ConflictException::getErrorKey).isEqualTo("metis.notEditable");
            assertThat(reload(question).getQuestionText()).isEqualTo(question.getQuestionText());
        }

        /**
         * The review service with a question repository whose statements all run against the database, but which lets a parallel action happen right before
         * the statement that writes the text.
         */
        private MetisQuestionReviewService serviceWithAWriteThatRuns(Runnable parallelAction) {
            Answer<Object> realStatement = AdditionalAnswers.delegatesTo(questionRepository);
            MetisQuestionRepository racingRepository = mock(MetisQuestionRepository.class, invocation -> {
                if ("updateTextSharingTheCheck".equals(invocation.getMethod().getName())) {
                    parallelAction.run();
                }
                return realStatement.answer(invocation);
            });
            return new MetisQuestionReviewService(racingRepository, checkRepository, generationService);
        }
    }

    @Nested
    class RegenerateQuestion {

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToRegenerateAFollowUpQuestion() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_PROGRESS);
            MetisQuestion main = shown(mainQuestion(check, 1), NOW.minusMinutes(5));
            MetisQuestion followUp = metisUtilService.saveFollowUp(check.getId(), 2, main.getId(), "Why is the copy needed?", 60);

            request.postAndExpectError(regeneratePath(followUp), null, HttpStatus.BAD_REQUEST, "metis.notMainQuestion");

            verifyNoInteractions(metisLlmService);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToRegenerateAShownQuestion() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_PROGRESS);
            MetisQuestion question = shown(mainQuestion(check, 1), NOW.minusMinutes(1));

            request.postAndExpectError(regeneratePath(question), null, HttpStatus.CONFLICT, "metis.questionShown");

            verifyNoInteractions(metisLlmService);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldRefuseToRegenerateAnUnshownQuestionOfAStartedCheck() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_PROGRESS);
            shown(mainQuestion(check, 1), NOW.minusMinutes(1));
            MetisQuestion unshown = mainQuestion(check, 2);

            request.postAndExpectError(regeneratePath(unshown), null, HttpStatus.CONFLICT, "metis.notEditable");

            assertThat(reload(unshown).getRegenerationCount()).isZero();
            verifyNoInteractions(metisLlmService);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldAnswerConflictWithoutCallingTheModelWhenTheRepositoryCannotBeRead() throws Exception {
            metisUtilService.saveConfig(exerciseId, false, true, null, null);
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.READY);
            MetisQuestion question = approved(mainQuestion(check, 1), NOW.minusHours(1));

            request.postAndExpectError(regeneratePath(question), null, HttpStatus.CONFLICT, "metis.repositoryUnavailable");

            // The repository is read before the check moves into review for the call, so nothing changed
            MetisQuestion unchanged = reload(question);
            assertThat(unchanged.getQuestionText()).isEqualTo(question.getQuestionText());
            assertThat(unchanged.getRegenerationCount()).isZero();
            assertThat(unchanged.getApprovedAt().toInstant()).isEqualTo(NOW.minusHours(1).toInstant());
            assertThat(statusOf(check)).isEqualTo(MetisCheckStatus.READY);
            verifyNoInteractions(metisLlmService);
        }
    }

    @Nested
    class Authorization {

        @Test
        @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
        void shouldNotFindAQuestionOfAnotherExercise() throws Exception {
            MetisCheck check = check(otherExercise(), "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion question = mainQuestion(check, 1);

            request.postWithResponseBody(approvePath(question), seenNow(question), MetisQuestionDTO.class, HttpStatus.NOT_FOUND);
            request.put(textPath(question), new MetisQuestionTextRequestDTO(NEW_TEXT), HttpStatus.NOT_FOUND);
            request.postWithResponseBody(regeneratePath(question), null, MetisQuestionDTO.class, HttpStatus.NOT_FOUND);

            assertUnchanged(question, check);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
        void shouldForbidATutorEveryReviewAction() throws Exception {
            assertEveryReviewActionIsForbidden();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void shouldForbidAStudentEveryReviewAction() throws Exception {
            assertEveryReviewActionIsForbidden();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
        void shouldLetAnInstructorReviewTheQuestions() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion first = mainQuestion(check, 1);
            MetisQuestion second = mainQuestion(check, 2);

            assertThat(reviewPage("").rows()).hasSize(1);
            assertThat(updateText(first, NEW_TEXT).questionText()).isEqualTo(NEW_TEXT);
            assertThat(approve(first).approvedAt()).isNotNull();
            request.postWithoutResponseBody(approveAllPath(), HttpStatus.OK, new LinkedMultiValueMap<>());

            assertThat(reload(second).getApprovedAt()).isNotNull();
            assertThat(statusOf(check)).isEqualTo(MetisCheckStatus.READY);
        }

        private void assertEveryReviewActionIsForbidden() throws Exception {
            MetisCheck check = check(exercise, "student1", MetisCheckStatus.IN_REVIEW);
            MetisQuestion question = mainQuestion(check, 1);

            request.get(reviewPath(), HttpStatus.FORBIDDEN, MetisReviewPageDTO.class);
            request.postWithResponseBody(approvePath(question), seenNow(question), MetisQuestionDTO.class, HttpStatus.FORBIDDEN);
            request.postWithoutResponseBody(approveAllPath(), HttpStatus.FORBIDDEN, new LinkedMultiValueMap<>());
            request.put(textPath(question), new MetisQuestionTextRequestDTO(NEW_TEXT), HttpStatus.FORBIDDEN);
            request.postWithResponseBody(regeneratePath(question), null, MetisQuestionDTO.class, HttpStatus.FORBIDDEN);

            assertUnchanged(question, check);
            verifyNoInteractions(metisLlmService);
        }

        private void assertUnchanged(MetisQuestion question, MetisCheck check) {
            MetisQuestion stored = reload(question);
            assertThat(stored.getApprovedAt()).isNull();
            assertThat(stored.getQuestionText()).isEqualTo(question.getQuestionText());
            assertThat(stored.getRegenerationCount()).isZero();
            assertThat(statusOf(check)).isEqualTo(MetisCheckStatus.IN_REVIEW);
        }
    }

    /**
     * A second programming exercise of the course, whose questions the review of the fixture exercise must neither find nor change.
     */
    private ProgrammingExercise otherExercise() {
        return programmingExerciseUtilService.addProgrammingExerciseToCourse(course, false, ProgrammingLanguage.JAVA, "Metis other", "METISOTHER", null);
    }

    private ProgrammingExerciseStudentParticipation participation(ProgrammingExercise participationExercise, String userSuffix) {
        var participation = ParticipationFactory.generateIndividualProgrammingExerciseStudentParticipation(participationExercise, user(userSuffix));
        String repositoryName = (participationExercise.getProjectKey() + "-" + TEST_PREFIX + userSuffix).toLowerCase(Locale.ROOT);
        participation.setRepositoryUri("http://localhost/git/" + participationExercise.getProjectKey() + "/" + repositoryName + ".git");
        return programmingExerciseStudentParticipationRepository.save(participation);
    }

    private MetisCheck check(ProgrammingExercise checkExercise, String userSuffix, MetisCheckStatus status) {
        return metisUtilService.saveGeneratedCheck(participation(checkExercise, userSuffix).getId(), status, COMMIT_HASH);
    }

    private MetisQuestion mainQuestion(MetisCheck check, int order) {
        return metisUtilService.saveMainQuestion(check.getId(), order, "src/Sorter" + order + ".java", 10 + order, "What does part " + order + " of the sorter do?", 120);
    }

    private MetisQuestion approved(MetisQuestion question, ZonedDateTime approvedAt) {
        return update(question, stored -> stored.setApprovedAt(approvedAt));
    }

    private MetisQuestion shown(MetisQuestion question, ZonedDateTime shownAt) {
        return update(question, stored -> stored.setShownAt(shownAt));
    }

    private MetisQuestion update(MetisQuestion question, Consumer<MetisQuestion> change) {
        MetisQuestion stored = reload(question);
        change.accept(stored);
        return questionRepository.save(stored);
    }

    private MetisQuestion reload(MetisQuestion question) {
        return questionRepository.findByIdElseThrow(question.getId());
    }

    private MetisCheckStatus statusOf(MetisCheck check) {
        return checkRepository.findByIdElseThrow(check.getId()).getStatus();
    }

    /** Approves a question as an editor who sees it as it is stored now. */
    private MetisQuestionDTO approve(MetisQuestion question) throws Exception {
        return request.postWithResponseBody(approvePath(question), seenNow(question), MetisQuestionDTO.class, HttpStatus.OK);
    }

    /** The question as the review page shows it now, which an approval names. */
    private MetisQuestionApprovalRequestDTO seenNow(MetisQuestion question) {
        MetisQuestion stored = reload(question);
        return new MetisQuestionApprovalRequestDTO(stored.getQuestionText(), stored.getRegenerationCount());
    }

    private MetisQuestionDTO updateText(MetisQuestion question, String text) throws Exception {
        return request.putWithResponseBody(textPath(question), new MetisQuestionTextRequestDTO(text), MetisQuestionDTO.class, HttpStatus.OK);
    }

    private User user(String suffix) {
        return userUtilService.getUserByLogin(TEST_PREFIX + suffix);
    }

    private static void freezeClockAt(ZonedDateTime time) {
        TimeUtil.setClock(Clock.fixed(time.toInstant(), ZoneOffset.UTC));
    }

    /** The review page for a query string, which may be empty. */
    private MetisReviewPageDTO reviewPage(String query) throws Exception {
        return request.get(reviewPath() + query, HttpStatus.OK, MetisReviewPageDTO.class);
    }

    private String reviewPath() {
        return "/api/metis/exercises/" + exerciseId + "/review";
    }

    private String questionsPath() {
        return "/api/metis/exercises/" + exerciseId + "/questions";
    }

    private String approvePath(MetisQuestion question) {
        return questionsPath() + "/" + question.getId() + "/approve";
    }

    private String approveAllPath() {
        return questionsPath() + "/approve-all";
    }

    private String textPath(MetisQuestion question) {
        return questionsPath() + "/" + question.getId() + "/text";
    }

    private String regeneratePath(MetisQuestion question) {
        return questionsPath() + "/" + question.getId() + "/regenerate";
    }
}

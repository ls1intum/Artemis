package de.tum.cit.aet.artemis.iris;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.ZonedDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.AiSelectionDecision;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenAlertException;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.iris.domain.message.IrisJsonMessageContent;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.repository.IrisChatSessionRepository;
import de.tum.cit.aet.artemis.iris.service.IrisSessionService;
import de.tum.cit.aet.artemis.iris.service.session.IrisChatSessionService;
import de.tum.cit.aet.artemis.iris.test_repository.IrisMessageTestRepository;
import de.tum.cit.aet.artemis.iris.util.IrisChatSessionFactory;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * Service-level tests for {@link IrisChatSessionService}. Focuses on business logic:
 * access checks, session creation/reuse semantics per chat mode, exam-exercise guarding,
 * and Iris-enablement validation. HTTP-layer concerns are covered by
 * {@link IrisChatSessionResourceTest}.
 */
class IrisChatSessionServiceTest extends AbstractIrisChatSessionTest {

    private static final String TEST_PREFIX = "irischatsessionservice";

    @Autowired
    private IrisChatSessionService irisChatSessionService;

    @Autowired
    private IrisSessionService irisSessionService;

    @Autowired
    private IrisChatSessionRepository irisChatSessionRepository;

    @Autowired
    private IrisMessageTestRepository irisMessageRepository;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ExerciseTestRepository exerciseRepository;

    @Override
    protected String getTestPrefix() {
        return TEST_PREFIX;
    }

    /**
     * Restores the fixture's default decision before every test in this file, whichever nested class it sits in.
     * The preference is one persisted row shared by all of them, and six tests spread over four nested classes
     * change it, so a per-class guard would only protect the class that carries it and leave the class that runs
     * next holding whatever the previous one left behind.
     */
    @BeforeEach
    void resetAiSelectionDecision() {
        userUtilService.setAiSelectionDecision(student1(), AiSelectionDecision.CLOUD_AI);
    }

    private User student1() {
        return userUtilService.getUserByLogin(TEST_PREFIX + "student1");
    }

    private User student2() {
        return userUtilService.getUserByLogin(TEST_PREFIX + "student2");
    }

    private IrisChatSession newSessionFor(IrisChatMode mode, User user) {
        return switch (mode) {
            case COURSE_CHAT -> new IrisChatSession(course, user);
            case LECTURE_CHAT -> new IrisChatSession(lecture, user);
            case TEXT_EXERCISE_CHAT -> new IrisChatSession(textExercise, user, mode);
            case PROGRAMMING_EXERCISE_CHAT -> new IrisChatSession(programmingExercise, user, mode);
            default -> throw new IllegalArgumentException("Unsupported mode for chat session: " + mode);
        };
    }

    // =========================================================================
    // checkHasAccessTo
    // =========================================================================

    /**
     * The LLM opt-in gate moved to {@link IrisSessionService}, which is why it is asserted here and not
     * on the sub-feature check below: that one is reached through this method and carries no gate of its
     * own any more. The ungated entry point exists so an already-delivered proactive hint can still have
     * its outcome recorded after the opt-in lapsed, so it is tested for NOT throwing.
     */
    @Nested
    class LlmOptInGate {

        @Test
        void throwsWhenUserHasNotOptedIntoLLM() {
            User user = student1();
            userUtilService.clearAiSelectionDecision(user);
            IrisChatSession session = newSessionFor(IrisChatMode.COURSE_CHAT, user);
            session.setId(1L);

            assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> irisSessionService.checkHasAccessToIrisSession(session, user))
                    .withMessageContaining("not selected to use AI");
        }

        @Test
        void throwsWhenUserOptedOutOfLLM() {
            User user = student1();
            userUtilService.setAiSelectionDecision(user, AiSelectionDecision.NO_AI);
            IrisChatSession session = newSessionFor(IrisChatMode.COURSE_CHAT, user);
            session.setId(1L);

            assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> irisSessionService.checkHasAccessToIrisSession(session, user))
                    .withMessageContaining("not selected to use AI");
        }

        @Test
        void allowsLocalAI() {
            User user = student1();
            userUtilService.setAiSelectionDecision(user, AiSelectionDecision.LOCAL_AI);
            IrisChatSession session = newSessionFor(IrisChatMode.COURSE_CHAT, user);
            session.setId(1L);

            assertThatNoException().isThrownBy(() -> irisSessionService.checkHasAccessToIrisSession(session, user));
        }

        @Test
        void recordsAnOutcomeWithoutALiveOptIn() {
            User user = student1();
            userUtilService.setAiSelectionDecision(user, AiSelectionDecision.NO_AI);
            IrisChatSession session = newSessionFor(IrisChatMode.COURSE_CHAT, user);
            session.setId(1L);

            assertThatNoException().isThrownBy(() -> irisSessionService.checkHasAccessToIrisSessionWithoutLlmOptIn(session, user));
        }

        @Test
        void stillChecksOwnershipWithoutTheOptIn() {
            IrisChatSession session = newSessionFor(IrisChatMode.COURSE_CHAT, student2());
            session.setId(1L);

            assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> irisSessionService.checkHasAccessToIrisSessionWithoutLlmOptIn(session, student1()))
                    .withMessageContaining("Iris Session");
        }
    }

    @Nested
    class CheckHasAccessTo {

        @ParameterizedTest
        @EnumSource(value = IrisChatMode.class, names = { "COURSE_CHAT", "LECTURE_CHAT", "TEXT_EXERCISE_CHAT", "PROGRAMMING_EXERCISE_CHAT" })
        void allowsSessionOwner(IrisChatMode mode) {
            User user = student1();
            IrisChatSession session = newSessionFor(mode, user);
            session.setId(1L);

            assertThatNoException().isThrownBy(() -> irisChatSessionService.checkHasAccessTo(user, session));
        }

        @Test
        void throwsForDifferentUser() {
            IrisChatSession session = newSessionFor(IrisChatMode.COURSE_CHAT, student2());
            session.setId(1L);

            assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> irisChatSessionService.checkHasAccessTo(student1(), session))
                    .withMessageContaining("Iris Session");
        }

        @ParameterizedTest
        @EnumSource(value = IrisChatMode.class, names = { "TEXT_EXERCISE_CHAT", "PROGRAMMING_EXERCISE_CHAT" })
        void throwsForStudentWhenTheExerciseIsNotReleased(IrisChatMode mode) {
            IrisChatSession session = newSessionFor(mode, student1());
            session.setId(1L);
            makeUnreleased(mode == IrisChatMode.TEXT_EXERCISE_CHAT ? textExercise : programmingExercise);

            assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> irisChatSessionService.checkHasAccessTo(student1(), session));
        }

        @Test
        void allowsTutorWhenTheExerciseIsNotReleased() {
            User tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
            IrisChatSession session = new IrisChatSession(textExercise, tutor, IrisChatMode.TEXT_EXERCISE_CHAT);
            session.setId(1L);
            makeUnreleased(textExercise);

            assertThatNoException().isThrownBy(() -> irisChatSessionService.checkHasAccessTo(tutor, session));
        }

        @Test
        void throwsWhenUserNotEnrolledInCourse() {
            Course otherCourse = courseUtilService.createCourse();
            IrisChatSession session = new IrisChatSession(otherCourse, student1());
            session.setId(1L);

            assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> irisChatSessionService.checkHasAccessTo(student1(), session));
        }
    }

    // =========================================================================
    // getCurrentSessionOrCreateIfNotExists
    // =========================================================================

    @Nested
    class GetCurrentSessionOrCreateIfNotExists {

        @Test
        void courseChatCreatesNewSessionWhenNoneExists() {
            User user = student1();

            IrisChatSession result = irisChatSessionService.getCurrentSessionOrCreateIfNotExists(IrisChatMode.COURSE_CHAT, course.getId(), user);

            assertThat(result.getId()).isNotNull();
            assertThat(result.getMode()).isEqualTo(IrisChatMode.COURSE_CHAT);
            assertThat(result.getEntityId()).isEqualTo(course.getId());
            assertThat(result.getUserId()).isEqualTo(user.getId());
        }

        @ParameterizedTest
        @EnumSource(value = IrisChatMode.class, names = { "LECTURE_CHAT", "TEXT_EXERCISE_CHAT", "PROGRAMMING_EXERCISE_CHAT" })
        void fallsBackToEmptyCourseSessionWhenNoExerciseOrLectureSessionExists(IrisChatMode mode) {
            User user = student1();

            IrisChatSession result = irisChatSessionService.getCurrentSessionOrCreateIfNotExists(mode, entityIdFor(mode), user);

            // No exercise/lecture session exists yet, so the service falls back to a fresh empty COURSE session;
            // the exercise/lecture context is layered on later client-side via a context switch.
            assertThat(result.getId()).isNotNull();
            assertThat(result.getMode()).isEqualTo(IrisChatMode.COURSE_CHAT);
            assertThat(result.getEntityId()).isEqualTo(course.getId());
            assertThat(result.getUserId()).isEqualTo(user.getId());
        }

        @ParameterizedTest
        @EnumSource(value = IrisChatMode.class, names = { "LECTURE_CHAT", "TEXT_EXERCISE_CHAT", "PROGRAMMING_EXERCISE_CHAT" })
        void reusesExistingSessionEvenIfCreatedYesterday(IrisChatMode mode) {
            User user = student1();
            IrisChatSession existing = newSessionFor(mode, user);
            existing.setCreationDate(ZonedDateTime.now().minusDays(1));
            irisChatSessionRepository.save(existing);

            IrisChatSession result = irisChatSessionService.getCurrentSessionOrCreateIfNotExists(mode, entityIdFor(mode), user);

            assertThat(result.getId()).isEqualTo(existing.getId());
        }

        // Note: the COURSE_CHAT reuse semantics (reuse-empty / new-when-messages / new-when-yesterday) are covered
        // once in FindOrCreateEmptySession, since both entry points delegate to the same findOrCreateEmptyCourseSession core.

        @Test
        void throwsWhenUserHasNotOptedIntoLLM() {
            User user = student1();
            userUtilService.clearAiSelectionDecision(user);

            assertThatExceptionOfType(AccessForbiddenException.class)
                    .isThrownBy(() -> irisChatSessionService.getCurrentSessionOrCreateIfNotExists(IrisChatMode.COURSE_CHAT, course.getId(), user));
        }

        @Test
        void throwsWhenIrisDisabledForCourse() {
            disableIrisFor(course);

            assertThatExceptionOfType(AccessForbiddenAlertException.class)
                    .isThrownBy(() -> irisChatSessionService.getCurrentSessionOrCreateIfNotExists(IrisChatMode.COURSE_CHAT, course.getId(), student1()));
        }

        @Test
        void throwsForStudentWhenTheExerciseIsNotReleased() {
            makeUnreleased(textExercise);

            assertThatExceptionOfType(AccessForbiddenException.class)
                    .isThrownBy(() -> irisChatSessionService.getCurrentSessionOrCreateIfNotExists(IrisChatMode.TEXT_EXERCISE_CHAT, textExercise.getId(), student1()));
        }

        @Test
        void throwsConflictForExamExerciseInTextMode() {
            TextExercise examExercise = createExamTextExercise();

            assertThatExceptionOfType(ConflictException.class)
                    .isThrownBy(() -> irisChatSessionService.getCurrentSessionOrCreateIfNotExists(IrisChatMode.TEXT_EXERCISE_CHAT, examExercise.getId(), student1()));
        }
    }

    // =========================================================================
    // findOrCreateEmptySession — "New Chat" entry point (course-only)
    // =========================================================================

    @Nested
    class FindOrCreateEmptySession {

        @Test
        void reusesTodaysEmptyCourseSession() {
            User user = student1();
            IrisChatSession existingEmpty = irisChatSessionRepository.save(new IrisChatSession(course, user));

            IrisChatSession result = irisChatSessionService.findOrCreateEmptySession(course.getId(), user);

            assertThat(result.getId()).isEqualTo(existingEmpty.getId());
            assertThat(result.getMode()).isEqualTo(IrisChatMode.COURSE_CHAT);
        }

        @Test
        void createsNewCourseSessionWhenTodaysSessionAlreadyHasMessages() {
            User user = student1();
            IrisChatSession todayWithMessages = IrisChatSessionFactory.createCourseSessionForUserWithMessages(course, user);
            saveSessionWithMessages(todayWithMessages);

            IrisChatSession result = irisChatSessionService.findOrCreateEmptySession(course.getId(), user);

            assertThat(result.getId()).isNotNull().isNotEqualTo(todayWithMessages.getId());
            assertThat(result.getMode()).isEqualTo(IrisChatMode.COURSE_CHAT);
        }

        @Test
        void createsNewCourseSessionWhenLastOneIsFromYesterday() {
            User user = student1();
            IrisChatSession yesterday = new IrisChatSession(course, user);
            yesterday.setCreationDate(ZonedDateTime.now().minusDays(1));
            irisChatSessionRepository.save(yesterday);

            IrisChatSession result = irisChatSessionService.findOrCreateEmptySession(course.getId(), user);

            assertThat(result.getId()).isNotEqualTo(yesterday.getId());
        }

        @Test
        void throwsWhenUserHasNotOptedIntoLLM() {
            User user = student1();
            userUtilService.clearAiSelectionDecision(user);

            assertThatExceptionOfType(AccessForbiddenException.class).isThrownBy(() -> irisChatSessionService.findOrCreateEmptySession(course.getId(), user));
        }

        @Test
        void throwsWhenIrisDisabledForCourse() {
            disableIrisFor(course);

            assertThatExceptionOfType(AccessForbiddenAlertException.class).isThrownBy(() -> irisChatSessionService.findOrCreateEmptySession(course.getId(), student1()));
        }

        @Test
        void setsLocalizedTitleOnCreation() {
            IrisChatSession result = irisChatSessionService.findOrCreateEmptySession(course.getId(), student1());

            assertThat(result.getTitle()).isNotBlank();
        }
    }

    // =========================================================================
    // applyContextChange — pending context change applied atomically with sendMessage
    // =========================================================================

    @Nested
    class ApplyContextChange {

        @Test
        void switchesModeAndEntityIdAndAppendsCtxswapMarker() {
            User user = student1();
            IrisChatSession session = irisChatSessionRepository.save(newSessionFor(IrisChatMode.COURSE_CHAT, user));

            irisChatSessionService.applyContextChange(session, IrisChatMode.LECTURE_CHAT, lecture.getId(), user);

            IrisChatSession reloaded = irisChatSessionRepository.findById(session.getId()).orElseThrow();
            assertThat(reloaded.getMode()).isEqualTo(IrisChatMode.LECTURE_CHAT);
            assertThat(reloaded.getEntityId()).isEqualTo(lecture.getId());

            var markers = irisMessageRepository.findAllBySessionIdOrderBySentAtAscIdAsc(session.getId()).stream().filter(m -> m.getSender() == IrisMessageSender.CTXSWAP).toList();
            assertThat(markers).hasSize(1);
            var markerContent = (IrisJsonMessageContent) markers.getFirst().getContent().getFirst();
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).get("transition").asString()).isEqualTo("added");
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).get("entityMode").asString()).isEqualTo(IrisChatMode.LECTURE_CHAT.name());
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).get("entityId").asLong()).isEqualTo(lecture.getId());
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).get("name").asString()).isEqualTo(lecture.getTitle());
        }

        @Test
        void switchingBackToCourseLabelsMarkerAsRemovedWithoutEntity() {
            User user = student1();
            IrisChatSession session = irisChatSessionRepository.save(newSessionFor(IrisChatMode.LECTURE_CHAT, user));

            irisChatSessionService.applyContextChange(session, IrisChatMode.COURSE_CHAT, course.getId(), user);

            var markers = irisMessageRepository.findAllBySessionIdOrderBySentAtAscIdAsc(session.getId()).stream().filter(m -> m.getSender() == IrisMessageSender.CTXSWAP).toList();
            assertThat(markers).hasSize(1);
            var markerContent = (IrisJsonMessageContent) markers.getFirst().getContent().getFirst();
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).get("transition").asString()).isEqualTo("removed");
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).has("entityMode")).isFalse();
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).has("entityId")).isFalse();
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).has("name")).isFalse();
        }

        @Test
        void switchingBetweenLectureAndExerciseLabelsMarkerAsChanged() {
            User user = student1();
            IrisChatSession session = irisChatSessionRepository.save(newSessionFor(IrisChatMode.LECTURE_CHAT, user));

            irisChatSessionService.applyContextChange(session, IrisChatMode.TEXT_EXERCISE_CHAT, textExercise.getId(), user);

            var markers = irisMessageRepository.findAllBySessionIdOrderBySentAtAscIdAsc(session.getId()).stream().filter(m -> m.getSender() == IrisMessageSender.CTXSWAP).toList();
            assertThat(markers).hasSize(1);
            var markerContent = (IrisJsonMessageContent) markers.getFirst().getContent().getFirst();
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).get("transition").asString()).isEqualTo("changed");
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).get("entityMode").asString()).isEqualTo(IrisChatMode.TEXT_EXERCISE_CHAT.name());
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).get("entityId").asLong()).isEqualTo(textExercise.getId());
            assertThat(JsonObjectMapper.get().readTree(markerContent.getContentAsString()).get("name").asString()).isEqualTo(textExercise.getTitle());
        }

        @Test
        void isIdempotentWhenContextUnchanged() {
            User user = student1();
            IrisChatSession session = irisChatSessionRepository.save(newSessionFor(IrisChatMode.COURSE_CHAT, user));

            irisChatSessionService.applyContextChange(session, IrisChatMode.COURSE_CHAT, course.getId(), user);

            assertThat(irisMessageRepository.findAllBySessionIdOrderBySentAtAscIdAsc(session.getId())).isEmpty();
        }

        @Test
        void throwsConflictWhenCourseChatEntityDoesNotMatchSessionCourse() {
            User user = student1();
            IrisChatSession session = irisChatSessionRepository.save(newSessionFor(IrisChatMode.LECTURE_CHAT, user));

            // The user must be able to access the other course, otherwise the authorization check fires before the conflict check under test.
            Course otherCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
            activateIrisFor(otherCourse);

            assertThatExceptionOfType(ConflictException.class)
                    .isThrownBy(() -> irisChatSessionService.applyContextChange(session, IrisChatMode.COURSE_CHAT, otherCourse.getId(), user));
        }

        @Test
        void throwsConflictForExamExerciseTarget() {
            User user = student1();
            IrisChatSession session = irisChatSessionRepository.save(newSessionFor(IrisChatMode.COURSE_CHAT, user));
            TextExercise examExercise = createExamTextExercise();

            assertThatExceptionOfType(ConflictException.class)
                    .isThrownBy(() -> irisChatSessionService.applyContextChange(session, IrisChatMode.TEXT_EXERCISE_CHAT, examExercise.getId(), user));
        }

        @Test
        void throwsConflictWhenTargetEntityBelongsToDifferentCourse() {
            User user = student1();
            IrisChatSession session = irisChatSessionRepository.save(newSessionFor(IrisChatMode.COURSE_CHAT, user));

            // The user must be able to access the other course, otherwise the authorization check fires before the conflict check under test.
            Course otherCourse = courseUtilService.createEnrolledCourse(TEST_PREFIX);
            Lecture otherLecture = lectureUtilService.createLecture(otherCourse);
            activateIrisFor(otherCourse);

            assertThatExceptionOfType(ConflictException.class)
                    .isThrownBy(() -> irisChatSessionService.applyContextChange(session, IrisChatMode.LECTURE_CHAT, otherLecture.getId(), user));
        }

    }

    // =========================================================================
    // checkIrisEnabledFor
    // =========================================================================

    @Nested
    class CheckIrisEnabledFor {

        @Test
        void passesWhenEnabled() {
            IrisChatSession session = new IrisChatSession(course, student1());

            assertThatCode(() -> irisChatSessionService.checkIrisEnabledFor(session)).doesNotThrowAnyException();
        }

        @Test
        void throwsWhenDisabled() {
            disableIrisFor(course);
            IrisChatSession session = new IrisChatSession(course, student1());

            assertThatThrownBy(() -> irisChatSessionService.checkIrisEnabledFor(session)).isInstanceOf(AccessForbiddenAlertException.class);
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void saveSessionWithMessages(IrisChatSession session) {
        irisChatSessionRepository.save(session);
        irisMessageRepository.saveAll(session.getMessages());
    }

    private void makeUnreleased(Exercise exercise) {
        exercise.setReleaseDate(ZonedDateTime.now().plusDays(3));
        exerciseRepository.save(exercise);
    }

    private TextExercise createExamTextExercise() {
        var exam = examUtilService.addExamWithExerciseGroup(course, true);
        exam = examUtilService.addExerciseGroupsAndExercisesToExam(exam, false);
        TextExercise examExercise = (TextExercise) exam.getExerciseGroups().getFirst().getExercises().iterator().next();
        activateIrisFor(examExercise);
        return examExercise;
    }
}

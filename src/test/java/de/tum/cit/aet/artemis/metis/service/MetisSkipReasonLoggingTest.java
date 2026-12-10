package de.tum.cit.aet.artemis.metis.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.spi.FilterReply;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.metis.domain.MetisCheckStatus;
import de.tum.cit.aet.artemis.metis.domain.MetisExerciseConfig;
import de.tum.cit.aet.artemis.metis.domain.MetisFailureReason;
import de.tum.cit.aet.artemis.metis.dto.MetisCheckCandidateDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisExerciseFactsDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisGenerationTargetDTO;
import de.tum.cit.aet.artemis.metis.repository.MetisCheckRepository;
import de.tum.cit.aet.artemis.metis.repository.MetisExerciseConfigRepository;
import de.tum.cit.aet.artemis.metis.repository.MetisQuestionRepository;
import de.tum.cit.aet.artemis.metis.service.MetisQuestionGenerationService.Outcome;
import de.tum.cit.aet.artemis.metis.service.MetisWindowService.EffectiveWindow;
import de.tum.cit.aet.artemis.metis.util.MetisTestProperties;

/**
 * A check that ends without questions must say why in the log of a server that logs at info level, as production servers do: the generation logs every skip
 * with its reason, and the creation of the checks logs how many it created skipped because the students do not consent to AI processing, since no generation
 * runs for those. The repositories and the services are mocks.
 */
@Isolated("Captures JVM-wide logger state; concurrent Spring bootstrap temporarily suppresses logging.")
class MetisSkipReasonLoggingTest {

    private static final ZonedDateTime NOW = ZonedDateTime.parse("2026-03-02T10:00:00Z");

    /** The effective due date of the student whose check is generated. */
    private static final ZonedDateTime DUE = NOW.minusHours(2);

    private static final long COURSE_ID = 1L;

    private static final long EXERCISE_ID = 2L;

    private static final long STUDENT_ID = 3L;

    private static final long CHECK_ID = 4L;

    /** The claim under which the dispatcher took the check. */
    private static final long CLAIM = 4711L;

    private static final long PARTICIPATION_ID = 5L;

    private static final List<MetisCheckCandidateDTO> CANDIDATES = List.of(new MetisCheckCandidateDTO(11L, 21L), new MetisCheckCandidateDTO(12L, 22L),
            new MetisCheckCandidateDTO(13L, 23L));

    private final List<Logger> loggers = List.of((Logger) LoggerFactory.getLogger(MetisQuestionGenerationService.class),
            (Logger) LoggerFactory.getLogger(MetisGenerationDispatchService.class));

    private final Map<Logger, Level> originalLevels = new HashMap<>();

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    private final MetisCheckRepository checkRepository = mock(MetisCheckRepository.class);

    private final MetisQuestionRepository questionRepository = mock(MetisQuestionRepository.class);

    private final MetisExerciseConfigRepository configRepository = mock(MetisExerciseConfigRepository.class);

    private final MetisWindowService windowService = mock(MetisWindowService.class);

    private final MetisAiConsentService consentService = mock(MetisAiConsentService.class);

    private final MetisLlmService llmService = mock(MetisLlmService.class);

    @BeforeEach
    void setUp() {
        TimeUtil.setClock(Clock.fixed(NOW.toInstant(), ZoneOffset.UTC));
        String testThread = Thread.currentThread().getName();
        appender.addFilter(new Filter<>() {

            @Override
            public FilterReply decide(ILoggingEvent event) {
                return event.getThreadName().equals(testThread) ? FilterReply.ACCEPT : FilterReply.DENY;
            }
        });
        appender.start();
        for (Logger logger : loggers) {
            originalLevels.put(logger, logger.getLevel());
            logger.setLevel(Level.INFO);
            logger.addAppender(appender);
        }
    }

    @AfterEach
    void tearDown() {
        for (Logger logger : loggers) {
            logger.detachAppender(appender);
            logger.setLevel(originalLevels.get(logger));
        }
        appender.stop();
        TimeUtil.resetClock();
    }

    @ParameterizedTest
    @EnumSource(value = MetisFailureReason.class, names = { "WINDOW_CLOSED", "NO_AI_CONSENT", "NO_SUBMISSION" })
    void shouldLogTheReasonOfASkippedGeneration(MetisFailureReason reason) {
        MetisExerciseConfig config = new MetisExerciseConfig();
        config.setExerciseId(EXERCISE_ID);
        config.setEnabled(true);
        when(configRepository.findById(EXERCISE_ID)).thenReturn(Optional.of(config));
        when(checkRepository.findGenerationTarget(CHECK_ID)).thenReturn(Optional.of(new MetisGenerationTargetDTO(CHECK_ID, MetisCheckStatus.GENERATING, null, PARTICIPATION_ID,
                STUDENT_ID, "http://localhost/git/METIS/metis-student1.git", DUE, EXERCISE_ID, COURSE_ID)));
        when(questionRepository.deleteAllOfClaimedCheck(CHECK_ID, CLAIM)).thenReturn(true);
        // A window that closed a minute ago, no consent, or no commit before the due date, as the reason requires
        ZonedDateTime windowEnd = reason == MetisFailureReason.WINDOW_CLOSED ? NOW.minusMinutes(1) : null;
        when(windowService.resolveForStudent(any(), any(), anyLong(), anyLong())).thenReturn(new EffectiveWindow(DUE, windowEnd, null));
        when(consentService.hasConsent(STUDENT_ID)).thenReturn(reason != MetisFailureReason.NO_AI_CONSENT);
        when(checkRepository.findLatestCommitHashesUpTo(eq(PARTICIPATION_ID), any(), any())).thenReturn(List.of());

        Outcome outcome = generationService().generate(CHECK_ID, CLAIM, false);

        assertThat(outcome).isEqualTo(Outcome.SKIPPED);
        verify(checkRepository).markUnavailable(CHECK_ID, MetisCheckStatus.SKIPPED, reason.name(), null, NOW, DUE, CLAIM);
        assertThat(appender.list).extracting(ILoggingEvent::getLevel, ILoggingEvent::getFormattedMessage)
                .containsExactly(tuple(Level.INFO, "The Metis check " + CHECK_ID + " is skipped (" + reason.name() + ")"));
    }

    @Test
    void shouldLogHowManyNewChecksAreCreatedSkippedForMissingConsent() {
        stubCheckCreation();
        // Only the student of the second participation consents to AI processing
        when(consentService.consentingUsers(any())).thenReturn(Set.of(22L));

        assertThat(dispatchService().generateNow(EXERCISE_ID).createdChecks()).isEqualTo(3);

        assertThat(appender.list).extracting(ILoggingEvent::getLevel, ILoggingEvent::getFormattedMessage)
                .contains(tuple(Level.INFO, "Created 2 of the 3 new Metis checks of exercise " + EXERCISE_ID + " as skipped (NO_AI_CONSENT)"));
    }

    @Test
    void shouldLogNoSkippedChecksWhenEveryStudentConsents() {
        stubCheckCreation();
        when(consentService.consentingUsers(any())).thenReturn(Set.of(21L, 22L, 23L));

        assertThat(dispatchService().generateNow(EXERCISE_ID).createdChecks()).isEqualTo(3);

        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage).isNotEmpty().noneMatch(message -> message.contains("as skipped"));
    }

    private void stubCheckCreation() {
        when(configRepository.findExerciseFacts(EXERCISE_ID))
                .thenReturn(Optional.of(new MetisExerciseFactsDTO(EXERCISE_ID, COURSE_ID, ExerciseMode.INDIVIDUAL, DUE, "Sorting", "sort")));
        when(configRepository.existsByExerciseIdAndEnabledTrue(EXERCISE_ID)).thenReturn(true);
        when(checkRepository.findCheckCandidates(eq(EXERCISE_ID), any())).thenReturn(CANDIDATES);
        doAnswer(invocation -> invocation.getArgument(0)).when(checkRepository).saveAll(any());
    }

    private MetisQuestionGenerationService generationService() {
        return new MetisQuestionGenerationService(MetisTestProperties.defaults(), checkRepository, questionRepository, configRepository, windowService, consentService,
                mock(MetisDiffService.class), new MetisPromptTemplateService(), llmService, mock(UserTestRepository.class), JsonObjectMapper.get());
    }

    private MetisGenerationDispatchService dispatchService() {
        return new MetisGenerationDispatchService(MetisTestProperties.defaults(), configRepository, checkRepository, questionRepository, consentService, llmService,
                mock(MetisQuestionGenerationService.class), mock(MetisAnswerRatingService.class), Runnable::run);
    }
}

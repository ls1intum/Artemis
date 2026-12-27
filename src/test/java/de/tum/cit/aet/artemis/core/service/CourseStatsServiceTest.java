package de.tum.cit.aet.artemis.core.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.admin.domain.LLMRequest;
import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.dto.DueDateStat;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.test_repository.LLMTokenUsageTraceTestRepository;
import de.tum.cit.aet.artemis.course.service.CourseStatsService;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;

class CourseStatsServiceTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "coursestatsservice";

    @Autowired
    private CourseStatsService courseStatsService;

    @Autowired
    private LLMTokenUsageService llmTokenUsageService;

    @Autowired
    private LLMTokenUsageTraceTestRepository llmTokenUsageTraceRepository;

    @Autowired
    private ExerciseTestRepository exerciseRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepo;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private TeamUtilService teamUtilService;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 2, 0, 0, 1);
    }

    @Test
    void countsSubmittedWorkAroundTheDeadlineInOneQuery() {
        var due = ZonedDateTime.now().withNano(0);
        var course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var exercise = exerciseRepository.save(TextExerciseFactory.generateTextExercise(due.minusDays(2), due, due.plusDays(2), course));
        var participation = new StudentParticipation();
        participation.setParticipant(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation.exercise(exercise);
        studentParticipationRepo.save(participation);
        for (int i = -1; i <= 2; i++) {
            var submission = new TextSubmission();
            submission.setSubmitted(i != 2);
            submission.setParticipation(participation);
            submission.setSubmissionDate(due.plusMinutes(i));
            submissionRepository.save(submission);
        }

        var ids = Set.of(exercise.getId());
        assertThat(assertThatDb(() -> submissionRepository.countCourseSubmissions(ids)).hasBeenCalledTimes(1)).isEqualTo(new DueDateStat(2, 1));
        course.setMaxComplaintTimeDays(7);
        course.setMaxRequestMoreFeedbackTimeDays(7);
        // Two cost queries, exercise points, average, two assessment counts, two submission counts and one complaint query.
        var detail = assertThatDb(() -> courseStatsService.getStatsForDetailView(course, null)).hasBeenCalledAtMostTimes(9);
        assertThat(detail.currentMaxAssessments()).isEqualTo(3L);
        assertThat(detail.currentMaxComplaints()).isZero();
        assertThat(detail.currentMaxMoreFeedbacks()).isZero();

        exercise.setDueDate(null);
        exerciseRepository.save(exercise);
        assertThat(assertThatDb(() -> submissionRepository.countCourseSubmissions(ids)).hasBeenCalledTimes(1)).isEqualTo(new DueDateStat(3, 0));
    }

    @ParameterizedTest
    @CsvSource({ "0,false", "0.002000135,false", "0,true" })
    void consistencyCallsWithoutUsageRemainUnpricedInCourseTotals(double knownCallCost, boolean allUnknown) {
        var course = courseUtilService.createCourse();
        var missingUsage = new LLMRequest("", 0, 0, "HYPERION_CONSISTENCY");
        var priced = new LLMRequest("cost-test", 100, 20, "HYPERION_CONSISTENCY", 0, 0, knownCallCost);
        var requests = allUnknown ? List.of(missingUsage, missingUsage, missingUsage) : List.of(priced, priced, missingUsage);

        var trace = llmTokenUsageService.saveLLMTokenUsage(requests, LLMServiceType.HYPERION, builder -> builder.withCourse(course.getId()));

        assertThat(trace.getLLMRequests()).hasSize(3).allSatisfy(request -> assertThat(request.getId()).isNotNull());
        long expectedUnpriced = allUnknown ? 3 : 1;
        assertThat(trace.getLLMRequests().stream().filter(request -> request.getTotalCostUsd() == null)).hasSize((int) expectedUnpriced);
        double expectedCost = allUnknown ? 0 : knownCallCost * 2;
        assertThat(llmTokenUsageTraceRepository.calculateTotalLlmCostInUsdForCourse(course.getId())).isEqualTo(expectedCost);
        assertThat(llmTokenUsageTraceRepository.countUnpricedRequestsForCourse(course.getId())).isEqualTo(expectedUnpriced);
        var stats = courseStatsService.getStatsForDetailView(course, null);
        assertThat(stats.currentTotalLlmCostInUsd()).isEqualTo(expectedCost);
        assertThat(stats.unpricedLlmRequestCount()).isEqualTo(expectedUnpriced);
    }

    static IntStream weekRangeProvider() {
        // test all weeks (including the year change from 52 or 53 to 0)
        return IntStream.range(0, 60);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @MethodSource("weekRangeProvider")
    void testGetActiveStudents(long weeks) {
        ZonedDateTime date = ZonedDateTime.now().minusWeeks(weeks);
        SecurityUtils.setAuthorizationObject();
        var course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var exercise = TextExerciseFactory.generateTextExercise(date, date, date, course);
        course.addExercises(exercise);
        exercise = exerciseRepository.save(exercise);

        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var participation1 = new StudentParticipation();
        participation1.setParticipant(student1);
        participation1.exercise(exercise);
        var student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        var participation2 = new StudentParticipation();
        participation2.setParticipant(student2);
        participation2.exercise(exercise);
        var participation3 = new StudentParticipation();
        participation3.setParticipant(student2);
        participation3.exercise(exercise);
        var participation4 = new StudentParticipation();
        participation4.setParticipant(student2);
        participation4.exercise(exercise);
        studentParticipationRepo.saveAll(Arrays.asList(participation1, participation2, participation3, participation4));

        var submission1 = new TextSubmission();
        submission1.text("text of text submission1");
        submission1.setLanguage(Language.ENGLISH);
        submission1.setSubmitted(true);
        submission1.setParticipation(participation1);
        submission1.setSubmissionDate(date);

        var submission2 = new TextSubmission();
        submission2.text("text of text submission2");
        submission2.setLanguage(Language.ENGLISH);
        submission2.setSubmitted(true);
        submission2.setParticipation(participation2);
        submission2.setSubmissionDate(date);

        var submission3 = new TextSubmission();
        submission3.text("text of text submission3");
        submission3.setLanguage(Language.ENGLISH);
        submission3.setSubmitted(true);
        submission3.setSubmissionDate(date.minusDays(14));
        submission3.setParticipation(participation3);

        var submission4 = new TextSubmission();
        submission4.text("text of text submission4");
        submission4.setLanguage(Language.ENGLISH);
        submission4.setSubmitted(true);
        submission4.setSubmissionDate(date.minusDays(7));
        submission4.setParticipation(participation4);

        submissionRepository.saveAll(Arrays.asList(submission1, submission2, submission3, submission4));

        var exerciseList = new HashSet<Long>();
        exerciseList.add(exercise.getId());
        var activeStudents = assertThatDb(() -> courseStatsService.getActiveStudents(exerciseList, 0, 4, date)).hasBeenCalledTimes(1);
        assertThat(activeStudents).hasSize(4).containsExactly(0, 1, 1, 2);
    }

    @Test
    void weeklyActivityCountsRepeatedSubmissionsOnceAcrossTheYearBoundary() {
        var monday = ZonedDateTime.of(2020, 12, 28, 0, 0, 0, 0, ZoneId.of("Europe/Berlin"));
        var course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var exercise = exerciseRepository.save(TextExerciseFactory.generateTextExercise(monday, monday.plusWeeks(3), monday.plusWeeks(4), course));
        var participation = new StudentParticipation();
        participation.setParticipant(userUtilService.getUserByLogin(TEST_PREFIX + "student1"));
        participation.exercise(exercise);
        studentParticipationRepo.save(participation);
        for (var date : List.of(monday, monday.plusDays(2), monday.plusDays(5), monday.plusDays(8), monday.plusDays(22))) {
            var submission = new TextSubmission();
            submission.setParticipation(participation);
            submission.setSubmissionDate(date);
            submissionRepository.save(submission);
        }
        var ids = Set.of(exercise.getId());
        var counts = assertThatDb(() -> courseStatsService.getActiveStudents(ids, 0, 3, monday.plusDays(16))).hasBeenCalledTimes(1);
        assertThat(counts).containsExactly(1, 1, 0);
        assertThat(courseStatsService.getActiveStudents(ids, -1, 3, monday.plusDays(37))).isEqualTo(counts);
    }

    @Test
    void testGetActiveStudents_UTCConversion() {
        ZonedDateTime date = ZonedDateTime.of(2022, 1, 2, 0, 0, 0, 0, ZonedDateTime.now().getZone());
        SecurityUtils.setAuthorizationObject();
        var course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var exercise = TextExerciseFactory.generateTextExercise(date, date, date, course);
        course.addExercises(exercise);
        exercise = exerciseRepository.save(exercise);

        var student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var participation1 = new StudentParticipation();
        participation1.setParticipant(student1);
        participation1.exercise(exercise);

        studentParticipationRepo.save(participation1);

        var submission1 = new TextSubmission();
        submission1.text("text of text submission1");
        submission1.setLanguage(Language.ENGLISH);
        submission1.setSubmitted(true);
        submission1.setParticipation(participation1);
        submission1.setSubmissionDate(date.plusDays(1).plusMinutes(59).plusSeconds(59).plusNanos(59));

        submissionRepository.save(submission1);

        var exerciseList = new HashSet<Long>();
        exerciseList.add(exercise.getId());
        var activeStudents = courseStatsService.getActiveStudents(exerciseList, 0, 4, ZonedDateTime.of(2022, 1, 25, 0, 0, 0, 0, ZoneId.systemDefault()));
        assertThat(activeStudents).hasSize(4).containsExactly(1, 0, 0, 0);
    }

    /**
     * Only individual participations count towards the active students chart. The chart keys its rows on the
     * participating student, and a team participation has none, so its submissions must not add a phantom student.
     */
    @Test
    void testGetActiveStudentsIgnoresTeamParticipations() {
        ZonedDateTime date = ZonedDateTime.now();
        SecurityUtils.setAuthorizationObject();
        var course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        var exercise = TextExerciseFactory.generateTextExercise(date, date, date, course);
        exercise.setMode(ExerciseMode.TEAM);
        course.addExercises(exercise);
        exercise = exerciseRepository.save(exercise);

        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var team = teamUtilService.createTeam(Set.of(student), userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), exercise, TEST_PREFIX + "team");
        var teamParticipation = new StudentParticipation();
        teamParticipation.setParticipant(team);
        teamParticipation.exercise(exercise);
        studentParticipationRepo.save(teamParticipation);

        var submission = new TextSubmission();
        submission.text("text of a team submission");
        submission.setLanguage(Language.ENGLISH);
        submission.setSubmitted(true);
        submission.setParticipation(teamParticipation);
        submission.setSubmissionDate(date);
        submissionRepository.save(submission);

        var activeStudents = courseStatsService.getActiveStudents(new HashSet<>(Set.of(exercise.getId())), 0, 4, date);

        assertThat(activeStudents).hasSize(4).containsExactly(0, 0, 0, 0);
    }
}

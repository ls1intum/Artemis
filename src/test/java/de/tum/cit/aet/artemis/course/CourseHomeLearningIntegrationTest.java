package de.tum.cit.aet.artemis.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Set;

import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseHomeWelcomeCase;
import de.tum.cit.aet.artemis.course.service.home.CourseHomeLearningService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participant;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

@WithMockUser(username = CourseHomeLearningIntegrationTest.PREFIX + "student1", roles = "USER")
class CourseHomeLearningIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    static final String PREFIX = "homelearning";

    @Autowired
    private CourseHomeLearningService learning;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private TextExerciseUtilService textExercises;

    @Autowired
    private de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService programmingExercises;

    @Autowired
    private StudentParticipationTestRepository participations;

    @Autowired
    private SubmissionTestRepository submissions;

    @Autowired
    private TeamUtilService teams;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private de.tum.cit.aet.artemis.exercise.repository.ExerciseVariantGroupRepository groups;

    @Autowired
    private de.tum.cit.aet.artemis.exercise.service.ExerciseVariantGroupService variantGroups;

    @Autowired
    private de.tum.cit.aet.artemis.quiz.test_repository.QuizExerciseTestRepository quizzes;

    @Autowired
    private de.tum.cit.aet.artemis.exercise.service.ExerciseConfigurationService configurations;

    @Autowired
    private de.tum.cit.aet.artemis.exam.util.ExamUtilService examFixtures;

    private Course course;

    private User student;

    private ZonedDateTime base;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(PREFIX, 2, 1, 0, 1);
        course = courseUtilService.createEnrolledCourse(PREFIX);
        student = userUtilService.getUserByLogin(PREFIX + "student1");
        base = ZonedDateTime.now(ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
    }

    @Test
    void futureReleaseAndStartBecomeEligibleAtTheReturnedBoundary() {
        var release = base.plusMinutes(1);
        var exercise = exercise(release, base.plusDays(3));
        exercise.setStartDate(release.plusMinutes(1));
        exerciseRepository.saveAndFlush(exercise);
        var initial = learning.load(course.getId(), student, base.toInstant(), base.minusDays(7).toInstant());
        assertThat(initial.progress().releasedExercises()).isZero();
        assertThat(initial.candidates()).isEmpty();
        assertThat(initial.nextRefreshAt()).isEqualTo(release.toInstant());
        var published = learning.load(course.getId(), student, initial.nextRefreshAt(), base.minusDays(7).toInstant());
        assertThat(published.progress().releasedExercises()).isOne();
        assertThat(published.candidates()).isEmpty();
        assertThat(published.nextRefreshAt()).isEqualTo(exercise.getStartDate().toInstant());
        var opened = learning.load(course.getId(), student, published.nextRefreshAt(), base.minusDays(7).toInstant());
        assertThat(opened.candidates()).anyMatch(candidate -> candidate.item().target().id() == exercise.getId());
    }

    @Test
    void countsOnlyReleasedEligibleWorkAndOwnedSubmissions() {
        var submitted = exercise(base.minusHours(1), base.plusDays(2));
        submit(submitted, student, true);
        var open = exercise(base.minusHours(1), base.plusDays(2));
        submit(open, userUtilService.getUserByLogin(PREFIX + "student2"), true);
        exercise(base.plusDays(1), base.plusDays(2));
        var snapshot = learning.load(course.getId(), student, Instant.now(), base.minusDays(7).toInstant());
        assertThat(snapshot.progress().releasedExercises()).isEqualTo(2);
        assertThat(snapshot.progress().submittedExercises()).isEqualTo(1);
        assertThat(snapshot.candidates()).filteredOn(c -> c.welcomeCase() == CourseHomeWelcomeCase.DEADLINE_SOON).extracting(c -> c.item().target().id())
                .containsExactly(open.getId());
    }

    @Test
    void releaseAndDeadlineUseUtcWithNonUtcPostgresSession() {
        // SET LOCAL TIME ZONE is PostgreSQL syntax; MySQL support is deprecated and its run skips this case.
        assumeTrue(String.valueOf(jdbcTemplate.queryForObject("SELECT version()", String.class)).contains("PostgreSQL"));
        var open = exercise(base.minusHours(1), base.plusHours(4));
        var scheduled = exercise(base.plusMinutes(30), base.plusHours(6));

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbcTemplate.execute("SET LOCAL TIME ZONE 'Europe/Berlin'");
            var snapshot = learning.load(course.getId(), student, base.toInstant(), base.minusDays(7).toInstant());

            assertThat(snapshot.progress().releasedExercises()).isOne();
            assertThat(snapshot.progress().currentlyDueExercises()).isOne();
            assertThat(snapshot.nextRefreshAt()).isEqualTo(scheduled.getReleaseDate().toInstant());
            assertThat(snapshot.candidates()).filteredOn(candidate -> candidate.welcomeCase() == CourseHomeWelcomeCase.DEADLINE_SOON).singleElement().satisfies(candidate -> {
                assertThat(candidate.item().target().id()).isEqualTo(open.getId());
                assertThat(candidate.item().dueAt()).isEqualTo(open.getDueDate().toInstant());
            });
        });
    }

    @Test
    void countsSubmittedWorkInTheOpenClosedDueWindow() {
        var release = base.minusDays(1);
        var alreadyDue = exercise(release, base);
        var lastDue = exercise(release, base.plusHours(72));
        exercise(release, base.plusHours(72).plusSeconds(1));
        exercise(release, null);
        submit(alreadyDue, student, true);
        submit(lastDue, student, true);

        var progress = learning.load(course.getId(), student, base.toInstant(), base.minusDays(7).toInstant()).progress();
        assertThat(progress.releasedExercises()).isEqualTo(4);
        assertThat(progress.submittedExercises()).isEqualTo(2);
        assertThat(progress.currentlyDueExercises()).isOne();
        assertThat(progress.currentlyDueSubmitted()).isOne();
    }

    @Test
    void teamSubmissionBelongsToItsMembersAndUnassignedTeamsDoNotCount() {
        var assigned = textExercises.createTeamTextExercise(course, base.minusDays(1), base.plusDays(2), base.plusDays(4));
        var unassigned = textExercises.createTeamTextExercise(course, base.minusDays(1), base.plusDays(2), base.plusDays(4));
        var team = teams.createTeam(Set.of(student), userUtilService.getUserByLogin(PREFIX + "tutor1"), assigned, PREFIX + "team");
        submit(assigned, team, true);
        var result = learning.load(course.getId(), student, Instant.now(), base.minusDays(7).toInstant());
        assertThat(result.progress().releasedExercises()).isEqualTo(1);
        assertThat(result.progress().submittedExercises()).isEqualTo(1);
        assertThat(result.candidates()).noneMatch(c -> c.item().target().id() == unassigned.getId());
    }

    @Test
    void deadlineSelectsOneEligibleExerciseAndBreaksTiesById() {
        var release = base.minusDays(1);
        var due = base.plusHours(72);
        submit(exercise(release, base.plusHours(1)), student, true);
        exercise(release, base);
        exercise(release, due.plusSeconds(1));
        var first = exercise(release, due);
        exercise(release, due);

        var snapshot = learning.load(course.getId(), student, base.toInstant(), release.toInstant());
        assertThat(snapshot.candidates()).filteredOn(candidate -> candidate.welcomeCase() == CourseHomeWelcomeCase.DEADLINE_SOON).singleElement().satisfies(candidate -> {
            assertThat(candidate.item().target().id()).isEqualTo(first.getId());
            assertThat(candidate.item().dueAt()).isEqualTo(due.toInstant());
        });
    }

    @Test
    void undatedOpenWorkRemainsAvailableAndInProgressWithoutADeadline() {
        var open = exercise(base.minusDays(1), null);
        participation(open, student);

        var snapshot = learning.load(course.getId(), student, base.toInstant(), base.minusDays(7).toInstant());
        assertThat(snapshot.candidates()).filteredOn(candidate -> candidate.item().target().id() == open.getId()).extracting(candidate -> candidate.welcomeCase())
                .contains(CourseHomeWelcomeCase.CAUGHT_UP, CourseHomeWelcomeCase.IN_PROGRESS).doesNotContain(CourseHomeWelcomeCase.DEADLINE_SOON);
    }

    @Test
    void personalExtensionKeepsWorkActionableAfterTheOriginalDeadline() {
        var extended = exercise(base.minusDays(2), base.minusDays(1));
        var participation = participation(extended, student);
        participation.setIndividualDueDate(base.plusDays(1));
        participations.saveAndFlush(participation);
        var result = learning.load(course.getId(), student, Instant.now(), base.minusDays(7).toInstant());
        assertThat(result.candidates()).anyMatch(c -> c.item().target().id() == extended.getId() && c.item().dueAt().equals(base.plusDays(1).toInstant()));
    }

    @Test
    void immediatelyPublishedUndatedExerciseIsNew() {
        var undated = exercise(null, base.plusDays(5));
        var result = learning.load(course.getId(), student, Instant.now(), base.minusHours(1).toInstant());
        assertThat(result.updates()).extracting(i -> i.target().id()).contains(undated.getId());
    }

    @Test
    void largeCourseUsesBoundedQueriesWithoutHydratingEntities() {
        for (int i = 0; i < 1000; i++)
            exercise(base.minusDays(1), base.plusDays(5));
        try (var entityLoads = new RequestEntityLoads(entityManagerFactory)) {
            queryInterceptor.startQueryCount();
            var large = learning.load(course.getId(), student, Instant.now(), base.minusDays(7).toInstant());
            assertThat(large.progress().releasedExercises()).isEqualTo(1000);
            assertThat(large.updates()).hasSizeLessThanOrEqualTo(3);
            assertThat(large.candidates()).hasSizeLessThanOrEqualTo(5);
            assertThat(queryInterceptor.getQueryCount()).isEqualTo(2);
            assertThat(entityLoads.countAll()).isZero();
        }
    }

    @Test
    void interchangeableVariantsCountOnceAndOneSubmissionCompletesTheChoice() {
        var a = exercise(base.minusDays(1), base.plusDays(2));
        var b = exercise(base.minusDays(1), base.plusDays(2));
        var group = new de.tum.cit.aet.artemis.exercise.domain.ExerciseVariantGroup();
        group.setCourse(course);
        group.setTitle("Choose one language");
        group.setReleaseDate(base.minusDays(1));
        group.setDueDate(base.plusDays(2));
        group = groups.saveAndFlush(group);
        variantGroups.assignToGroup(a, group);
        variantGroups.assignToGroup(b, group);
        submit(a, student, true);
        var result = learning.load(course.getId(), student, Instant.now(), base.minusDays(7).toInstant());
        assertThat(result.progress().releasedExercises()).isEqualTo(1);
        assertThat(result.progress().submittedExercises()).isEqualTo(1);
        assertThat(result.candidates()).noneMatch(c -> c.item().target().id() == b.getId());
    }

    @Test
    void includesVisibleCourseQuizAndExcludesExamExercises() {
        var quiz = de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory.createQuiz(course, base.minusDays(1), base.plusDays(2),
                de.tum.cit.aet.artemis.quiz.domain.QuizMode.INDIVIDUAL);
        quiz = quizzes.saveAndFlush(quiz);
        configurations.initialize(quiz);
        var exam = examFixtures.addExamWithExerciseGroup(course, true);
        var examExercise = textExercises.createTextExerciseForExam(exam.getExerciseGroups().getFirst());
        var result = learning.load(course.getId(), student, Instant.now(), base.minusDays(7).toInstant());
        assertThat(result.progress().releasedExercises()).isEqualTo(1);
        assertThat(result.updates()).noneMatch(i -> i.target().id() == examExercise.getId());
    }

    @Test
    void feedbackIsOnlyNewAfterAssessmentIsReleased() {
        var exercise = exercise(base.minusDays(2), base.minusDays(1));
        var submission = submit(exercise, student, true);
        var feedback = new de.tum.cit.aet.artemis.assessment.domain.Result();
        feedback.setExerciseId(exercise.getId());
        feedback.setSubmission(submission);
        feedback.setAssessor(userUtilService.getUserByLogin(PREFIX + "tutor1"));
        feedback.setAssessmentType(de.tum.cit.aet.artemis.assessment.domain.AssessmentType.MANUAL);
        feedback.setRated(true);
        feedback.setScore(0.0);
        feedback.setCompletionDate(base.minusMinutes(10));
        resultRepository.saveAndFlush(feedback);
        var hidden = learning.load(course.getId(), student, Instant.now(), base.minusHours(1).toInstant());
        assertThat(hidden.candidates()).noneMatch(c -> c.welcomeCase() == CourseHomeWelcomeCase.NEW_FEEDBACK);
        assertThat(hidden.nextRefreshAt()).isEqualTo(exercise.getAssessmentDueDate().toInstant());
        var scheduled = learning.load(course.getId(), student, hidden.nextRefreshAt(), base.minusHours(1).toInstant());
        assertThat(scheduled.candidates()).anyMatch(c -> c.welcomeCase() == CourseHomeWelcomeCase.NEW_FEEDBACK);
        exercise.setAssessmentDueDate(base.minusMinutes(1));
        exerciseRepository.saveAndFlush(exercise);
        var released = learning.load(course.getId(), student, Instant.now(), base.minusHours(1).toInstant());
        assertThat(released.candidates()).anyMatch(c -> c.welcomeCase() == CourseHomeWelcomeCase.NEW_FEEDBACK);
        assertThat(released.progress().submittedExercises()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void completedAthenaFeedbackIsAvailableBeforeManualAssessmentPublication(boolean programming) {
        Exercise exercise = programming ? programmingExercises.createProgrammingExercise(course, base.minusDays(2), base.minusDays(2), base.minusDays(1), base.plusDays(7))
                : exercise(base.minusDays(2), base.minusDays(1));
        StudentParticipation participation = programming ? new de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation() : new StudentParticipation();
        participation.setExercise(exercise);
        participation.setParticipant(student);
        participation.setInitializationState(InitializationState.INITIALIZED);
        participation = participations.saveAndFlush(participation);
        de.tum.cit.aet.artemis.exercise.domain.Submission submission = programming ? new de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission() : new TextSubmission();
        submission.setParticipation(participation);
        submission.setSubmitted(true);
        submission.setSubmissionDate(base.minusMinutes(30));
        submission = submissions.saveAndFlush(submission);
        var feedback = new de.tum.cit.aet.artemis.assessment.domain.Result();
        feedback.setExerciseId(exercise.getId());
        feedback.setSubmission(submission);
        feedback.setAssessmentType(de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC_ATHENA);
        feedback.setRated(true);
        feedback.setCompletionDate(base.minusMinutes(10));
        resultRepository.saveAndFlush(feedback);

        var result = learning.load(course.getId(), student, base.toInstant(), base.minusHours(1).toInstant());
        assertThat(result.candidates()).filteredOn(candidate -> candidate.welcomeCase() == CourseHomeWelcomeCase.NEW_FEEDBACK).singleElement()
                .satisfies(candidate -> assertThat(candidate.item().updatedAt()).isEqualTo(base.minusMinutes(10).toInstant()));
    }

    @Test
    void anEndedCourseWithUnfinishedWorkDoesNotBecomeComplete() {
        for (int i = 0; i < 8; i++) {
            var exercise = exercise(base.minusDays(2), base.minusDays(1));
            if (i < 6)
                submit(exercise, student, true);
        }
        course.setEndDate(base.minusHours(1));
        courseRepository.saveAndFlush(course);
        var result = learning.load(course.getId(), student, Instant.now(), base.minusDays(7).toInstant());
        assertThat(result.progress().releasedExercises()).isEqualTo(8);
        assertThat(result.progress().submittedExercises()).isEqualTo(6);
        assertThat(result.progress().currentlyDueExercises()).isZero();
    }

    private TextExercise exercise(ZonedDateTime release, ZonedDateTime due) {
        return textExercises.createIndividualTextExercise(course, release, due, base.plusDays(7));
    }

    private StudentParticipation participation(Exercise exercise, Participant participant) {
        var p = new StudentParticipation();
        p.setExercise(exercise);
        p.setParticipant(participant);
        p.setInitializationState(InitializationState.INITIALIZED);
        p.setInitializationDate(base.minusHours(1));
        return participations.saveAndFlush(p);
    }

    private TextSubmission submit(Exercise exercise, Participant participant, boolean submitted) {
        var p = participation(exercise, participant);
        var submission = new TextSubmission();
        submission.setText("My reasoning");
        submission.setParticipation(p);
        submission.setSubmitted(submitted);
        submission.setSubmissionDate(base.minusMinutes(30));
        return submissions.saveAndFlush(submission);
    }
}

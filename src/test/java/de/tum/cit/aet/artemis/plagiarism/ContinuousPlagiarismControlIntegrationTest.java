package de.tum.cit.aet.artemis.plagiarism;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.test_repository.PostTestRepository;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.core.util.CourseFactory;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseConfigurationService;
import de.tum.cit.aet.artemis.exercise.team.TeamUtilService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismCaseRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismResultRepository;
import de.tum.cit.aet.artemis.plagiarism.service.ContinuousPlagiarismControlService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;

/**
 * Runs continuous plagiarism control against the database and JPlag, as the nightly run does, for exercises whose due dates
 * lie at different distances from the run. The scheduled trigger is off in tests, so the tests start each run themselves,
 * and they hand over only the exercises of their own course, which the nightly query selected, so that the exercises of
 * other test classes are left alone.
 */
class ContinuousPlagiarismControlIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "cpcintegration";

    private static final String SIMILAR_TEXT = """
            Bubble sort repeatedly walks through the list and compares each pair of adjacent elements. Whenever two neighbours \
            are in the wrong order it swaps them, so the largest remaining value bubbles up to the end of the unsorted part. \
            After each pass the unsorted part shrinks by one element, and the algorithm stops once a full pass makes no swap.""";

    private static final String OTHER_TEXT = """
            Merge sort splits the input into two halves, sorts both halves recursively and then merges the two sorted halves \
            by repeatedly taking the smaller head element. Its running time is n log n in every case, and it needs additional \
            memory proportional to the input for the merge buffer, which makes it stable but not in place.""";

    private static final String THIRD_TEXT = """
            Quicksort picks a pivot, partitions the remaining elements into those smaller and those larger than the pivot and \
            recursively sorts both partitions. With a bad pivot choice it degrades to quadratic time, but randomised pivots \
            make that unlikely, and its small constant factors make it fast in practice on arrays in memory.""";

    @Autowired
    private ContinuousPlagiarismControlService continuousPlagiarismControlService;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private TeamUtilService teamUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private ExerciseTestRepository exerciseRepository;

    @Autowired
    private ExerciseConfigurationService exerciseConfigurationService;

    @Autowired
    private PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private PlagiarismCaseRepository plagiarismCaseRepository;

    @Autowired
    private PlagiarismResultRepository plagiarismResultRepository;

    @Autowired
    private PlagiarismComparisonRepository plagiarismComparisonRepository;

    @Autowired
    private PostTestRepository postRepository;

    @Autowired
    private AnswerPostRepository answerPostRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Value("${artemis.scheduling.continuous-plagiarism-control-trigger-time}")
    private String triggerTime;

    private final Map<String, StudentParticipation> participations = new HashMap<>();

    private Course course;

    private User student1;

    private User student2;

    private User student3;

    private User instructor;

    // two threads, so that both operations of a lock test run at the same time even on a runner with few processors
    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    @AfterEach
    void shutDownExecutor() {
        executor.shutdownNow();
    }

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 3, 0, 0, 1);
        course = courseRepository
                .saveWithDefaultConfigurations(CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(30), ZonedDateTime.now().plusDays(30), new HashSet<>()));
        userUtilService.enrollPrefixedUsersInCourse(course, TEST_PREFIX);
        student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        student3 = userUtilService.getUserByLogin(TEST_PREFIX + "student3");
        instructor = userUtilService.getUserByLogin(TEST_PREFIX + "instructor1");
    }

    @Test
    void shouldNotRunOnItsOwnInTests() {
        // the tests below own their plagiarism results, so no scheduled run may replace them in between
        assertThat(triggerTime).isEqualTo("-");
    }

    @Test
    void shouldCreateCasesWithNotificationsBeforeTheDueDate() {
        var exercise = createExerciseWithSubmissions(ZonedDateTime.now().plusDays(2), false);

        runContinuousPlagiarismControl();

        var cases = continuousPlagiarismControlCases(exercise);
        assertThat(cases).extracting(plagiarismCase -> plagiarismCase.getStudent().getId()).containsExactlyInAnyOrder(student1.getId(), student2.getId());
        assertThat(cases).allSatisfy(plagiarismCase -> {
            var posts = postRepository.findPostsByPlagiarismCaseId(plagiarismCase.getId());
            assertThat(posts).as("every student is notified once").hasSize(1);
            assertThat(posts.getFirst().getContent()).contains("/public/documents/student-code-of-conduct.pdf");
            assertThat(posts.getFirst().getAuthor().getId()).isEqualTo(instructor.getId());
        });
        assertThat(latestResult(exercise).getComparisons()).isNotEmpty().allSatisfy(comparison -> assertThat(comparison.getStatus()).isEqualTo(PlagiarismStatus.CONFIRMED));
        // the notification shows the post that was just created
        verify(singleUserNotificationService, times(2)).notifyUserAboutNewContinuousPlagiarismControlPlagiarismCase(argThat(plagiarismCase -> plagiarismCase.getPost() != null),
                any());
    }

    @Test
    void shouldAddTheComparisonToTheExistingCaseOfAStudentAndNotifyThem() {
        var exercise = createExerciseWithSubmissions(ZonedDateTime.now().plusDays(2), false);
        var existingCase = new PlagiarismCase();
        existingCase.setExercise(exercise);
        existingCase.setStudent(student1);
        existingCase = plagiarismCaseRepository.save(existingCase);

        runContinuousPlagiarismControl();

        var caseOfStudent1 = plagiarismCaseRepository.findByIdWithPlagiarismSubmissionsElseThrow(existingCase.getId());
        assertThat(caseOfStudent1.getPlagiarismSubmissions()).as("the comparison is added to the existing case").isNotEmpty();
        assertThat(postRepository.findPostsByPlagiarismCaseId(existingCase.getId())).as("the student of the existing case is notified").hasSize(1);
    }

    @Test
    void shouldSkipAnExerciseAfterItsDueDateWithoutPostDueDateChecks() {
        var exercise = createExerciseWithSubmissions(ZonedDateTime.now().minusHours(1), false);

        runContinuousPlagiarismControl();

        assertThat(continuousPlagiarismControlCases(exercise)).isEmpty();
        assertThat(plagiarismResultRepository.findFirstWithComparisonsByExerciseIdOrderByLastModifiedDateDescOrNull(exercise.getId())).isNull();
    }

    @Test
    void shouldCheckAnExerciseAfterItsDueDateWithPostDueDateChecks() {
        var exercise = createExerciseWithSubmissions(ZonedDateTime.now().minusHours(1), true);

        runContinuousPlagiarismControl();

        assertThat(continuousPlagiarismControlCases(exercise)).hasSize(2);
    }

    /**
     * The nightly run selects the exercises whose due date is on or after the start of yesterday, in the time zone of the
     * server, so the post due date check runs on the next one or two nights after the due date only.
     */
    @Test
    void shouldSelectExercisesFromTheStartOfYesterday() {
        var startOfYesterday = ZonedDateTime.now().truncatedTo(ChronoUnit.DAYS).minusDays(1);
        var justInside = createExercise(startOfYesterday.plusMinutes(1), true, ExerciseMode.INDIVIDUAL);
        var justOutside = createExercise(startOfYesterday.minusMinutes(1), true, ExerciseMode.INDIVIDUAL);

        var selectedIds = exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue().stream().map(Exercise::getId)
                .collect(Collectors.toSet());

        assertThat(selectedIds).contains(justInside.getId()).doesNotContain(justOutside.getId());
    }

    /**
     * A team submission names its team, not a student, so the run used to fail on looking up a user with the team's short
     * name, and the exception ended the whole run. The team exercise is now skipped and the others are still checked.
     */
    @Test
    void shouldSkipTeamExercisesAndStillCheckTheOthers() {
        var teamExercise = createExercise(ZonedDateTime.now().plusDays(2), false, ExerciseMode.TEAM);
        var teams = teamUtilService.addTeamsForExercise(teamExercise, "cpcteam", TEST_PREFIX + "team", 2, instructor);
        for (var team : teams) {
            var participation = participationUtilService.addTeamParticipationForExercise(teamExercise, team.getId());
            addSubmission(participation, SIMILAR_TEXT, ZonedDateTime.now().minusMinutes(5));
        }
        var individualExercise = createExerciseWithSubmissions(ZonedDateTime.now().plusDays(2), false);

        runContinuousPlagiarismControl();

        assertThat(plagiarismResultRepository.findFirstWithComparisonsByExerciseIdOrderByLastModifiedDateDescOrNull(teamExercise.getId())).isNull();
        assertThat(plagiarismCaseRepository.countByExerciseId(teamExercise.getId())).isZero();
        assertThat(continuousPlagiarismControlCases(individualExercise)).hasSize(2);
    }

    @Test
    void shouldKeepCasesAndNotificationsWhenNothingChanged() {
        var exercise = createExerciseWithSubmissions(ZonedDateTime.now().plusDays(2), false);
        runContinuousPlagiarismControl();
        var caseOfStudent1 = caseOf(exercise, student1);
        var post = postRepository.findPostsByPlagiarismCaseId(caseOfStudent1.getId()).getFirst();
        var answer = addAnswer(post, student1);

        runContinuousPlagiarismControl();

        var cases = continuousPlagiarismControlCases(exercise);
        assertThat(cases).hasSize(2).extracting(PlagiarismCase::getId).contains(caseOfStudent1.getId());
        assertThat(postRepository.findPostsByPlagiarismCaseId(caseOfStudent1.getId())).extracting(Post::getId).containsExactly(post.getId());
        assertThat(answerPostRepository.findById(answer.getId())).isPresent();
    }

    @Test
    void shouldRemoveTheCaseOfAStudentWhoResubmittedADifferentSolution() {
        var exercise = createExerciseWithSubmissions(ZonedDateTime.now().plusDays(2), false);
        runContinuousPlagiarismControl();
        var caseOfStudent2 = caseOf(exercise, student2);
        var post = postRepository.findPostsByPlagiarismCaseId(caseOfStudent2.getId()).getFirst();
        var answer = addAnswer(post, student2);

        resubmit(exercise, student2, THIRD_TEXT);
        runContinuousPlagiarismControl();

        assertThat(latestResult(exercise).getComparisons()).as("the second check ran and found no similar pair").isEmpty();
        assertThat(plagiarismCaseRepository.findById(caseOfStudent2.getId())).isEmpty();
        assertThat(postRepository.findById(post.getId())).isEmpty();
        assertThat(answerPostRepository.findById(answer.getId())).isEmpty();
    }

    /**
     * The verdict was determined by an instructor and counts towards the score of the student, so it must not vanish with
     * the case when the student submits a different solution afterwards.
     */
    @ParameterizedTest
    @EnumSource(PlagiarismVerdict.class)
    void shouldKeepTheCaseWithAVerdictOfAStudentWhoResubmitted(PlagiarismVerdict verdict) {
        var exercise = createExerciseWithSubmissions(ZonedDateTime.now().plusDays(2), false);
        runContinuousPlagiarismControl();
        var caseOfStudent2 = caseOf(exercise, student2);
        var post = postRepository.findPostsByPlagiarismCaseId(caseOfStudent2.getId()).getFirst();
        var answer = addAnswer(post, student2);
        var verdictDate = ZonedDateTime.now().truncatedTo(ChronoUnit.SECONDS);
        var deduction = verdict == PlagiarismVerdict.POINT_DEDUCTION ? 30 : 0;
        var message = verdict == PlagiarismVerdict.WARNING ? "Please do not do this again" : null;
        assertThat(setVerdict(caseOfStudent2.getId(), verdict, message, deduction, verdictDate)).isOne();

        resubmit(exercise, student2, THIRD_TEXT);
        runContinuousPlagiarismControl();

        assertThat(latestResult(exercise).getComparisons()).as("the second check ran and found no similar pair").isEmpty();
        var keptCase = plagiarismCaseRepository.findByIdElseThrow(caseOfStudent2.getId());
        assertThat(keptCase.getVerdict()).isEqualTo(verdict);
        assertThat(keptCase.getVerdictPointDeduction()).isEqualTo(deduction);
        assertThat(keptCase.getVerdictMessage()).isEqualTo(message);
        assertThat(keptCase.getVerdictDate()).isEqualTo(verdictDate);
        assertThat(keptCase.getVerdictBy().getId()).isEqualTo(instructor.getId());
        assertThat(postRepository.findById(post.getId())).isPresent();
        assertThat(answerPostRepository.findById(answer.getId())).isPresent();
        // the case of the student without a verdict is removed as before
        assertThat(continuousPlagiarismControlCases(exercise)).extracting(PlagiarismCase::getId).containsExactly(caseOfStudent2.getId());
    }

    /**
     * A check that fails says nothing about the current similarity. It used to delete the previous result, which emptied
     * every case, and the clean-up then deleted all cases with their notifications.
     */
    @Test
    void shouldKeepResultCasesAndNotificationsWhenTheCheckFails() {
        var exercise = createExerciseWithSubmissions(ZonedDateTime.now().plusDays(2), false);
        runContinuousPlagiarismControl();
        var previousResult = latestResult(exercise);
        var comparisonIds = previousResult.getComparisons().stream().map(PlagiarismComparison::getId).collect(Collectors.toSet());
        var cases = continuousPlagiarismControlCases(exercise);
        var postIds = cases.stream().flatMap(plagiarismCase -> postRepository.findPostsByPlagiarismCaseId(plagiarismCase.getId()).stream()).map(Post::getId).toList();

        // two of the three students submit texts below the minimum size, so the check fails for lack of submissions
        resubmit(exercise, student2, "too short");
        resubmit(exercise, student3, "too short");
        runContinuousPlagiarismControl();

        var keptResult = latestResult(exercise);
        assertThat(keptResult.getId()).isEqualTo(previousResult.getId());
        assertThat(keptResult.getComparisons()).extracting(PlagiarismComparison::getId).containsExactlyInAnyOrderElementsOf(comparisonIds);
        assertThat(continuousPlagiarismControlCases(exercise)).extracting(PlagiarismCase::getId)
                .containsExactlyInAnyOrderElementsOf(cases.stream().map(PlagiarismCase::getId).toList());
        assertThat(postIds).allSatisfy(postId -> assertThat(postRepository.findById(postId)).isPresent());
    }

    /**
     * The verdict is set while a newer check is about to remove the comparison from the case and delete it: the clean-up waits for the verdict and keeps
     * the comparison and the case.
     */
    @Test
    void shouldKeepACaseWhoseVerdictIsSetWhileItIsCleanedUp() throws Exception {
        var plagiarismCase = createStaleCaseWithNotification();
        long earlierResultId = addToAComparisonOfAnEarlierResult(plagiarismCase);
        var verdictHeld = new CountDownLatch(1);
        var releaseVerdict = new CountDownLatch(1);
        var transaction = new TransactionTemplate(transactionManager);

        var verdict = CompletableFuture.supplyAsync(() -> transaction.execute(status -> {
            var updated = setVerdict(plagiarismCase.getId(), PlagiarismVerdict.PLAGIARISM, null, 0, ZonedDateTime.now());
            verdictHeld.countDown();
            awaitLatch(releaseVerdict);
            return updated;
        }), executor);
        assertThat(verdictHeld.await(10, TimeUnit.SECONDS)).isTrue();
        var cleanUp = startContended(() -> transaction.execute(status -> {
            plagiarismCaseRepository.findByIdForUpdate(plagiarismCase.getId());
            plagiarismComparisonRepository.removeSubmissionsOfPlagiarismResultFromCasesWithoutVerdict(earlierResultId);
            return plagiarismCaseRepository.deleteIfWithoutSubmissionsAndVerdict(plagiarismCase.getId());
        }));

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(5)).until(() -> !cleanUp.isDone());
        releaseVerdict.countDown();

        assertThat(verdict.get(10, TimeUnit.SECONDS)).isOne();
        assertThat(cleanUp.get(10, TimeUnit.SECONDS)).isFalse();
        assertThat(plagiarismCaseRepository.findByIdElseThrow(plagiarismCase.getId()).getVerdict()).isEqualTo(PlagiarismVerdict.PLAGIARISM);
        assertThat(plagiarismCaseRepository.findByIdWithPlagiarismSubmissionsElseThrow(plagiarismCase.getId()).getPlagiarismSubmissions())
                .as("the comparison stays the evidence of the verdict").hasSize(1);
        assertThat(postRepository.findPostsByPlagiarismCaseId(plagiarismCase.getId())).hasSize(1);
    }

    /**
     * A newer check holds the case while it removes the comparison and deletes the case when the verdict is set: the verdict waits and then finds no case.
     */
    @Test
    void shouldNotSetAVerdictOnACaseThatIsCleanedUpAtTheSameTime() throws Exception {
        var plagiarismCase = createStaleCaseWithNotification();
        long earlierResultId = addToAComparisonOfAnEarlierResult(plagiarismCase);
        var post = postRepository.findPostsByPlagiarismCaseId(plagiarismCase.getId()).getFirst();
        var cleanUpHeld = new CountDownLatch(1);
        var releaseCleanUp = new CountDownLatch(1);
        var transaction = new TransactionTemplate(transactionManager);

        var cleanUp = CompletableFuture.supplyAsync(() -> transaction.execute(status -> {
            plagiarismCaseRepository.findByIdForUpdate(plagiarismCase.getId());
            plagiarismComparisonRepository.removeSubmissionsOfPlagiarismResultFromCasesWithoutVerdict(earlierResultId);
            cleanUpHeld.countDown();
            awaitLatch(releaseCleanUp);
            return plagiarismCaseRepository.deleteIfWithoutSubmissionsAndVerdict(plagiarismCase.getId());
        }), executor);
        assertThat(cleanUpHeld.await(10, TimeUnit.SECONDS)).isTrue();
        var verdict = startContended(() -> setVerdict(plagiarismCase.getId(), PlagiarismVerdict.PLAGIARISM, null, 0, ZonedDateTime.now()));

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(5)).until(() -> !verdict.isDone());
        releaseCleanUp.countDown();

        assertThat(cleanUp.get(10, TimeUnit.SECONDS)).isTrue();
        assertThat(verdict.get(10, TimeUnit.SECONDS)).isZero();
        assertThat(plagiarismCaseRepository.findById(plagiarismCase.getId())).isEmpty();
        assertThat(postRepository.findById(post.getId())).isEmpty();
    }

    /**
     * The verdict is set while the notification is about to be deleted: the deletion waits for the verdict and keeps the notification.
     */
    @Test
    void shouldKeepTheNotificationWhenTheVerdictIsSetWhileItIsDeleted() throws Exception {
        var plagiarismCase = createStaleCaseWithNotification();
        addToAComparisonOfAnEarlierResult(plagiarismCase);
        var post = postRepository.findPostsByPlagiarismCaseId(plagiarismCase.getId()).getFirst();
        var verdictHeld = new CountDownLatch(1);
        var releaseVerdict = new CountDownLatch(1);
        var transaction = new TransactionTemplate(transactionManager);

        var verdict = CompletableFuture.supplyAsync(() -> transaction.execute(status -> {
            var updated = setVerdictLocked(plagiarismCase.getId());
            verdictHeld.countDown();
            awaitLatch(releaseVerdict);
            return updated;
        }), executor);
        assertThat(verdictHeld.await(10, TimeUnit.SECONDS)).isTrue();
        var deletion = startContended(() -> plagiarismCaseRepository.deletePostIfNoVerdict(plagiarismCase.getId(), post.getId()));

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(5)).until(() -> !deletion.isDone());
        releaseVerdict.countDown();

        assertThat(verdict.get(10, TimeUnit.SECONDS)).isOne();
        assertThat(deletion.get(10, TimeUnit.SECONDS)).isEqualTo(PlagiarismCaseRepository.PostDeletionResult.VERDICT_DETERMINED);
        assertThat(postRepository.findById(post.getId())).as("the student keeps the notification the verdict is based on").isPresent();
    }

    /**
     * The notification is deleted while the verdict is set: the verdict waits for the deletion and then finds no notification.
     */
    @Test
    void shouldNotSetAVerdictWhenTheNotificationIsDeletedAtTheSameTime() throws Exception {
        var plagiarismCase = createStaleCaseWithNotification();
        addToAComparisonOfAnEarlierResult(plagiarismCase);
        var post = postRepository.findPostsByPlagiarismCaseId(plagiarismCase.getId()).getFirst();
        var deletionHeld = new CountDownLatch(1);
        var releaseDeletion = new CountDownLatch(1);
        var transaction = new TransactionTemplate(transactionManager);

        var deletion = CompletableFuture.supplyAsync(() -> transaction.execute(status -> {
            plagiarismCaseRepository.findByIdForUpdate(plagiarismCase.getId());
            deletionHeld.countDown();
            awaitLatch(releaseDeletion);
            return plagiarismCaseRepository.deletePostIfNoVerdict(plagiarismCase.getId(), post.getId());
        }), executor);
        assertThat(deletionHeld.await(10, TimeUnit.SECONDS)).isTrue();
        var verdict = startContended(() -> setVerdictLocked(plagiarismCase.getId()));

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(5)).until(() -> !verdict.isDone());
        releaseDeletion.countDown();

        assertThat(deletion.get(10, TimeUnit.SECONDS)).isEqualTo(PlagiarismCaseRepository.PostDeletionResult.DELETED);
        assertThat(verdict.get(10, TimeUnit.SECONDS)).as("a verdict needs a notified student").isZero();
        assertThat(postRepository.findById(post.getId())).isEmpty();
        assertThat(plagiarismCaseRepository.findByIdElseThrow(plagiarismCase.getId()).getVerdict()).isNull();
    }

    /**
     * Two notifications are created at the same time, for example by the control and an instructor: the second one waits for the first and is not saved.
     */
    @Test
    void shouldNotifyAStudentOnceWhenTwoNotificationsAreCreatedAtTheSameTime() throws Exception {
        var plagiarismCase = createStaleCase();
        var firstHeld = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        var transaction = new TransactionTemplate(transactionManager);

        var first = CompletableFuture.supplyAsync(() -> transaction.execute(status -> {
            var created = postRepository.savePlagiarismCasePostIfAbsent(newNotification(plagiarismCase));
            firstHeld.countDown();
            awaitLatch(releaseFirst);
            return created;
        }), executor);
        assertThat(firstHeld.await(10, TimeUnit.SECONDS)).isTrue();
        var second = startContended(() -> postRepository.savePlagiarismCasePostIfAbsent(newNotification(plagiarismCase)));

        await().during(Duration.ofSeconds(1)).atMost(Duration.ofSeconds(5)).until(() -> !second.isDone());
        releaseFirst.countDown();

        assertThat(first.get(10, TimeUnit.SECONDS)).isPresent();
        assertThat(second.get(10, TimeUnit.SECONDS)).isEmpty();
        assertThat(postRepository.findPostsByPlagiarismCaseId(plagiarismCase.getId())).hasSize(1);
    }

    /**
     * Starts an operation that is expected to wait for a lock held by another thread, and returns once it runs. Each operation gets its own thread, so that
     * a waiting operation is really blocked on the lock and not only queued behind the holder.
     */
    private <T> CompletableFuture<T> startContended(Supplier<T> operation) throws InterruptedException {
        var started = new CountDownLatch(1);
        var future = CompletableFuture.supplyAsync(() -> {
            started.countDown();
            return operation.get();
        }, executor);
        assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
        return future;
    }

    private void runContinuousPlagiarismControl() {
        // the exercises the nightly query selects, limited to this test's course
        var exercises = exerciseRepository.findAllExercisesWithDueDateOnOrAfterYesterdayAndContinuousPlagiarismControlEnabledIsTrue().stream()
                .filter(exercise -> course.getId().equals(exercise.getCourseViaExerciseGroupOrCourseMember().getId())).collect(Collectors.toSet());
        continuousPlagiarismControlService.executeChecks(exercises);
    }

    private TextExercise createExercise(ZonedDateTime dueDate, boolean postDueDateChecks, ExerciseMode mode) {
        var exercise = TextExerciseFactory.generateTextExercise(ZonedDateTime.now().minusDays(10), dueDate, dueDate.plusDays(1), course);
        exercise.setMode(mode);
        var savedExercise = exerciseRepository.save(exercise);
        exerciseConfigurationService.initialize(savedExercise);
        plagiarismDetectionConfigRepository.updateSettings(savedExercise.getId(), true, postDueDateChecks, 7, 50, 0, 5);
        return savedExercise;
    }

    /**
     * Creates an exercise in which student 1 and 2 submitted nearly the same text and student 3 a different one.
     */
    private TextExercise createExerciseWithSubmissions(ZonedDateTime dueDate, boolean postDueDateChecks) {
        var exercise = createExercise(dueDate, postDueDateChecks, ExerciseMode.INDIVIDUAL);
        submit(exercise, student1, SIMILAR_TEXT);
        submit(exercise, student2, SIMILAR_TEXT.replace("Whenever", "Every time"));
        submit(exercise, student3, OTHER_TEXT);
        return exercise;
    }

    private void submit(TextExercise exercise, User student, String text) {
        var participation = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, exercise, student);
        participation.setParticipant(student);
        var savedParticipation = studentParticipationRepository.save(participation);
        participations.put(exercise.getId() + "/" + student.getLogin(), savedParticipation);
        addSubmission(savedParticipation, text, ZonedDateTime.now().minusMinutes(5));
    }

    private void resubmit(TextExercise exercise, User student, String text) {
        addSubmission(participations.get(exercise.getId() + "/" + student.getLogin()), text, ZonedDateTime.now());
    }

    private void addSubmission(StudentParticipation participation, String text, ZonedDateTime submissionDate) {
        TextSubmission submission = ParticipationFactory.generateTextSubmission(text, Language.ENGLISH, true);
        submission.setSubmissionDate(submissionDate);
        submission.setParticipation(participation);
        submissionRepository.save(submission);
    }

    /**
     * Adds a comparison of an earlier plagiarism result to the case, as evidence that a verdict can be based on.
     *
     * @return the id of the earlier result
     */
    private long addToAComparisonOfAnEarlierResult(PlagiarismCase plagiarismCase) {
        var result = new PlagiarismResult();
        result.setExercise(plagiarismCase.getExercise());
        result.setSimilarityDistribution(new int[] { 0, 0, 0, 0, 0, 0, 0, 0, 0, 0 });
        result.setDuration(4);
        result = plagiarismResultRepository.save(result);
        var comparison = new PlagiarismComparison();
        comparison.setPlagiarismResult(result);
        comparison.setStatus(PlagiarismStatus.CONFIRMED);
        var submissionOfTheCase = new PlagiarismSubmission();
        submissionOfTheCase.setStudentLogin(student1.getLogin());
        submissionOfTheCase.setSubmissionId(1L);
        submissionOfTheCase.setPlagiarismCase(plagiarismCase);
        var otherSubmission = new PlagiarismSubmission();
        otherSubmission.setStudentLogin(student2.getLogin());
        otherSubmission.setSubmissionId(2L);
        comparison.setSubmissionA(submissionOfTheCase);
        comparison.setSubmissionB(otherSubmission);
        plagiarismComparisonRepository.save(comparison);
        return result.getId();
    }

    private PlagiarismCase createStaleCaseWithNotification() {
        var plagiarismCase = createStaleCase();
        postRepository.save(newNotification(plagiarismCase));
        return plagiarismCase;
    }

    private PlagiarismCase createStaleCase() {
        var exercise = createExercise(ZonedDateTime.now().plusDays(2), false, ExerciseMode.INDIVIDUAL);
        var plagiarismCase = new PlagiarismCase();
        plagiarismCase.setExercise(exercise);
        plagiarismCase.setStudent(student1);
        plagiarismCase.setCreatedByContinuousPlagiarismControl(true);
        return plagiarismCaseRepository.save(plagiarismCase);
    }

    private Post newNotification(PlagiarismCase plagiarismCase) {
        var post = new Post();
        post.setPlagiarismCase(plagiarismCase);
        post.setAuthor(instructor);
        post.setContent("Your submission is similar to another one.");
        post.setVisibleForStudents(true);
        post.setCreationDate(ZonedDateTime.now());
        return post;
    }

    private int setVerdictLocked(long plagiarismCaseId) {
        return plagiarismCaseRepository.setVerdictIfAbsentLocked(plagiarismCaseId, PlagiarismVerdict.PLAGIARISM, null, 0, ZonedDateTime.now(), instructor);
    }

    private AnswerPost addAnswer(Post post, User student) {
        var answer = new AnswerPost();
        answer.setPost(post);
        answer.setAuthor(student);
        answer.setContent("I wrote this myself.");
        answer.setCreationDate(ZonedDateTime.now());
        return answerPostRepository.save(answer);
    }

    private int setVerdict(long plagiarismCaseId, PlagiarismVerdict verdict, String message, int deduction, ZonedDateTime verdictDate) {
        return plagiarismCaseRepository.setVerdictIfAbsent(plagiarismCaseId, verdict, message, deduction, verdictDate, instructor);
    }

    private List<PlagiarismCase> continuousPlagiarismControlCases(Exercise exercise) {
        return plagiarismCaseRepository.findAllCreatedByContinuousPlagiarismControlByExerciseIdWithPlagiarismSubmissions(exercise.getId());
    }

    private PlagiarismCase caseOf(Exercise exercise, User student) {
        return continuousPlagiarismControlCases(exercise).stream().filter(plagiarismCase -> plagiarismCase.getStudent().getId().equals(student.getId())).findFirst().orElseThrow();
    }

    private PlagiarismResult latestResult(Exercise exercise) {
        var result = plagiarismResultRepository.findFirstWithComparisonsByExerciseIdOrderByLastModifiedDateDescOrNull(exercise.getId());
        assertThat(result).as("a plagiarism result exists").isNotNull();
        return result;
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            assertThat(latch.await(20, TimeUnit.SECONDS)).isTrue();
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}

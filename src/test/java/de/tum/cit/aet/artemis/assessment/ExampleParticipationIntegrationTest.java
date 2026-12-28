package de.tum.cit.aet.artemis.assessment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.admin.dto.StatisticsEntry;
import de.tum.cit.aet.artemis.admin.repository.StatisticsRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.ParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

/**
 * An example belongs to its exercise like the participation of a student, and so do the template and the solution of a programming exercise. Everything that counts or lists the
 * work of students has to leave them out.
 */
class ExampleParticipationIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "exampleparticipation";

    // The statistics of the whole server are counted as well. No other test stores anything at this time.
    private static final ZonedDateTime SUBMITTED = ZonedDateTime.of(1991, 5, 17, 10, 0, 0, 0, ZoneOffset.UTC);

    private static final ZonedDateTime ASSESSED = SUBMITTED.plusHours(1);

    private static final ZonedDateTime START = SUBMITTED.minusDays(1);

    private static final ZonedDateTime END = SUBMITTED.plusDays(1);

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ExerciseTestRepository exerciseRepository;

    @Autowired
    private ParticipationTestRepository participationRepository;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private ResultTestRepository resultRepository;

    @Autowired
    private StatisticsRepository statisticsRepository;

    private TextExercise exercise;

    private User tutor;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 0, 0);
        tutor = userUtilService.getUserByLogin(TEST_PREFIX + "tutor1");
        exercise = (TextExercise) textExerciseUtilService.addCourseWithOneReleasedTextExercise().getExercises().iterator().next();
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void shouldNotCountExamplesAsWorkOfStudents(boolean submittedInTime) {
        exercise.setDueDate(submittedInTime ? null : SUBMITTED.minusHours(1));
        exercise = exerciseRepository.save(exercise);
        addResult(participationUtilService.addSubmission(exercise, submission(), TEST_PREFIX + "student1"), ASSESSED, submittedInTime);
        addResult(participationUtilService.addSubmission(exercise, submission(), TEST_PREFIX + "student2"), null, submittedInTime);
        Map<String, Object> withoutExamples = countWorkOfStudents();
        assertThat(withoutExamples).containsEntry("participations", 2L).containsEntry("submissions", 2L).containsEntry("locked submissions", 1L)
                .containsEntry(submittedInTime ? "assessments in time" : "late assessments", 1L);

        addResult(addExample().getSubmission(), ASSESSED, submittedInTime);
        addResult(addExample().getSubmission(), null, submittedInTime);

        assertThat(countWorkOfStudents()).isEqualTo(withoutExamples);
    }

    /**
     * The queries only look at the kind of the participation, so a text exercise can stand in for a programming exercise. Its submissions are also the only ones that the
     * queries about manual assessments accept.
     */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void shouldNotCountTemplateAndSolutionAsWorkOfStudents(boolean submittedInTime) {
        exercise.setDueDate(submittedInTime ? null : SUBMITTED.minusHours(1));
        exercise = exerciseRepository.save(exercise);
        addResult(participationUtilService.addSubmission(exercise, submission(), TEST_PREFIX + "student1"), ASSESSED, submittedInTime);
        addResult(participationUtilService.addSubmission(exercise, submission(), TEST_PREFIX + "student2"), null, submittedInTime);
        Map<String, Object> workOfStudents = countWorkOfStudents();

        for (Participation participation : List.of(new TemplateProgrammingExerciseParticipation(), new SolutionProgrammingExerciseParticipation())) {
            participation.setExercise(exercise);
            Participation stored = participationRepository.save(participation);
            addResult(submissionRepository.save(submissionOf(stored)), ASSESSED, submittedInTime);
            addResult(submissionRepository.save(submissionOf(stored)), null, submittedInTime);
        }

        assertThat(countWorkOfStudents()).isEqualTo(workOfStudents);
    }

    @Test
    void shouldKeepExamplesAndStudentParticipationsApart() {
        participationUtilService.addSubmission(exercise, submission(), TEST_PREFIX + "student1");
        ExampleParticipation example = addExample();

        var withStudents = exerciseRepository.findByIdWithStudentParticipationsElseThrow(exercise.getId());
        var withExamples = exerciseRepository.findByIdWithEagerExampleParticipationsElseThrow(exercise.getId());

        assertThat(withStudents.getStudentParticipations()).singleElement()
                .satisfies(participation -> assertThat(participation.getParticipantIdentifier()).isEqualTo(TEST_PREFIX + "student1"));
        assertThat(withExamples.getExampleParticipations()).containsExactly(example);
    }

    private Map<String, Object> countWorkOfStudents() {
        long exerciseId = exercise.getId();
        long courseId = exercise.getCourseViaExerciseGroupOrCourseMember().getId();
        Set<Long> ids = Set.of(exerciseId);
        List<AssessmentType> manual = List.of(AssessmentType.MANUAL);
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("participations", participationRepository.countByExerciseId(exerciseId));
        counts.put("participations of exercises", participationRepository.countByExerciseIds(ids));
        counts.put("participations by exercise", participationRepository.countByExerciseIdsGroupedByExercise(ids));
        counts.put("submissions", submissionRepository.countByExerciseId(exerciseId));
        counts.put("submissions of exercises", submissionRepository.countByExerciseIds(ids));
        counts.put("submitted", submissionRepository.countByExerciseIdsSubmittedSubmissionsIgnoreTestRuns(ids));
        counts.put("submitted in time and late", submissionRepository.countCourseSubmissions(ids));
        counts.put("latest submitted", submissionRepository.findLatestSubmittedSubmissionsByExerciseId(exerciseId, Pageable.unpaged()).getTotalElements());
        counts.put("locked submissions", submissionRepository.countLockedSubmissionsByExerciseId(exerciseId));
        counts.put("locked in course", submissionRepository.countLockedSubmissionsByUserIdAndCourseId(tutor.getId(), courseId));
        counts.put("locked in exercises", submissionRepository.countLockedSubmissionsByUserIdAndExerciseIds(tutor.getId(), ids));
        counts.put("locked with results", submissionRepository.getLockedSubmissionsAndResultsByUserIdAndCourseId(tutor.getId(), courseId).size());
        counts.put("assessed by tutor", submissionRepository.findAllByParticipationExerciseIdAndResultAssessorIgnoreTestRuns(exerciseId, tutor).size());
        counts.put("assessed submissions", resultRepository.countNumberOfAssessedSubmissionsForExerciseIdsIgnoreTestRuns(ids));
        counts.put("assessments in time", resultRepository.countNumberOfAssessmentsByTypeForExerciseBeforeDueDate(exerciseId, manual));
        counts.put("late assessments", resultRepository.countNumberOfAssessmentsByTypeForExerciseAfterDueDate(exerciseId, manual));
        counts.put("statistics: submissions", amounts(statisticsRepository.getTotalSubmissions(START, END)));
        counts.put("statistics: submissions of course", amounts(statisticsRepository.getTotalSubmissionsForCourse(START, END, List.of(exerciseId))));
        counts.put("statistics: submissions of exercise", amounts(statisticsRepository.getTotalSubmissionsForExercise(START, END, exerciseId)));
        counts.put("statistics: active tutors", statisticsRepository.getActiveTutors(START, END).size());
        counts.put("statistics: results", amounts(statisticsRepository.getCreatedResults(START, END)));
        counts.put("statistics: feedback", amounts(statisticsRepository.getResultFeedbacks(START, END)));
        return counts;
    }

    private static List<Long> amounts(List<StatisticsEntry> entries) {
        return entries.stream().map(StatisticsEntry::getAmount).toList();
    }

    private ExampleParticipation addExample() {
        ExampleParticipation example = participationUtilService.generateExampleSubmission("An example", exercise, true);
        example.getSubmission().setSubmissionDate(SUBMITTED);
        example.getSubmission().setSubmitted(true);
        return participationUtilService.addExampleSubmission(example);
    }

    private static Submission submissionOf(Participation participation) {
        TextSubmission submission = submission();
        submission.setParticipation(participation);
        return submission;
    }

    private static TextSubmission submission() {
        TextSubmission submission = new TextSubmission();
        submission.setText("The work of a student");
        submission.setSubmissionDate(SUBMITTED);
        submission.setSubmitted(true);
        return submission;
    }

    private void addResult(Submission submission, ZonedDateTime completionDate, boolean rated) {
        Result result = new Result();
        result.setSubmission(submission);
        result.setExerciseId(exercise.getId());
        result.setAssessor(tutor);
        result.setAssessmentType(AssessmentType.MANUAL);
        result.setRated(rated);
        result.setCompletionDate(completionDate);
        result.addFeedback(new Feedback().credits(1.0).detailText("Good"));
        resultRepository.save(result);
    }
}

package de.tum.cit.aet.artemis.exam.service.summary;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Complaint;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintResponse;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.GradeStep;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.BonusResultDTO;
import de.tum.cit.aet.artemis.assessment.repository.BonusRepository;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.assessment.repository.LongFeedbackTextRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.repository.TestCaseFeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.TextBlockRepository;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.core.util.RoundingUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryNotice;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryQuizResult;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO.StudentResultDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWithGradeDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ComplaintSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExamInfoDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExerciseRowDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExerciseSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.GradeKeyRowDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.MetaDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ResultOverviewDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.StudentInfoDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.SubmissionDetailsDTO;
import de.tum.cit.aet.artemis.exam.service.ExamReadAudience;
import de.tum.cit.aet.artemis.exam.service.ExamService;
import de.tum.cit.aet.artemis.exam.service.summary.ExamSummaryFeedbackBuilder.PrintedFeedback;
import de.tum.cit.aet.artemis.exam.service.summary.ExamSummaryFeedbackBuilder.References;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.text.domain.TextBlock;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * Assembles the {@link ExamSummaryDocumentDTO} of one student exam from persisted data.
 * <p>
 * The assembler decides what goes into the document. It does not check whether the caller may fetch the document; the caller has to apply the same gates as the
 * {@code /summary} endpoint (owner, submitted, summary publication date) or the instructor checks first. What the assembler enforces is the visibility of the content:
 * <ul>
 * <li>Without published results (and without instructor profile or test run) the document contains no scores, no feedback and no quiz solutions.</li>
 * <li>Points, grade and bonus are the values of {@link ExamService#getStudentExamGradesForSummary(StudentExam, boolean, ExamReadAudience)}, the same computation as
 * the on-screen summary. Feedback is filtered by {@link ResultService#filterFeedbackForClient(Result)} for the current user.</li>
 * </ul>
 * The type specific content of the submissions is built by {@link ExamSummarySubmissionDetailsBuilder}; it is a summary of what was graded, not the work itself (a file upload is
 * identified by name, size and hash, a programming submission by its commit).
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamSummaryDocumentService {

    /** The version of the document layout. Increase it with every change of the content or order of the document, it is part of the content hash. */
    public static final String RENDERER_VERSION = "2";

    private final ExamService examService;

    private final GradingScaleRepository gradingScaleRepository;

    private final ResultRepository resultRepository;

    private final ResultService resultService;

    private final ComplaintRepository complaintRepository;

    private final BonusRepository bonusRepository;

    private final ProgrammingFeedbackSynthesizerService feedbackSynthesizerService;

    private final TestCaseFeedbackRepository testCaseFeedbackRepository;

    private final LongFeedbackTextRepository longFeedbackTextRepository;

    private final TextBlockRepository textBlockRepository;

    private final ExamSummaryHasher hasher;

    public ExamSummaryDocumentService(ExamService examService, GradingScaleRepository gradingScaleRepository, ResultRepository resultRepository, ResultService resultService,
            ComplaintRepository complaintRepository, BonusRepository bonusRepository, ProgrammingFeedbackSynthesizerService feedbackSynthesizerService,
            TestCaseFeedbackRepository testCaseFeedbackRepository, LongFeedbackTextRepository longFeedbackTextRepository, TextBlockRepository textBlockRepository,
            JsonMapper jsonMapper) {
        this.examService = examService;
        this.gradingScaleRepository = gradingScaleRepository;
        this.resultRepository = resultRepository;
        this.resultService = resultService;
        this.complaintRepository = complaintRepository;
        this.bonusRepository = bonusRepository;
        this.feedbackSynthesizerService = feedbackSynthesizerService;
        this.testCaseFeedbackRepository = testCaseFeedbackRepository;
        this.longFeedbackTextRepository = longFeedbackTextRepository;
        this.textBlockRepository = textBlockRepository;
        this.hasher = new ExamSummaryHasher(jsonMapper);
    }

    /**
     * Assembles the document of a student exam.
     * <p>
     * The student exam is changed: its exercises are replaced by the masked projection of the profile, as the {@code /summary} endpoint does.
     *
     * @param studentExam the student exam with its exercises, which the caller is allowed to read
     * @param profile     whom the document is written for, derived from the caller's role
     * @param locale      the language of the document
     * @param zone        the time zone timestamps are printed in
     * @return the document model
     */
    public ExamSummaryDocumentDTO assemble(StudentExam studentExam, ExamSummaryViewProfile profile, Locale locale, ZoneId zone) {
        boolean instructorCopy = profile == ExamSummaryViewProfile.INSTRUCTOR;
        boolean resultsVisible = instructorCopy || studentExam.isTestRun() || studentExam.areResultsPublishedYet();
        // As in the on-screen quiz summary, a missing assessment matters once the publication date has passed.
        boolean requireQuizAssessment = !instructorCopy && !studentExam.isTestRun() && studentExam.getExam().resultsPublished();

        StudentExamWithGradeDTO grades = null;
        if (resultsVisible) {
            // loads the quiz questions and attaches the masked participations, submissions and results itself
            grades = instructorCopy ? examService.getStudentExamGradesForInstructorDocument(studentExam)
                    : examService.getStudentExamGradesForSummary(studentExam, false, ExamReadAudience.STUDENT);
        }
        else {
            examService.loadQuizExercisesForStudentExam(studentExam);
            examService.fetchParticipationsSubmissionsAndResultsForExam(studentExam, ExamReadAudience.STUDENT);
        }
        // the data has been read, from here on only the document is built
        Instant generatedAt = Instant.now();

        Exam exam = studentExam.getExam();
        Course course = exam.getCourse();
        List<Exercise> exercises = studentExam.getExercises().stream().filter(Objects::nonNull).toList();

        var resultOverview = grades == null ? null : buildResultOverview(exam, course, exercises, grades);
        var exerciseSummaries = new ArrayList<ExerciseSummaryDTO>();
        for (int i = 0; i < exercises.size(); i++) {
            exerciseSummaries.add(buildExercise(i + 1, exercises.get(i), grades, profile, requireQuizAssessment, course));
        }

        var meta = new MetaDTO(generatedAt, RENDERER_VERSION, locale.getLanguage(), zone.getId(), profile);
        return new ExamSummaryDocumentDTO(meta, buildExamInfo(exam, course), buildStudentInfo(studentExam), buildNotices(studentExam, profile, exercises, grades), resultOverview,
                exerciseSummaries);
    }

    /**
     * Computes the content hash of a document.
     *
     * @param document the document model
     * @return the SHA-256 of the canonical JSON of the content, see {@link ExamSummaryHasher}
     */
    public String contentHash(ExamSummaryDocumentDTO document) {
        return hasher.contentHash(document);
    }

    private static List<ExamSummaryNotice> buildNotices(StudentExam studentExam, ExamSummaryViewProfile profile, List<Exercise> exercises,
            @Nullable StudentExamWithGradeDTO grades) {
        var notices = new ArrayList<ExamSummaryNotice>();
        if (studentExam.isTestRun()) {
            notices.add(ExamSummaryNotice.TEST_RUN);
        }
        if (!Boolean.TRUE.equals(studentExam.isSubmitted())) {
            notices.add(ExamSummaryNotice.UNSUBMITTED);
        }
        if (profile == ExamSummaryViewProfile.INSTRUCTOR && !studentExam.isTestRun() && !studentExam.areResultsPublishedYet()) {
            notices.add(ExamSummaryNotice.INSTRUCTOR_COPY);
        }
        if (grades == null) {
            notices.add(ExamSummaryNotice.RESULTS_NOT_PUBLISHED);
            return notices;
        }
        // the hints of the summary on the screen: a practice exam only counts what is assessed automatically
        if (!studentExam.getExamMode().isReal() && exercises.stream().anyMatch(ExamSummaryDocumentService::isManuallyAssessed)) {
            notices.add(ExamSummaryNotice.PARTIAL_PRACTICE_RESULT);
        }
        if (grades.pendingExerciseIds() != null && !grades.pendingExerciseIds().isEmpty()) {
            notices.add(ExamSummaryNotice.AUTOMATIC_RESULTS_PENDING);
        }
        if (grades.studentResult().gradeWithBonus() != null && grades.studentResult().gradeWithBonus().pending()) {
            notices.add(ExamSummaryNotice.BONUS_PENDING);
        }
        return notices;
    }

    private static boolean isManuallyAssessed(Exercise exercise) {
        return switch (exercise) {
            case QuizExercise ignored -> false;
            case ProgrammingExercise programmingExercise -> programmingExercise.getAssessmentType() != null && programmingExercise.getAssessmentType() != AssessmentType.AUTOMATIC;
            default -> true;
        };
    }

    private static ExamInfoDTO buildExamInfo(Exam exam, Course course) {
        // the name of the course on the exam is an optional setting
        String courseTitle = StringUtils.isBlank(exam.getCourseName()) ? course.getTitle() : exam.getCourseName();
        return new ExamInfoDTO(exam.getId(), course.getId(), exam.getTitle(), exam.getModuleNumber(), courseTitle, exam.getExaminer(), exam.getExamMode(),
                toInstant(exam.getStartDate()), toInstant(exam.getEndDate()), exam.getWorkingTime(), exam.getGracePeriod(), toInstant(exam.getExamStudentReviewStart()),
                toInstant(exam.getExamStudentReviewEnd()), course.getAccuracyOfScores());
    }

    private static StudentInfoDTO buildStudentInfo(StudentExam studentExam) {
        User user = studentExam.getUser();
        return new StudentInfoDTO(studentExam.getId(), user.getName(), user.getLogin(), user.getRegistrationNumber(), studentExam.isTestRun(),
                Boolean.TRUE.equals(studentExam.isSubmitted()), studentExam.getWorkingTime(), toInstant(studentExam.getStartedDate()), toInstant(studentExam.getSubmissionDate()));
    }

    private ResultOverviewDTO buildResultOverview(Exam exam, Course course, List<Exercise> exercises, StudentExamWithGradeDTO grades) {
        var studentResult = grades.studentResult();
        Map<Long, Double> achievedPointsPerExercise = grades.achievedPointsPerExercise() == null ? Map.of() : grades.achievedPointsPerExercise();

        var rows = new ArrayList<ExerciseRowDTO>();
        for (int i = 0; i < exercises.size(); i++) {
            Exercise exercise = exercises.get(i);
            Double achievedPoints = achievedPointsPerExercise.get(exercise.getId());
            rows.add(new ExerciseRowDTO(exercise.getId(), i + 1, exercise.getTitle(), exercise.getExerciseType(), exercise.getIncludedInOverallScore(), exercise.getMaxPoints(),
                    exercise.getBonusPoints(), achievedPoints, percentage(exercise, studentResult, course)));
        }

        // the result holds the grade before the bonus, and the bonus the final grade
        String gradeWithoutBonus = blankToNull(studentResult.overallGrade());
        String gradeWithBonus = studentResult.gradeWithBonus() == null ? null : blankToNull(studentResult.gradeWithBonus().finalGrade());
        String grade = gradeWithBonus == null ? gradeWithoutBonus : gradeWithBonus;
        var gradingScale = gradingScaleRepository.findByExamId(exam.getId());
        Boolean passed = null;
        if (gradeWithBonus != null) {
            // a final grade that is not a step of the scale, for example of a continuous bonus, has no verdict of its own
            passed = gradingScale.flatMap(scale -> scale.getGradeSteps().stream().filter(step -> gradeWithBonus.equals(step.getGradeName())).findFirst())
                    .map(GradeStep::getIsPassingGrade).orElse(null);
        }
        else if (gradeWithoutBonus != null) {
            passed = studentResult.hasPassed();
        }
        return new ResultOverviewDTO(grades.maxPoints(), grades.maxBonusPoints(), studentResult.overallPointsAchieved(), studentResult.overallScoreAchieved(), grades.gradeType(),
                grade, gradeWithBonus == null ? null : gradeWithoutBonus, passed, studentResult.gradeWithBonus(), rows,
                gradingScale.map(scale -> buildGradeKey(scale, grade)).orElse(List.of()), buildBonusGradeKey(exam, studentResult.gradeWithBonus()));
    }

    private List<GradeKeyRowDTO> buildBonusGradeKey(Exam exam, @Nullable BonusResultDTO bonus) {
        if (bonus == null) {
            return List.of();
        }
        return bonusRepository.findAllByBonusToExamId(exam.getId()).stream().findFirst().map(source -> buildGradeKey(source.getSourceGradingScale(), bonus.bonusGrade()))
                .orElse(List.of());
    }

    private static List<GradeKeyRowDTO> buildGradeKey(GradingScale gradingScale, @Nullable String studentGrade) {
        return gradingScale.getGradeSteps().stream().sorted(Comparator.comparingDouble(GradeStep::getLowerBoundPercentage))
                .map(step -> new GradeKeyRowDTO(step.getGradeName(), step.getLowerBoundPercentage(), step.isLowerBoundInclusive(), step.getUpperBoundPercentage(),
                        step.isUpperBoundInclusive(), step.getIsPassingGrade(), Objects.equals(step.getGradeName(), studentGrade)))
                .toList();
    }

    private ExerciseSummaryDTO buildExercise(int position, Exercise exercise, @Nullable StudentExamWithGradeDTO grades, ExamSummaryViewProfile profile,
            boolean requireQuizAssessment, Course course) {
        StudentParticipation participation = exercise.getStudentParticipations().stream().findFirst().orElse(null);
        Submission submission = participation == null ? null : participation.findLatestSubmission().orElse(null);
        boolean notSubmitted = submission == null || !Boolean.TRUE.equals(submission.isSubmitted());

        Double achievedPoints = null;
        Double percentage = null;
        Instant completedAt = null;
        Result visibleResult = null;
        PrintedFeedback feedback = PrintedFeedback.NONE;
        ComplaintSummaryDTO complaint = null;
        var quizResult = ExamSummaryQuizResult.HIDDEN;
        if (grades != null) {
            achievedPoints = grades.achievedPointsPerExercise() == null ? null : grades.achievedPointsPerExercise().get(exercise.getId());
            percentage = percentage(exercise, grades.studentResult(), course);
            // only a completed, grade relevant result may be printed; the masked graph holds no other result unless the profile may see it
            visibleResult = submission == null ? null : submission.getLatestCompletedResult();
            if (visibleResult != null) {
                completedAt = toInstant(visibleResult.getCompletionDate());
                // loaded with its feedback; the filter for students also corrects the number of tests, which the submission details print
                visibleResult = resultRepository.findByIdWithEagerFeedbacksElseThrow(visibleResult.getId());
                feedback = loadVisibleFeedback(visibleResult, exercise, submission, profile);
                complaint = loadComplaint(submission);
            }
            quizResult = requireQuizAssessment && visibleResult == null ? ExamSummaryQuizResult.MISSING : ExamSummaryQuizResult.VISIBLE;
        }
        SubmissionDetailsDTO details = notSubmitted ? null
                : ExamSummarySubmissionDetailsBuilder.build(exercise, participation, submission, visibleResult, quizResult, feedback.segments());
        return new ExerciseSummaryDTO(exercise.getId(), position, exercise.getExerciseGroup() == null ? null : exercise.getExerciseGroup().getTitle(), exercise.getTitle(),
                exercise.getExerciseType(), exercise.getDifficulty(), exercise.getMaxPoints(), exercise.getBonusPoints(), notSubmitted, exercise.getProblemStatement(),
                achievedPoints, percentage, completedAt, feedback.items(), feedback.omitted(), details, complaint);
    }

    /**
     * The complaint of the submission as the {@code complaints?submissionId=} endpoint delivers it to the student: the response is part of it only once it is answered, and the
     * assessor and the reviewer are not. A complaint exists only after the review period has started, and quizzes have none, so there is no further check.
     */
    @Nullable
    private ComplaintSummaryDTO loadComplaint(Submission submission) {
        return complaintRepository.findWithEagerComplaintResponseByResultSubmissionId(submission.getId()).map(ExamSummaryDocumentService::toComplaintSummary).orElse(null);
    }

    private static ComplaintSummaryDTO toComplaintSummary(Complaint complaint) {
        ComplaintResponse response = complaint.isAccepted() == null ? null : complaint.getComplaintResponse();
        return new ComplaintSummaryDTO(complaint.getComplaintType(), toInstant(complaint.getSubmittedTime()), complaint.getComplaintText(), complaint.isAccepted(),
                response == null ? null : response.getResponseText(), response == null ? null : toInstant(response.getSubmittedTime()));
    }

    /**
     * The feedback of the result as the {@code results/{id}/details} endpoint delivers it: completed by the automatic feedback of programming
     * exercises, and filtered for the student. The instructor copy is written without a current user for the archive, and an instructor sees every item.
     */
    private PrintedFeedback loadVisibleFeedback(Result result, Exercise exercise, Submission submission, ExamSummaryViewProfile profile) {
        if (result.getCompletionDate() == null) {
            return PrintedFeedback.NONE;
        }
        feedbackSynthesizerService.attachSynthesizedFeedback(result);
        boolean instructorCopy = profile == ExamSummaryViewProfile.INSTRUCTOR;
        List<Feedback> feedbacks = instructorCopy ? List.copyOf(result.getFeedbacks()) : resultService.filterFeedbackForClient(result);
        if (feedbacks.isEmpty()) {
            return PrintedFeedback.NONE;
        }

        boolean hasReferences = feedbacks.stream().anyMatch(feedback -> feedback.getReference() != null);
        Map<String, TextBlock> textBlocks = hasReferences && submission instanceof TextSubmission
                ? textBlockRepository.findAllBySubmissionId(submission.getId()).stream().collect(Collectors.toMap(TextBlock::getId, Function.identity()))
                : Map.of();
        Map<String, String> elementNames = hasReferences && submission instanceof ModelingSubmission modelingSubmission
                ? ExamSummaryModelOutline.of(modelingSubmission.getModel()).names()
                : Map.of();
        String answerText = submission instanceof TextSubmission textSubmission
                ? ExamSummaryTextLimiter.limit(textSubmission.getText(), ExamSummaryTextLimiter.MAX_ANSWER_LENGTH).text()
                : null;
        // the client hides the names of the tests and the rules of the code analysis in the same way
        boolean showTestDetails = instructorCopy
                || (exercise instanceof ProgrammingExercise programmingExercise && Boolean.TRUE.equals(programmingExercise.getShowTestNamesToStudents()));
        return ExamSummaryFeedbackBuilder.build(feedbacks, new References(loadLongTexts(result, feedbacks), textBlocks, elementNames, showTestDetails), answerText);
    }

    /** The full texts of the feedback items that carry only a preview, by feedback id. The texts of test cases are stored in another table than those of assessors. */
    private Map<Long, String> loadLongTexts(Result result, List<Feedback> feedbacks) {
        var longFeedbacks = feedbacks.stream().filter(feedback -> feedback.getHasLongFeedbackText() && feedback.getId() != null).map(Feedback::getId).collect(Collectors.toSet());
        var texts = new HashMap<Long, String>();
        List<Long> storedIds = longFeedbacks.stream().filter(id -> !ProgrammingFeedbackSynthesizerService.isSyntheticId(id)).toList();
        if (!storedIds.isEmpty()) {
            longFeedbackTextRepository.findByFeedbackIds(storedIds).forEach(text -> texts.put(text.getFeedback().getId(), text.getText()));
        }
        if (storedIds.size() < longFeedbacks.size()) {
            for (var testCaseFeedback : testCaseFeedbackRepository.findWithTestCaseAndMessageByResultId(result.getId())) {
                long id = ProgrammingFeedbackSynthesizerService.syntheticTestCaseId(testCaseFeedback.getId());
                if (longFeedbacks.contains(id)) {
                    texts.put(id, testCaseFeedback.getMessageText());
                }
            }
        }
        return texts;
    }

    /** The score of the result, as the client shows it. The points are already rounded, so a percentage calculated from them can differ from it. */
    @Nullable
    private static Double percentage(Exercise exercise, StudentResultDTO studentResult, Course course) {
        var exerciseResults = studentResult.exerciseGroupIdToExerciseResult();
        if (exerciseResults == null) {
            return null;
        }
        return exerciseResults.values().stream().filter(result -> exercise.getId().equals(result.exerciseId()) && result.achievedScore() != null).findFirst()
                .map(result -> RoundingUtil.roundScoreSpecifiedByCourseSettings(result.achievedScore(), course)).orElse(null);
    }

    /** Without a grading scale the grade is the empty string, which the document leaves out like any other missing value. */
    @Nullable
    private static String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value;
    }

    @Nullable
    private static Instant toInstant(@Nullable ZonedDateTime date) {
        return date == null ? null : date.toInstant();
    }
}
